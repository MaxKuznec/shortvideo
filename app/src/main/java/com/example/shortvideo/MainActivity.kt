package com.example.shortvideo

import android.Manifest
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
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
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

enum class AppScreen { FEED, NOTIFICATIONS, PROFILE, SETTINGS }
enum class FeedTab { FOR_YOU, SUBSCRIPTIONS }

enum class AvatarAnimStyle(val titleRu: String, val titleEn: String) {
    PULSE("Пульс", "Pulse"),
    ORBIT("Орбита", "Orbit"),
    WAVE("Волна", "Wave");
    fun label(isEn: Boolean): String = if (isEn) titleEn else titleRu
}

data class PlayerErrorDetails(
    val codeName: String, val code: Int, val message: String,
    val causeInfo: String, val sourceInfo: String
)

data class ProfileData(
    val nickname: String, val bio: String,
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

data class VideoComment(val id: String, val author: String, val text: String)

data class AppNotificationItem(
    val id: String, val title: String,
    val subtitle: String, val timeLabel: String
)

object ProfileStorage {
    private const val PREFS_NAME = "shortvideo_profile_prefs"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_BIO = "bio"
    private const val KEY_AVATAR_URI = "avatar_uri"
    private const val KEY_AVATAR_STYLE = "avatar_style"
    private const val KEY_LIKED_IDS = "liked_video_ids"
    private const val KEY_COMMENTS_JSON = "video_comments_json"
    private const val KEY_CUSTOM_VIDEOS_JSON = "custom_videos_json"
    private const val KEY_NOTIFICATIONS_JSON = "app_notifications_json"
    private const val KEY_SUBSCRIPTIONS = "subscriptions"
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
        return ProfileData(nickname, bio, avatarUri, avatarStyle)
    }

    fun save(context: Context, profile: ProfileData) {
        val cleanNick = profile.nickname.trim().let {
            if (it.isBlank()) "@viewer" else if (it.startsWith("@")) it else "@$it"
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_NICKNAME, cleanNick).putString(KEY_BIO, profile.bio.trim())
            .putString(KEY_AVATAR_URI, profile.avatarUri.trim())
            .putString(KEY_AVATAR_STYLE, profile.avatarStyle.name).apply()
    }

    fun loadSettings(context: Context): AppSettingsData {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppSettingsData(
            prefs.getString(KEY_THEME, "Обсидиан").orEmpty().ifBlank { "Обсидиан" },
            prefs.getString(KEY_LANGUAGE, "Русский").orEmpty().ifBlank { "Русский" },
            prefs.getString(KEY_REGION, "RU").orEmpty().ifBlank { "RU" },
            prefs.getBoolean(KEY_AUTOPLAY, true),
            prefs.getBoolean(KEY_LOOP, true)
        )
    }

    fun saveSettings(context: Context, settings: AppSettingsData) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_THEME, settings.themeName).putString(KEY_LANGUAGE, settings.language)
            .putString(KEY_REGION, settings.region).putBoolean(KEY_AUTOPLAY, settings.autoPlayFeed)
            .putBoolean(KEY_LOOP, settings.loopVideos).apply()
    }

    fun loadLikedIds(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_LIKED_IDS, emptySet())?.toSet() ?: emptySet()
    }

    fun saveLikedIds(context: Context, ids: Set<String>) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_LIKED_IDS, ids).apply()
    }

    fun loadSubscriptions(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_SUBSCRIPTIONS, emptySet())?.toSet() ?: emptySet()
    }

    fun saveSubscriptions(context: Context, subs: Set<String>) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_SUBSCRIPTIONS, subs).apply()
    }

    fun loadCustomVideos(context: Context): List<VideoItem> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_VIDEOS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<VideoItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").orEmpty()
                val author = obj.optString("author").orEmpty().ifBlank { "@viewer" }
                val description = obj.optString("description").orEmpty()
                val videoUrl = obj.optString("videoUrl").orEmpty()
                val likes = obj.optInt("initialLikes", 0)
                if (id.isNotBlank() && videoUrl.isNotBlank()) {
                    list.add(VideoItem(id, videoUrl, author, description, likes, true))
                }
            }
            list
        } catch (_: Throwable) { emptyList() }
    }

    fun saveCustomVideos(context: Context, videos: List<VideoItem>) {
        try {
            val arr = JSONArray()
            videos.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id); put("author", item.author)
                    put("description", item.description); put("videoUrl", item.videoUrl)
                    put("initialLikes", item.initialLikes)
                })
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_CUSTOM_VIDEOS_JSON, arr.toString()).apply()
        } catch (_: Throwable) {}
    }

    fun loadNotifications(context: Context): List<AppNotificationItem> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTIFICATIONS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<AppNotificationItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").orEmpty()
                val title = obj.optString("title").orEmpty()
                val subtitle = obj.optString("subtitle").orEmpty()
                val timeLabel = obj.optString("timeLabel").orEmpty()
                if (id.isNotBlank() && title.isNotBlank()) {
                    list.add(AppNotificationItem(id, title, subtitle, timeLabel))
                }
            }
            list
        } catch (_: Throwable) { emptyList() }
    }

    fun saveNotifications(context: Context, items: List<AppNotificationItem>) {
        try {
            val arr = JSONArray()
            items.take(40).forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id); put("title", item.title)
                    put("subtitle", item.subtitle); put("timeLabel", item.timeLabel)
                })
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_NOTIFICATIONS_JSON, arr.toString()).apply()
        } catch (_: Throwable) {}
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
                        list.add(VideoComment(id, author, text))
                    }
                }
                result[videoId] = list
            }
            result
        } catch (_: Throwable) { emptyMap() }
    }

    fun saveComments(context: Context, commentsByVideo: Map<String, List<VideoComment>>) {
        try {
            val root = JSONObject()
            commentsByVideo.forEach { (videoId, comments) ->
                val arr = JSONArray()
                comments.forEach { item ->
                    arr.put(JSONObject().apply {
                        put("id", item.id); put("author", item.author); put("text", item.text)
                    })
                }
                root.put(videoId, arr)
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_COMMENTS_JSON, root.toString()).apply()
        } catch (_: Throwable) {}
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
        } catch (_: Throwable) {}
    }

    fun clearCacheNow(context: Context) {
        try {
            simpleCache?.release()
            simpleCache = null
            val cacheDir = File(context.applicationContext.cacheDir, "exo_video_cache")
            cacheDir.deleteRecursively()
        } catch (_: Throwable) {}
    }

    fun getCache(context: Context): SimpleCache? {
        return try {
            simpleCache ?: synchronized(this) {
                simpleCache ?: run {
                    val appContext = context.applicationContext
                    val cacheDir = File(appContext.cacheDir, "exo_video_cache")
                    if (!cacheDir.exists()) cacheDir.mkdirs()
                    val databaseProvider = StandaloneDatabaseProvider(appContext)
                    val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                    SimpleCache(cacheDir, evictor, databaseProvider).also { simpleCache = it }
                }
            }
        } catch (_: Throwable) { null }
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
    } catch (_: Throwable) { null }
}

private fun currentTimeString(): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
}

private suspend fun isVideoFrameLight(context: Context, videoUrl: String): Boolean =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (videoUrl.startsWith("content://") || videoUrl.startsWith("file://")) {
                retriever.setDataSource(context, Uri.parse(videoUrl))
            } else {
                retriever.setDataSource(videoUrl, HashMap<String, String>().apply {
                    put("User-Agent", "ShortVideoAndroid/1.0")
                })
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
                    luminanceSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
                }
            }
            if (!scaled.isRecycled) scaled.recycle()
            if (!frame.isRecycled) frame.recycle()
            (luminanceSum / pixelCount) > 0.62
        } catch (_: Throwable) { false } finally {
            try { retriever.release() } catch (_: Throwable) {}
        }
    }

class MainActivity : ComponentActivity() {
    @androidx.annotation.OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalVideoCache.clearStaleCacheIfAppUpdated(this)
        enableEdgeToEdge()
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { false }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = ObsidianBg, surface = GraphiteSurface,
                    onBackground = Color.White, onSurface = Color.White,
                    primary = SteelCyan, onPrimary = Color.Black
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = ObsidianBg) {
                    MainAppContainer(baseVideos = SampleVideos.list)
                }
            }
        }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainAppContainer(baseVideos: List<VideoItem>) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var customVideos by remember { mutableStateOf(ProfileStorage.loadCustomVideos(context)) }
    val allVideos = remember(customVideos, baseVideos) { customVideos + baseVideos }
    var currentTab by remember { mutableStateOf(FeedTab.FOR_YOU) }
    var subscriptions by remember { mutableStateOf(ProfileStorage.loadSubscriptions(context)) }

    val videos = remember(allVideos, subscriptions, currentTab) {
        if (currentTab == FeedTab.SUBSCRIPTIONS) {
            allVideos.filter { subscriptions.contains(it.author) }
        } else {
            allVideos
        }
    }

    val pagerState = rememberPagerState(pageCount = { videos.size })

    var currentScreen by remember { mutableStateOf(AppScreen.FEED) }
    var isCommentsOpen by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var likedVideoIds by remember { mutableStateOf(ProfileStorage.loadLikedIds(context)) }
    var commentsByVideo by remember { mutableStateOf(ProfileStorage.loadComments(context)) }
    var notifications by remember { mutableStateOf(ProfileStorage.loadNotifications(context)) }
    var profile by remember { mutableStateOf(ProfileStorage.load(context)) }
    var settings by remember { mutableStateOf(ProfileStorage.loadSettings(context)) }
    var missingPermissionsCount by remember {
        mutableIntStateOf(AppPermissionsHelper.missingPermissions(context).size)
    }
    var statusText by remember { mutableStateOf<String?>(null) }

    val isEn = settings.language == "English"
    val screenBg = if (settings.themeName == "Графит") Color(0xFF101114) else ObsidianBg
    val likedVideos = remember(allVideos, likedVideoIds) {
        allVideos.filter { likedVideoIds.contains(it.id) }
    }

    val pushNotification: (String, String) -> Unit = { title, subtitle ->
        val newNotice = AppNotificationItem(
            id = "notice_${System.currentTimeMillis()}_${notifications.size}",
            title = title, subtitle = subtitle, timeLabel = currentTimeString()
        )
        val updated = listOf(newNotice) + notifications
        notifications = updated
        ProfileStorage.saveNotifications(context, updated)
    }

    val currentVideo = videos.getOrNull(pagerState.currentPage)
    val currentVideoId = currentVideo?.id
    val isCurrentLiked = currentVideoId != null && likedVideoIds.contains(currentVideoId)
    val currentComments = currentVideoId?.let { commentsByVideo[it].orEmpty() }.orEmpty()

    val videoUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {}

            val authorName = profile.nickname.ifBlank { "@viewer" }
            val newVideo = VideoItem(
                id = "local_${System.currentTimeMillis()}",
                author = authorName,
                description = if (isEn) "Uploaded from device" else "Загружено с устройства",
                videoUrl = uri.toString(),
                initialLikes = 0,
                isLocal = true
            )
            val updatedCustom = listOf(newVideo) + customVideos
            customVideos = updatedCustom
            ProfileStorage.saveCustomVideos(context, updatedCustom)

            currentScreen = AppScreen.FEED
            currentTab = FeedTab.FOR_YOU
            statusText = if (isEn) "Video added to feed" else "Видео добавлено в ленту"
            pushNotification(
                if (isEn) "Video uploaded" else "Видео загружено",
                if (isEn) "$authorName added a video to the feed" else "$authorName добавил(а) ролик в ленту"
            )
            coroutineScope.launch { pagerState.scrollToPage(0) }
        }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val stillMissing = AppPermissionsHelper.missingPermissions(context)
        missingPermissionsCount = stillMissing.size
        val grantedNow = results.count { it.value }
        statusText = if (stillMissing.isEmpty()) {
            if (isEn) "Permissions granted" else "Разрешения выданы"
        } else {
            if (isEn) "Granted: $grantedNow of ${results.size}" else "Выдано разрешений: $grantedNow из ${results.size}"
        }
    }

    LaunchedEffect(Unit) {
        val pending = AppPermissionsHelper.missingPermissions(context)
        if (pending.isNotEmpty()) permissionsLauncher.launch(pending.toTypedArray())
    }

    LaunchedEffect(statusText) {
        if (statusText != null) { delay(2500L); statusText = null }
    }

    val toggleCurrentLike: () -> Unit = {
        if (currentVideoId != null && currentVideo != null) {
            val updated = if (isCurrentLiked) likedVideoIds - currentVideoId else likedVideoIds + currentVideoId
            likedVideoIds = updated
            ProfileStorage.saveLikedIds(context, updated)
            if (!isCurrentLiked) {
                pushNotification(
                    if (isEn) "New like" else "Новый лайк",
                    if (isEn) "You liked ${currentVideo.author}" else "Вы оценили ролик ${currentVideo.author}"
                )
            }
        }
    }

    val toggleSubscription: (String) -> Unit = { author ->
        val updated = if (subscriptions.contains(author)) subscriptions - author else subscriptions + author
        subscriptions = updated
        ProfileStorage.saveSubscriptions(context, updated)
        statusText = if (subscriptions.contains(author)) {
            if (isEn) "Subscribed to $author" else "Подписка на $author"
        } else {
            if (isEn) "Unsubscribed from $author" else "Отписка от $author"
        }
    }

    val addCommentToCurrent: (String) -> Unit = { rawText ->
        val cleanText = rawText.trim()
        if (currentVideoId != null && currentVideo != null && cleanText.isNotEmpty()) {
            val newItem = VideoComment(
                id = "${currentVideoId}_${System.currentTimeMillis()}",
                author = profile.nickname.ifBlank { "@viewer" },
                text = cleanText
            )
            val updatedList = commentsByVideo[currentVideoId].orEmpty() + newItem
            val updatedMap = commentsByVideo.toMutableMap().apply { put(currentVideoId, updatedList) }
            commentsByVideo = updatedMap
            ProfileStorage.saveComments(context, updatedMap)
            pushNotification(
                if (isEn) "Comment posted" else "Комментарий добавлен",
                "${currentVideo.author}: $cleanText"
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(screenBg)) {
        when (currentScreen) {
            AppScreen.NOTIFICATIONS -> {
                NotificationsScreen(
                    isEn = isEn, notifications = notifications,
                    onBackToFeed = { currentScreen = AppScreen.FEED },
                    onClearAll = {
                        notifications = emptyList()
                        ProfileStorage.saveNotifications(context, emptyList())
                        statusText = if (isEn) "Notifications cleared" else "Оповещения очищены"
                    }
                )
            }
            AppScreen.PROFILE -> {
                ProfileScreen(
                    isEn = isEn, profile = profile, likedVideos = likedVideos,
                    totalVideosCount = allVideos.size, missingPermissionsCount = missingPermissionsCount,
                    subscriptions = subscriptions,
                    onBackToFeed = { currentScreen = AppScreen.FEED },
                    onOpenSettings = { currentScreen = AppScreen.SETTINGS },
                    onSaveProfile = { updated ->
                        ProfileStorage.save(context, updated)
                        profile = ProfileStorage.load(context)
                        statusText = if (isEn) "Profile saved" else "Профиль сохранён"
                    },
                    onOpenLikedVideo = { videoId ->
                        val targetIndex = allVideos.indexOfFirst { it.id == videoId }
                        if (targetIndex >= 0) {
                            currentScreen = AppScreen.FEED
                            currentTab = FeedTab.FOR_YOU
                            coroutineScope.launch { pagerState.scrollToPage(targetIndex) }
                        }
                    },
                    onRemoveLikedVideo = { videoId ->
                        val updated = likedVideoIds - videoId
                        likedVideoIds = updated
                        ProfileStorage.saveLikedIds(context, updated)
                    },
                    onToggleSubscription = toggleSubscription,
                    onRequestPermissions = {
                        val pending = AppPermissionsHelper.missingPermissions(context)
                        if (pending.isNotEmpty()) permissionsLauncher.launch(pending.toTypedArray())
                        else statusText = if (isEn) "All permissions granted" else "Все разрешения уже выданы"
                    },
                    onClearCache = {
                        LocalVideoCache.clearCacheNow(context)
                        statusText = if (isEn) "Video cache cleared" else "Кэш видео очищен"
                    }
                )
            }
            AppScreen.SETTINGS -> {
                SettingsScreen(
                    isEn = isEn, settings = settings,
                    onBackToProfile = { currentScreen = AppScreen.PROFILE },
                    onBackToFeed = { currentScreen = AppScreen.FEED },
                    onUpdateSettings = { updated ->
                        ProfileStorage.saveSettings(context, updated)
                        settings = updated
                        statusText = if (updated.language == "English") "Settings saved" else "Настройки сохранены"
                    },
                    onClearCache = {
                        LocalVideoCache.clearCacheNow(context)
                        statusText = if (isEn) "Video cache cleared" else "Кэш видео очищен"
                    }
                )
            }
            AppScreen.FEED -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    FeedTabSelector(
                        currentTab = currentTab,
                        isEn = isEn,
                        onTabChange = { tab ->
                            currentTab = tab
                            if (videos.isNotEmpty()) {
                                coroutineScope.launch { pagerState.scrollToPage(0) }
                            }
                        }
                    )
                    if (videos.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (isEn) "No videos in subscriptions yet" else "В подписках пока нет видео",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        VerticalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                            beyondBoundsPageCount = 1
                        ) { pageIndex ->
                            val video = videos[pageIndex]
                            val isCurrentPage = pagerState.currentPage == pageIndex &&
                                currentScreen == AppScreen.FEED && !isCommentsOpen
                            val isLiked = likedVideoIds.contains(video.id)
                            val displayLikes = video.initialLikes + if (isLiked) 1 else 0
                            val commentsCount = commentsByVideo[video.id].orEmpty().size
                            val isSubscribed = subscriptions.contains(video.author)

                            VideoPageItem(
                                video = video, isEn = isEn, pageIndex = pageIndex, totalCount = videos.size,
                                isActive = isCurrentPage, isMuted = isMuted,
                                autoPlay = settings.autoPlayFeed, loopVideo = settings.loopVideos,
                                isLiked = isLiked, displayLikes = displayLikes, commentsCount = commentsCount,
                                isSubscribed = isSubscribed,
                                onToggleLike = toggleCurrentLike,
                                onOpenComments = { isCommentsOpen = true },
                                onToggleMute = { isMuted = !isMuted },
                                onToggleSubscription = { toggleSubscription(video.author) }
                            )
                        }
                    }
                }
            }
        }

        if (isCommentsOpen && currentScreen == AppScreen.FEED && currentVideo != null) {
            CommentsBottomSheet(
                isEn = isEn, video = currentVideo, comments = currentComments,
                onDismiss = { isCommentsOpen = false }, onSendComment = addCommentToCurrent
            )
        }

        if (!isCommentsOpen) {
            FourTabBottomBar(
                currentScreen = currentScreen,
                isEn = isEn,
                unreadNotificationsCount = notifications.size,
                onSelectFeed = { currentScreen = AppScreen.FEED },
                onSelectNotifications = { currentScreen = AppScreen.NOTIFICATIONS },
                onUploadVideo = { videoUploadLauncher.launch("video/*") },
                onSelectProfile = { currentScreen = AppScreen.PROFILE },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
            )
        }

        if (statusText != null) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding()
                    .padding(top = 12.dp, start = 24.dp, end = 24.dp),
                color = GraphiteElevated, contentColor = Color.White,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, SteelCyan.copy(alpha = 0.45f))
            ) {
                Text(
                    text = statusText.orEmpty(), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun FeedTabSelector(
    currentTab: FeedTab,
    isEn: Boolean,
    onTabChange: (FeedTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FeedTabButton(
            text = if (isEn) "For You" else "Для вас",
            isSelected = currentTab == FeedTab.FOR_YOU,
            onClick = { onTabChange(FeedTab.FOR_YOU) }
        )
        Spacer(modifier = Modifier.width(16.dp))
        FeedTabButton(
            text = if (isEn) "Subscriptions" else "Подписки",
            isSelected = currentTab == FeedTab.SUBSCRIPTIONS,
            onClick = { onTabChange(FeedTab.SUBSCRIPTIONS) }
        )
    }
}

@Composable
private fun FeedTabButton(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSelected) SteelCyan.copy(alpha = 0.2f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = if (isSelected) SteelCyan else Color.White.copy(alpha = 0.7f),
            fontSize = 14.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun FourTabBottomBar(
    currentScreen: AppScreen,
    isEn: Boolean,
    unreadNotificationsCount: Int,
    onSelectFeed: () -> Unit,
    onSelectNotifications: () -> Unit,
    onUploadVideo: () -> Unit,
    onSelectProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = GraphiteSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, SubtleHairline.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(32.dp),
                    ambientColor = Color.Black.copy(alpha = 0.4f),
                    spotColor = Color.Black.copy(alpha = 0.4f)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                FloatingTabItem(
                    icon = Icons.Filled.SmartDisplay,
                    label = if (isEn) "Feed" else "Лента",
                    selected = currentScreen == AppScreen.FEED,
                    onClick = onSelectFeed,
                    modifier = Modifier.weight(1f)
                )

                FloatingTabItem(
                    icon = Icons.Filled.Notifications,
                    label = if (isEn) "Alerts" else "Оповещения",
                    selected = currentScreen == AppScreen.NOTIFICATIONS,
                    onClick = onSelectNotifications,
                    modifier = Modifier.weight(1f),
                    badgeCount = unreadNotificationsCount
                )

                Spacer(modifier = Modifier.weight(1f))

                FloatingTabItem(
                    icon = Icons.Filled.Person,
                    label = if (isEn) "Profile" else "Профиль",
                    selected = currentScreen == AppScreen.PROFILE || currentScreen == AppScreen.SETTINGS,
                    onClick = onSelectProfile,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.weight(1f))
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-20).dp)
        ) {
            Surface(
                shape = CircleShape,
                color = SteelCyan,
                border = BorderStroke(3.dp, ObsidianBg),
                modifier = Modifier
                    .size(56.dp)
                    .shadow(
                        elevation = 12.dp,
                        shape = CircleShape,
                        ambientColor = SteelCyan.copy(alpha = 0.5f),
                        spotColor = SteelCyan.copy(alpha = 0.5f)
                    )
                    .clickable { onUploadVideo() }
            ) {
                Icon(
                    imageVector = Icons.Filled.AddCircleOutline,
                    contentDescription = if (isEn) "Upload" else "Загрузить",
                    tint = Color.Black,
                    modifier = Modifier
                        .size(32.dp)
                        .align(Alignment.Center)
                )
            }
        }
    }
}

@Composable
private fun FloatingTabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0
) {
    val contentColor = if (selected) SteelCyan else Color.White.copy(alpha = 0.55f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            if (badgeCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = AlertCoral,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-4).dp)
                        .size(16.dp)
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun NotificationsScreen(
    isEn: Boolean, notifications: List<AppNotificationItem>,
    onBackToFeed: () -> Unit, onClearAll: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onBackToFeed) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack,
                                if (isEn) "Back to feed" else "Назад в ленту", tint = Color.White)
                        }
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(GraphiteElevated)
                            .padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text(if (isEn) "Notifications" else "Оповещения",
                                color = SteelCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (notifications.isNotEmpty()) {
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { onClearAll() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)) {
                            Text(if (isEn) "Clear" else "Очистить",
                                color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        if (notifications.isEmpty()) {
            item {
                Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                    Text(if (isEn) "No alerts yet. Likes, comments and uploaded videos will appear here."
                        else "Оповещений пока нет. Здесь появятся лайки, комментарии и загруженные в ленту ролики.",
                        color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp, lineHeight = 18.sp,
                        modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            items(notifications, key = { it.id }) { item ->
                Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = SteelCyan, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(item.subtitle, color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(item.timeLabel, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedAvatarBadge(
    avatarUri: String, style: AvatarAnimStyle, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val avatarBitmap = remember(avatarUri) { loadBitmapFromUri(context, avatarUri) }
    val infiniteTransition = rememberInfiniteTransition(label = "avatar_anim")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f, targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
        label = "pulse_scale")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "orbit_angle")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "wave_phase")
    Box(modifier = modifier.size(72.dp), contentAlignment = Alignment.Center) {
        when (style) {
            AvatarAnimStyle.PULSE -> Box(modifier = Modifier.size(70.dp).scale(pulseScale)
                .clip(CircleShape).background(SteelCyan.copy(alpha = 0.22f)))
            AvatarAnimStyle.ORBIT -> Canvas(modifier = Modifier.size(70.dp)) {
                drawArc(color = SteelCyan, startAngle = orbitAngle, sweepAngle = 110f, useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                val rad = Math.toRadians(orbitAngle.toDouble())
                val radius = (size.minDimension / 2f) - 2.dp.toPx()
                val cx = size.width / 2f + (radius * cos(rad)).toFloat()
                val cy = size.height / 2f + (radius * sin(rad)).toFloat()
                drawCircle(color = SteelCyan, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
            }
            AvatarAnimStyle.WAVE -> {
                val waveScale = 0.97f + 0.06f * sin(wavePhase.toDouble()).toFloat()
                Box(modifier = Modifier.size(68.dp).scale(waveScale).clip(CircleShape)
                    .background(SteelCyanDeep.copy(alpha = 0.28f)))
            }
        }
        val innerScale = if (style == AvatarAnimStyle.ORBIT) 1f else 0.96f + 0.04f * (pulseScale - 0.94f)
        Box(modifier = Modifier.size(58.dp).scale(innerScale).clip(CircleShape)
            .background(GraphiteElevated), contentAlignment = Alignment.Center) {
            if (avatarBitmap != null) {
                Image(bitmap = avatarBitmap.asImageBitmap(), contentDescription = "Avatar",
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Filled.Person, null, tint = SteelCyan, modifier = Modifier.size(30.dp)
                    .rotate(if (style == AvatarAnimStyle.WAVE) sin(wavePhase.toDouble()).toFloat() * 8f else 0f))
            }
        }
    }
}

@Composable
private fun CommentsBottomSheet(
    isEn: Boolean, video: VideoItem, comments: List<VideoComment>,
    onDismiss: () -> Unit, onSendComment: (String) -> Unit
) {
    var inputText by remember(video.id) { mutableStateOf("") }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f))
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }) {
        Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = GraphiteSurface,
            border = BorderStroke(1.dp, SubtleHairline),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.68f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
            Column(modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (isEn) "Comments (${comments.size})" else "Комментарии (${comments.size})",
                            color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(video.author, color = SteelCyan, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, if (isEn) "Close" else "Закрыть", tint = Color.White.copy(alpha = 0.85f))
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (comments.isEmpty()) {
                        item {
                            Surface(shape = RoundedCornerShape(16.dp), color = GraphiteElevated,
                                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Text(if (isEn) "No comments yet. Write the first one below."
                                    else "Комментариев пока нет. Напиши первый ниже.",
                                    color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                            }
                        }
                    } else {
                        items(comments, key = { it.id }) { item ->
                            Surface(shape = RoundedCornerShape(16.dp), color = GraphiteElevated,
                                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(item.author, color = SteelCyan, fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.text, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = inputText, onValueChange = { inputText = it },
                        placeholder = { Text(if (isEn) "Add a comment..." else "Добавить комментарий...",
                            color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp) },
                        singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                            focusedContainerColor = GraphiteElevated, unfocusedContainerColor = GraphiteElevated,
                            focusedBorderColor = SteelCyan, unfocusedBorderColor = SubtleHairline))
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape)
                        .background(if (inputText.isNotBlank()) SteelCyan else GraphiteElevated)
                        .clickable(enabled = inputText.isNotBlank()) { onSendComment(inputText); inputText = "" },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, if (isEn) "Send" else "Отправить",
                            tint = if (inputText.isNotBlank()) Color.Black else Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
@Composable
fun ProfileScreen(
    isEn: Boolean, profile: ProfileData, likedVideos: List<VideoItem>,
    totalVideosCount: Int, missingPermissionsCount: Int,
    subscriptions: Set<String>,
    onBackToFeed: () -> Unit, onOpenSettings: () -> Unit,
    onSaveProfile: (ProfileData) -> Unit, onOpenLikedVideo: (String) -> Unit,
    onRemoveLikedVideo: (String) -> Unit, onToggleSubscription: (String) -> Unit,
    onRequestPermissions: () -> Unit, onClearCache: () -> Unit
) {
    var nicknameInput by remember(profile.nickname) { mutableStateOf(profile.nickname) }
    var bioInput by remember(profile.bio) { mutableStateOf(profile.bio) }
    var avatarUriInput by remember(profile.avatarUri) { mutableStateOf(profile.avatarUri) }
    var avatarStyleInput by remember(profile.avatarStyle) { mutableStateOf(profile.avatarStyle) }
    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) avatarUriInput = uri.toString()
    }
    LazyColumn(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onBackToFeed) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, if (isEn) "Back" else "Назад", tint = Color.White)
                        }
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(GraphiteElevated)
                            .padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text(if (isEn) "Profile" else "Профиль", color = SteelCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, if (isEn) "Settings" else "Настройки", tint = SteelCyan)
                        }
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { onBackToFeed() }
                            .padding(horizontal = 10.dp, vertical = 7.dp)) {
                            Text(if (isEn) "Feed" else "В ленту", color = Color.White.copy(alpha = 0.8f),
                                fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(20.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AnimatedAvatarBadge(avatarUri = avatarUriInput, style = avatarStyleInput)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(nicknameInput.ifBlank { "@viewer" }, color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(bioInput.ifBlank { if (isEn) "No bio" else "Без описания" },
                            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(if (isEn) "Animation: ${avatarStyleInput.label(true)}" else "Анимация: ${avatarStyleInput.label(false)}",
                            color = SteelCyan, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isEn) "Avatar & animation style" else "Аватар и стиль анимации",
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (avatarUriInput.isNotBlank()) {
                                Box(modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { avatarUriInput = "" }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                                    Text(if (isEn) "Reset" else "Сброс", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                                }
                            }
                            Box(modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(GraphiteElevated)
                                .clickable { avatarPickerLauncher.launch("image/*") }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Filled.Image, null, tint = SteelCyan, modifier = Modifier.size(15.dp))
                                    Text(if (isEn) "Pick photo" else "Выбрать фото", color = SteelCyan,
                                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AvatarAnimStyle.entries.forEach { style ->
                            val selected = avatarStyleInput == style
                            Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .background(if (selected) GraphiteElevated else ObsidianBg.copy(alpha = 0.5f))
                                .clickable { avatarStyleInput = style }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center) {
                                Text(style.label(isEn), color = if (selected) SteelCyan else Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatPillCard(likedVideos.size.toString(), if (isEn) "Likes" else "Лайки", Modifier.weight(1f))
                StatPillCard(totalVideosCount.toString(), if (isEn) "Videos" else "Видео", Modifier.weight(1f))
                StatPillCard(subscriptions.size.toString(), if (isEn) "Subs" else "Подписки", Modifier.weight(1f))
            }
        }
        item {
            OutlinedTextField(nicknameInput, { nicknameInput = it },
                label = { Text(if (isEn) "Profile name" else "Имя профиля") }, singleLine = true,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedContainerColor = GraphiteSurface, unfocusedContainerColor = GraphiteSurface,
                    focusedBorderColor = SteelCyan, unfocusedBorderColor = SubtleHairline,
                    focusedLabelColor = SteelCyan, unfocusedLabelColor = Color.White.copy(alpha = 0.65f)))
        }
        item {
            OutlinedTextField(bioInput, { bioInput = it },
                label = { Text(if (isEn) "Status" else "Статус") }, maxLines = 2,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedContainerColor = GraphiteSurface, unfocusedContainerColor = GraphiteSurface,
                    focusedBorderColor = SteelCyan, unfocusedBorderColor = SubtleHairline,
                    focusedLabelColor = SteelCyan, unfocusedLabelColor = Color.White.copy(alpha = 0.65f)))
        }
        item {
            Button(onClick = { onSaveProfile(ProfileData(nicknameInput, bioInput, avatarUriInput, avatarStyleInput)) },
                modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(22.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SteelCyan, contentColor = Color.Black)) {
                Text(if (isEn) "Save profile" else "Сохранить профиль", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onRequestPermissions, Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = GraphiteSurface),
                    border = BorderStroke(1.dp, SubtleHairline)) {
                    Icon(Icons.Filled.Security, null, tint = SteelCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Permissions" else "Разрешения", color = Color.White, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClearCache, Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = GraphiteSurface),
                    border = BorderStroke(1.dp, SubtleHairline)) {
                    Icon(Icons.Filled.DeleteSweep, null, tint = SteelCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Clear cache" else "Очистить кэш", color = Color.White, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item {
            Text(if (isEn) "Liked videos" else "Понравившиеся видео", color = Color.White,
                fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        }
        if (likedVideos.isEmpty()) {
            item {
                Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                    Text(if (isEn) "No liked videos yet. Like any video in the feed to open it here."
                        else "Пока нет понравившихся роликов. Отметь видео лайком в ленте, чтобы открыть его здесь.",
                        color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(16.dp))
                }
            }
        } else {
            items(likedVideos, key = { it.id }) { item ->
                Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                    border = BorderStroke(1.dp, SubtleHairline),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenLikedVideo(item.id) }) {
                    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.author, color = SteelCyan, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(item.description, color = Color.White.copy(alpha = 0.74f), fontSize = 12.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onRemoveLikedVideo(item.id) }) {
                            Icon(Icons.Filled.Favorite, if (isEn) "Unlike" else "Убрать лайк", tint = SteelCyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    isEn: Boolean, settings: AppSettingsData,
    onBackToProfile: () -> Unit, onBackToFeed: () -> Unit,
    onUpdateSettings: (AppSettingsData) -> Unit, onClearCache: () -> Unit
) {
    val themes = listOf("Обсидиан", "Графит")
    val languages = listOf("Русский", "English")
    val regions = listOf("RU", "DE", "US")
    LazyColumn(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onBackToProfile) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, if (isEn) "Back" else "Назад", tint = Color.White)
                        }
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(GraphiteElevated)
                            .padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text(if (isEn) "Settings" else "Настройки", color = SteelCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { onBackToFeed() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(if (isEn) "Feed" else "В ленту", color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        item {
            OptionSelectorCard(if (isEn) "Theme" else "Тема оформления", themes, settings.themeName,
                { raw -> if (!isEn) raw else if (raw == "Графит") "Graphite" else "Obsidian" },
                { onUpdateSettings(settings.copy(themeName = it)) })
        }
        item {
            OptionSelectorCard(if (isEn) "Interface language" else "Язык интерфейса", languages, settings.language,
                { it }, { onUpdateSettings(settings.copy(language = it)) })
        }
        item {
            OptionSelectorCard(if (isEn) "Region" else "Регион", regions, settings.region,
                { it }, { onUpdateSettings(settings.copy(region = it)) })
        }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
                border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isEn) "Autoplay" else "Автовоспроизведение", color = Color.White,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (isEn) "Start playing automatically when swiping in feed"
                                else "Запускать видео при открытии экрана в ленте",
                                color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                        Switch(settings.autoPlayFeed, { onUpdateSettings(settings.copy(autoPlayFeed = it)) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SteelCyan))
                    }
                    HorizontalDivider(color = SubtleHairline)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isEn) "Loop videos" else "Зацикливать видео", color = Color.White,
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (isEn) "Repeat current video continuously" else "Повторять текущий ролик по кругу",
                                color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                        Switch(settings.loopVideos, { onUpdateSettings(settings.copy(loopVideos = it)) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SteelCyan))
                    }
                }
            }
        }
        item {
            OutlinedButton(onClearCache, Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = GraphiteSurface),
                border = BorderStroke(1.dp, SubtleHairline)) {
                Icon(Icons.Filled.DeleteSweep, null, tint = SteelCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isEn) "Clear video cache" else "Очистить кэш видео", color = Color.White,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun OptionSelectorCard(
    title: String, options: List<String>, selectedValue: String,
    displayLabel: (String) -> String, onSelect: (String) -> Unit
) {
    Surface(shape = RoundedCornerShape(18.dp), color = GraphiteSurface,
        border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val selected = option == selectedValue
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (selected) GraphiteElevated else ObsidianBg.copy(alpha = 0.5f))
                        .clickable { onSelect(option) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(displayLabel(option), color = if (selected) SteelCyan else Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPillCard(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(16.dp), color = GraphiteSurface,
        border = BorderStroke(1.dp, SubtleHairline), modifier = modifier) {
        Column(modifier = Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(2.dp))
            Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPageItem(
    video: VideoItem, isEn: Boolean, pageIndex: Int, totalCount: Int,
    isActive: Boolean, isMuted: Boolean, autoPlay: Boolean, loopVideo: Boolean,
    isLiked: Boolean, displayLikes: Int, commentsCount: Int,
    isSubscribed: Boolean,
    onToggleLike: () -> Unit, onOpenComments: () -> Unit,
    onToggleMute: () -> Unit, onToggleSubscription: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isPausedByUser by remember(video.id) { mutableStateOf(!autoPlay) }
    var isBuffering by remember(video.id) { mutableStateOf(true) }
    var errorDetails by remember(video.id) { mutableStateOf<PlayerErrorDetails?>(null) }
    var retryCounter by remember(video.id) { mutableIntStateOf(0) }
    var isLightBackground by remember(video.id) { mutableStateOf(false) }
    var progressFraction by remember(video.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(autoPlay, video.id) { isPausedByUser = !autoPlay }
    LaunchedEffect(video.videoUrl) { isLightBackground = isVideoFrameLight(context, video.videoUrl) }

    val resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM

    val adaptiveContentColor = if (isLightBackground) Color(0xFF121216) else Color.White
    val adaptiveSecondaryColor = if (isLightBackground) Color(0xFF24242C) else Color.White.copy(alpha = 0.88f)
    val badgeContainerColor = if (isLightBackground) Color.White.copy(alpha = 0.88f) else GraphiteSurface.copy(alpha = 0.9f)
    val badgeBorderColor = if (isLightBackground) Color.Black.copy(alpha = 0.12f) else SubtleHairline
    val bottomGradientBrush = remember(isLightBackground) {
        if (isLightBackground) Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.86f)))
        else Brush.verticalGradient(listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.45f), ObsidianBg.copy(alpha = 0.86f)))
    }

    val exoPlayer = remember(video.id, retryCounter) {
        errorDetails = null; isBuffering = true; progressFraction = 0f
        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = parameters.buildUpon().setForceHighestSupportedBitrate(true).build()
        }
        val dataSourceFactory = if (video.isLocal) DefaultDataSource.Factory(context)
        else LocalVideoCache.buildHttpCacheDataSourceFactory(context)
        val mediaSourceFactory = DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory)
        ExoPlayer.Builder(context).setTrackSelector(trackSelector).setMediaSourceFactory(mediaSourceFactory).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(video.videoUrl)))
            repeatMode = if (loopVideo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
        }
    }

    LaunchedEffect(loopVideo, exoPlayer) {
        try { exoPlayer.repeatMode = if (loopVideo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF } catch (_: Throwable) {}
    }

    LaunchedEffect(isActive, exoPlayer, errorDetails) {
        while (isActive && errorDetails == null) {
            try {
                val duration = exoPlayer.duration
                val position = exoPlayer.currentPosition
                if (duration > 0L) progressFraction = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            } catch (_: Throwable) {}
            delay(150L)
        }
    }

    DisposableEffect(exoPlayer, video) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) errorDetails = null
            }
            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                val causeClass = error.cause?.javaClass?.simpleName ?: "None"
                val causeMsg = error.cause?.message?.takeIf { it.isNotBlank() } ?: "-"
                val errMsg = error.message?.takeIf { it.isNotBlank() } ?: "-"
                errorDetails = PlayerErrorDetails(error.errorCodeName, error.errorCode, errMsg,
                    "$causeClass: $causeMsg", "id=${video.id}, local=${video.isLocal}, url=${video.videoUrl}")
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            try { exoPlayer.release() } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(isActive, isPausedByUser, errorDetails, exoPlayer) {
        try {
            if (errorDetails != null) { exoPlayer.playWhenReady = false; return@LaunchedEffect }
            if (isActive && !isPausedByUser) exoPlayer.playWhenReady = true
            else {
                exoPlayer.playWhenReady = false
                if (!isActive) { isPausedByUser = !autoPlay; exoPlayer.seekTo(0); progressFraction = 0f }
            }
        } catch (_: Throwable) {}
    }

    LaunchedEffect(isMuted, exoPlayer) {
        try { exoPlayer.volume = if (isMuted) 0f else 1f } catch (_: Throwable) {}
    }

    DisposableEffect(lifecycleOwner, exoPlayer, isActive, isPausedByUser, errorDetails) {
        val observer = LifecycleEventObserver { _, event ->
            try {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> exoPlayer.playWhenReady = false
                    Lifecycle.Event.ON_RESUME -> {
                        if (isActive && !isPausedByUser && errorDetails == null) exoPlayer.playWhenReady = true
                    }
                    else -> Unit
                }
            } catch (_: Throwable) {}
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize()
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            if (errorDetails == null) isPausedByUser = !isPausedByUser
        }) {

        AndroidView(factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = false
                this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.BLACK)
            }
        }, update = {
            it.player = exoPlayer
            it.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }, modifier = Modifier.fillMaxSize())

        Surface(modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 12.dp, end = 16.dp),
            shape = RoundedCornerShape(14.dp), color = badgeContainerColor, border = BorderStroke(1.dp, badgeBorderColor)) {
            Text("${pageIndex + 1} / $totalCount", color = adaptiveContentColor, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
        }

        if (isBuffering && errorDetails == null) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = SteelCyan, strokeWidth = 2.dp)
        }

        if (errorDetails != null) {
            val details = errorDetails!!
            Surface(modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
                color = GraphiteElevated, contentColor = Color.White, shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.5f))) {
                Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (isEn) "Player error (${details.code})" else "Ошибка плеера (${details.code})",
                        color = AlertCoral, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text(details.codeName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    Text(if (isEn) "Message: ${details.message}" else "Сообщение: ${details.message}",
                        color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 16.sp,
                        textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(if (isEn) "Cause: ${details.causeInfo}" else "Причина: ${details.causeInfo}",
                        color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, lineHeight = 15.sp,
                        textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(4.dp))
                    Button({ retryCounter++ }, colors = ButtonDefaults.buttonColors(containerColor = SteelCyan, contentColor = Color.Black)) {
                        Text(if (isEn) "Retry" else "Повторить")
                    }
                }
            }
        }

        if (isPausedByUser && !isBuffering && errorDetails == null) {
            Box(modifier = Modifier.size(72.dp).align(Alignment.Center).clip(CircleShape)
                .background(GraphiteSurface.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, if (isEn) "Paused" else "Пауза", tint = SteelCyan, modifier = Modifier.size(40.dp))
            }
        }

        Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(bottomGradientBrush)
            .navigationBarsPadding()
            .padding(bottom = 8.dp)) {

            Column(
                modifier = Modifier.align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 80.dp, bottom = 8.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(video.author, color = adaptiveContentColor, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSubscribed) SteelCyan else GraphiteSurface.copy(alpha = 0.9f))
                            .clickable { onToggleSubscription() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isSubscribed) (if (isEn) "Subscribed" else "Подписан") else (if (isEn) "Subscribe" else "Подписаться"),
                            color = if (isSubscribed) Color.Black else SteelCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(video.description, color = adaptiveSecondaryColor, fontSize = 13.sp, lineHeight = 17.sp,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }

            Column(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(GraphiteSurface.copy(alpha = 0.9f)).clickable { onToggleLike() },
                        contentAlignment = Alignment.Center) {
                        Icon(if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            if (isEn) "Like" else "Лайк", tint = if (isLiked) SteelCyan else Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(displayLikes.toString(), color = adaptiveContentColor, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(GraphiteSurface.copy(alpha = 0.9f)).clickable { onOpenComments() },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.ChatBubbleOutline, if (isEn) "Comments" else "Комментарии",
                            tint = Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(commentsCount.toString(), color = adaptiveContentColor, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Box(modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(GraphiteSurface.copy(alpha = 0.9f)).clickable { onToggleMute() },
                    contentAlignment = Alignment.Center) {
                    Icon(if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        if (isEn) "Sound" else "Звук", tint = if (isMuted) SteelCyan else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(20.dp))
                }
            }

            Box(modifier = Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(2.dp)
                .background(adaptiveContentColor.copy(alpha = 0.18f))) {
                Box(modifier = Modifier.fillMaxWidth(progressFraction).fillMaxHeight().background(SteelCyan))
            }
        }
    }
}
