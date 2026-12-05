package com.softify.app.ui.screens.audiolab

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class LabTitle(
    val first: String,
    val second: String,
    val firstSize: TextUnit = 34.sp,
    val secondSize: TextUnit = 40.sp,
    val firstDim: Boolean = false,
    val secondDim: Boolean = false,
    val secondBadge: String? = null,
)

@Composable
fun AudioLabPage(
    title: LabTitle,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    art: (@Composable BoxScope.(hidden: Boolean) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LabColors.Backdrop)
            .drawBehind {
                val step = 18.dp.toPx()
                val dotColor = Color.White.copy(alpha = 0.05f)
                var y = step / 2f
                while (y < size.height * 0.45f) {
                    var x = step / 2f
                    while (x < size.width) {
                        drawCircle(dotColor, radius = 1.2f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth(0.7f)) {
                    if (onBack != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(LabColors.HubCard)
                                .border(1.dp, LabColors.Hairline, CircleShape)
                                .clickable(onClick = onBack),
                        ) {
                            Text(
                                text = "←",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    Text(
                        text = title.first,
                        color = if (title.firstDim) LabColors.TextDim else LabColors.TextPrimary,
                        fontSize = title.firstSize,
                        fontWeight = FontWeight.Bold,
                        lineHeight = title.firstSize * 1.05f,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title.second,
                            color = if (title.secondDim) LabColors.TextDim else LabColors.TextPrimary,
                            fontSize = title.secondSize,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = title.secondSize * 1.0f,
                        )
                        if (!title.secondBadge.isNullOrBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = title.secondBadge,
                                color = LabColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, LabColors.Hairline, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = subtitle,
                            color = LabColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
                if (art != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(width = 140.dp, height = 110.dp),
                    ) {
                        art(scrollState.value > 180)
                    }
                }
            }

            Box(
                contentAlignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp))
                    .background(LabColors.Sheet)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.Top,
                    content = content,
                )
            }
        }
    }
}
