package com.github.shirorikka.freetv.ui.player

/**
 * 进入播放页时随线路/集一起传入的影片元信息（issue #34）。
 *
 * 用于播放记录的保存与续播查找：唯一键为（[sourceApi], [vodId]），
 * 其余字段只是随记录保存的快照，便于后续"播放记录/历史"展示，不参与续播判定。
 *
 * @param sourceApi 播放源 `api`；为空白时无法定位记录（不读不写播放记录）。
 * @param vodId 该播放源上的影片 id；为空白时同上。
 * @param title 片名。
 * @param posterUrl 封面地址；无封面为 null。
 * @param year 上映年份；缺失为 null。
 * @param remarks 备注（如"更新至204集"）；缺失为 null。
 */
data class PlaybackMovieInfo(
    val sourceApi: String,
    val vodId: String,
    val title: String = "",
    val posterUrl: String? = null,
    val year: String? = null,
    val remarks: String? = null,
) {
    /**
     * 规范化后的元信息：播放源 api 与影片 id 去除首尾空白；
     * 任一为空白则返回 null（没有有效唯一键，不能读写播放记录）。
     */
    fun normalizedOrNull(): PlaybackMovieInfo? {
        val api = sourceApi.trim()
        val id = vodId.trim()
        if (api.isEmpty() || id.isEmpty()) return null
        return copy(sourceApi = api, vodId = id)
    }
}
