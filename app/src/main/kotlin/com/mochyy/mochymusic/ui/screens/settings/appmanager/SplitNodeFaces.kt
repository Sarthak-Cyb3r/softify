// the nodes a split stream or download folds out into: one card per source, the quality card behind it, and the fork button that splits or folds the slot

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.QualityPick
import com.mochyy.mochymusic.modules.graph.QualityView
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SplitNodes
import com.mochyy.mochymusic.modules.graph.StackRow
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape

private val SourceCardWidth = 204.dp
private val QualityCardWidth = 212.dp

// the input port every sub-node has on its left, lit while a cable that fits it is being dragged
@Composable
private fun SubInputPort(nodeId: String, color: Color, on: Boolean, drag: Modifier, holder: NodeCoords, state: GraphEditorState) {
    val wireDrag = state.wireDrag
    val compatible = wireDrag != null && !wireDrag.fromInput && GraphRules.targetOf(wireDrag.from, wireDrag.socket) == nodeId
    RectPort(
        key = state.inKey(nodeId),
        holder = holder,
        state = state,
        color = if (compatible || on) color else GraphColors.PortIdle,
        compatible = compatible,
        width = 8.dp,
        height = 20.dp,
        touchWidth = 30.dp,
        touchHeight = 44.dp,
        contentAlignment = Alignment.CenterEnd,
        drag = drag,
    )
}

/** one source of a split stream or download: plugged in it's asked, unplugged it's paused in the slot */
@Composable
internal fun SourceNodeFace(
    nodeId: String,
    slot: Slot,
    row: StackRow,
    live: Boolean,
    offline: Boolean,
    plugged: Set<String>,
    hasQuality: Boolean,
    inputDrag: Modifier,
    qualityDrag: Modifier,
    header: Modifier,
    holder: NodeCoords,
    state: GraphEditorState,
) {
    val on = nodeId in plugged
    val color = GraphColors.of(slot)
    val status = when {
        !on -> stringResource(R.string.graph_unplugged)
        row.needsSignIn -> stringResource(R.string.flair_sign_in)
        !row.usable -> stringResource(R.string.stack_off)
        else -> stringResource(R.string.graph_on)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubInputPort(nodeId, color, on && live, inputDrag, holder, state)
        Spacer(Modifier.width(4.dp))
        NodeCard(SourceCardWidth, modifier = header, dim = !on || !live || offline) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StackIconView(row.icon, row.name, 28)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.name, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(status, fontFamily = InterFontFamily, fontSize = 10.sp, color = GraphColors.Soft, maxLines = 1)
                }
            }
        }
        if (hasQuality) {
            Spacer(Modifier.width(6.dp))
            val compatible = state.wireDrag?.fitsOutput(nodeId, SplitNodes.QualitySocket) == true
            val qualityOn = SplitNodes.qualityId(slot, row.id) in plugged
            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(GraphColors.PortDock).padding(vertical = 4.dp)) {
                RectPort(
                    key = state.outKey(nodeId, SplitNodes.QualitySocket),
                    holder = holder,
                    state = state,
                    color = if (compatible || qualityOn) color else color.copy(alpha = 0.35f),
                    compatible = compatible,
                    width = 8.dp,
                    height = 14.dp,
                    touchWidth = 28.dp,
                    touchHeight = 26.dp,
                    drag = qualityDrag,
                )
            }
        }
    }
}

/** a source's quality: tap a row to pick it; unplugged, the source plays or saves at its own default */
@Composable
internal fun QualityNodeFace(
    nodeId: String,
    slot: Slot,
    sourceName: String,
    quality: QualityView,
    live: Boolean,
    onPick: (String) -> Unit,
    inputDrag: Modifier,
    header: Modifier,
    holder: NodeCoords,
    state: GraphEditorState,
) {
    val color = GraphColors.of(slot)
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubInputPort(nodeId, color, quality.plugged && live, inputDrag, holder, state)
        Spacer(Modifier.width(4.dp))
        NodeCard(QualityCardWidth, modifier = header, dim = !quality.plugged || !live) {
            NodeTitle(stringResource(R.string.graph_quality), if (quality.plugged) sourceName else stringResource(R.string.graph_quality_default))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                quality.options.forEach { option ->
                    QualityOptionRow(option, selected = option.id == quality.picked, tint = color) { onPick(option.id) }
                }
            }
        }
    }
}

@Composable
private fun QualityOptionRow(option: QualityPick, selected: Boolean, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) GraphColors.Row else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(option.label, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = if (selected) Color.White else GraphColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (option.description.isNotBlank()) {
                Text(option.description, fontFamily = InterFontFamily, fontSize = 10.sp, color = GraphColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
        }
    }
}

/** the fork on a stream or download card: folds it out into a node per source, or back into one card */
@Composable
internal fun SplitToggle(split: Boolean, tint: Color, onToggle: () -> Unit) {
    val description = stringResource(if (split) R.string.graph_fold else R.string.graph_split)
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (split) tint.copy(alpha = 0.22f) else GraphColors.Row)
            .clickable(onClick = onToggle)
            .semantics { contentDescription = description }
            .drawWithCache {
                val ink = if (split) tint else GraphColors.Soft
                val stroke = 1.6.dp.toPx()
                val left = Offset(size.width * 0.28f, size.height / 2f)
                val fork = Offset(size.width * 0.48f, size.height / 2f)
                val up = Offset(size.width * 0.72f, size.height * 0.32f)
                val down = Offset(size.width * 0.72f, size.height * 0.68f)
                onDrawBehind {
                    drawLine(ink, left, fork, stroke, StrokeCap.Round)
                    drawLine(ink, fork, up, stroke, StrokeCap.Round)
                    drawLine(ink, fork, down, stroke, StrokeCap.Round)
                }
            },
    )
}
