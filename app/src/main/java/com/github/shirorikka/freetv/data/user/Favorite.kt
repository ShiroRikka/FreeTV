package com.github.shirorikka.freetv.data.user

import kotlinx.serialization.KSerializer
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
 * 收藏的唯一键：播放源 api + 该源上的影片 id（issue #29）。
 * 同一部影片来自多个播放源时按各自的 api 独立区分，不合并。
 */
data class FavoriteKey(
    val sourceApi: String,
    val vodId: String,
)

/**
 * 一条影片收藏（issue #29）：唯一键为 ([sourceApi], [vodId])。
 *
 * 字段为收藏时的展示快照（标题、封面、年份、备注）与保存时间；
 * 保存时间用于收藏列表按倒序展示（最新收藏在最前）。
 *
 * @param sourceApi 播放源 api（见 `PlaySource.api`）；用于从当前播放源配置解析来源。
 * @param vodId 该播放源上的影片 id（CMS `vod_id`）。
 * @param title 收藏时的片名。
 * @param posterUrl 收藏时的封面地址；缺失为 null。
 * @param year 收藏时的年份；缺失为 null。
 * @param remarks 收藏时的备注（如“更新至10集”）；缺失为 null。
 * @param savedAtMillis 收藏保存时间（毫秒时间戳）。
 */
@Serializable
data class Favorite(
    val sourceApi: String,
    val vodId: String,
    val title: String,
    val posterUrl: String? = null,
    val year: String? = null,
    val remarks: String? = null,
    val savedAtMillis: Long = 0L,
) {
    /** 唯一键（sourceApi + vodId）。 */
    val key: FavoriteKey get() = FavoriteKey(sourceApi, vodId)

    /** 唯一键是否有效（与 [PlayRecord.hasValidKey] 共用同一规则）。 */
    val hasValidKey: Boolean get() = hasValidKey(sourceApi, vodId)
}

/**
 * 收藏列表的宽容序列化器（issue #29）：逐条解析 JSON 数组，
 * 个别损坏条目（非对象、缺必填字段、字段类型不符）只跳过该条，
 * 不让整个收藏列表或其他用户偏好一起回退；字段形状不是数组时按空列表读取。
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
