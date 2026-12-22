package com.retroplay.feature.game.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.retroplay.R
import kotlin.math.roundToInt

/**
 * Ficha de um botão no editor do controle: tamanho, formato, transparência e nome.
 * Cada mudança chega em [onChange] e já aparece no controle atrás (o jogo fica pausado).
 */
@Composable
fun ButtonLookPanel(
    element: PadElement,
    look: ButtonLook,
    accent: Color,
    onChange: (ButtonLook) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** Botão criado no editor: muda o que ele faz / apaga o botão. */
    onCommand: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val reshape = VirtualPadModel.canReshape(element)
    val resize = VirtualPadModel.canResize(element)
    val focus = LocalFocusManager.current
    val original = ButtonLook.editableText(element.label)
    // Texto do campo à parte: apagar tudo não volta sozinho para o nome do console.
    var field by remember(element.id) { mutableStateOf(look.text ?: original) }
    Column(
        modifier
            .widthIn(max = 520.dp)
            .background(Color(0xF0181A22), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("look_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val name = when (element.id) {
                "dpad" -> stringResource(R.string.look_dpad)
                "wheel" -> stringResource(R.string.look_wheel)
                "pedal" -> stringResource(R.string.look_pedal)
                else -> ButtonLook.editableText(element.label).ifEmpty { stringResource(R.string.look_stick) }
            }
            Text(stringResource(R.string.look_title, name), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (onDelete != null) {
                Chip(stringResource(R.string.custom_delete), selected = false, accent = Color(0xFFE5484D), tag = "look_delete") { onDelete() }
                Box(Modifier.width(8.dp))
            }
            if (onCommand != null) {
                Chip(stringResource(R.string.custom_command), selected = false, accent = accent, tag = "look_command") { focus.clearFocus(); onCommand() }
                Box(Modifier.width(8.dp))
            }
            Chip(stringResource(R.string.look_reset), selected = false, accent = accent, tag = "look_reset", enabled = !look.isDefault) { field = original; onChange(ButtonLook()) }
            Box(Modifier.width(8.dp))
            Chip(stringResource(R.string.look_done), selected = true, accent = accent, tag = "look_done") { focus.clearFocus(); onDone() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (resize) {
                Stepper(stringResource(R.string.look_size), "${(look.scale * 100).roundToInt()}%", accent, "look_size",
                    onMinus = { onChange(look.copy(scale = step(look.scale, -0.1f, ButtonLook.MIN_SCALE, ButtonLook.MAX_SCALE))) },
                    onPlus = { onChange(look.copy(scale = step(look.scale, 0.1f, ButtonLook.MIN_SCALE, ButtonLook.MAX_SCALE))) })
            }
            Stepper(stringResource(R.string.look_alpha), "${(look.alpha * 100).roundToInt()}%", accent, "look_alpha",
                onMinus = { onChange(look.copy(alpha = step(look.alpha, -0.1f, ButtonLook.MIN_ALPHA, 1f))) },
                onPlus = { onChange(look.copy(alpha = step(look.alpha, 0.1f, ButtonLook.MIN_ALPHA, 1f))) })
        }
        if (reshape) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.look_shape), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, modifier = Modifier.width(78.dp))
                Chip(stringResource(R.string.look_shape_default), look.shape == null, accent, "look_shape_default") { onChange(look.copy(shape = null)) }
                listOf(
                    ButtonShape.CIRCLE to R.string.look_shape_circle, ButtonShape.SQUARE to R.string.look_shape_square,
                    ButtonShape.PILL to R.string.look_shape_pill, ButtonShape.RECT to R.string.look_shape_rect,
                ).forEach { (shape, label) ->
                    Chip(stringResource(label), look.shape == shape, accent, "look_shape_${shape.key}") { onChange(look.copy(shape = shape)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.look_name), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, modifier = Modifier.width(78.dp))
                BasicTextField(
                    value = field,
                    onValueChange = { v ->
                        field = v.take(ButtonLook.MAX_TEXT * 2 + 3)
                        onChange(look.copy(text = field.takeIf { it.isNotBlank() && it != original }))
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("look_name"),
                )
            }
            Text(stringResource(R.string.look_name_hint), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        }
    }
}

private fun step(value: Float, by: Float, min: Float, max: Float) = ((value + by) * 100).roundToInt().div(100f).coerceIn(min, max)

@Composable
private fun Stepper(title: String, value: String, accent: Color, tag: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
        Chip("−", false, accent, "${tag}_minus", onClick = onMinus)
        Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 44.dp).testTag("${tag}_value"))
        Chip("+", false, accent, "${tag}_plus", onClick = onPlus)
    }
}

@Composable
internal fun Chip(text: String, selected: Boolean, accent: Color, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .background(if (selected) accent else Color.White.copy(alpha = 0.1f), shape)
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.3f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag),
    ) {
        Text(text, color = Color.White.copy(alpha = if (enabled) 1f else 0.4f), fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}
