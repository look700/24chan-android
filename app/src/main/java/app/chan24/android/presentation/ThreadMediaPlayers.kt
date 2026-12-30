package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import android.Manifest
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.AsyncImage
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.abs

@UnstableApi
@Composable
fun ThreadInlineMediaPlayer(
    boardId: String,
    file: MediaAttachment,
    repository: MediaRepository,
    onOpenFullScreen: () -> Unit = {}
) {
    Media3PlayerPage(
        boardId, ThreadMediaItem(0, file), repository,
        inline = true, onOpenFullScreen = onOpenFullScreen
    )
}

@UnstableApi
@Composable
internal fun Media3PlayerPage(
    boardId: String,
    item: ThreadMediaItem,
    repository: MediaRepository,
    inline: Boolean = false,
    active: Boolean = true,
    onOpenFullScreen: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = remember {
        SecurePrefs.open(context, "app-settings")
    }
    val muteByDefault = settings.getBoolean("muteVideosByDefault", false)
    val initialPlaybackSpeed = settings.getFloat("playbackSpeed", 1f).coerceIn(0.5f, 2f)
    var playbackSpeed by remember(item.file.path) { mutableFloatStateOf(initialPlaybackSpeed) }
    var muted by remember(item.file.path) { mutableStateOf(settings.getBoolean("playerMuted", false)) }
    var muteOverride by remember(item.file.path) { mutableStateOf(false) }
    var speedMenu by remember(item.file.path) { mutableStateOf(false) }
    var controlsVisible by remember(item.file.path) { mutableStateOf(true) }
    val videoLike = MediaGalleryFilterPolicy.isVideoLike(item.file.kind, item.file.extension)
    val audioLike = MediaGalleryFilterPolicy.isAudioLike(item.file.kind, item.file.extension)
    val effectiveMuted = (videoLike && muteByDefault && !muteOverride) || muted
    val uri = remember(boardId, item.file.path, item.localFilePath, repository) {
        item.localFilePath?.let { path ->
            File(path).takeIf { it.isFile }?.let(Uri::fromFile)
        } ?: repository.localOriginalFile(boardId, item.file.path)?.let { Uri.fromFile(it) }
            ?: repository.resolveMediaUrl(boardId, item.file.path)?.let(Uri::parse)
    }
    var retry by remember(item.file.path) { mutableIntStateOf(0) }
    var inlinePlaybackRequested by remember(item.file.path) { mutableStateOf(false) }
    var playbackError by remember(item.file.path) { mutableStateOf(false) }
    var playbackState by remember(item.file.path) { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember(item.file.path) { mutableStateOf(false) }
    var positionMs by remember(item.file.path) { mutableLongStateOf(0L) }
    var durationMs by remember(item.file.path) { mutableLongStateOf(0L) }
    var isSeeking by remember(item.file.path) { mutableStateOf(false) }
    var seekFraction by remember(item.file.path) { mutableFloatStateOf(0f) }

    // Resume position for long videos (iOS PlaybackMemory: >= 60 s, off in paranoia mode).
    val memory = remember { SecurePrefs.open(context, "playback-memory") }
    val memoryKey = "$boardId/${item.file.path}"
    val paranoiaMode = settings.getBoolean("paranoia", false) || settings.getBoolean("paranoia_cleanup_pending", false)
    val exoPlayer = remember(uri, retry, active, inlinePlaybackRequested) {
        if (uri == null || !active || (inline && !inlinePlaybackRequested)) null else {
            val httpFactory = OkHttpDataSource.Factory(repository.playbackCallFactory(boardId))
                .setUserAgent(app.chan24.android.data.GenericUserAgent.VALUE)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)
            ExoPlayer.Builder(context).setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true
                )
                .build().apply {
                    setMediaItem(MediaItem.fromUri(uri))
                    volume = if (effectiveMuted) 0f else 1f
                    setPlaybackParameters(PlaybackParameters(playbackSpeed))
                    if (!paranoiaMode) {
                        val saved = memory.getLong(memoryKey, 0L)
                        if (saved > 0L) seekTo(saved)
                    }
                    playWhenReady = true
                    prepare()
                }
        }
    }

    LaunchedEffect(exoPlayer) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (true) {
            val duration = player.duration
            durationMs = if (duration > 0L) duration else 0L
            if (!isSeeking) positionMs = player.currentPosition.coerceAtLeast(0L)
            playbackState = player.playbackState
            isPlaying = player.isPlaying
            if (!inline) VideoPlaybackSignal.fullScreenPlaying = isPlaying
            delay(200)
        }
    }

    LaunchedEffect(exoPlayer, playbackSpeed, effectiveMuted) {
        exoPlayer?.setPlaybackParameters(PlaybackParameters(playbackSpeed))
        exoPlayer?.volume = if (effectiveMuted) 0f else 1f
    }

    LaunchedEffect(controlsVisible, isPlaying, speedMenu) {
        if (controlsVisible && isPlaying && !speedMenu) {
            delay(2_800L)
            controlsVisible = false
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) onDispose { }
        else {
            val listener = object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    playbackError = true
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                if (!inline) VideoPlaybackSignal.fullScreenPlaying = false
                if (!settings.getBoolean("paranoia", false) &&
                    !settings.getBoolean("paranoia_cleanup_pending", false) &&
                    videoLike) {
                    val duration = exoPlayer.duration
                    val position = exoPlayer.currentPosition
                    if (duration >= 60_000L && position > 3_000L && position < duration - 5_000L) {
                        memory.edit().putLong(memoryKey, position).apply()
                    } else {
                        memory.edit().remove(memoryKey).apply()
                    }
                }
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }
    }

    if (inline) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (uri == null) {
                Text("Не удалось разрешить безопасный адрес файла.", color = Color.White)
            } else if (playbackError) {
                Text("Не удалось воспроизвести файл. Формат или кодек может не поддерживаться устройством.", color = Color.White)
                OutlinedButton(onClick = { playbackError = false; retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            } else if (exoPlayer == null) {
                Box(
                    Modifier.fillMaxWidth().height(220.dp)
                        .background(Color.Black.copy(alpha = 0.88f), MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { inlinePlaybackRequested = true },
                        modifier = Modifier.size(64.dp)
                            .background(Color.White.copy(alpha = 0.16f), CircleShape)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Воспроизвести",
                            tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                }
            } else if (exoPlayer != null) {
                Box(Modifier.fillMaxWidth().height(220.dp)) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                useController = true
                                player = exoPlayer
                            }
                        },
                        update = { it.player = exoPlayer },
                        modifier = Modifier.fillMaxSize()
                    )
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                muteOverride = true
                                muted = !effectiveMuted
                                settings.edit().putBoolean("playerMuted", muted).apply()
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(
                                if (effectiveMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = if (effectiveMuted) "Включить звук" else "Выключить звук",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = {
                                exoPlayer.pause()
                                onOpenFullScreen()
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(Icons.Filled.Fullscreen, contentDescription = "Открыть на весь экран", tint = Color.White)
                        }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (uri == null) {
            Text(
                "Не удалось разрешить безопасный адрес файла.",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (playbackError) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Не удалось воспроизвести файл. Формат или кодек может не поддерживаться устройством.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = { playbackError = false; retry++ }) {
                    Text("Повторить", color = Color.White)
                }
            }
        } else if (exoPlayer != null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setKeepContentOnPlayerReset(true)
                        player = exoPlayer
                    }
                },
                update = {
                    it.player = exoPlayer
                    it.useController = false
                    it.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier.fillMaxSize()
            )

            Box(
                Modifier.fillMaxSize().pointerInput(item.file.path) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
            )

            if (audioLike) {
                Text(
                    "♫",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.displayLarge
                )
            }
            if (playbackState == Player.STATE_BUFFERING) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White,
                    strokeWidth = 2.5.dp
                )
            }
            if (controlsVisible && (!isPlaying || playbackState == Player.STATE_ENDED)) {
                IconButton(
                    onClick = {
                        if (playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    },
                    modifier = Modifier.align(Alignment.Center).size(68.dp)
                        .background(Color.Black.copy(alpha = 0.52f), CircleShape)
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Воспроизвести",
                        tint = Color.White,
                        modifier = Modifier.size(42.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = controlsVisible,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))
                        )
                    )
                    .padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 12.dp)
            ) {
                val fraction = if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Slider(
                    value = if (isSeeking) seekFraction else fraction,
                    onValueChange = {
                        seekFraction = it
                        isSeeking = true
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            positionMs = (seekFraction * durationMs).toLong()
                            exoPlayer.seekTo(positionMs)
                        }
                        isSeeking = false
                    },
                    enabled = durationMs > 0L,
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.34f)
                    )
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatPlaybackTime(if (isSeeking) (seekFraction * durationMs).toLong() else positionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(" / " + formatPlaybackTime(durationMs), color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            if (isPlaying) exoPlayer.pause() else {
                                if (playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            muteOverride = true
                            muted = !effectiveMuted
                            settings.edit().putBoolean("playerMuted", muted).apply()
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (effectiveMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = if (effectiveMuted) "Включить звук" else "Выключить звук",
                            tint = Color.White
                        )
                    }
                    Box {
                        TextButton(
                            onClick = { speedMenu = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                playbackSpeed.toString().removeSuffix(".0") + "×",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        ModernDropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { rate ->
                                ModernDropdownMenuItem(
                                    text = { Text(rate.toString().removeSuffix(".0") + "×") },
                                    onClick = {
                                        playbackSpeed = rate
                                        settings.edit().putFloat("playbackSpeed", rate).apply()
                                        speedMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

internal fun formatPlaybackTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
