package com.example.shortvideo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private data class PlayerErrorDetails(
    val codeName: String,
    val code: Int,
    val message: String,
    val causeInfo: String,
    val sourceInfo: String
)

@androidx.annotation.OptIn(UnstableApi::class)
private object LocalVideoCache {
    private const val MAX_CACHE_BYTES: Long = 64L * 1024L * 1024L
    private const val PREFS_NAME = "shortvideo_cache_prefs"
    private const val KEY_LAST_VERSION_CODE = "last_version_code"

    @Volatile
    private var simpleCache: SimpleCache? = null

    fun clearStaleCacheIfAppUpdated(context: Context) {
        try {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val currentVersion = BuildConfig.VERSION_CODE
            val savedVersion = prefs.getInt(KEY_LAST_VERSION_CODE, -1)

            if (savedVersion != -1 && savedVersion != currentVersion) {
                simpleCache?.release()
                simpleCache = null
                val cacheDir = File(appContext.cacheDir, "exo_video_cache")
                cacheDir.deleteRecursively()
            }
            prefs.edit().putInt(KEY_LAST_VERSION_CODE, currentVersion).apply()
        } catch (_: Throwable) {
        }
    }

    fun getCache(context: Context): SimpleCache? {
        return try {
            simpleCache ?: synchronized(this) {
                simpleCache ?: run {
                    val appContext = context.applicationContext
                    val cacheDir = File(appContext.cacheDir, "exo_video_cache")
                    if (!cacheDir.exists()) {
                        cacheDir.mkdirs()
                    }
                    val databaseProvider = StandaloneDatabaseProvider(appContext)
                    val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                    SimpleCache(cacheDir, evictor, databaseProvider).also {
                        simpleCache = it
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun buildHttpCacheDataSourceFactory(context: Context): DefaultDataSource.Factory {
        val appContext = context.applicationContext
        val upstreamFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("ShortVideoAndroid/1.0")
            .setAllowCrossProtocolRedirects(true)

        val cache = getCache(appContext)
        return if (cache != null) {
            val cacheFactory = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            DefaultDataSource.Factory(appContext, cacheFactory)
        } else {
            DefaultDataSource.Factory(appContext, upstreamFactory)
        }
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

private suspend fun isVideoFrameLight(context: Context, videoUrl: String): Boolean =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (videoUrl.startsWith("content://") || videoUrl.startsWith("file://")) {
                retriever.setDataSource(context, Uri.parse(videoUrl))
            } else {
                retriever.setDataSource(
                    videoUrl,
                    HashMap<String, String>().apply {
                        put("User-Agent", "ShortVideoAndroid/1.0")
                    }
                )
            }

            val frame: Bitmap? = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
            if (frame == null) return@withContext false

            val scaled = Bitmap.createScaledBitmap(frame, 16, 16, true)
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
        } catch (_: Throwable) {
            false
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

class MainActivity : ComponentActivity() {
    @androidx.annotation.OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalVideoCache.clearStaleCacheIfAppUpdated(this)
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
    var permissionStatusText by remember { mutableStateOf<String?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val stillMissing = AppPermissionsHelper.missingPermissions(context)
        val grantedNow = results.count { it.value }
        permissionStatusText = if (stillMissing.isEmpty()) {
            "Разрешения выданы"
        } else {
            "Выдано разрешений: $grantedNow из ${results.size}"
        }
    }

    LaunchedEffect(Unit) {
        val pending = AppPermissionsHelper.missingPermissions(context)
        if (pending.isNotEmpty()) {
            permissionsLauncher.launch(pending.toTypedArray())
        }
    }

    LaunchedEffect(permissionStatusText) {
        if (permissionStatusText != null) {
            delay(2500L)
            permissionStatusText = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondBoundsPageCount = 1
        ) { pageIndex ->
            val video = videos[pageIndex]
            val isCurrentPage = pagerState.currentPage == pageIndex
            VideoPageItem(
                video = video,
                isActive = isCurrentPage,
                isMuted = isMuted,
                onToggleMute = { isMuted = !isMuted }
            )
        }

        if (permissionStatusText != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp),
                color = Color(0xFF1A1A1A).copy(alpha = 0.92f),
                contentColor = Color.White,
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = permissionStatusText.orEmpty(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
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
    onToggleMute: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current

    val screenWidthPx = configuration.screenWidthDp * context.resources.displayMetrics.density
    val screenHeightPx = configuration.screenHeightDp * context.resources.displayMetrics.density
    val screenRatio = if (screenHeightPx > 0f) screenWidthPx / screenHeightPx else (9f / 16f)

    var isPausedByUser by remember(video.id) { mutableStateOf(false) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var errorDetails by remember(video.id) { mutableStateOf<PlayerErrorDetails?>(null) }
    var retryCounter by remember(video.id) { mutableIntStateOf(0) }
    var isLiked by remember(video.id) { mutableStateOf(false) }
    var likeCount by remember(video.id) { mutableIntStateOf(video.initialLikes) }
    var isLightBackground by remember(video.id) { mutableStateOf(false) }
    var videoAspectRatio by remember(video.id) { mutableFloatStateOf(screenRatio) }
    var progressFraction by remember(video.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(video.videoUrl) {
        isLightBackground = isVideoFrameLight(context, video.videoUrl)
    }

    val resizeMode = remember(videoAspectRatio, screenRatio) {
        if (abs(videoAspectRatio - screenRatio) > 0.45f) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
    }

    val adaptiveContentColor = if (isLightBackground) Color(0xFF141414) else Color.White
    val adaptiveSecondaryColor = if (isLightBackground) Color(0xFF2A2A2A) else Color.White.copy(alpha = 0.88f)
    val adaptiveButtonBg = if (isLightBackground) {
        Color.White.copy(alpha = 0.72f)
    } else {
        Color.Black.copy(alpha = 0.35f)
    }
    val bottomGradientBrush = remember(isLightBackground) {
        if (isLightBackground) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.55f),
                    Color.White.copy(alpha = 0.88f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.45f),
                    Color.Black.copy(alpha = 0.82f)
                )
            )
        }
    }

    val exoPlayer = remember(video.id, retryCounter) {
        errorDetails = null
        isBuffering = true
        progressFraction = 0f

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = parameters.buildUpon()
                .setForceHighestSupportedBitrate(true)
                .build()
        }

        val dataSourceFactory = if (video.isLocal) {
            DefaultDataSource.Factory(context)
        } else {
            LocalVideoCache.buildHttpCacheDataSourceFactory(context)
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)

        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(video.videoUrl)))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
    }

    LaunchedEffect(isActive, exoPlayer, errorDetails) {
        while (isActive && errorDetails == null) {
            try {
                val duration = exoPlayer.duration
                val position = exoPlayer.currentPosition
                if (duration > 0L) {
                    progressFraction = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                }
            } catch (_: Throwable) {
            }
            delay(150L)
        }
    }

    DisposableEffect(exoPlayer, video) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorDetails = null
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val rotatedWidth = if (videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270) {
                        videoSize.height.toFloat()
                    } else {
                        videoSize.width.toFloat()
                    }
                    val rotatedHeight = if (videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270) {
                        videoSize.width.toFloat()
                    } else {
                        videoSize.height.toFloat()
                    }
                    if (rotatedHeight > 0f) {
                        videoAspectRatio = (rotatedWidth / rotatedHeight) * videoSize.pixelWidthHeightRatio
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                val causeClass = error.cause?.javaClass?.simpleName ?: "None"
                val causeMsg = error.cause?.message?.takeIf { it.isNotBlank() } ?: "-"
                val errMsg = error.message?.takeIf { it.isNotBlank() } ?: "-"
                errorDetails = PlayerErrorDetails(
                    codeName = error.errorCodeName,
                    code = error.errorCode,
                    message = errMsg,
                    causeInfo = "$causeClass: $causeMsg",
                    sourceInfo = "id=${video.id}, local=${video.isLocal}, url=${video.videoUrl}"
                )
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            try {
                exoPlayer.release()
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(isActive, isPausedByUser, errorDetails, exoPlayer) {
        try {
            if (errorDetails != null) {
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
                    progressFraction = 0f
                }
            }
        } catch (_: Throwable) {
        }
    }

    LaunchedEffect(isMuted, exoPlayer) {
        try {
            exoPlayer.volume = if (isMuted) 0f else 1f
        } catch (_: Throwable) {
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer, isActive, isPausedByUser, errorDetails) {
        val observer = LifecycleEventObserver { _, event ->
            try {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> exoPlayer.playWhenReady = false
                    Lifecycle.Event.ON_RESUME -> {
                        if (isActive && !isPausedByUser && errorDetails == null) {
                            exoPlayer.playWhenReady = true
                        }
                    }
                    else -> Unit
                }
            } catch (_: Throwable) {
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
                if (errorDetails == null) {
                    isPausedByUser = !isPausedByUser
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    this.resizeMode = resizeMode
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { playerView ->
                playerView.player = exoPlayer
                playerView.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && errorDetails == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = adaptiveContentColor,
                strokeWidth = 2.dp
            )
        }

        if (errorDetails != null) {
            val details = errorDetails!!
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp),
                color = Color(0xFF181818),
                contentColor = Color.White,
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Ошибка плеера (${details.code})",
                        color = Color(0xFFFF6B6B),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = details.codeName,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Сообщение: ${details.message}",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Причина: ${details.causeInfo}",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = details.sourceInfo,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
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
        }

        if (isPausedByUser && !isBuffering && errorDetails == null) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(adaptiveButtonBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Пауза",
                    tint = adaptiveContentColor,
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(bottomGradientBrush)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = video.author,
                        color = adaptiveContentColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = true
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = video.description,
                        color = adaptiveSecondaryColor,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = true
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(adaptiveButtonBg)
                                .clickable {
                                    isLiked = !isLiked
                                    likeCount += if (isLiked) 1 else -1
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Лайк",
                                tint = if (isLiked) Color(0xFFFF3B30) else adaptiveContentColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = likeCount.toString(),
                            color = adaptiveContentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(adaptiveButtonBg)
                            .clickable { onToggleMute() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = "Звук",
                            tint = adaptiveContentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(adaptiveContentColor.copy(alpha = 0.2f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(adaptiveContentColor)
                )
            }
        }
    }
}
