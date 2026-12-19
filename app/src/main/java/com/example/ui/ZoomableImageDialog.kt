package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import java.util.Locale

@Composable
fun ZoomableImageDialog(
    imageUri: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(imageUri) { mutableFloatStateOf(1f) }
    var offset by remember(imageUri) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var showControls by remember(imageUri) { mutableStateOf(true) }

    fun clampOffset(rawOffset: Offset, targetScale: Float): Offset {
        if (targetScale <= 1.01f || containerSize == IntSize.Zero) return Offset.Zero
        val maxX = ((containerSize.width * (targetScale - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((containerSize.height * (targetScale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = rawOffset.x.coerceIn(-maxX, maxX),
            y = rawOffset.y.coerceIn(-maxY, maxY)
        )
    }

    fun applyZoomAround(targetScale: Float, focusPoint: Offset? = null) {
        val clampedScale = targetScale.coerceIn(1f, 6f)
        if (clampedScale <= 1.01f) {
            scale = 1f
            offset = Offset.Zero
            return
        }
        val ratio = if (scale > 0f) clampedScale / scale else 1f
        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
        val focusFromCenter = (focusPoint ?: center) - center
        val rawOffset = (offset - focusFromCenter) * ratio + focusFromCenter
        scale = clampedScale
        offset = clampOffset(rawOffset, clampedScale)
    }

    val imageRequest = remember(imageUri, context) {
        ImageRequest.Builder(context)
            .data(imageUri)
            .size(3072, 3072)
            .precision(Precision.INEXACT)
            .crossfade(true)
            .build()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { containerSize = it }
                .pointerInput(imageUri) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            if (scale > 1.05f) {
                                applyZoomAround(1f)
                            } else {
                                applyZoomAround(2.5f, tapOffset)
                            }
                        },
                        onTap = {
                            showControls = !showControls
                        }
                    )
                }
                .pointerInput(imageUri) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 6f)
                        val scaleChange = if (scale > 0f) newScale / scale else 1f
                        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                        val centroidFromCenter = centroid - center
                        val rawOffset = (offset - centroidFromCenter) * scaleChange + centroidFromCenter + pan
                        scale = newScale
                        offset = clampOffset(rawOffset, newScale)
                    }
                }
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = "Xem ảnh phóng to",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )

            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Black.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = "Chụm 2 ngón hoặc chạm đúp để phóng to",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.DarkGray.copy(alpha = 0.65f), CircleShape)
                            .testTag("close_fullscreen_image_button")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Đóng ảnh",
                            tint = Color.White
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    tonalElevation = 4.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        IconButton(
                            onClick = { applyZoomAround((scale - 0.75f).coerceAtLeast(1f)) },
                            enabled = scale > 1.01f,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("zoom_out_image_button")
                        ) {
                            Icon(
                                Icons.Default.Remove,
                                contentDescription = "Thu nhỏ ảnh",
                                tint = if (scale > 1.01f) Color.White else Color.Gray
                            )
                        }

                        TextButton(
                            onClick = { applyZoomAround(1f) },
                            modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.1fx", scale),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }

                        IconButton(
                            onClick = { applyZoomAround((scale + 0.75f).coerceAtMost(6f)) },
                            enabled = scale < 5.99f,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("zoom_in_image_button")
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Phóng to ảnh",
                                tint = if (scale < 5.99f) Color.White else Color.Gray
                            )
                        }
                    }
                }
            }
        }
    }
}
