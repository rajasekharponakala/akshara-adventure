package io.github.rajasekharponakala.akshara.data

import android.content.Context
import org.json.JSONObject
import java.io.File

class LessonRepository(private val context: Context) {

    fun loadLessons(): List<Lesson> {
        val json = context.assets.open("curriculum.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        val lessons = root.getJSONArray("lessons")
        return buildList {
            for (lessonIndex in 0 until lessons.length()) {
                val lessonJson = lessons.getJSONObject(lessonIndex)
                val itemArray = lessonJson.getJSONArray("items")
                val items = buildList {
                    for (itemIndex in 0 until itemArray.length()) {
                        val itemJson = itemArray.getJSONObject(itemIndex)
                        val optionArray = itemJson.getJSONArray("options")
                        add(
                            LessonItem(
                                id = itemJson.getString("id"),
                                type = if (itemJson.getString("type") == "speak") ItemType.SPEAK else ItemType.LISTEN,
                                target = itemJson.getString("target"),
                                meaning = itemJson.getString("meaning"),
                                options = List(optionArray.length()) { optionArray.getString(it) }
                            )
                        )
                    }
                }
                add(
                    Lesson(
                        id = lessonJson.getString("id"),
                        title = lessonJson.getString("title"),
                        subtitle = lessonJson.getString("subtitle"),
                        items = items
                    )
                )
            }
        }
    }

    fun modelFile(relativePath: String): File = File(context.filesDir, "models/$relativePath")
}
