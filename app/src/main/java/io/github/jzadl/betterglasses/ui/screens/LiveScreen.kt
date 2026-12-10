package io.github.jzadl.betterglasses.ui.screens

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.core.MediaSaver
import io.github.jzadl.betterglasses.domain.LiveState
import io.github.jzadl.betterglasses.domain.StreamQuality
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.EmptyState
import io.github.jzadl.betterglasses.ui.components.ErrorCard
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@Composable
fun LiveScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onStart: (StreamQuality) -> Unit,
    onStop: () -> Unit,
    onReport: (String, Boolean) -> Unit,
) {
    BackHandler {
        onStop()
        onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (val live = state.live) {
            LiveState.Idle -> LiveSetup(
                quality = state.settings.quality,
                onStart = onStart,
                onBack = onBack,
            )

            is LiveState.Preparing -> Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.padding(8.dp))
                Text(live.stage, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Keep the glasses close to the phone.",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            is LiveState.Playing -> LivePlayer(
                url = live.url,
                quality = state.settings.quality,
                onBack = {
                    onStop()
                    onBack()
                },
                onReport = onReport,
            )

            is LiveState.Failed -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.padding(8.dp))
                Text(
                    "The live view could not start",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.padding(4.dp))
                ErrorCard(error = live.error, onRetry = { onStart(state.settings.quality) })
                Spacer(Modifier.padding(8.dp))
                Button(onClick = { onStop(); onBack() }) { Text("Close") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveSetup(
    quality: StreamQuality,
    onStart: (StreamQuality) -> Unit,
    onBack: () -> Unit,
) {
    var selected by remember(quality) { mutableStateOf(quality) }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                Icons.Outlined.Visibility,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(64.dp),
            )
            Text("Live view", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(
                "The phone joins the glasses Wi-Fi Direct group and opens the RTSP camera stream. The preview is not recorded unless you take a snapshot.",
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StreamQuality.entries.forEach { option ->
                    FilterChip(
                        selected = selected == option,
                        onClick = { selected = option },
                        label = { Text(option.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            labelColor = Color.White,
                            selectedLabelColor = Color.Black,
                            selectedContainerColor = Color.White,
                        ),
                    )
                }
            }
            Text(
                "Higher profiles need more bandwidth. Start with Balanced if the picture stutters.",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Button(onClick = { onStart(selected) }) { Text("Start live view") }
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

@Composable
private fun LivePlayer(
    url: String,
    quality: StreamQuality,
    onBack: () -> Unit,
    onReport: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var capturing by remember { mutableStateOf(false) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            val source = RtspMediaSource.Factory().createMediaSource(MediaItem.fromUri(url))
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    this.player = player
                    playerView = this
                }
            },
            update = { view ->
                view.player = player
                playerView = view
            },
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                    ),
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.Close, contentDescription = "Stop live view", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text("Live view", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(
                        quality.label,
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(
                    enabled = !capturing,
                    onClick = {
                        val view = playerView ?: return@IconButton
                        capturing = true
                        scope.launch {
                            try {
                                val bitmap = captureSurface(view)
                                if (bitmap == null) {
                                    onReport("The live frame is not ready yet. Try again.", true)
                                } else {
                                    when (val result = MediaSaver.saveSnapshot(context, bitmap)) {
                                        is AppResult.Success -> onReport("Snapshot saved to the gallery.", false)
                                        is AppResult.Failure -> onReport(result.error.userMessage, true)
                                    }
                                }
                            } finally {
                                capturing = false
                            }
                        }
                    },
                ) {
                    if (capturing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = "Save snapshot", tint = Color.White)
                    }
                }
            }
        }
    }
}

private suspend fun captureSurface(view: PlayerView): Bitmap? =
    suspendCancellableCoroutine { continuation ->
        val surface = view.videoSurfaceView as? SurfaceView
        if (surface == null || surface.width <= 0 || surface.height <= 0) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(
            surface,
            bitmap,
            { result ->
                continuation.resume(if (result == android.view.PixelCopy.SUCCESS) bitmap else null)
            },
            Handler(Looper.getMainLooper()),
        )
    }
