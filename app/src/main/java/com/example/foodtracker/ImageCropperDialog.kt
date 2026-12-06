package com.example.foodtracker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun ImageCropperDialog(
    imagePath: String,
    parser: ProductParser,
    onDismiss: () -> Unit,
    onImageSaved: (String) -> Unit
) {
    val initialBitmap = remember(imagePath) {
        BitmapFactory.decodeFile(imagePath)
    }

    if (initialBitmap == null) {
        onDismiss()
        return
    }

    var currentBitmap by remember { mutableStateOf(initialBitmap) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    fun rotateBitmap(degrees: Float) {
        val matrix = Matrix().apply { postRotate(degrees) }
        currentBitmap = Bitmap.createBitmap(
            currentBitmap, 0, 0,
            currentBitmap.width, currentBitmap.height,
            matrix, true
        )
        scale = 1f
        offset = Offset.Zero
    }

    fun cropAndSave(): String {
        if (boxSize.width <= 0 || boxSize.height <= 0) {
            return parser.saveBitmapToInternalStorage(currentBitmap)
        }

        val outSize = 1200 // Итоговый размер квадратного фото товара 600x600 px
        val resultBitmap = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(resultBitmap)
        canvas.drawColor(android.graphics.Color.WHITE)

        // Вычисляем базовое вписывание (ContentScale.Fit) картинки в квадратную рамку
        val viewW = boxSize.width.toFloat()
        val viewH = boxSize.height.toFloat()
        val bmpW = currentBitmap.width.toFloat()
        val bmpH = currentBitmap.height.toFloat()

        val baseScale = minOf(viewW / bmpW, viewH / bmpH)
        val totalScale = baseScale * scale
        val exportRatio = outSize / viewW

        val matrix = Matrix().apply {
            // Центрируем исходное изображение
            postTranslate(-bmpW / 2f, -bmpH / 2f)
            // Применяем масштаб
            postScale(totalScale * exportRatio, totalScale * exportRatio)
            // Переносим в центр холста + сдвиг пользователя
            postTranslate(
                (viewW / 2f + offset.x) * exportRatio,
                (viewH / 2f + offset.y) * exportRatio
            )
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(currentBitmap, matrix, paint)

        return parser.saveBitmapToInternalStorage(resultBitmap)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редактор фото продукта") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Двигайте и масштабируйте пальцами внутри рамки",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
                Spacer(Modifier.height(8.dp))

                // Квадратная область кадрирования
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF5F5F5))
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                        .onSizeChanged { boxSize = it }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(0.5f, 4f)
                                offset += pan
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = currentBitmap.asImageBitmap(),
                        contentDescription = "Предпросмотр",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Ползунок масштаба
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.ZoomIn, contentDescription = null, tint = Color.Gray)
                    Slider(
                        value = scale,
                        onValueChange = { scale = it },
                        valueRange = 0.5f..4f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )
                    Text("${String.format("%.1f", scale)}x", style = MaterialTheme.typography.labelMedium)
                }

                // Кнопки поворота на 90°
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { rotateBitmap(-90f) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.RotateLeft, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("-90°")
                    }
                    OutlinedButton(
                        onClick = { rotateBitmap(90f) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.RotateRight, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("+90°")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val newPath = cropAndSave()
                onImageSaved(newPath)
            }) {
                Text("Обрезать и применить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
