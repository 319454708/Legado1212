package io.legado.app.ui.widget.components.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import kotlin.math.roundToInt

/**
 * 滑块确认按钮（Compose 版）：必须拖动滑块到最右端才会触发确认，
 * 用于清理缓存等不可撤销操作防误触。
 */
@Composable
fun SlideConfirmButton(
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.error,
    hintText: String = stringResource(R.string.slide_confirm_hint),
) {
    val currentOnConfirmed by rememberUpdatedState(onConfirmed)
    val trackHeight = 44.dp
    val thumbSize = 44.dp
    val thumbSizePx = with(LocalDensity.current) { thumbSize.toPx() }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var confirmed by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(RoundedCornerShape(trackHeight / 2))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
    ) {
        val maxOffset = with(LocalDensity.current) { (maxWidth - thumbSize).toPx() }
        if (offsetX > 0f) {
            Box(
                Modifier
                    .fillMaxWidth((offsetX + thumbSizePx) / with(LocalDensity.current) { maxWidth.toPx() })
                    .fillMaxHeight()
                    .background(accentColor.copy(alpha = 0.25f))
            )
        }
        if (!confirmed && offsetX < maxOffset * 0.7f) {
            Text(
                text = hintText,
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp
            )
        }
        Box(
            Modifier
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .size(thumbSize)
                .clip(RoundedCornerShape(trackHeight / 2))
                .background(accentColor)
                .pointerInput(confirmed) {
                    if (confirmed) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { /* 不要求必须从滑块开始，整条轨道拖动均有效 */ },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount).coerceIn(0f, maxOffset)
                        },
                        onDragEnd = {
                            if (offsetX >= maxOffset * 0.92f) {
                                offsetX = maxOffset
                                confirmed = true
                                currentOnConfirmed()
                            } else {
                                offsetX = 0f
                            }
                        },
                        onDragCancel = { if (!confirmed) offsetX = 0f }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (confirmed) "✓" else "→",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        }
    }
}
