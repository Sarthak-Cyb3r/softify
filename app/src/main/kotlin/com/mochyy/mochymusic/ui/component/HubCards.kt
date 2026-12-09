// the hub card look audio lab and the module manager share: a dark rounded tile that dips a little under the finger and repaints on its own

package com.mochyy.mochymusic.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape

val HubCardColor = Color(0xFF222225)

@Composable
fun Modifier.hubCard(interaction: MutableInteractionSource, corner: Dp, onClick: () -> Unit, color: Color = HubCardColor): Modifier = this
    .pressBounce(interaction, pressedScale = 0.97f)
    .clip(RoundedCornerShape(corner))
    .background(color)
    .clickable(interaction, null, onClick = onClick)
    .damageBoundary()
