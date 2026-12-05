package com.example.shortvideo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val ObsidianBg = Color(0xFF0B0B0D)
private val GraphiteSurface = Color(0xFF151519)
private val GraphiteElevated = Color(0xFF1F1F25)
private val SubtleHairline = Color(0xFF282830)
private val SteelCyan = Color(0xFF22D3EE)
private val SteelCyanDeep = Color(0xFF0284C7)
private val AlertCoral = Color(0xFFEF4444)

enum class AppScreen {
    FEED,
    PROFILE,
    SETTINGS
}

enum class AvatarAnimStyle(val title: String) {
    PULSE("Пульс"),
    ORBIT("Орбита"),
    WAVE("Волна")
}

data class PlayerErrorDetails(
    val codeName: String,
    val code: Int,
    val message: String,
    val causeInfo: String,
    val sourceInfo: String
)

data class ProfileData(
    val nickname: String,
    val bio: String,
    val avatarUri: String = "",
    val avatarStyle: AvatarAnimStyle = AvatarAnimStyle.PULSE
)

data class AppSettingsData(
    val themeName: String = "Обсидиан",
    val language: String = "Русский",
    val region: String = "RU",
    val autoPlayFeed: Boolean = true,
    val loopVideos: Boolean = true
)

data class VideoComment(
    val id: String,
    val author: String,
    val text: String
)

object ProfileStorage {
    private const val PREFS_NAME = "shortvideo_profile_prefs"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_BIO = "bio"
    private const val KEY_AVATAR_URI = "avatar_uri"
    private const val KEY_AVATAR_STYLE = "avatar_style"
    private const val KEY_LIKED_IDS = "liked_video_ids"
    private const val KEY_COMMENTS_JSON = "video_comments_json"

    private const val KEY_THEME = "settings_theme"
    private const val KEY_LANGUAGE = "settings_language"
    private const val KEY_REGION = "settings_region"
    private const val KEY_AUTOPLAY = "settings_autoplay"
    private const val KEY_LOOP = "settings_loop"

    fun load(context: Context): ProfileData {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nickname = prefs.getString(KEY_NICKNAME, "@viewer").orEmpty().ifBlank { "@viewer" }
        val bio = prefs.getString(KEY_BIO, "Смотрю короткие видео без регистрации").orEmpty()
        val avatarUri = prefs.getString(KEY_AVATAR_URI, "").orEmpty()
        val styleName = prefs.getString(KEY_AVATAR_STYLE, AvatarAnimStyle.PULSE.name).orEmpty()
        val avatarStyle = AvatarAnimStyle.entries.firstOrNull { it.name == styleName } ?: AvatarAnimStyle.PULSE
        return ProfileData(
            nickname = nickname,
            bio = bio,
            avatarUri = avatarUri,
            avatarStyle = avatarStyle
        )
    }

    fun save(context: Context, profile: ProfileData) {
        val cleanNick = profile.nickname.trim().let {
            if (it.isBlank()) "@viewer" else if (it.startsWith("@")) it else "@$it"
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NICKNAME, cleanNick)
            .putString(KEY_BIO, profile.bio.trim())
            .putString(KEY_AVATAR_URI, profile.avatarUri.trim())
            .putString(KEY_AVATAR_STYLE, profile.avatarStyle.name)
            .apply()
    }

    fun loadSettings(context: Context): AppSettingsData {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppSettingsData(
            themeName = prefs.getString(KEY_THEME, "Обсидиан").orEmpty().ifBlank { "Обсидиан" },
            language = prefs.getString(KEY_LANGUAGE, "Русский").orEmpty().ifBlank { "Русский" },
            region = prefs.getString(KEY_REGION, "RU").orEmpty().ifBlank { "RU" },
            autoPlayFeed = prefs.getBoolean(KEY_AUTOPLAY, true),
            loopVideos = prefs.getBoolean(KEY_LOOP, true)
        )
    }

    fun saveSettings(context: Context, settings: AppSettingsData) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, settings.themeName)
            .putString(KEY_LANGUAGE, settings.language)
            .putString(KEY_REGION, settings.region)
            .putBoolean(KEY_AUTOPLAY, settings.autoPlayFeed)
            .putBoolean(KEY_LOOP, settings.loopVideos)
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

    fun loadComments(context: Context): Map<String, List<VideoComment>> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_COMMENTS_JSON, null) ?: return emptyMap()
        return try {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, List<VideoComment>>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val videoId = keys.next()
                val arr = root.optJSONArray(videoId) ?: continue
                val list = mutableListOf<VideoComment>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").orEmpty()
                    val author = obj.optString("author").orEmpty().ifBlank { "@viewer" }
                    val text = obj.optString("text").orEmpty()
                    if (id.isNotBlank() && text.isNotBlank()) {
                        list.add(VideoComment(id = id, author = author, text = text))
                    }
                }
                result[videoId] = list
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun saveComments(context: Context, commentsByVideo: Map<String, List<VideoComment>>) {
        try {
            val root = JSONObject()
            commentsByVideo.forEach { (videoId, comments) ->
                val arr = JSONArray()
                comments.forEach { item ->
                    arr.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("author", item.author)
                            put("text", item.text)
                        }
                    )
                }
                root.put(videoId, arr)
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_COMMENTS_JSON, root.toString())
                .apply()
        } catch (_: Throwable) {
        }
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

private fun loadBitmapFromUri(context: Context, uriString: String): Bitmap? {
    if (uriString.isBlank()) return null
    return try {
        val uri = Uri.parse(uriString)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    } catch (_: Throwable) {
        null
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
                    background = ObsidianBg,
                    surface = GraphiteSurface,
                    onBackground = Color.White,
                    onSurface = Color.White,
                    primary = SteelCyan,
                    onPrimary = Color.Black
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ObsidianBg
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

    var currentScreen by remember { mutableStateOf(AppScreen.FEED) }
    var isQuickMenuOpen by remember { mutableStateOf(false) }
    var isCommentsOpen by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var likedVideoIds by remember { mutableStateOf(ProfileStorage.loadLikedIds(context)) }
    var commentsByVideo by remember { mutableStateOf(ProfileStorage.loadComments(context)) }
    var profile by remember { mutableStateOf(ProfileStorage.load(context)) }
    var settings by remember { mutableStateOf(ProfileStorage.loadSettings(context)) }
    var missingPermissionsCount by remember {
        mutableIntStateOf(AppPermissionsHelper.missingPermissions(context).size)
    }
    var statusText by remember { mutableStateOf<String?>(null) }

    val screenBg = if (settings.themeName == "Графит") Color(0xFF101114) else ObsidianBg
    val likedVideos = remember(videos, likedVideoIds) {
        videos.filter { likedVideoIds.contains(it.id) }
    }

    val currentVideo = videos.getOrNull(pagerState.currentPage)
    val currentVideoId = currentVideo?.id
    val isCurrentLiked = currentVideoId != null && likedVideoIds.contains(currentVideoId)
    val currentDisplayLikes = (currentVideo?.initialLikes ?: 0) + if (isCurrentLiked) 1 else 0
    val currentComments = currentVideoId?.let { commentsByVideo[it].orEmpty() }.orEmpty()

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

    val toggleCurrentLike: () -> Unit = {
        if (currentVideoId != null) {
            val updated = if (isCurrentLiked) {
                likedVideoIds - currentVideoId
            } else {
                likedVideoIds + currentVideoId
            }
            likedVideoIds = updated
            ProfileStorage.saveLikedIds(context, updated)
        }
    }

    val addCommentToCurrent: (String) -> Unit = { rawText ->
        val cleanText = rawText.trim()
        if (currentVideoId != null && cleanText.isNotEmpty()) {
            val newItem = VideoComment(
                id = "${currentVideoId}_${System.currentTimeMillis()}",
                author = profile.nickname.ifBlank { "@viewer" },
                text = cleanText
            )
            val updatedList = commentsByVideo[currentVideoId].orEmpty() + newItem
            val updatedMap = commentsByVideo.toMutableMap().apply {
                put(currentVideoId, updatedList)
            }
            commentsByVideo = updatedMap
            ProfileStorage.saveComments(context, updatedMap)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(screenBg)) {
        when (currentScreen) {
            AppScreen.PROFILE -> {
                ProfileScreen(
                    profile = profile,
                    likedVideos = likedVideos,
                    totalVideosCount = videos.size,
                    missingPermissionsCount = missingPermissionsCount,
                    onBackToFeed = {
                        isQuickMenuOpen = false
                        currentScreen = AppScreen.FEED
                    },
                    onOpenSettings = {
                        isQuickMenuOpen = false
                        currentScreen = AppScreen.SETTINGS
                    },
                    onSaveProfile = { updated ->
                        ProfileStorage.save(context, updated)
                        profile = ProfileStorage.load(context)
                        statusText = "Профиль сохранён"
                    },
                    onOpenLikedVideo = { videoId ->
                        val targetIndex = videos.indexOfFirst { it.id == videoId }
                        if (targetIndex >= 0) {
                            isQuickMenuOpen = false
                            currentScreen = AppScreen.FEED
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
            }

            AppScreen.SETTINGS -> {
                SettingsScreen(
                    settings = settings,
                    onBackToProfile = {
                        isQuickMenuOpen = false
                        currentScreen = AppScreen.PROFILE
                    },
                    onBackToFeed = {
                        isQuickMenuOpen = false
                        currentScreen = AppScreen.FEED
                    },
                    onUpdateSettings = { updated ->
                        ProfileStorage.saveSettings(context, updated)
                        settings = updated
                        statusText = "Настройки обновлены"
                    },
                    onClearCache = {
                        LocalVideoCache.clearCacheNow(context)
                        statusText = "Кэш видео очищен"
                    }
                )
            }

            AppScreen.FEED -> {
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondBoundsPageCount = 1
                ) { pageIndex ->
                    val video = videos[pageIndex]
                    val isCurrentPage = pagerState.currentPage == pageIndex &&
                        currentScreen == AppScreen.FEED &&
                        !isCommentsOpen
                    val isLiked = likedVideoIds.contains(video.id)
                    val displayLikes = video.initialLikes + if (isLiked) 1 else 0
                    val commentsCount = commentsByVideo[video.id].orEmpty().size

                    VideoPageItem(
                        video = video,
                        pageIndex = pageIndex,
                        totalCount = videos.size,
                        isActive = isCurrentPage,
                        isMuted = isMuted,
                        autoPlay = settings.autoPlayFeed,
                        loopVideo = settings.loopVideos,
                        isLiked = isLiked,
                        displayLikes = displayLikes,
                        commentsCount = commentsCount,
                        onToggleLike = toggleCurrentLike,
                        onOpenComments = {
                            isQuickMenuOpen = false
                            isCommentsOpen = true
                        }
                    )
                }
            }
        }

        if (isQuickMenuOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        isQuickMenuOpen = false
                    }
            )
        }

        if (isCommentsOpen && currentScreen == AppScreen.FEED && currentVideo != null) {
            CommentsBottomSheet(
                video = currentVideo,
                comments = currentComments,
                onDismiss = { isCommentsOpen = false },
                onSendComment = addCommentToCurrent
            )
        }

        if (!isCommentsOpen) {
            ExperimentDock(
                currentScreen = currentScreen,
                isQuickMenuOpen = isQuickMenuOpen,
                isMuted = isMuted,
                isCurrentLiked = isCurrentLiked,
                currentDisplayLikes = currentDisplayLikes,
                currentCommentsCount = currentComments.size,
                onToggleQuickMenu = { isQuickMenuOpen = !isQuickMenuOpen },
                onSelectFeed = {
                    isQuickMenuOpen = false
                    currentScreen = AppScreen.FEED
                },
                onSelectProfile = {
                    isQuickMenuOpen = false
                    currentScreen = AppScreen.PROFILE
                },
                onSelectSettings = {
                    isQuickMenuOpen = false
                    currentScreen = AppScreen.SETTINGS
                },
                onOpenComments = {
                    isQuickMenuOpen = false
                    isCommentsOpen = true
                },
                onToggleLike = {
                    toggleCurrentLike()
                },
                onToggleMute = {
                    isMuted = !isMuted
                },
                onClearCache = {
                    LocalVideoCache.clearCacheNow(context)
                    isQuickMenuOpen = false
                    statusText = "Кэш видео очищен"
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
            )
        }

        if (statusText != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp),
                color = GraphiteElevated,
                contentColor = Color.White,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, SteelCyan.copy(alpha = 0.45f))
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
private fun AnimatedAvatarBadge(
    avatarUri: String,
    style: AvatarAnimStyle,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val avatarBitmap = remember(avatarUri) { loadBitmapFromUri(context, avatarUri) }

    val infiniteTransition = rememberInfiniteTransition(label = "avatar_anim")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Box(
        modifier = modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        when (style) {
            AvatarAnimStyle.PULSE -> {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(SteelCyan.copy(alpha = 0.22f))
                )
            }

            AvatarAnimStyle.ORBIT -> {
                Canvas(modifier = Modifier.size(70.dp)) {
                    drawArc(
                        color = SteelCyan,
                        startAngle = orbitAngle,
                        sweepAngle = 110f,
                        useCenter = false,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    val rad = Math.toRadians(orbitAngle.toDouble())
                    val radius = (size.minDimension / 2f) - 2.dp.toPx()
                    val cx = size.width / 2f + (radius * cos(rad)).toFloat()
                    val cy = size.height / 2f + (radius * sin(rad)).toFloat()
                    drawCircle(
                        color = SteelCyan,
                        radius = 3.5.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }

            AvatarAnimStyle.WAVE -> {
                val waveScale = 0.97f + 0.06f * sin(wavePhase.toDouble()).toFloat()
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .scale(waveScale)
                        .clip(CircleShape)
                        .background(SteelCyanDeep.copy(alpha = 0.28f))
                )
            }
        }

        val innerScale = if (style == AvatarAnimStyle.ORBIT) 1f else 0.96f + 0.04f * (pulseScale - 0.94f)
        Box(
            modifier = Modifier
                .size(58.dp)
                .scale(innerScale)
                .clip(CircleShape)
                .background(GraphiteElevated),
            contentAlignment = Alignment.Center
        ) {
            if (avatarBitmap != null) {
                Image(
                    bitmap = avatarBitmap.asImageBitmap(),
                    contentDescription = "Аватар профиля",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = null,
                    tint = SteelCyan,
                    modifier = Modifier
                        .size(30.dp)
                        .rotate(if (style == AvatarAnimStyle.WAVE) sin(wavePhase.toDouble()).toFloat() * 8f else 0f)
                )
            }
        }
    }
}

@Composable
private fun CommentsBottomSheet(
    video: VideoItem,
    comments: List<VideoComment>,
    onDismiss: () -> Unit,
    onSendComment: (String) -> Unit
) {
    var inputText by remember(video.id) { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onDismiss()
            }
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = GraphiteSurface,
            border = BorderStroke(1.dp, SubtleHairline),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.68f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Комментарии (${comments.size})",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = video.author,
                            color = SteelCyan,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Закрыть комментарии",
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (comments.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = GraphiteElevated,
                                border = BorderStroke(1.dp, SubtleHairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Комментариев пока нет. Напиши первый ниже.",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    } else {
                        items(comments, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = GraphiteElevated,
                                border = BorderStroke(1.dp, SubtleHairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = item.author,
                                        color = SteelCyan,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.text,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = "Добавить комментарий...",
                                color = Color.White.copy(alpha = 0.45f),
                                fontSize = 13.sp
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = GraphiteElevated,
                            unfocusedContainerColor = GraphiteElevated,
                            focusedBorderColor = SteelCyan,
                            unfocusedBorderColor = SubtleHairline
                        )
                    )

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (inputText.isNotBlank()) SteelCyan else GraphiteElevated)
                            .clickable(enabled = inputText.isNotBlank()) {
                                onSendComment(inputText)
                                inputText = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Отправить",
                            tint = if (inputText.isNotBlank()) Color.Black else Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentDock(
    currentScreen: AppScreen,
    isQuickMenuOpen: Boolean,
    isMuted: Boolean,
    isCurrentLiked: Boolean,
    currentDisplayLikes: Int,
    currentCommentsCount: Int,
    onToggleQuickMenu: () -> Unit,
    onSelectFeed: () -> Unit,
    onSelectProfile: () -> Unit,
    onSelectSettings: () -> Unit,
    onOpenComments: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleMute: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFeed = currentScreen == AppScreen.FEED
    val isProfile = currentScreen == AppScreen.PROFILE
    val isSettings = currentScreen == AppScreen.SETTINGS

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.Start
    ) {
        if (isQuickMenuOpen) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GraphiteElevated,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.width(238.dp)
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DockMenuActionRow(
                        icon = Icons.Filled.SmartDisplay,
                        title = "Лента",
                        active = isFeed,
                        onClick = onSelectFeed
                    )
                    DockMenuActionRow(
                        icon = Icons.Filled.Person,
                        title = "Профиль",
                        active = isProfile,
                        onClick = onSelectProfile
                    )
                    DockMenuActionRow(
                        icon = Icons.Filled.Settings,
                        title = "Настройки",
                        active = isSettings,
                        onClick = onSelectSettings
                    )
                    if (isFeed) {
                        DockMenuActionRow(
                            icon = Icons.Filled.ChatBubbleOutline,
                            title = "Комментарии ($currentCommentsCount)",
                            active = false,
                            onClick = onOpenComments
                        )
                        DockMenuActionRow(
                            icon = if (isCurrentLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            title = if (isCurrentLiked) "Убрать лайк ($currentDisplayLikes)" else "Лайк ($currentDisplayLikes)",
                            active = isCurrentLiked,
                            onClick = onToggleLike
                        )
                        DockMenuActionRow(
                            icon = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            title = if (isMuted) "Включить звук" else "Выключить звук",
                            active = false,
                            onClick = onToggleMute
                        )
                    }
                    DockMenuActionRow(
                        icon = Icons.Filled.DeleteSweep,
                        title = "Очистить кэш",
                        active = false,
                        onClick = onClearCache
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = CircleShape,
                        ambientColor = SteelCyan,
                        spotColor = SteelCyanDeep
                    )
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(SteelCyan, SteelCyanDeep)
                        )
                    )
                    .clickable { onToggleQuickMenu() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isQuickMenuOpen) Icons.Filled.Close else Icons.Filled.Add,
                    contentDescription = "Меню действий",
                    tint = Color.Black,
                    modifier = Modifier.size(26.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = GraphiteSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DockTabChip(
                        icon = Icons.Filled.SmartDisplay,
                        label = "Лента",
                        selected = isFeed,
                        onClick = onSelectFeed
                    )

                    if (isFeed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onOpenComments() }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ChatBubbleOutline,
                                contentDescription = "Комментарии",
                                tint = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = currentCommentsCount.toString(),
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onToggleMute() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = "Звук",
                                tint = if (isMuted) SteelCyan else Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        DockTabChip(
                            icon = Icons.Filled.Settings,
                            label = "Настройки",
                            selected = isSettings,
                            onClick = onSelectSettings
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (isProfile) GraphiteElevated else GraphiteSurface.copy(alpha = 0.94f))
                    .clickable { onSelectProfile() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = "Личный профиль",
                    tint = if (isProfile) SteelCyan else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun DockTabChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (selected) GraphiteElevated else Color.Transparent
    val tintColor = if (selected) SteelCyan else Color.White.copy(alpha = 0.68f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tintColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = tintColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun DockMenuActionRow(
    icon: ImageVector,
    title: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) GraphiteSurface else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) SteelCyan else Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            color = if (active) SteelCyan else Color.White,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ProfileScreen(
    profile: ProfileData,
    likedVideos: List<VideoItem>,
    totalVideosCount: Int,
    missingPermissionsCount: Int,
    onBackToFeed: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveProfile: (ProfileData) -> Unit,
    onOpenLikedVideo: (String) -> Unit,
    onRemoveLikedVideo: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onClearCache: () -> Unit
) {
    var nicknameInput by remember(profile.nickname) { mutableStateOf(profile.nickname) }
    var bioInput by remember(profile.bio) { mutableStateOf(profile.bio) }
    var avatarUriInput by remember(profile.avatarUri) { mutableStateOf(profile.avatarUri) }
    var avatarStyleInput by remember(profile.avatarStyle) { mutableStateOf(profile.avatarStyle) }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            avatarUriInput = uri.toString()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = onBackToFeed) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Назад в ленту",
                                tint = Color.White
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(GraphiteElevated)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Профиль",
                                color = SteelCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Настройки",
                                tint = SteelCyan
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onBackToFeed() }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "В ленту",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AnimatedAvatarBadge(
                        avatarUri = avatarUriInput,
                        style = avatarStyleInput
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = nicknameInput.ifBlank { "@viewer" },
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = bioInput.ifBlank { "Без описания" },
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Анимация: ${avatarStyleInput.title}",
                            color = SteelCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Аватар и стиль анимации",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (avatarUriInput.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { avatarUriInput = "" }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Сброс",
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(GraphiteElevated)
                                    .clickable { avatarPickerLauncher.launch("image/*") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Image,
                                        contentDescription = null,
                                        tint = SteelCyan,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Выбрать фото",
                                        color = SteelCyan,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AvatarAnimStyle.entries.forEach { style ->
                            val selected = avatarStyleInput == style
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) GraphiteElevated else ObsidianBg.copy(alpha = 0.5f))
                                    .clickable { avatarStyleInput = style }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = style.title,
                                    color = if (selected) SteelCyan else Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatPillCard(
                    value = likedVideos.size.toString(),
                    label = "Лайки",
                    modifier = Modifier.weight(1f)
                )
                StatPillCard(
                    value = totalVideosCount.toString(),
                    label = "Видео",
                    modifier = Modifier.weight(1f)
                )
                StatPillCard(
                    value = if (missingPermissionsCount == 0) "ОК" else missingPermissionsCount.toString(),
                    label = if (missingPermissionsCount == 0) "Доступы" else "Нет прав",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            OutlinedTextField(
                value = nicknameInput,
                onValueChange = { nicknameInput = it },
                label = { Text("Имя профиля") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = GraphiteSurface,
                    unfocusedContainerColor = GraphiteSurface,
                    focusedBorderColor = SteelCyan,
                    unfocusedBorderColor = SubtleHairline,
                    focusedLabelColor = SteelCyan,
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
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = GraphiteSurface,
                    unfocusedContainerColor = GraphiteSurface,
                    focusedBorderColor = SteelCyan,
                    unfocusedBorderColor = SubtleHairline,
                    focusedLabelColor = SteelCyan,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
                )
            )
        }

        item {
            Button(
                onClick = {
                    onSaveProfile(
                        ProfileData(
                            nickname = nicknameInput,
                            bio = bioInput,
                            avatarUri = avatarUriInput,
                            avatarStyle = avatarStyleInput
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(22.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SteelCyan,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = "Сохранить профиль",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRequestPermissions,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = GraphiteSurface
                    ),
                    border = BorderStroke(1.dp, SubtleHairline)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = SteelCyan,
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
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = GraphiteSurface
                    ),
                    border = BorderStroke(1.dp, SubtleHairline)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = null,
                        tint = SteelCyan,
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
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (likedVideos.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Пока нет понравившихся роликов. Отметь видео лайком в ленте, чтобы открыть его здесь.",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(likedVideos, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenLikedVideo(item.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.author,
                                color = SteelCyan,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.description,
                                color = Color.White.copy(alpha = 0.74f),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { onRemoveLikedVideo(item.id) }) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = "Убрать лайк",
                                tint = SteelCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettingsData,
    onBackToProfile: () -> Unit,
    onBackToFeed: () -> Unit,
    onUpdateSettings: (AppSettingsData) -> Unit,
    onClearCache: () -> Unit
) {
    val themes = listOf("Обсидиан", "Графит")
    val languages = listOf("Русский", "English")
    val regions = listOf("RU", "DE", "US")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = onBackToProfile) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Назад в профиль",
                                tint = Color.White
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(GraphiteElevated)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Настройки",
                                color = SteelCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onBackToFeed() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "В ленту",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        item {
            OptionSelectorCard(
                title = "Тема оформления",
                options = themes,
                selectedValue = settings.themeName,
                onSelect = { onUpdateSettings(settings.copy(themeName = it)) }
            )
        }

        item {
            OptionSelectorCard(
                title = "Язык интерфейса",
                options = languages,
                selectedValue = settings.language,
                onSelect = { onUpdateSettings(settings.copy(language = it)) }
            )
        }

        item {
            OptionSelectorCard(
                title = "Регион",
                options = regions,
                selectedValue = settings.region,
                onSelect = { onUpdateSettings(settings.copy(region = it)) }
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Автовоспроизведение",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Запускать видео при открытии экрана в ленте",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = settings.autoPlayFeed,
                            onCheckedChange = { onUpdateSettings(settings.copy(autoPlayFeed = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = SteelCyan
                            )
                        )
                    }

                    HorizontalDivider(color = SubtleHairline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Зацикливать видео",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Повторять текущий ролик по кругу",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = settings.loopVideos,
                            onCheckedChange = { onUpdateSettings(settings.copy(loopVideos = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = SteelCyan
                            )
                        )
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onClearCache,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = GraphiteSurface
                ),
                border = BorderStroke(1.dp, SubtleHairline)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = null,
                    tint = SteelCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Очистить кэш видео",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun OptionSelectorCard(
    title: String,
    options: List<String>,
    selectedValue: String,
    onSelect: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GraphiteSurface,
        border = BorderStroke(1.dp, SubtleHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { option ->
                    val selected = option == selectedValue
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) GraphiteElevated else ObsidianBg.copy(alpha = 0.5f))
                            .clickable { onSelect(option) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = option,
                            color = if (selected) SteelCyan else Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPillCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GraphiteSurface,
        border = BorderStroke(1.dp, SubtleHairline),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPageItem(
    video: VideoItem,
    pageIndex: Int,
    totalCount: Int,
    isActive: Boolean,
    isMuted: Boolean,
    autoPlay: Boolean,
    loopVideo: Boolean,
    isLiked: Boolean,
    displayLikes: Int,
    commentsCount: Int,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current

    val screenWidthPx = configuration.screenWidthDp * context.resources.displayMetrics.density
    val screenHeightPx = configuration.screenHeightDp * context.resources.displayMetrics.density
    val screenRatio = if (screenHeightPx > 0f) screenWidthPx / screenHeightPx else (9f / 16f)

    var isPausedByUser by remember(video.id) { mutableStateOf(!autoPlay) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var errorDetails by remember(video.id) { mutableStateOf<PlayerErrorDetails?>(null) }
    var retryCounter by remember(video.id) { mutableIntStateOf(0) }
    var isLightBackground by remember(video.id) { mutableStateOf(false) }
    var videoAspectRatio by remember(video.id) { mutableFloatStateOf(screenRatio) }
    var progressFraction by remember(video.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(autoPlay, video.id) {
        isPausedByUser = !autoPlay
    }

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

    val adaptiveContentColor = if (isLightBackground) Color(0xFF121216) else Color.White
    val adaptiveSecondaryColor = if (isLightBackground) Color(0xFF24242C) else Color.White.copy(alpha = 0.88f)
    val badgeContainerColor = if (isLightBackground) {
        Color.White.copy(alpha = 0.88f)
    } else {
        GraphiteSurface.copy(alpha = 0.9f)
    }
    val badgeBorderColor = if (isLightBackground) {
        Color.Black.copy(alpha = 0.12f)
    } else {
        SubtleHairline
    }
    val bottomGradientBrush = remember(isLightBackground) {
        if (isLightBackground) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.86f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    ObsidianBg.copy(alpha = 0.45f),
                    ObsidianBg.copy(alpha = 0.86f)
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
                repeatMode = if (loopVideo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                prepare()
            }
    }

    LaunchedEffect(loopVideo, exoPlayer) {
        try {
            exoPlayer.repeatMode = if (loopVideo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        } catch (_: Throwable) {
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
                    isPausedByUser = !autoPlay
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

        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 16.dp),
            shape = RoundedCornerShape(14.dp),
            color = badgeContainerColor,
            border = BorderStroke(1.dp, badgeBorderColor)
        ) {
            Text(
                text = "${pageIndex + 1} / $totalCount",
                color = adaptiveContentColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        if (isBuffering && errorDetails == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = SteelCyan,
                strokeWidth = 2.dp
            )
        }

        if (errorDetails != null) {
            val details = errorDetails!!
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp),
                color = GraphiteElevated,
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Ошибка плеера (${details.code})",
                        color = AlertCoral,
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
                            containerColor = SteelCyan,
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
                    .background(GraphiteSurface.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Пауза",
                    tint = SteelCyan,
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
                    .padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 78.dp),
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
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(GraphiteSurface.copy(alpha = 0.9f))
                                .clickable { onToggleLike() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Лайк",
                                tint = if (isLiked) SteelCyan else Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = displayLikes.toString(),
                            color = adaptiveContentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(GraphiteSurface.copy(alpha = 0.9f))
                                .clickable { onOpenComments() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ChatBubbleOutline,
                                contentDescription = "Комментарии",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = commentsCount.toString(),
                            color = adaptiveContentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(adaptiveContentColor.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(SteelCyan)
                )
            }
        }
    }
}
