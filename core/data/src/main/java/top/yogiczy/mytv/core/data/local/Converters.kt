package top.yogiczy.mytv.core.data.local

import androidx.room.TypeConverter

/**
 * Room type converters for Set<String> and Map<String, String>.
 * Uses newline-encoding for sets and key=value/newline encoding for maps
 * to stay pure and small without pulling in a JSON serializer dependency.
 */
class Converters {

    @TypeConverter
    fun fromStringSet(value: Set<String>): String =
        value.joinToString("\n")

    @TypeConverter
    fun toStringSet(value: String): Set<String> =
        if (value.isBlank()) emptySet()
        else value.lineSequence().filter { it.isNotBlank() }.toSet()

    @TypeConverter
    fun fromStringMap(value: Map<String, String>): String =
        value.entries.joinToString("\n") { "${it.key}=${it.value}" }

    @TypeConverter
    fun toStringMap(value: String): Map<String, String> =
        if (value.isBlank()) emptyMap()
        else value.lineSequence()
            .filter { it.isNotBlank() }
            .associate {
                val idx = it.indexOf('=')
                if (idx < 0) it to ""
                else it.substring(0, idx) to it.substring(idx + 1)
            }
}
