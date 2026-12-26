package org.quiedeville.vulubu.data.local

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.quiedeville.vulubu.core.api.VulubuJson

class Converters {
    @TypeConverter
    fun stringsToJson(value: List<String>): String =
        VulubuJson.encodeToString(ListSerializer(String.serializer()), value)

    @TypeConverter
    fun jsonToStrings(value: String): List<String> =
        VulubuJson.decodeFromString(ListSerializer(String.serializer()), value)

    @TypeConverter
    fun intsToJson(value: List<Int>?): String? =
        value?.let { VulubuJson.encodeToString(ListSerializer(Int.serializer()), it) }

    @TypeConverter
    fun jsonToInts(value: String?): List<Int>? =
        value?.let { VulubuJson.decodeFromString(ListSerializer(Int.serializer()), it) }
}
