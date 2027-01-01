package com.bkw.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/** 图标裁剪页：单指拖动 / 双指或滑杆缩放，中间方框就是最终图标显示的范围。 */
@Composable
fun IconCropPage(
    uri: Uri,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit,
) {
    val context = LocalContext.current
    var source by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri) {
        source = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                while (maxSide / sample > 1280) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }.getOrNull()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "取消",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = "裁剪图标",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            val bmp = source
            if (bmp == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                CropArea(
                    bmp = bmp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onCancel = onDismiss,
                    onConfirm = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun CropArea(
    bmp: Bitmap,
    onCancel: () -> Unit,
    onConfirm: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val side = 280.dp
    val sidePx = with(density) { side.toPx() }
    val baseScale = sidePx / minOf(bmp.width, bmp.height).toFloat()
    var zoom by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // 手势 / 滑杆每变动一次就 +1；超过 350ms 没有变化就认为「静止」，
    // 静止时框外蒙黑，只留框内作为最终图标效果预览。
    var interaction by remember { mutableStateOf(0) }
    var idle by remember { mutableStateOf(true) }
    LaunchedEffect(interaction) {
        if (interaction > 0) {
            idle = false
            delay(350)
            idle = true
        }
    }
    val maskAlpha by animateFloatAsState(
        targetValue = if (idle) 1f else 0f,
        animationSpec = tween(180),
        label = "cropMask",
    )

    fun clamp(o: Offset, z: Float): Offset {
        val s = baseScale * z
        val mx = ((bmp.width * s - sidePx) / 2f).coerceAtLeast(0f)
        val my = ((bmp.height * s - sidePx) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val img = remember(bmp) { bmp.asImageBitmap() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(bmp) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoom = (zoom * gestureZoom).coerceIn(1f, 3f)
                            offset = clamp(offset + pan, zoom)
                            interaction++
                        }
                    },
            ) {
                val s = baseScale * zoom
                val drawW = bmp.width * s
                val drawH = bmp.height * s
                val o = clamp(offset, zoom)
                val left = (size.width - drawW) / 2f + o.x
                val top = (size.height - drawH) / 2f + o.y
                drawImage(
                    image = img,
                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )

                // 裁剪方框（居中）
                val half = sidePx / 2f
                val fx = size.width / 2f - half
                val fy = size.height / 2f - half
                // 静止时：框外整体蒙黑，只显示框内
                if (maskAlpha > 0.01f) {
                    val mask = Color.Black.copy(alpha = maskAlpha)
                    drawRect(mask, Offset(0f, 0f), Size(size.width, fy))
                    drawRect(mask, Offset(0f, fy + sidePx), Size(size.width, size.height - fy - sidePx))
                    drawRect(mask, Offset(0f, fy), Size(fx, sidePx))
                    drawRect(mask, Offset(fx + sidePx, fy), Size(size.width - fx - sidePx, sidePx))
                }
                // 方框描边：拖动时淡一点，静止时清晰
                drawRect(
                    color = Color.White.copy(alpha = 0.35f + 0.55f * maskAlpha),
                    topLeft = Offset(fx, fy),
                    size = Size(sidePx, sidePx),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "拖动调整位置 · 双指或滑杆缩放",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Slider(
            value = zoom,
            onValueChange = {
                zoom = it
                offset = clamp(offset, zoom)
                interaction++
            },
            valueRange = 1f..3f,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.width(24.dp))
            Button(onClick = {
                val s = baseScale * zoom
                val o = clamp(offset, zoom)
                val left = (sidePx - bmp.width * s) / 2f + o.x
                val top = (sidePx - bmp.height * s) / 2f + o.y
                val cropX = (-left / s).roundToInt().coerceIn(0, bmp.width - 1)
                val cropY = (-top / s).roundToInt().coerceIn(0, bmp.height - 1)
                val cropSize = (sidePx / s).roundToInt()
                    .coerceIn(1, minOf(bmp.width - cropX, bmp.height - cropY))
                val cropped = Bitmap.createBitmap(bmp, cropX, cropY, cropSize, cropSize)
                val scaled = Bitmap.createScaledBitmap(cropped, 192, 192, true)
                onConfirm(scaled)
            }) { Text("确定") }
        }
    }
}
