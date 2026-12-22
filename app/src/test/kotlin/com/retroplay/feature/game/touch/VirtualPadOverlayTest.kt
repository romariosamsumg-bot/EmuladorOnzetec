package com.retroplay.feature.game.touch

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.ui.components.TvCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Celular 20:9 deitado (873×393 dp): multitoque de verdade no controle desenhado. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "w873dp-h393dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VirtualPadOverlayTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dois_dedos_apertam_dois_botoes_e_soltar_libera() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.ARCADE)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFF8B6CFF), onState = { states += it }) }
                }
            }
        }
        compose.waitForIdle()

        // Coordenadas do modelo (dp na tela de referência) → pixels reais do celular.
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val model = VirtualPadModel(spec, size.width / scale, 540f)
        fun px(e: PadElement) = Offset(e.x * scale, e.y * scale)
        val a = model.elements.first { it.button == RetroPadButton.B } // "A" do Neo Geo
        val coin = model.elements.first { it.button == RetroPadButton.SELECT }

        node.performTouchInput {
            down(0, px(a))
            down(1, px(coin))
        }
        assertEquals(setOf(RetroPadButton.B, RetroPadButton.SELECT), states.last().buttons)
        screenshot("pad_neogeo")
        // Arrasta o dedo da ficha até o direcional: solta a ficha, mas não vira direção
        // (cada dedo é do controle onde encostou).
        node.performTouchInput { moveTo(1, Offset((model.dpad.x - 70) * scale, model.dpad.y * scale)) }
        assertEquals(setOf(RetroPadButton.B), states.last().buttons)
        assertEquals(0, states.last().dx)
        // Um dedo novo no direcional funciona junto com o botão.
        node.performTouchInput { down(2, Offset((model.dpad.x - 70) * scale, model.dpad.y * scale)) }
        assertEquals(-1, states.last().dx)
        node.performTouchInput { up(2) }
        node.performTouchInput { up(0); up(1) }
        assertEquals(PadState(), states.last())
        assertTrue(states.size >= 3)
    }

    @Test
    fun modelo_classico_com_botao_movido_e_maior_continua_multitoque() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION)
        val offsets = mapOf("✕" to (-200f to -40f))
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF2A3A4A))) {
                    TvCanvas {
                        VirtualPadOverlay(
                            spec, 0.8f, Color(0xFFFF7A1A), onState = { states += it },
                            skin = PadSkins.forSystem(SystemRegistry.Ids.PLAYSTATION), scale = 1.15f, offsets = offsets,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val model = VirtualPadModel(spec, size.width / scale, 540f, 1.15f, offsets)
        fun px(e: PadElement) = Offset(e.x * scale, e.y * scale)
        val cross = model.elements.first { it.button == RetroPadButton.B }
        val r1 = model.elements.first { it.button == RetroPadButton.R }
        node.performTouchInput {
            down(0, px(cross))
            down(1, px(r1))
            down(2, Offset((model.dpad.x + 60) * scale, model.dpad.y * scale))
        }
        // Três dedos: ✕ (na posição nova), R1 e direita no direcional.
        assertEquals(setOf(RetroPadButton.B, RetroPadButton.R), states.last().buttons)
        assertEquals(1, states.last().dx)
        screenshot("pad_ps_classico")
        node.performTouchInput { up(0); up(1); up(2) }
        assertEquals(PadState(), states.last())
    }

    @Test
    fun modelos_classicos_de_cada_console() {
        val currentState = androidx.compose.runtime.mutableStateOf(SystemRegistry.SNES)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF2A3A4A))) {
                    TvCanvas {
                        VirtualPadOverlay(VirtualPadSpecs.forSystem(currentState.value), 0.8f, Color(0xFFFF7A1A), onState = {}, skin = PadSkins.forSystem(currentState.value.id))
                    }
                }
            }
        }
        SystemRegistry.all.forEach { sys ->
            currentState.value = sys
            compose.waitForIdle()
            assertTrue("${sys.shortName} sem modelo clássico", PadSkins.forSystem(sys.id) != null)
            screenshot("pad_classico_${sys.id.value}")
        }
    }

    @Test
    fun n64_dois_analogicos_na_tela() {
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF2A3A4A))) {
                    TvCanvas {
                        VirtualPadOverlay(
                            VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64), 0.8f, Color(0xFFFF7A1A), onState = {},
                            skin = PadSkins.forSystem(SystemRegistry.Ids.NINTENDO_64), aim = true,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        screenshot("pad_n64_dois_analogicos")
    }

    @Test
    fun corrida_volante_pedal_e_item_ao_mesmo_tempo() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val racing = RacingSetup(RetroPadButton.B, RetroPadButton.Y)
        var lab by androidx.compose.runtime.mutableStateOf(false)
        var hints by androidx.compose.runtime.mutableStateOf<Pair<String, String>?>("Deslize para os lados para virar" to "Segure para acelerar · deslize para baixo para frear")
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))))) {
                    TvCanvas {
                        VirtualPadOverlay(
                            spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it },
                            skin = PadSkins.forSystem(SystemRegistry.Ids.SNES), racing = racing, lab = lab, hints = hints,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        screenshot("pad_corrida_dica")
        hints = null
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val model = VirtualPadModel(spec, size.width / scale, 540f, racing = racing)
        fun px(x: Float, y: Float) = Offset(x * scale, y * scale)
        val pedal = model.pedal!!
        val item = model.elements.first { it.button == RetroPadButton.A }
        val wx = model.dpad.x
        val wy = model.dpad.y
        node.performTouchInput {
            down(0, px(wx, wy))
            down(1, px(pedal.x, pedal.y - pedal.height * 0.3f))
            down(2, px(item.x, item.y))
        }
        node.performTouchInput { moveTo(0, px(wx + 70f, wy)) }
        val s = states.last()
        assertEquals(setOf(RetroPadButton.B, RetroPadButton.A), s.buttons)
        assertTrue(s.steer > 0.4f)
        screenshot("pad_corrida")
        // Freia deslizando o dedo do pedal para baixo, sem soltar.
        node.performTouchInput { moveTo(1, px(pedal.x, pedal.y + pedal.height * 0.3f)) }
        assertEquals(2, states.last().pedal)
        assertTrue(RetroPadButton.Y in states.last().buttons && RetroPadButton.B !in states.last().buttons)
        lab = true
        compose.waitForIdle()
        node.performTouchInput { moveTo(0, px(wx - 60f, wy)) }
        assertEquals(3, states.last().fingers.size)
        screenshot("pad_corrida_laboratorio")
        node.performTouchInput { up(0); up(1); up(2) }
        assertEquals(PadState(), states.last())
    }

    @Test
    fun psp_com_botao_lr() {
        val states = mutableListOf<PadState>()
        val lr = listOf(RetroPadButton.L, RetroPadButton.R).map { rp -> SystemRegistry.PSP.controllerLayout.buttons.first { it.retroPad == rp } }
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP).copy(combos = listOf(lr))
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.PSP)) }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val e = VirtualPadModel(spec, size.width / scale, 540f).elements.first { it.combo != null }
        node.performTouchInput { down(0, Offset(e.x * scale, e.y * scale)) }
        assertEquals(setOf(RetroPadButton.L, RetroPadButton.R), states.last().buttons)
        screenshot("pad_psp_lr")
        node.performTouchInput { up(0) }
        assertEquals(PadState(), states.last())
    }

    @Test
    fun tiro_anda_atira_e_mira_ao_mesmo_tempo() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64)
        val shooter = ShooterSetup(RetroPadButton.L2, com.retroplay.domain.input.AimTarget.RIGHT_STICK)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF2A2440), Color(0xFF4A3A2A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.NINTENDO_64), shooter = shooter) }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val m = VirtualPadModel(spec, size.width / scale, 540f, shooter = shooter)
        val fire = m.elements.first { it.id == "fire" }
        val mx = size.width * 0.18f
        val my = size.height * 0.62f
        node.performTouchInput {
            down(0, Offset(mx, my))
            down(1, Offset(fire.x * scale, fire.y * scale))
            moveTo(0, Offset(mx + 50f * scale, my - 20f * scale))
            moveTo(1, Offset((fire.x - 40f) * scale, (fire.y - 30f) * scale))
        }
        val s = states.last()
        assertTrue(RetroPadButton.L2 in s.buttons)
        assertTrue(s.lx > 0.3f && s.rx < 0f && s.ry < 0f)
        screenshot("pad_tiro")
        node.performTouchInput { up(0); up(1) }
        assertEquals(PadState(), states.last())
    }

    @Test
    fun futebol_corre_e_chuta_ao_mesmo_tempo() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION)
        val b = com.retroplay.domain.input.SoccerControls.defaults(SystemRegistry.Ids.PLAYSTATION)
        val soccer = SoccerSetup(b.pass, b.shoot, b.lob, b.switch)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1E4A2A), Color(0xFF2F6A38))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.PLAYSTATION), soccer = soccer) }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val m = VirtualPadModel(spec, size.width / scale, 540f, soccer = soccer)
        val move = m.elements.first { it.id == "move" }
        val shoot = m.elements.first { it.id == VirtualPadModel.SOCCER_SHOOT }
        node.performTouchInput {
            down(0, Offset(move.x * scale, move.y * scale))
            moveTo(0, Offset((move.x + 60f) * scale, move.y * scale))
            down(1, Offset(shoot.x * scale, shoot.y * scale))
        }
        val s = states.last()
        assertTrue(RetroPadButton.Y in s.buttons)
        assertTrue(s.lx > 0.3f)
        screenshot("pad_futebol")
        node.performTouchInput { up(0); up(1) }
        assertEquals(PadState(), states.last())
    }

    @Test
    fun gta_mirar_e_atirar_com_um_dedo() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP)
        val shooter = ShooterSetup(
            RetroPadButton.B, com.retroplay.domain.input.AimTarget.resolve("auto", SystemRegistry.Ids.PSP),
            area = com.retroplay.domain.input.AimArea.TOUCHPAD,
            aimFire = com.retroplay.domain.input.AimFireMode.AUTO, aimHold = RetroPadButton.R, aimShot = RetroPadButton.B,
        )
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF3A2A4A), Color(0xFF2A4A5A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.PSP), shooter = shooter) }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val m = VirtualPadModel(spec, size.width / scale, 540f, shooter = shooter)
        val aim = m.aimFireButton!!
        val mx = size.width * 0.18f
        val my = size.height * 0.62f
        node.performTouchInput {
            down(0, Offset(mx, my))
            moveTo(0, Offset(mx + 50f * scale, my))
            down(1, Offset(aim.x * scale, aim.y * scale))
        }
        val s = states.last()
        assertEquals(setOf(RetroPadButton.R, RetroPadButton.B), s.buttons)
        assertTrue(s.autoFire && s.lx > 0.3f)
        screenshot("pad_mirar_e_atirar")
        node.performTouchInput { up(0); up(1) }
        assertTrue(states.last().buttons.isEmpty() && !states.last().autoFire)
    }

    @Test
    fun gta_a_pe_e_no_carro() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP)
        val offsets = PadLayoutCodec.decode(com.retroplay.domain.input.GameProfiles.GTA_SHOULDERS)
        val onFoot = ShooterSetup(
            RetroPadButton.B, com.retroplay.domain.input.AimTarget.OFF,
            aimFire = com.retroplay.domain.input.AimFireMode.AUTO, aimHold = RetroPadButton.R, aimShot = RetroPadButton.B,
        )
        var car by androidx.compose.runtime.mutableStateOf(false)
        val states = mutableListOf<PadState>()
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF4A2A3A), Color(0xFF2A3A5A))))) {
                    TvCanvas {
                        VirtualPadOverlay(
                            spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.PSP),
                            offsets = if (car) emptyMap() else offsets,
                            racing = if (car) RacingSetup(RetroPadButton.B, RetroPadButton.Y) else null,
                            shooter = if (car) null else onFoot,
                            vehicle = if (car) "A PÉ" else "CARRO",
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        screenshot("pad_gta_a_pe")
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val v = VirtualPadModel(spec, size.width / scale, 540f, offsets = offsets, shooter = onFoot, vehicle = "CARRO").elements.first { it.id == "vehicle" }
        node.performTouchInput { down(0, Offset(v.x * scale, v.y * scale)) }
        assertTrue(states.last().vehicle)
        node.performTouchInput { up(0) }
        car = true
        compose.waitForIdle()
        screenshot("pad_gta_no_carro")
    }

    @Test
    fun psp_classico_com_analogico_proprio() {
        val states = mutableListOf<PadState>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.6f, Color(0xFFFF7A1A), onState = { states += it }, skin = PadSkins.forSystem(SystemRegistry.Ids.PSP)) }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("virtual_pad")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val stick = VirtualPadModel(spec, size.width / scale, 540f).leftStick!!
        node.performTouchInput {
            down(0, Offset(stick.x * scale, stick.y * scale))
            moveTo(0, Offset((stick.x + 60f) * scale, stick.y * scale))
        }
        val s = states.last()
        assertTrue(s.lx > 0.5f)
        assertEquals(0 to 0, s.dx to s.dy) // o direcional fica só direcional
        screenshot("pad_psp_analogico")
        node.performTouchInput { up(0) }
    }

    @Test
    fun editor_esconde_botao_pelo_olho() {
        var hidden = setOf<String>()
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF223344))) {
                    TvCanvas {
                        var h by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(setOf("Select")) }
                        VirtualPadEditor(spec, PadLook(PadSkins.forSystem(SystemRegistry.Ids.SNES), 0.6f, Color(0xFFFF7A1A)), 1f, emptyMap(), onChange = {}, hidden = h, onHiddenChange = { h = it; hidden = it })
                    }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("pad_editor")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val l = VirtualPadModel(spec, size.width / scale, 540f).all.first { it.id == "L" }
        // Olho no canto de cima à direita do botão.
        node.performTouchInput { click(Offset((l.x + l.width / 2 - 7f) * scale, (l.y - l.height / 2 + 7f) * scale)) }
        compose.waitForIdle()
        assertEquals(setOf("Select", "L"), hidden)
        screenshot("pad_editor_esconder")
    }

    @Test
    fun editor_ficha_do_botao_muda_tamanho_formato_e_nome() {
        var looks by androidx.compose.runtime.mutableStateOf(mapOf<String, ButtonLook>())
        var selected by androidx.compose.runtime.mutableStateOf<String?>(null)
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF223344))) {
                    TvCanvas {
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                            VirtualPadEditor(
                                spec, PadLook(PadSkins.forSystem(SystemRegistry.Ids.SNES), 0.6f, Color(0xFFFF7A1A)), 1f, emptyMap(), onChange = {},
                                looks = looks, selected = selected, onSelect = { selected = it },
                            )
                            val e = selected?.let { id -> VirtualPadModel(spec, 1000f, 500f).all.firstOrNull { it.id == id } }
                            if (e != null) {
                                ButtonLookPanel(
                                    e, looks[e.id] ?: ButtonLook(), Color(0xFFFF7A1A),
                                    onChange = { l -> looks = if (l.isDefault) looks - e.id else looks + (e.id to l) },
                                    onDone = { selected = null },
                                    modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center),
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val node = compose.onNodeWithTag("pad_editor")
        val size = node.fetchSemanticsNode().size
        val scale = size.height / 540f
        val a = VirtualPadModel(spec, size.width / scale, 540f).all.first { it.id == "A" }
        // Tocar no botão abre a ficha dele.
        node.performTouchInput { click(Offset(a.x * scale, a.y * scale)) }
        compose.waitForIdle()
        assertEquals("A", selected)
        compose.onNodeWithTag("look_size_plus").performClick()
        compose.onNodeWithTag("look_size_plus").performClick()
        compose.onNodeWithTag("look_shape_square").performClick()
        compose.onNodeWithTag("look_alpha_minus").performClick()
        compose.onNodeWithTag("look_name").performTextReplacement("PULO")
        compose.waitForIdle()
        assertEquals(ButtonLook(scale = 1.2f, shape = ButtonShape.SQUARE, alpha = 0.9f, text = "PULO"), looks["A"])
        screenshot("pad_editor_ficha")
        // Padrão: volta tudo; Pronto fecha a ficha.
        compose.onNodeWithTag("look_reset").performClick()
        compose.waitForIdle()
        assertTrue(looks.isEmpty())
        compose.onNodeWithTag("look_done").performClick()
        compose.waitForIdle()
        assertEquals(null, selected)
    }

    @Test
    fun criar_botao_com_sequencia_gravada() {
        var customs by androidx.compose.runtime.mutableStateOf(listOf<com.retroplay.domain.input.CustomButton>())
        var sheet by androidx.compose.runtime.mutableStateOf<com.retroplay.domain.input.CustomButton?>(
            com.retroplay.domain.input.CustomButton("cb1", com.retroplay.domain.input.CustomKind.NORMAL, 0.5f, 0.42f),
        )
        var clock = 0L
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        compose.setContent {
            RetroPlayTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(Color(0xFF223344))) {
                    TvCanvas {
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                            VirtualPadEditor(
                                spec, PadLook(PadSkins.forSystem(SystemRegistry.Ids.SNES), 0.6f, Color(0xFFFF7A1A)), 1f, emptyMap(), onChange = {},
                                customs = customs,
                            )
                            val b = sheet
                            if (b != null) {
                                CustomButtonSheet(
                                    b, spec, Color(0xFFFF7A1A), isNew = true,
                                    onSave = { customs = customs + it; sheet = null }, onDelete = {}, onCancel = { sheet = null },
                                    modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center),
                                    now = { clock.also { clock += 150 } },
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        // Sem comando não dá para criar.
        compose.onNodeWithTag("custom_save").performClick()
        compose.waitForIdle()
        assertTrue(customs.isEmpty())
        compose.onNodeWithTag("custom_kind_macro").performClick()
        compose.onNodeWithTag("custom_rec_DOWN").performClick()
        compose.onNodeWithTag("custom_rec_↘").performClick()
        compose.onNodeWithTag("custom_rec_RIGHT").performClick()
        compose.onNodeWithTag("custom_together").performClick()
        compose.onNodeWithTag("custom_rec_Y").performClick()
        compose.waitForIdle()
        screenshot("pad_criar_botao")
        compose.onNodeWithTag("custom_save").performClick()
        compose.waitForIdle()
        val b = customs.single()
        assertEquals(com.retroplay.domain.input.CustomKind.MACRO, b.kind)
        assertEquals(
            listOf(setOf(RetroPadButton.DOWN), setOf(RetroPadButton.DOWN, RetroPadButton.RIGHT), setOf(RetroPadButton.RIGHT, RetroPadButton.Y)),
            b.steps.map { it.buttons },
        )
        assertEquals("↓↘→+Y", b.label)
        // O ritmo gravado vira a pausa entre os passos (150 ms entre toques - 70 ms apertado).
        assertEquals(80, b.steps.first().gapMs)
        screenshot("pad_botao_criado")
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots/phone").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
