@androidx.annotation.OptIn(UnstableApi::class)
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    LocalVideoCache.clearStaleCacheIfAppUpdated(this)
    enableEdgeToEdge()
    
    // Убираем splash screen после загрузки
    val splashScreen = installSplashScreen()
    splashScreen.setKeepOnScreenCondition { false }
    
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
                MainAppContainer(baseVideos = SampleVideos.list)
            }
        }
    }
}
