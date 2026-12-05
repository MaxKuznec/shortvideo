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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

data class PlayerErrorDetails(
    val codeName: String,
    val code: Int,
    val message: String,
    val causeInfo: String,
    val sourceInfo: String
)

data class ProfileData(
    val nickname: String,
    val bio: String
)

object ProfileStorage {
    private const val PREFS_NAME = "shortvideo_profile_prefs"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_BIO = "bio"
    private const val KEY_LIKED_IDS = "liked_video_ids"

    fun load(context: Context): ProfileData {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nickname = prefs.getString(KEY_NICKNAME, "@viewer").orEmpty().ifBlank { "@viewer" }
        val bio = prefs.getString(KEY_BIO, "Смотрю короткие видео без регистрации").orEmpty()
        return ProfileData(nickname = nickname, bio = bio)
    }

    fun save(context: Context, profile: ProfileData) {
        val cleanNick = profile.nickname.trim().let {
            if (it.isBlank()) "@viewer" else if (it.startsWith("@")) it else "@$it"
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NICKNAME, cleanNick)
            .putString(KEY_BIO, profile.bio.trim())
            .apply()
    }

    fun loadLikedIds(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_LIKED_IDS, emptySet())?.toSet() ?: emptySet()
    }

    fun saveLikedIds(context: Context, ids: Set<String>) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_LIKED_IDS, ids)
            .apply()
    }
}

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
                clearCacheNow(appContext)
            }
            prefs.edit().putInt(KEY_LAST_VERSION_CODE, currentVersion).apply()
        } catch (_: Throwable) {
        }
    }

    fun clearCacheNow(context: Context) {
        try {
            simpleCache?.release()
            simpleCache = null
            val cacheDir = File(context.applicationContext.cacheDir, "exo_video_cache")
            cacheDir.deleteRecursively()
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
                    MainAppContainer(videos = SampleVideos.list)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainAppContainer(videos: List<VideoItem>) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { videos.size })

    var isProfileOpen by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var likedVideoIds by remember { mutableStateOf(ProfileStorage.loadLikedIds(context)) }
    var profile by remember { mutableStateOf(ProfileStorage.load(context)) }
    var missingPermissionsCount by remember {
        mutableIntStateOf(AppPermissionsHelper.missingPermissions(context).size)
    }
    var statusText by remember { mutableStateOf<String?>(null) }

    val likedVideos = remember(videos, likedVideoIds) {
        videos.filter { likedVideoIds.contains(it.id) }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val stillMissing = AppPermissionsHelper.missingPermissions(context)
        missingPermissionsCount = stillMissing.size
        val grantedNow = results.count { it.value }
        statusText = if (stillMissing.isEmpty()) {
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

    LaunchedEffect(statusText) {
        if (statusText != null) {
            delay(2500L)
            statusText = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isProfileOpen) {
            ProfileScreen(
                profile = profile,
                likedVideos = likedVideos,
                totalVideosCount = videos.size,
                missingPermissionsCount = missingPermissionsCount,
                onBackToFeed = { isProfileOpen = false },
                onSaveProfile = { updated ->
                    ProfileStorage.save(context, updated)
                    profile = ProfileStorage.load(context)
                    statusText = "Профиль сохранён"
                },
                onOpenLikedVideo = { videoId ->
                    val targetIndex = videos.indexOfFirst { it.id == videoId }
                    if (targetIndex >= 0) {
                        isProfileOpen = false
                        coroutineScope.launch {
                            pagerState.scrollToPage(targetIndex)
                        }
                    }
                },
                onRemoveLikedVideo = { videoId ->
                    val updated = likedVideoIds - videoId
                    likedVideoIds = updated
                    ProfileStorage.saveLikedIds(context, updated)
                },
                onRequestPermissions = {
                    val pending = AppPermissionsHelper.missingPermissions(context)
                    if (pending.isNotEmpty()) {
                        permissionsLauncher.launch(pending.toTypedArray())
                    } else {
                        statusText = "Все разрешения уже выданы"
                    }
                },
                onClearCache = {
                    LocalVideoCache.clearCacheNow(context)
                    statusText = "Кэш видео очищен"
                }
            )
        } else {
            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondBoundsPageCount = 1
            ) { pageIndex ->
                val video = videos[pageIndex]
                val isCurrentPage = pagerState.currentPage == pageIndex && !isProfileOpen
                val isLiked = likedVideoIds.contains(video.id)

                VideoPageItem(
                    video = video,
                    isActive = isCurrentPage,
                    isMuted = isMuted,
                    isLiked = isLiked,
                    onToggleLike = {
                        val updated = if (isLiked) {
                            likedVideoIds - video.id
                        } else {
                            likedVideoIds + video.id
                        }
                        likedVideoIds = updated
                        ProfileStorage.saveLikedIds(context, updated)
                    },
                    onToggleMute = { isMuted = !isMuted },
                    onOpenProfile = { isProfileOpen = true }
                )
            }
        }

        if (statusText != null) {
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
                    text = statusText.orEmpty(),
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

@Composable
fun ProfileScreen(
    profile: ProfileData,
    likedVideos: List<VideoItem>,
    totalVideosCount: Int,
    missingPermissionsCount: Int,
    onBackToFeed: () -> Unit,
    onSaveProfile: (ProfileData) -> Unit,
    onOpenLikedVideo: (String) -> Unit,
    onRemoveLikedVideo: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onClearCache: () -> Unit
) {
    var nicknameInput by remember(profile.nickname) { mutableStateOf(profile.nickname) }
    var bioInput by remember(profile.bio) { mutableStateOf(profile.bio) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onBackToFeed) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад в ленту",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = "Личный профиль",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(onClick = onBackToFeed) {
                    Text(
                        text = "В ленту",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp
                    )
                }
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E1E1E)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.nickname,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = profile.bio.ifBlank { "Без описания" },
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF141414))
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = likedVideos.size.toString(),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Лайки",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = totalVideosCount.toString(),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Видео",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (missingPermissionsCount == 0) "ОК" else missingPermissionsCount.toString(),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (missingPermissionsCount == 0) "Доступы" else "Нет прав",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = nicknameInput,
                onValueChange = { nicknameInput = it },
                label = { Text("Имя профиля") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
                )
            )
        }

        item {
            OutlinedTextField(
                value = bioInput,
                onValueChange = { bioInput = it },
                label = { Text("Статус") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
                )
            )
        }

        item {
            Button(
                onClick = {
                    onSaveProfile(ProfileData(nickname = nicknameInput, bio = bioInput))
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = "Сохранить профиль",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onRequestPermissions,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Разрешения",
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onClearCache,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Очистить кэш",
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item {
            Text(
                text = "Понравившиеся видео",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (likedVideos.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141414))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Пока нет понравившихся роликов. Нажми сердечко в ленте, чтобы сохранить видео сюда.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            items(likedVideos, key = { it.id }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141414))
                        .clickable { onOpenLikedVideo(item.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.author,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.description,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = { onRemoveLikedVideo(item.id) }) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "Убрать лайк",
                            tint = Color(0xFFFF3B30)
                        )
                    }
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
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenProfile: () -> Unit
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
    var isLightBackground by remember(video.id) { mutableStateOf(false) }
    var videoAspectRatio by remember(video.id) { mutableFloatStateOf(screenRatio) }
    var progressFraction by remember(video.id) { mutableFloatStateOf(0f) }

    val displayLikes = video.initialLikes + if (isLiked) 1 else 0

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
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(adaptiveButtonBg)
                                .clickable { onToggleLike() },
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
                            text = displayLikes.toString(),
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

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(adaptiveButtonBg)
                            .clickable { onOpenProfile() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = "Личный профиль",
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
