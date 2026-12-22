package com.retroplay.ui.components

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.retroplay.ui.tv.Button
import com.retroplay.domain.library.Game
import com.retroplay.domain.system.GameSystem
import java.io.File
import kotlinx.coroutines.*
import coil3.request.ImageRequest

private suspend fun importPoster(c:Context,uri:Uri):String = withContext(Dispatchers.IO){
    require(uri.scheme=="content")
    val folder=File(c.filesDir,"posters").apply { mkdirs() }
    val tmp=File.createTempFile("pending",".img",folder)
    try {
        requireNotNull(c.contentResolver.openInputStream(uri)).use { input ->
            tmp.outputStream().use { out ->
                val bytes=ByteArray(32768)
                var total=0
                while(true){
                    val n=input.read(bytes)
                    if(n<0)break
                    total+=n
                    require(total<=12*1024*1024)
                    out.write(bytes,0,n)
                }
            }
        }
        val opts=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
        android.graphics.BitmapFactory.decodeFile(tmp.path,opts)
        require(opts.outWidth in 1..16000 && opts.outHeight in 1..16000)
        opts.inJustDecodeBounds=false
        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>1400)
            opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
        val bitmap=requireNotNull(android.graphics.BitmapFactory.decodeFile(tmp.path,opts))
        val dest=File(folder,java.util.UUID.randomUUID().toString()+".jpg")
        try { dest.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it)) } }
        finally { bitmap.recycle() }
        dest.toURI().toString()
    } finally { tmp.delete() }
}

@Composable fun CoverPicker(game:Game,system:GameSystem,reset:()->Unit){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var open by remember(game.id){mutableStateOf(false)}
    var query by remember(game.id){mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    fun note(msg:String)=Toast.makeText(c,msg,Toast.LENGTH_SHORT).show()
    fun choose(url:String?){
        CoverLibrary.save(c,game,url)
        reset()
        query="";open=false
        note(if(url==null)"Capa automática restaurada" else "Capa escolhida")
    }
    fun tryUrl(url:String){
        if(busy)return
        busy=true
        scope.launch {
            try{
                val r=coil3.SingletonImageLoader.get(c).execute(ImageRequest.Builder(c).data(url).size(480).build())
                if(r is coil3.request.SuccessResult)choose(url) else note("Não consegui carregar essa imagem. Confira o link e a conexão.")
            }finally{busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch {
            busy=true
            try {choose(importPoster(c,uri))}
            catch(e:Exception){if(e is CancellationException)throw e;note("Escolha uma imagem válida de até 12 MB.")}
            finally{busy=false}
        }
    }
    fun prompt(link:Boolean){
        val input=android.widget.EditText(c).apply {
            setSingleLine()
            hint=if(link)"https://…" else "Nome do jogo"
            if(!link)setText(game.title)
        }
        android.app.AlertDialog.Builder(c).setTitle(if(link)"Endereço da capa" else "Buscar neste console")
            .setView(input).setNegativeButton("Cancelar",null)
            .setPositiveButton(if(link)"Usar imagem" else "Buscar"){_,_->
                val text=input.text.toString().trim()
                if(link){
                    val u=Uri.parse(text)
                    if(u.scheme=="https" && !u.host.isNullOrBlank() && u.userInfo==null)tryUrl(text)
                    else note("Use um endereço HTTPS de imagem.")
                }else if(text.length>=2)query=text else note("Digite pelo menos duas letras.")
            }.show()
    }

    val options=CoverLibrary.list(system,game)
    val selected=remember(CoverLibrary.revision,game){CoverLibrary.selected(game)}
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Button(onClick={open=!open},modifier=Modifier.fillMaxWidth()){
            Text(if(busy)"Carregando…" else if(open)"Fechar opções de capa" else if(selected!=null)"Capa personalizada • Alterar" else "Escolher outra capa")
        }
        if(open && !busy){
            Button(onClick={prompt(false)},modifier=Modifier.fillMaxWidth()){Text("Procurar por nome")}
            if(query.isNotEmpty()){
                val results=remember(query,CoverLibrary.revision,CoverLibrary.systemRevisionOf(system.id.value)){CoverLibrary.find(system.id.value,query)}
                if(results.isEmpty())Text("Nenhuma capa encontrada para “$query”.")
                for(art in results)Button(onClick={tryUrl(art.url)},modifier=Modifier.fillMaxWidth()){
                    coil3.compose.AsyncImage(art.url,null,Modifier.size(42.dp))
                    Text(art.label,Modifier.padding(start=8.dp),maxLines=2)
                }
            }
            Button(onClick={runCatching{picker.launch(arrayOf("image/*"))}.onFailure{note("Sem galeria disponível. Use um link.")}},modifier=Modifier.fillMaxWidth()){Text("Escolher imagem da galeria")}
            Button(onClick={prompt(true)},modifier=Modifier.fillMaxWidth()){Text("Adicionar por link")}
            Button(onClick={CoverLibrary.again();note("Buscando capas…")},modifier=Modifier.fillMaxWidth()){Text("Buscar novamente")}
            Button(onClick={choose(null)},modifier=Modifier.fillMaxWidth()){Text("Restaurar capa automática")}
            if(options.isEmpty())Text("Sem capa no catálogo. Escolha uma imagem ou pesquise outro título.")
        }
    }
}
