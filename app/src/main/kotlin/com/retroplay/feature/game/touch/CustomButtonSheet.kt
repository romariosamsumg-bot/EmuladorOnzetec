package com.retroplay.feature.game.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import com.retroplay.domain.input.CustomButton
import com.retroplay.domain.input.CustomKind
import com.retroplay.domain.input.MacroRecorder
import com.retroplay.domain.input.StickTarget
import com.retroplay.domain.system.RetroPadButton

/** Nomes dos botões do console para os botões criados (as setas para as direções). */
object CustomButtonNames {
    private val arrows = mapOf(
        RetroPadButton.UP to "↑", RetroPadButton.DOWN to "↓", RetroPadButton.LEFT to "←", RetroPadButton.RIGHT to "→",
    )

    /** Botões do console que dá para usar, na ordem do controle (ação, ombros, centro, L3/R3). */
    fun available(spec: VirtualPadSpec): List<Pair<RetroPadButton, String>> =
        (spec.face.flatten() + spec.shoulders + spec.stickButtons + spec.center).distinctBy { it.retroPad }.map { it.retroPad to it.label }

    fun name(spec: VirtualPadSpec, b: RetroPadButton): String = arrows[b] ?: available(spec).firstOrNull { it.first == b }?.second ?: b.name

    /** Um passo ou um conjunto: "↓+→" vira "↘" (as diagonais), o resto com "+". */
    fun of(spec: VirtualPadSpec, set: Set<RetroPadButton>): String {
        val dirs = set.filter { it in arrows }.toSet()
        val diagonal = DIAGONALS.entries.firstOrNull { it.value == dirs }?.key
        val parts = (if (diagonal != null) listOf(diagonal) else dirs.sortedBy { it.ordinal }.map { arrows.getValue(it) }) +
            set.filter { it !in arrows }.sortedBy { it.ordinal }.map { name(spec, it) }
        return parts.joinToString("+")
    }

    /** Nome que aparece no botão quando a pessoa não escreve um. */
    fun auto(spec: VirtualPadSpec, b: CustomButton): String = when (b.kind) {
        CustomKind.STICK -> ""
        CustomKind.MACRO -> b.steps.take(3).joinToString("") { of(spec, it.buttons) }.take(6)
        CustomKind.TURBO -> "T" + of(spec, b.buttons)
        else -> of(spec, b.buttons)
    }

    val DIAGONALS = linkedMapOf(
        "↖" to setOf(RetroPadButton.UP, RetroPadButton.LEFT), "↗" to setOf(RetroPadButton.UP, RetroPadButton.RIGHT),
        "↙" to setOf(RetroPadButton.DOWN, RetroPadButton.LEFT), "↘" to setOf(RetroPadButton.DOWN, RetroPadButton.RIGHT),
    )
    val DIRECTIONS = listOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
}

/**
 * Criar ou mudar um botão do editor: o que ele faz (normal, segurar com um toque, turbo,
 * sequência gravada ou analógico extra), quais botões do console e o nome.
 * [now] dá a hora (ms) dos toques do gravador, para guardar o ritmo de quem tocou.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomButtonSheet(
    initial: CustomButton,
    spec: VirtualPadSpec,
    accent: Color,
    isNew: Boolean,
    onSave: (CustomButton) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    now: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    val focus = LocalFocusManager.current
    val analog = spec.dualAnalog || spec.leftAnalog
    var kind by remember { mutableStateOf(initial.kind) }
    var buttons by remember { mutableStateOf(initial.buttons) }
    var hz by remember { mutableStateOf(initial.turboHz) }
    var target by remember { mutableStateOf(if (!analog && initial.target != StickTarget.DPAD && isNew) StickTarget.DPAD else initial.target) }
    var label by remember { mutableStateOf(initial.label) }
    val recorder = remember { MacroRecorder().apply { load(initial.steps) } }
    var steps by remember { mutableStateOf(initial.steps) }
    var together by remember { mutableStateOf(false) }
    val draft = CustomButton(initial.id, kind, initial.x, initial.y, buttons, hz, steps, target, label.trim())
    fun record(b: Set<RetroPadButton>) {
        val t = now()
        b.forEachIndexed { i, x -> if (i > 0) recorder.together = true; recorder.tap(x, t) }
        recorder.together = false
        together = false
        steps = recorder.result
    }

    Column(
        modifier
            .widthIn(max = 600.dp)
            .heightIn(max = 340.dp)
            .background(Color(0xF0181A22), RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("custom_sheet"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (isNew) R.string.custom_new_title else R.string.custom_edit_title), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!isNew) {
                Chip(stringResource(R.string.custom_delete), false, Color(0xFFE5484D), "custom_delete") { onDelete() }
                Spacer8()
            }
            Chip(stringResource(R.string.cancel), false, accent, "custom_cancel") { onCancel() }
            Spacer8()
            Chip(stringResource(if (isNew) R.string.custom_create else R.string.save), true, accent, "custom_save", enabled = draft.isValid) {
                focus.clearFocus()
                onSave(draft.copy(label = draft.label.ifEmpty { CustomButtonNames.auto(spec, draft) }.take(ButtonLook.MAX_TEXT * 2 + 3)))
            }
        }
        // O que o botão faz.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                CustomKind.NORMAL to R.string.custom_kind_normal, CustomKind.HOLD to R.string.custom_kind_hold,
                CustomKind.TURBO to R.string.custom_kind_turbo, CustomKind.MACRO to R.string.custom_kind_macro,
                CustomKind.STICK to R.string.custom_kind_stick,
            ).forEach { (k, res) -> Chip(stringResource(res), kind == k, accent, "custom_kind_${k.key}") { kind = k } }
        }
        Text(
            stringResource(
                when (kind) {
                    CustomKind.NORMAL -> R.string.custom_kind_normal_desc
                    CustomKind.HOLD -> R.string.custom_kind_hold_desc
                    CustomKind.TURBO -> R.string.custom_kind_turbo_desc
                    CustomKind.MACRO -> R.string.custom_kind_macro_desc
                    CustomKind.STICK -> R.string.custom_kind_stick_desc
                },
            ),
            color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
        )
        when (kind) {
            CustomKind.STICK -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (analog) Chip(stringResource(R.string.custom_target_left), target == StickTarget.LEFT, accent, "custom_target_left") { target = StickTarget.LEFT }
                if (spec.dualAnalog) Chip(stringResource(R.string.custom_target_right), target == StickTarget.RIGHT, accent, "custom_target_right") { target = StickTarget.RIGHT }
                Chip(stringResource(R.string.custom_target_dpad), target == StickTarget.DPAD, accent, "custom_target_dpad") { target = StickTarget.DPAD }
            }
            CustomKind.MACRO -> {
                Text(stringResource(R.string.custom_macro_hint), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomButtonNames.DIRECTIONS.forEach { d -> Chip(CustomButtonNames.name(spec, d), false, accent, "custom_rec_${d.name}") { record(setOf(d)) } }
                    CustomButtonNames.DIAGONALS.forEach { (n, set) -> Chip(n, false, accent, "custom_rec_$n") { record(set) } }
                    CustomButtonNames.available(spec).forEach { (b, n) -> Chip(n, false, accent, "custom_rec_${b.name}") { record(setOf(b)) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip(stringResource(R.string.custom_together), together, accent, "custom_together", enabled = steps.isNotEmpty()) {
                        together = !together
                        recorder.together = together
                    }
                    Chip(stringResource(R.string.custom_step_undo), false, accent, "custom_step_undo", enabled = steps.isNotEmpty()) { recorder.undo(); steps = recorder.result }
                    Chip(stringResource(R.string.custom_step_clear), false, accent, "custom_step_clear", enabled = steps.isNotEmpty()) { recorder.clear(); together = false; steps = recorder.result }
                }
                val shown = if (steps.isEmpty()) stringResource(R.string.custom_steps_empty)
                else steps.joinToString("  ") { CustomButtonNames.of(spec, it.buttons) } + "   (" + stringResource(R.string.custom_steps_time, steps.size, draft.macroMs) + ")"
                Text(shown, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("custom_steps"))
            }
            else -> {
                Text(stringResource(R.string.custom_buttons_hint), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (CustomButtonNames.available(spec) + CustomButtonNames.DIRECTIONS.map { it to CustomButtonNames.name(spec, it) }).forEach { (b, n) ->
                        Chip(n, b in buttons, accent, "custom_btn_${b.name}") { buttons = if (b in buttons) buttons - b else buttons + b }
                    }
                }
                if (kind == CustomKind.TURBO) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.custom_speed), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, modifier = Modifier.width(78.dp))
                        CustomButton.TURBO_HZ.forEach { v -> Chip(stringResource(R.string.custom_hz, v), hz == v, accent, "custom_hz_$v") { hz = v } }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.look_name), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, modifier = Modifier.width(78.dp))
            BasicTextField(
                value = label,
                onValueChange = { label = it.take(ButtonLook.MAX_TEXT * 2 + 3) },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                decorationBox = { inner ->
                    if (label.isEmpty()) Text(CustomButtonNames.auto(spec, draft).ifEmpty { "—" }, color = Color.White.copy(alpha = 0.35f), fontSize = 15.sp)
                    inner()
                },
                modifier = Modifier
                    .weight(1f)
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("custom_label"),
            )
        }
    }
}

@Composable
private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
