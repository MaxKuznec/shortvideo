package com.example.shortvideo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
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
import androidx.compose.material.icons.filled.VideoLibrary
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class PlayerErrorDetails(
    val codeName: String,
    val code: Int,
    val message: String,
    val causeInfo: String,
    val sourceInfo: String
)

@androidx.annotation.OptIn(UnstableApi::class)
private object LocalVideoCache {
    private const val MAX_CACHE_BYTES: Long = 512L * 1024L * 1024L

    @Volatile
    private var simpleCache: SimpleCache? = null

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
    fun videoReadPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasVideoPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, videoReadPermission()) == PackageManager.PERMISSION_GRANTED
    }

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

private suspend fun loadLocalVideosFromDevice(context: Context, limit: Int = 20): List<VideoItem> =
    withContext(Dispatchers.IO) {
        if (!AppPermissionsHelper.hasVideoPermission(context)) {
            return@withContext emptyList()
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME
        )

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        val result = mutableListOf<VideoItem>()

        try {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)

                while (cursor.moveToNext() && result.size < limit) {
                    val id = cursor.getLong(idColumn)
                    val displayName = cursor.getString(nameColumn) ?: "Локальное видео #$id"
                    val contentUri: Uri = ContentUris.withAppendedId(collection, id)
                    result.add(
                        VideoItem(
                            id = "local_$id",
                            videoUrl = contentUri.toString(),
                            author = "@device_storage",
                            description = displayName,
                            initialLikes = 0,
                            isLocal = true
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            return@withContext emptyList()
        }

        result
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
                    VideoFeedScreen(baseVideos = SampleVideos.list)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoFeedScreen(baseVideos: List<VideoItem>) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var localVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    val allVideos = remember(baseVideos, localVideos) {
        baseVideos + localVideos
    }

    val pagerState = rememberPagerState(pageCount = { allVideos.size })
    var isMuted by remember { mutableStateOf(false) }
    var missingCount by remember { mutableIntStateOf(AppPermissionsHelper.missingPermissions(context).size) }
    var permissionStatusText by remember { mutableStateOf<String?>(null) }

    suspend fun refreshLocalVideosAndNotify(showBannerIfEmpty: Boolean = true) {
        if (!AppPermissionsHelper.hasVideoPermission(context)) {
            localVideos = emptyList()
            if (showBannerIfEmpty) {
                permissionStatusText = "Нет разрешения на чтение видео из памяти телефона"
            }
            return
        }
        val loaded = loadLocalVideosFromDevice(context)
        localVideos = loaded
        if (showBannerIfEmpty) {
            permissionStatusText = if (loaded.isEmpty()) {
                "В памяти телефона не найдено видеофайлов"
            } else {
                "Добавлено видео с устройства: ${loaded.size}"
            }
        }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val stillMissing = AppPermissionsHelper.missingPermissions(context)
        missingCount = stillMissing.size

        coroutineScope.launch {
            if (AppPermissionsHelper.hasVideoPermission(context)) {
                val loaded = loadLocalVideosFromDevice(context)
                localVideos = loaded
                permissionStatusText = if (loaded.isNotEmpty()) {
                    "Добавлено видео с устройства: ${loaded.size}"
                } else {
                    "Разрешение выдано, видеофайлов не найдено"
                }
            } else {
                val grantedNow = results.count { it.value }
                permissionStatusText = "Выдано разрешений: $grantedNow из ${results.size}"
            }
        }
    }

    LaunchedEffect(Unit) {
        val pending = AppPermissionsHelper.missingPermissions(context)
        if (pending.isNotEmpty()) {
            permissionsLauncher.launch(pending.toTypedArray())
        } else {
            refreshLocalVideosAndNotify(showBannerIfEmpty = false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondBoundsPageCount = 0,
            key = { index -> allVideos.getOrNull(index)?.id ?: index.toString() }
        ) { pageIndex ->
            val video = allVideos.getOrNull(pageIndex) ?: return@VerticalPager
            val isCurrentPage = pagerState.currentPage == pageIndex
            VideoPageItem(
                video = video,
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
                onLoadLocalVideos = {
                    if (AppPermissionsHelper.hasVideoPermission(context)) {
                        coroutineScope.launch {
                            refreshLocalVideosAndNotify(showBannerIfEmpty = true)
                        }
                    } else {
                        permissionsLauncher.launch(AppPermissionsHelper.requiredPermissions().toTypedArray())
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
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
    onLoadLocalVideos: () -> Unit,
    hasMissingPermissions: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isPausedByUser by remember(video.id) { mutableStateOf(false) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var errorDetails by remember(video.id) { mutableStateOf<PlayerErrorDetails?>(null) }
    var retryCounter by remember(video.id) { mutableIntStateOf(0) }
    var isLiked by remember(video.id) { mutableStateOf(false) }
    var likeCount by remember(video.id) { mutableIntStateOf(video.initialLikes) }
    var isLightBackground by remember(video.id) { mutableStateOf(false) }

    LaunchedEffect(video.videoUrl) {
        isLightBackground = isVideoFrameLight(context, video.videoUrl)
    }

    val adaptiveContentColor = if (isLightBackground) Color(0xFF121212) else Color.White
    val adaptiveSecondaryColor = if (isLightBackground) Color(0xFF2B2B2B) else Color.White.copy(alpha = 0.9f)
    val adaptiveScrimColor = if (isLightBackground) {
        Color.White.copy(alpha = 0.78f)
    } else {
        Color.Black.copy(alpha = 0.52f)
    }

    val exoPlayer = remember(video.id, retryCounter) {
        errorDetails = null
        isBuffering = true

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

    DisposableEffect(exoPlayer, video) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorDetails = null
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
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { playerView ->
                playerView.player = exoPlayer
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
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
                shape = MaterialTheme.shapes.small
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
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = video.author,
                    color = adaptiveContentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = video.description,
                    color = adaptiveSecondaryColor,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = {
                            isLiked = !isLiked
                            likeCount += if (isLiked) 1 else -1
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Лайк",
                            tint = if (isLiked) Color(0xFFD32F2F) else adaptiveContentColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = likeCount.toString(),
                        color = adaptiveContentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        contentDescription = "Звук",
                        tint = adaptiveContentColor,
                        modifier = Modifier.size(26.dp)
                    )
                }

                IconButton(
                    onClick = onLoadLocalVideos,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VideoLibrary,
                        contentDescription = "Видео из памяти",
                        tint = adaptiveContentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    onClick = onRequestPermissions,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = "Разрешения",
                        tint = if (hasMissingPermissions) adaptiveContentColor else adaptiveSecondaryColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
