package com.retroplay.ui.components

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView

/**
 * Rola só o necessário para o item em foco aparecer. Em aparelhos de TV o padrão do Compose é outro:
 * leva sempre o item em foco para ~30% da altura, o que empurrava para fora o que está acima dele.
 */
val MinimalScroll: BringIntoViewSpec = object : BringIntoViewSpec {}

/**
 * Uma parte da página que aparece inteira quando algo dentro dela ganha o foco (com o título junto).
 * Se ela não cabe em [viewport] (px), vale o item em foco. [margin] é uma folga (px) embaixo.
 */
fun Modifier.keepWhole(viewport: Int, margin: Int = 0): Modifier = this then KeepWholeElement(viewport, margin)

private data class KeepWholeElement(val viewport: Int, val margin: Int) : ModifierNodeElement<KeepWholeNode>() {
    override fun create() = KeepWholeNode(viewport, margin)
    override fun update(node: KeepWholeNode) { node.viewport = viewport; node.margin = margin }
    override fun InspectorInfo.inspectableProperties() { name = "keepWhole" }
}

private class KeepWholeNode(var viewport: Int, var margin: Int) : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        bringIntoView {
            val own = if (isAttached) requireLayoutCoordinates().takeIf { it.isAttached } else null
            val height = own?.size?.height ?: 0
            when {
                own == null || !childCoordinates.isAttached -> null
                height + margin <= viewport -> Rect(0f, 0f, own.size.width.toFloat(), (height + margin).toFloat())
                else -> boundsProvider()?.translate(own.localPositionOf(childCoordinates))
            }
        }
    }
}
