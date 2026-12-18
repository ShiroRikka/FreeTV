package com.github.shirorikka.takanashi.ui.favorites

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.MovieDetail
import com.github.shirorikka.takanashi.data.search.AggregatedMovie
import com.github.shirorikka.takanashi.data.search.AggregatedSource
import com.github.shirorikka.takanashi.data.search.SearchMovie
import com.github.shirorikka.takanashi.data.user.Favorite
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏字段映射（issue #29）：聚合搜索卡片按“当前打开条目”（默认源或过滤源）生成收藏键，
 * 与点击卡片进入详情的主源一致；详情页按当前选中源生成收藏键，
 * 因此卡片与详情共用同一 [FavoritesController] 时收藏状态实时同步，同片多源各自独立；
 * 收藏 Tab 按源 api 解析来源，来源缺失返回 null（UI 据此温和提示）。
 */
class FavoriteMappingTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun card() = AggregatedMovie(
        key = "测试影片\u00002024",
        title = "测试影片",
        posterUrl = "https://img.example/a.jpg",
        year = "2024",
        remarks = "更新至10集",
        episodeCount = 30,
        sources = listOf(
            AggregatedSource(
                source = sourceA,
                movie = SearchMovie(
                    title = "测试影片",
                    posterUrl = "https://img.example/a.jpg",
                    vodId = "a100",
                    year = "2024",
                    remarks = "更新至10集",
                    episodeCount = 10,
                ),
            ),
            AggregatedSource(
                source = sourceB,
                movie = SearchMovie(
                    title = "测试影片",
                    posterUrl = "https://img.example/b.jpg",
                    vodId = "b200",
                    year = "2024",
                    remarks = "更新至30集",
                    episodeCount = 30,
                ),
            ),
        ),
    )

    private fun detail(
        title: String = "测试影片",
        posterUrl: String? = "https://img.example/a.jpg",
        year: String? = "2024",
        remarks: String? = "更新至10集",
    ) = MovieDetail(
        title = title,
        posterUrl = posterUrl,
        synopsis = null,
        lines = emptyList(),
        year = year,
        remarks = remarks,
    )

    @Test
    fun searchCardFavoriteMatchesTheDefaultEntryOpenedByClickingTheCard() {
        val target = card().openTarget()
        val favorite = favoriteForOpenEntry(target.entry)

        assertEquals(target.entry.source.api, favorite.ruleId)
        assertEquals(target.entry.movie.vodId, favorite.vodId)
        assertEquals("测试影片", favorite.title)
        assertEquals("https://img.example/b.jpg", favorite.posterUrl)
        assertEquals("2024", favorite.year)
        assertEquals("更新至30集", favorite.remarks)
        assertEquals(sourceB.api, favorite.ruleId)
        assertEquals("b200", favorite.vodId)
    }

    @Test
    fun sourceFilteredCardFavoriteMatchesTheFilteredEntryOpenedByClickingTheCard() {
        val target = card().openTarget(sourceA)
        val favorite = favoriteForOpenEntry(target.entry)

        assertEquals(sourceA.api, favorite.ruleId)
        assertEquals("a100", favorite.vodId)
        assertEquals("https://img.example/a.jpg", favorite.posterUrl)
        assertEquals("更新至10集", favorite.remarks)
    }

    @Test
    fun cardAndDetailFavoriteKeysAgreeAndToggleFromEitherSideSyncsSharedController() = runTest {
        val controller = FavoritesController(
            userDataStore = InMemoryUserDataStore(),
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            clock = { 1_234L },
        )
        controller.start()
        val target = card().openTarget(sourceA)
        val cardFavorite = favoriteForOpenEntry(target.entry)
        val detailFavorite = favoriteForDetail(sourceA, target.entry.movie.vodId, detail())

        assertEquals(cardFavorite.key, detailFavorite.key)

        // 搜索卡片点收藏 → 详情页同一源显示已收藏
        controller.toggleFavorite(cardFavorite)
        assertTrue(controller.isFavorite(detailFavorite.ruleId, detailFavorite.vodId))
        assertEquals(cardFavorite.key, controller.favorites.value.single().key)

        // 详情页点取消 → 搜索卡片状态立即同步为未收藏
        controller.toggleFavorite(detailFavorite)
        assertFalse(controller.isFavorite(cardFavorite.ruleId, cardFavorite.vodId))
        assertTrue(controller.favorites.value.isEmpty())

        // 详情页切到候选源后收藏：两个源各自独立，不合并
        controller.toggleFavorite(detailFavorite)
        controller.toggleFavorite(favoriteForDetail(sourceB, "b200", detail(posterUrl = "https://img.example/b.jpg")))
        assertTrue(controller.isFavorite(sourceA.api, "a100"))
        assertTrue(controller.isFavorite(sourceB.api, "b200"))
        assertEquals(2, controller.favorites.value.size)

        // 移除其中一个源的收藏不影响另一个
        controller.removeFavorite(sourceA.api, "a100")
        assertFalse(controller.isFavorite(sourceA.api, "a100"))
        assertTrue(controller.isFavorite(sourceB.api, "b200"))
        assertEquals("b200", controller.favorites.value.single().vodId)
    }

    @Test
    fun favoriteForDetailUsesSelectedSourceAndDetailSnapshotFields() {
        val favorite = favoriteForDetail(
            source = sourceB,
            vodId = "b200",
            detail = detail(
                title = "源B详情片名",
                posterUrl = null,
                year = "2023",
                remarks = "全 30 集",
            ),
        )

        assertEquals(sourceB.api, favorite.ruleId)
        assertEquals("b200", favorite.vodId)
        assertEquals("源B详情片名", favorite.title)
        assertNull(favorite.posterUrl)
        assertEquals("2023", favorite.year)
        assertEquals("全 30 集", favorite.remarks)
    }

    @Test
    fun resolveFavoriteSourceFindsSourceByApiAndReturnsNullWhenMissing() {
        val favorite = Favorite(ruleId = sourceA.api, vodId = "a100", title = "测试影片")

        assertSame(sourceA, resolveFavoriteSource(listOf(sourceB, sourceA), favorite))
        assertNull(resolveFavoriteSource(listOf(sourceB), favorite))
        assertNull(resolveFavoriteSource(emptyList(), favorite))
    }
}
