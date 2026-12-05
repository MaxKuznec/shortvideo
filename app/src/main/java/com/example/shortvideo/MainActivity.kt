package com.example.shortvideo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@androidx.annotation.OptIn(UnstableApi::class)
private object LocalVideoCache {
    private const val MAX_CACHE_BYTES: Long = 256L * 1024L * 1024L

    @Volatile
    private var simpleCache: SimpleCache? = null

    fun getCache(context: Context): SimpleCache {
        return simpleCache ?: synchronized(this) {
            simpleCache ?: run {
                val appContext = context.applicationContext
                val cacheDir = File(appContext.cacheDir, "exo_video_cache")
                val databaseProvider = StandaloneDatabaseProvider(appContext)
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                SimpleCache(cacheDir, evictor, databaseProvider).also {
                    simpleCache = it
                }
            }
        }
    }

    fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory {
        val appContext = context.applicationContext
        val cache = getCache(appContext)
        val upstreamFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("ShortVideoAndroid/1.0")
            .setAllowCrossProtocolRedirects(true)

        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}

private object AppPermissionsHelper {
    fun requiredPermissions(): List<String> {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return permissions
    }

    fun missingPermissions(context: Context): List<String> {
        return requiredPermissions().filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }
}

private suspend fun isVideoFrameLight(videoUrl: String): Boolean = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(videoUrl, HashMap<String, String>().apply {
            put("User-Agent", "ShortVideoAndroid/1.0")
        })
        val frame: Bitmap? = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
        if (frame == null) return@withContext false

        val scaled = Bitmap.createScaledBitmap(frame, 24, 24, true)
        var luminanceSum = 0.0
        val pixelCount = scaled.width * scaled.height

        for (y in 0 until scaled.height) {
            for (x in 0 until scaled.width) {
                val pixel = scaled.getPixel(x, y)
                val r = android.graphics.Color.red(pixel) / 255.0
                val g = android.graphics.Color.green(pixel) / 255.0
                val b = android.graphics.Color.blue(pixel) / 255.0
                val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
                luminanceSum += luma
            }
        }

        if (!scaled.isRecycled) scaled.recycle()
        if (!frame.isRecycled) frame.recycle()

        (luminanceSum / pixelCount) > 0.62
    } catch (_: Exception) {
        false
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color.Black,
                    surface = Color.Black,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black
                ) {
                    VideoFeedScreen(videos = SampleVideos.list)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoFeedScreen(videos: List<VideoItem>) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { videos.size })
    var isMuted by remember { mutableStateOf(false) }
    var missingCount by remember { mutableIntStateOf(AppPermissionsHelper.missingPermissions(context).size) }
    var permissionStatusText by remember { mutableStateOf<String?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val stillMissing = AppPermissionsHelper.missingPermissions(context)
        missingCount = stillMissing.size
        permissionStatusText = if (stillMissing.isEmpty()) {
            "Разрешения (звук, контакты, личные данные) выданы"
        } else {
            val grantedNow = results.count { it.value }
            "Выдано разрешений: $grantedNow из ${results.size}"
        }
    }

    LaunchedEffect(Unit) {
        val pending = AppPermissionsHelper.missingPermissions(context)
        if (pending.isNotEmpty()) {
            permissionsLauncher.launch(pending.toTypedArray())
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondBoundsPageCount = 1
        ) { pageIndex ->
            val isCurrentPage = pagerState.currentPage == pageIndex
            VideoPageItem(
                video = videos[pageIndex],
                isActive = isCurrentPage,
                isMuted = isMuted,
                onToggleMute = { isMuted = !isMuted },
                onRequestPermissions = {
                    val pending = AppPermissionsHelper.missingPermissions(context)
                    if (pending.isNotEmpty()) {
                        permissionsLauncher.launch(pending.toTypedArray())
                    } else {
                        permissionStatusText = "Все разрешения уже выданы"
                    }
                },
                hasMissingPermissions = missingCount > 0
            )
        }

        if (permissionStatusText != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
                color = Color(0xFF1F1F1F),
                contentColor = Color.White,
                shape = MaterialTheme.shapes.small
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = permissionStatusText.orEmpty(),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "ОК",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { permissionStatusText = null }
                    )
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPageItem(
    video: VideoItem,
    isActive: Boolean,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onRequestPermissions: () -> Unit,
    hasMissingPermissions: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isPausedByUser by remember(video.id) { mutableStateOf(false) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var errorMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var retryCounter by remember(video.id) { mutableIntStateOf(0) }
    var isLiked by remember(video.id) { mutableStateOf(false) }
    var likeCount by remember(video.id) { mutableIntStateOf(video.initialLikes) }
    var isLightBackground by remember(video.id) { mutableStateOf(false) }

    LaunchedEffect(video.videoUrl) {
        isLightBackground = isVideoFrameLight(video.videoUrl)
    }

    val adaptiveContentColor = if (isLightBackground) Color(0xFF121212) else Color.White
    val adaptiveSecondaryColor = if (isLightBackground) Color(0xFF2B2B2B) else Color.White.copy(alpha = 0.9f)
    val adaptiveScrimColor = if (isLightBackground) {
        Color.White.copy(alpha = 0.72f)
    } else {
        Color.Black.copy(alpha = 0.45f)
    }

    val exoPlayer = remember(video.id, retryCounter) {
        errorMessage = null
        isBuffering = true

        val cacheDataSourceFactory = LocalVideoCache.buildCacheDataSourceFactory(context)
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(cacheDataSourceFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(video.videoUrl))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorMessage = "Не удалось загрузить видео (${error.errorCodeName})"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(isActive, isPausedByUser, errorMessage) {
        if (errorMessage != null) {
            exoPlayer.playWhenReady = false
            return@LaunchedEffect
        }
        if (isActive && !isPausedByUser) {
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.playWhenReady = false
            if (!isActive) {
                isPausedByUser = false
                exoPlayer.seekTo(0)
            }
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(lifecycleOwner, exoPlayer, isActive, isPausedByUser, errorMessage) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.playWhenReady = false
                Lifecycle.Event.ON_RESUME -> {
                    if (isActive && !isPausedByUser && errorMessage == null) {
                        exoPlayer.playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (errorMessage == null) {
                    isPausedByUser = !isPausedByUser
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = adaptiveContentColor,
                strokeWidth = 2.dp
            )
        }

        if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = errorMessage.orEmpty(),
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = { retryCounter++ },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black
                    )
                ) {
                    Text(text = "Повторить")
                }
            }
        }

        if (isPausedByUser && !isBuffering && errorMessage == null) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "Пауза",
                tint = adaptiveContentColor.copy(alpha = 0.8f),
                modifier = Modifier
                    .size(64.dp)
                    .align(Alignment.Center)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(adaptiveScrimColor)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp)
            ) {
                Text(
                    text = video.author,
                    color = adaptiveContentColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = video.description,
                    color = adaptiveSecondaryColor,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = {
                            isLiked = !isLiked
                            likeCount += if (isLiked) 1 else -1
                        }
                    ) {
                        Icon(
                            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Лайк",
                            tint = if (isLiked) Color(0xFFD32F2F) else adaptiveContentColor,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = likeCount.toString(),
                        color = adaptiveContentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                IconButton(onClick = onToggleMute) {
                    Icon(
                        imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = "Звук",
                        tint = adaptiveContentColor,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(onClick = onRequestPermissions) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = "Разрешения",
                        tint = if (hasMissingPermissions) adaptiveContentColor else adaptiveSecondaryColor,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}
