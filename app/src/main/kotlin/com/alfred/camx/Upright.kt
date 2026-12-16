package com.alfred.camx

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/** Xoay biểu tượng cho đứng thẳng khi cầm máy ngang, theo đường ngắn nhất. Chỉ xoay lúc vẽ. */
@Composable
fun Modifier.upright(quarterTurn: Int): Modifier {
    val last = remember { floatArrayOf(-quarterTurn.toFloat()) }
    // Từ 270 về 0 phải quay tiếp 90 độ, không quay ngược lại 270 độ.
    val turns = ((last[0] + quarterTurn) / 360f).roundToInt()
    last[0] = turns * 360f - quarterTurn
    val rotation by animateFloatAsState(last[0], label = "upright")
    return graphicsLayer { rotationZ = rotation }
}

/** Xoay nội dung và đổi luôn chỗ nó chiếm, dùng cho câu chữ dài. */
fun Modifier.rotatedInLayout(degrees: Int): Modifier = layout { measurable, constraints ->
    val sideways = degrees % 180 != 0
    val placeable = measurable.measure(
        if (sideways) {
            Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth)
        } else {
            constraints
        },
    )
    val width = if (sideways) placeable.height else placeable.width
    val height = if (sideways) placeable.width else placeable.height
    layout(width, height) {
        placeable.placeWithLayer((width - placeable.width) / 2, (height - placeable.height) / 2) {
            rotationZ = degrees.toFloat()
        }
    }
}
