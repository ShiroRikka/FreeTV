package com.github.shirorikka.takanashi.data.user

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/**
 * 收藏的唯一键：规则标识 + 该源上的影片 id。
 * 同一部影片来自多条规则时各自独立，规则更新 API 地址不丢数据。
 */
data class FavoriteKey(
    val ruleId: String,
    val vodId: String,
)

/**
 * 一条影片收藏：唯一键为 ([ruleId], [vodId])。
 *
 * Kotlin 属性名为 ruleId；JSON 键沿用旧字段名 `ruleId` 以保持存储格式兼容。
 */
@Serializable
data class Favorite(
    @SerialName("sourceApi")
    val ruleId: String,
    val vodId: String,
    val title: String,
    val posterUrl: String? = null,
    val year: String? = null,
    val remarks: String? = null,
    val savedAtMillis: Long = 0L,
) {
    /** 唯一键（规则标识 + vodId）。 */
    val key: FavoriteKey get() = FavoriteKey(ruleId, vodId)

    /** 唯一键是否有效。 */
    val hasValidKey: Boolean get() = hasValidKey(ruleId, vodId)
}

/**
 * 收藏列表的宽容序列化器：逐条解析 JSON 数组，个别损坏条目只跳过该条。
 */
object FavoritesSerializer : KSerializer<List<Favorite>> {

    private val listSerializer = ListSerializer(Favorite.serializer())

    override val descriptor: SerialDescriptor = listSerializer.descriptor

    override fun serialize(encoder: Encoder, value: List<Favorite>) {
        listSerializer.serialize(encoder, value)
    }

    override fun deserialize(decoder: Decoder): List<Favorite> {
        val input = decoder as? JsonDecoder ?: return listSerializer.deserialize(decoder)
        val element = input.decodeJsonElement()
        if (element !is JsonArray) return emptyList()
        return element.mapNotNull { entry ->
            try {
                input.json.decodeFromJsonElement(Favorite.serializer(), entry)
            } catch (cause: SerializationException) {
                null
            } catch (cause: IllegalArgumentException) {
                null
            }
        }
    }
}
