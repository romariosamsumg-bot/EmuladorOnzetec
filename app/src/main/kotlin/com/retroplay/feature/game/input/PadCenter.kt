package com.retroplay.feature.game.input

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.view.*
import android.widget.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.retroplay.domain.settings.*
import com.retroplay.domain.system.*
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PadCenter(
    settings:SettingsRepository, snapshot:SettingsSnapshot, scope:ScopeRef,
    system:GameSystem?, gameKey:String?, temporary:MutableMap<Int,PadPrefs>?=null,
    onSaved:(SettingsSnapshot)->Unit={}, close:()->Unit,
) {
    val context=LocalContext.current
    val jobs=rememberCoroutineScope()
    DisposableEffect(context,scope) {
        val dialog=CenterDialog(context,settings,snapshot,scope,system,gameKey,temporary,jobs,onSaved)
        dialog.setOnDismissListener { close() }
        dialog.show()
        onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
    }
}

private class CenterDialog(
    ctx:Context,val repo:SettingsRepository, var snap:SettingsSnapshot, val scope:ScopeRef,
    val system:GameSystem?,val game:String?, val temp:MutableMap<Int,PadPrefs>?,
    val jobs:CoroutineScope,val saved:(SettingsSnapshot)->Unit
): Dialog(ctx,android.R.style.Theme_Material_NoActionBar), InputManager.InputDeviceListener {
    private val manager=context.getSystemService(InputManager::class.java)
    private fun dp(v:Int)=(v*context.resources.displayMetrics.density).roundToInt()
    private val orange=Color.rgb(255,135,44)
    private val panel=Color.rgb(28,29,36)
    private val frame=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(12,12,17)) }
    private val rows=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val scroll=ScrollView(context).apply { addView(rows) }
    private val status=label("",14,orange).apply { setPadding(0,dp(6),0,dp(8)); maxLines=3 }
    private var pad:PadDevice?=null
    private var draft=PadPrefs(InputRouter.DEFAULT_GAMEPAD)
    private var waiting:ConsoleButton?=null
    private var testing=false
    private var busy=false
    private var lastMotion=0L
    private var muteKey:Int?=null
    private var focusIndex=0
    private var player=-1
    private val directions=listOf(ConsoleButton("↑",RetroPadButton.UP),ConsoleButton("↓",RetroPadButton.DOWN),ConsoleButton("←",RetroPadButton.LEFT),ConsoleButton("→",RetroPadButton.RIGHT))
    private val buttons=(system?.controllerLayout?.buttons ?: RetroPadButton.entries.map { ConsoleButton(it.name,it) })
        .filter { b->directions.none { it.retroPad==b.retroPad } } + directions
    private val scopeName=when(scope.scope) {
        Scope.GLOBAL, Scope.PROFILE -> "Todos os consoles"
        Scope.SYSTEM -> system?.displayName ?: "Este console"
        Scope.GAME -> "Somente este jogo"
    }
    private fun label(t:String,size:Int,color:Int=Color.WHITE)=TextView(context).apply {
        text=t; textSize=size.toFloat(); setTextColor(color)
        if(size>=18) setTypeface(null,Typeface.BOLD)
    }
    private fun shape(c:Int)=GradientDrawable().apply { setColor(c); cornerRadius=dp(13).toFloat() }
    private fun note(t:String) {
        rows.addView(label(t,14,Color.rgb(193,195,210)).apply {setPadding(dp(4),dp(10),dp(4),dp(8))})
    }
    private fun row(t:String, primary:Boolean=false,action:(TextView)->Unit):TextView {
        val n=rows.childCount
        val v=label(t,16).apply {
            gravity=Gravity.CENTER_VERTICAL
            minHeight=dp(50)
            isFocusable=true
            isClickable=true
            setPadding(dp(16),dp(11),dp(16),dp(11))
            fun paint(selected:Boolean) {
                background=shape(if(selected) Color.rgb(255,183,121) else if(primary) orange else panel)
                setTextColor(if(selected || primary) Color.BLACK else Color.WHITE)
            }
            paint(false)
            setOnFocusChangeListener { _,focused->paint(focused) }
            setOnClickListener { if(!busy) { focusIndex=n; action(this) } }
        }
        rows.addView(v, LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(7)})
        return v
    }
    private fun focus(i:Int=0) {
        val view=rows.getChildAt(i) ?: return
        view.post { if(view.parent==rows) { view.requestFocus(); scroll.scrollTo(0,(view.top-dp(50)).coerceAtLeast(0)) } }
    }
    override fun onStart() {
        super.onStart()
        val width=context.resources.displayMetrics.widthPixels
        val side=maxOf(dp(18),(width-dp(580))/2)
        frame.setPadding(side,dp(10),side,dp(6))
        val header=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
        header.addView(label("Central de controles",20),LinearLayout.LayoutParams(0,-2,1f))
        header.addView(label("Voltar",15,orange).apply {
            gravity=Gravity.CENTER; isFocusable=true; isClickable=true
            setPadding(dp(12),0,dp(12),0); minHeight=dp(46)
            setOnFocusChangeListener { _,f->background=shape(if(f) panel else Color.TRANSPARENT) }
            setOnClickListener { back() }
        })
        frame.addView(header)
        frame.addView(status)
        frame.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        if(android.os.Build.VERSION.SDK_INT>=30) {
            window?.setDecorFitsSystemWindows(true)
            frame.setOnApplyWindowInsetsListener { v,insets->
                val b=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(side+b.left,dp(8)+b.top,side+b.right,dp(6)+b.bottom)
                insets
            }
        }
        setContentView(frame)
        manager?.registerInputDeviceListener(this,null)
        listPads()
    }
    override fun onStop(){manager?.unregisterInputDeviceListener(this);super.onStop()}
    override fun onInputDeviceAdded(deviceId:Int)=changed()
    override fun onInputDeviceRemoved(deviceId:Int){temp?.remove(deviceId);changed()}
    override fun onInputDeviceChanged(deviceId:Int)=changed()
    private fun changed() {
        if(busy)return
        val selected=pad
        if(selected==null || selected !in PadDevices.list())listPads()
    }
    private fun listPads(){
        pad=null; testing=false; waiting=null; rows.removeAllViews()
        val pads=PadDevices.list()
        status.text="$scopeName  ·  "+if(pads.isEmpty())"Nenhum gamepad conectado" else "Aperte Start para identificar"
        pads.forEach { d->
            row(d.name+"  ·  #"+d.id+"\n"+d.family+if(d.token==null)"  ·  Temporário" else "") { select(d) }
        }
        if(pads.isEmpty()) note("Conecte um controle USB ou Bluetooth. Ele aparecerá aqui automaticamente.")
        else note("Escolha um controle ou aperte Start nele. Os botões padrão funcionam sem configuração. Cada ajuste vale só para o controle escolhido.")
        if(pads.any { it.token==null })note("O Android não distingue alguns controles. Use Start em cada um e ajuste durante a partida. Esses ajustes duram até o fim da sessão.")
        row("Fechar"){dismiss()}
        focus()
    }
    private fun select(d:PadDevice){
        pad=d
        player=MappingCodec.decodePorts(snap.value(AppSettings.PORTS))[d.descriptor] ?: -1
        draft=if(d.token==null) temp?.get(d.id) ?: PadProfiles.legacy(snap,system?.id,game)
            else PadProfiles.resolve(snap,d.token,system?.id,game)
        edit()
    }
    private fun name(key:Int?):String=when(key) {
        null -> "Sem botão"
        in 188..203 -> "Botão "+(key!!-187)
        else -> KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_").removePrefix("BUTTON_").replace('_',' ')
    }
    private fun action(k:Int)=buttons.firstOrNull {it.retroPad==draft.keys[k]}?.label ?: draft.keys[k]?.name ?: "sem ação"
    private fun caption(b:ConsoleButton)=b.label+"    ←    "+name(draft.keys.entries.firstOrNull { it.value==b.retroPad }?.key)
    private fun back(){
        if(busy)return
        when {
            waiting!=null || testing -> edit(focusIndex)
            pad!=null -> listPads()
            else -> dismiss()
        }
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed()=back()
    private fun save(reset:Boolean){
        val d=pad ?: return
        if(d !in PadDevices.list()){ listPads(); return }
        busy=true
        jobs.launch {
            try {
                if(d.token!=null)repo.set(PadProfiles.key(d.token),scope,if(reset)null else draft.encode())
                else if(temp!=null){ if(reset)temp.remove(d.id) else temp[d.id]=draft }
                else return@launch
                if(!reset && d.token!=null){
                    val ports=MappingCodec.decodePorts(repo.current().value(AppSettings.PORTS)).toMutableMap()
                    if(player<0) ports.remove(d.descriptor) else ports[d.descriptor]=player
                    repo.set(AppSettings.PORTS,ScopeRef.Global,MappingCodec.encodePorts(ports).ifEmpty { null })
                }
                snap=repo.current()
                saved(snap)
                if(isShowing) {
                    listPads()
                    status.text=if(reset)"Padrão restaurado" else if(d.token==null)"Ajuste temporário aplicado" else "Perfil salvo  ·  $scopeName"
                }
            } catch(e:java.io.IOException) { status.text="Erro ao salvar. Tente novamente." }
            finally { busy=false }
        }
    }
    private fun edit(index:Int=0){
        val d=pad ?: return
        waiting=null; testing=false; rows.removeAllViews()
        status.text=d.family+" #"+d.id+"  ·  "+if(d.token==null)"Só nesta partida" else scopeName
        row("Testar controle  ›"){ test(null) }
        if(d.token==null && temp==null) {
            note("Para configurar controles idênticos, abra a Central durante a partida.")
            row("Voltar"){listPads()}
            focus()
            return
        }
        row("Salvar ajustes",true){save(false)}
        note("Botões  ·  Selecione uma ação e aperte a tecla desejada. Se ela já tiver outra função, as duas serão trocadas.")
        for(b in buttons)row(caption(b)){test(b)}
        note("Direções por eixo são lidas automaticamente. Use a calibração para os analógicos.")
        row("Padrão Android"){ draft=draft.copy(keys=InputRouter.DEFAULT_GAMEPAD);edit(focusIndex) }
        row("Layout Nintendo  ·  trocar A/B e X/Y"){draft=draft.copy(keys=MappingCodec.gamepadMap(emptyMap(),true));edit(focusIndex)}
        note("Opções  ·  Pressione para alternar")
        fun <V> cycle(title:String,options:List<V>,get:()->V,change:(V)->Unit,display:(V)->String={it.toString()+"%"}) {
            fun titleText()=title+"    ·    "+display(get())
            row(titleText()){v->change(options[(options.indexOf(get())+1)%options.size]);v.text=titleText()}
        }
        if(d.token!=null) {
            cycle("Jogador preferido",listOf(-1,0,1,2,3),{player},{player=it}){if(it<0)"Automático" else "Jogador "+(it+1)}
            note("A preferência vale em todos os consoles. Se a vaga estiver ocupada, o controle usará a próxima livre.")
        }
        cycle("Zona morta",listOf(0,5,10,15,20,25,30,40),{draft.dead},{draft=draft.copy(dead=it)})
        cycle("Sensibilidade",listOf(50,75,100,125,150,175,200),{draft.gain},{draft=draft.copy(gain=it)})
        cycle("Aperto de L2/R2",listOf(20,30,45,60,75,90),{draft.trigger},{draft=draft.copy(trigger=it)})
        val yes:(Boolean)->String={if(it)"Sim" else "Não"}
        cycle("Inverter Y direito",listOf(true,false),{draft.invert},{draft=draft.copy(invert=it)},yes)
        cycle("Trocar os analógicos",listOf(true,false),{draft.swapSticks},{draft=draft.copy(swapSticks=it)},yes)
        val modes=mapOf("inherit" to "Padrão","on" to "Sim","off" to "Não")
        cycle("Analógico como direcional",modes.keys.toList(),{draft.stickDpad},{draft=draft.copy(stickDpad=it)}){modes.getValue(it)}
        note("Vibração e atalhos")
        cycle("Vibração",listOf(true,false),{draft.vibration},{draft=draft.copy(vibration=it)},yes)
        cycle("Atalhos rápidos",modes.keys.toList(),{draft.shortcuts},{draft=draft.copy(shortcuts=it)}){modes.getValue(it)}
        val shortcuts=mapOf("inherit" to "Padrão","start_select" to "Start + Select","l3_r3" to "L3 + R3","l1_r1_start" to "L1 + R1 + Start","off" to "Desligado")
        cycle("Abrir menu",shortcuts.keys.toList(),{draft.combo},{draft=draft.copy(combo=it)}){shortcuts.getValue(it)}
        row("Salvar ajustes",true){save(false)}
        row("Restaurar padrão neste nível"){v->
            v.text="Confirmar remoção deste perfil"
            v.setOnClickListener { if(!busy)save(true) }
        }
        row("Descartar e voltar"){listPads()}
        focus(index)
    }
    private lateinit var monitor:TextView
    private fun test(b:ConsoleButton?){
        waiting=b;testing=b==null;rows.removeAllViews()
        status.text=if(b==null)"Teste  ·  #"+pad?.id else "Aperte o botão para "+b.label
        row(if(b==null)"Concluir teste" else "Cancelar alteração"){back()}
        monitor=label("Mova os analógicos ou aperte um botão.",16,Color.WHITE).apply {
            background=shape(panel);setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        rows.addView(monitor)
        note(if(b==null)"O teste usa seus ajustes em edição. Voltar encerra. Se a TV abrir outro app antes de mostrar um código, tente outra tecla." else "Use o controle selecionado. Voltar cancela. As alterações só serão gravadas ao salvar.")
        focus()
    }
    private fun bind(code:Int) {
        val b=waiting ?: return
        if(!PadPrefs.allowed(code)){monitor.text="Tecla reservada. Escolha outro botão.";return}
        val old=draft.keys[code]
        try {
            draft=draft.bind(code,b.retroPad)
            edit(focusIndex)
            status.text=name(code)+" → "+b.label+if(old!=null && old!=b.retroPad)"  ·  Troca feita. Salve para aplicar." else "  ·  Salve para aplicar."
        } catch(e:IllegalArgumentException){monitor.text=e.message}
    }
    override fun dispatchKeyEvent(e:KeyEvent):Boolean {
        val k=e.keyCode
        if(k==KeyEvent.KEYCODE_BACK)return super.dispatchKeyEvent(e)
        if(k==KeyEvent.KEYCODE_VOLUME_UP || k==KeyEvent.KEYCODE_VOLUME_DOWN || k==KeyEvent.KEYCODE_VOLUME_MUTE)return super.dispatchKeyEvent(e)
        if(muteKey==k) {
            if(e.action==KeyEvent.ACTION_UP){muteKey=null;return true}
            if(e.repeatCount!=0)return true
            muteKey=null
        }
        if(busy)return true
        if(pad==null && k==KeyEvent.KEYCODE_BUTTON_START && e.action==KeyEvent.ACTION_DOWN) {
            muteKey=k
            PadDevices.list().firstOrNull { it.id==e.deviceId }?.let{select(it)}
            return true
        }
        if((waiting!=null || testing) && pad?.id==e.deviceId){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0){
                if(testing)monitor.text=name(k)+"  ·  código "+k+"  ·  scan "+e.scanCode+"\nAção no jogo    "+action(k)
                else {muteKey=k;bind(k)}
            }
            return true
        }
        if(k==KeyEvent.KEYCODE_BUTTON_B && e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0){muteKey=k;back();return true}
        if(k==KeyEvent.KEYCODE_BUTTON_A || k==KeyEvent.KEYCODE_BUTTON_START) {
            if(e.action==KeyEvent.ACTION_UP)currentFocus?.performClick()
            return true
        }
        return super.dispatchKeyEvent(e)
    }
    override fun dispatchGenericMotionEvent(e:MotionEvent):Boolean {
        if((waiting!=null || testing) && e.deviceId==pad?.id && e.isFromSource(InputDevice.SOURCE_JOYSTICK)){
            val l=PadDevices.leftTrigger(e);val r=PadDevices.rightTrigger(e)
            if(waiting!=null){
                val hx=e.getAxisValue(MotionEvent.AXIS_HAT_X)
                val hy=e.getAxisValue(MotionEvent.AXIS_HAT_Y)
                when {
                    l>=0.65f -> bind(KeyEvent.KEYCODE_BUTTON_L2)
                    r>=0.65f -> bind(KeyEvent.KEYCODE_BUTTON_R2)
                    hx<0 -> bind(KeyEvent.KEYCODE_DPAD_LEFT)
                    hx>0 -> bind(KeyEvent.KEYCODE_DPAD_RIGHT)
                    hy<0 -> bind(KeyEvent.KEYCODE_DPAD_UP)
                    hy>0 -> bind(KeyEvent.KEYCODE_DPAD_DOWN)
                }
            }else if(e.eventTime-lastMotion>=50){
                lastMotion=e.eventTime
                val z=PadDevices.rightZ(e)
                fun p(v:Float)=(v*100).roundToInt()
                fun a(id:Int)=p(draft.axis(e.getAxisValue(id)))
                val x=a(MotionEvent.AXIS_X);val y=a(MotionEvent.AXIS_Y)
                val rx=a(if(z)MotionEvent.AXIS_Z else MotionEvent.AXIS_RX)
                val ry=a(if(z)MotionEvent.AXIS_RZ else MotionEvent.AXIS_RY)
                val sign=if(draft.invert)-1 else 1
                val sticks=if(draft.swapSticks)"Esquerdo    $rx / $ry\nDireito    $x / "+y*sign else "Esquerdo    $x / $y\nDireito    $rx / "+ry*sign
                monitor.text=sticks+"\nL2    "+p(l)+"%       R2    "+p(r)+"%\nDirecional    "+e.getAxisValue(MotionEvent.AXIS_HAT_X).toInt()+" / "+e.getAxisValue(MotionEvent.AXIS_HAT_Y).toInt()
            }
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }
}
