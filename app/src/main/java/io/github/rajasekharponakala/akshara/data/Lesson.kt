package io.github.rajasekharponakala.akshara.data

data class LessonItem(
    val id: String,
    val type: ItemType,
    val target: String,
    val meaning: String,
    val options: List<String>
)

enum class ItemType { LISTEN, SPEAK }

data class Lesson(
    val id: String,
    val title: String,
    val subtitle: String,
    val items: List<LessonItem>
)
