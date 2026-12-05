package com.example.shortvideo

data class VideoItem(
    val id: String,
    val videoUrl: String,
    val author: String,
    val description: String,
    val initialLikes: Int,
    val isLocal: Boolean = false
)

object SampleVideos {
    val list = listOf(
        VideoItem(
            id = "1",
            videoUrl = "https://media.w3.org/2010/05/sintel/trailer.mp4",
            author = "@channel_one",
            description = "Тестовый ролик #1. Вертикальный свайп вверх для переключения.",
            initialLikes = 124,
            isLocal = false
        ),
        VideoItem(
            id = "2",
            videoUrl = "https://media.w3.org/2010/05/bunny/trailer.mp4",
            author = "@minimal_dev",
            description = "Тестовый ролик #2. Нажатие на экран ставит видео на паузу.",
            initialLikes = 89,
            isLocal = false
        ),
        VideoItem(
            id = "3",
            videoUrl = "https://media.w3.org/2010/05/video/movie_300.mp4",
            author = "@stream_test",
            description = "Тестовый ролик #3. Цикличное воспроизведение без задержек.",
            initialLikes = 412,
            isLocal = false
        ),
        VideoItem(
            id = "4",
            videoUrl = "https://media.w3.org/2010/05/bunny/movie.mp4",
            author = "@android_kotlin",
            description = "Тестовый ролик #4. Минималистичный интерфейс.",
            initialLikes = 57,
            isLocal = false
        )
    )
}
