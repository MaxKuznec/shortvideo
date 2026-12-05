package com.example.shortvideo

data class VideoItem(
    val id: String,
    val videoUrl: String,
    val author: String,
    val description: String,
    val initialLikes: Int
)

object SampleVideos {
    val list = listOf(
        VideoItem(
            id = "1",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
            author = "@channel_one",
            description = "Тестовый ролик #1. Вертикальный свайп вверх для переключения.",
            initialLikes = 124
        ),
        VideoItem(
            id = "2",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
            author = "@minimal_dev",
            description = "Тестовый ролик #2. Нажатие на экран ставит видео на паузу.",
            initialLikes = 89
        ),
        VideoItem(
            id = "3",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4",
            author = "@stream_test",
            description = "Тестовый ролик #3. Цикличное воспроизведение без задержек.",
            initialLikes = 412
        ),
        VideoItem(
            id = "4",
            videoUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerJoy.mp4",
            author = "@android_kotlin",
            description = "Тестовый ролик #4. Минималистичный интерфейс.",
            initialLikes = 57
        )
    )
}
