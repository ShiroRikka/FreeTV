package com.github.shirorikka.takanashi.data.source

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CmsUrls] 的纯函数规格测试：普通 api、自带查询串、尾部 `/`、`?url=` 打包代理
 * 与关键词编码的预期值均由采集站协议实测（issue #9）独立推导。
 */
class CmsUrlsTest {

    private val api = "https://api.ffzyapi.com/api.php/provide/vod"

    @Test
    fun ordinaryApiWithoutQueryGetsQuestionMarkSeparator() {
        assertEquals(
            "$api?ac=videolist&wd=x&pg=1",
            CmsUrls.build(api, "ac=videolist&wd=x&pg=1"),
        )
    }

    @Test
    fun ordinaryApiWithExistingQueryGetsAmpersandSeparator() {
        val withQuery = "$api?token=abc"
        assertEquals(
            "$withQuery&ac=videolist&wd=x&pg=1",
            CmsUrls.build(withQuery, "ac=videolist&wd=x&pg=1"),
        )
    }

    @Test
    fun trailingSlashOnApiPathDoesNotDoubleQuestionMark() {
        assertEquals(
            "$api/?ac=videolist&wd=x&pg=1",
            CmsUrls.build("$api/", "ac=videolist&wd=x&pg=1"),
        )
        assertEquals(
            "$api/?token=abc&ac=videolist",
            CmsUrls.build("$api/?token=abc", "ac=videolist"),
        )
        // api 已经以 `?` 结尾（空查询串）时不再多插一个 `?`/`&`
        assertEquals(
            "$api?ac=videolist",
            CmsUrls.build("$api?", "ac=videolist"),
        )
    }

    @Test
    fun packagedUrlMergesParamsIntoInnerTargetThenPercentEncodesWholeInnerUrl() {
        val packaged = "https://pz.v88.qzz.io/?url=https://api.apibdzy.com/api.php/provide/vod"
        // 内层：https://api.apibdzy.com/api.php/provide/vod?ac=videolist&wd=%E5%87%A1%E4%BA%BA&pg=1
        // 再整体按 RFC 3986 百分号编码为 url 查询值
        val expected =
            "https://pz.v88.qzz.io/?url=" +
                "https%3A%2F%2Fapi.apibdzy.com%2Fapi.php%2Fprovide%2Fvod" +
                "%3Fac%3Dvideolist%26wd%3D%25E5%2587%25A1%25E4%25BA%25BA%26pg%3D1"

        val actual = CmsUrls.build(packaged, "ac=videolist&wd=%E5%87%A1%E4%BA%BA&pg=1")

        assertEquals(expected, actual)
    }

    @Test
    fun packagedUrlDecodesEncodedInnerTargetWithQueryAndAppendsWithAmpersand() {
        // 内层已自带查询串，且作为 url= 值已被编码过
        val packaged = "https://pz.example/?url=https%3A%2F%2Fapi.example%2Fvod%3Ffrom%3Dabc"
        // 合并后内层：https://api.example/vod?from=abc&ac=videolist&wd=x
        val expected =
            "https://pz.example/?url=" +
                "https%3A%2F%2Fapi.example%2Fvod%3Ffrom%3Dabc%26ac%3Dvideolist%26wd%3Dx"

        assertEquals(expected, CmsUrls.build(packaged, "ac=videolist&wd=x"))
    }

    @Test
    fun packagedUrlWithTrailingSlashInnerGetsQuestionMarkInsideEncoding() {
        val packaged = "https://pz.example/?url=https://api.example/vod/"
        // 内层：https://api.example/vod/?ac=videolist
        val expected =
            "https://pz.example/?url=" +
                "https%3A%2F%2Fapi.example%2Fvod%2F%3Fac%3Dvideolist"

        assertEquals(expected, CmsUrls.build(packaged, "ac=videolist"))
    }

    @Test
    fun searchUsesVideolistContractWithEncodedKeywordAndPgOne() {
        assertEquals(
            "$api?ac=videolist&wd=%E5%87%A1%E4%BA%BA&pg=1",
            CmsUrls.search(api, "凡人"),
        )
        assertEquals(
            "$api?ac=videolist&wd=%E5%87%A1%E4%BA%BA%20%E4%BF%AE%E4%BB%99&pg=1",
            CmsUrls.search(api, "凡人 修仙"),
        )
        assertEquals(
            "$api?ac=videolist&wd=a%26b%23c%2B%25&pg=1",
            CmsUrls.search(api, "a&b#c+%"),
        )
    }

    @Test
    fun searchOnPackagedSourceEncodesInnerTargetIncludingKeywordValue() {
        val packaged = "https://pz.v88.qzz.io/?url=https://lovedan.net/api.php/provide/vod"
        // 内层：https://lovedan.net/api.php/provide/vod?ac=videolist&wd=%E5%87%A1%E4%BA%BA&pg=1
        val expected =
            "https://pz.v88.qzz.io/?url=" +
                "https%3A%2F%2Flovedan.net%2Fapi.php%2Fprovide%2Fvod" +
                "%3Fac%3Dvideolist%26wd%3D%25E5%2587%25A1%25E4%25BA%25BA%26pg%3D1"

        assertEquals(expected, CmsUrls.search(packaged, "凡人"))
    }

    @Test
    fun legacySearchUsesBareWdContractIncludingOnPackagedSource() {
        assertEquals(
            "$api?wd=%E5%87%A1%E4%BA%BA",
            CmsUrls.legacySearch(api, "凡人"),
        )
        val packaged = "https://pz.v88.qzz.io/?url=https://lovedan.net/api.php/provide/vod"
        val expected =
            "https://pz.v88.qzz.io/?url=" +
                "https%3A%2F%2Flovedan.net%2Fapi.php%2Fprovide%2Fvod" +
                "%3Fwd%3D%25E5%2587%25A1%25E4%25BA%25BA"
        assertEquals(expected, CmsUrls.legacySearch(packaged, "凡人"))
    }
}
