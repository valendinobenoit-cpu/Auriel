package com.example.data.local

import androidx.room.TypeConverter
import org.json.JSONArray

class AppDatabaseConverters {
    @TypeConverter
    fun fromStringList(value: List<String>?): String {
        val array = JSONArray()
        value?.forEach { array.put(it) }
        return array.toString()
    }

    @TypeConverter
    fun toStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val item = array.optString(i)
                    if (item.isNotEmpty()) add(item)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
