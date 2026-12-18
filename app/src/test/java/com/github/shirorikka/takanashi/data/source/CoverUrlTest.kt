package com.github.shirorikka.takanashi.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [CoverUrl.normalize] 的纯函数测试：把 CMS 的 `vod_pic` 规整为可加载的绝对
 * http(s) 地址，非法/空白输入转 null（UI 据此显示占位图）。
 *
 * 规则来自采集站封面实测（issue #9）：真实封面全部是绝对 https；防御性兼容
 * 协议相对 `//host/…`（按 https 补全）与相对路径（相对源 api 的 origin）。
 */
class CoverUrlTest {

    private val api = "https://api.example.com/api.php/provide/vod"

    @Test
    fun absoluteHttpsCoverIsKeptAsIsIncludingDoubleSlashPath() {
        // 真实样本：lovedan 封面路径带双斜杠，服务端接受，只需 trim 不改写
        assertEquals(
            "https://ddmf.net//upload/vod/20211002-12/a.jpg",
            CoverUrl.normalize("  https://ddmf.net//upload/vod/20211002-12/a.jpg  ", api),
        )
    }

    @Test
    fun absoluteHttpCoverIsKept() {
        assertEquals(
            "http://pic.example.com/cover.jpg",
            CoverUrl.normalize("http://pic.example.com/cover.jpg", api),
        )
    }

    @Test
    fun protocolRelativeCoverIsCompletedWithHttps() {
        assertEquals(
            "https://img.example.com/upload/a.jpg",
            CoverUrl.normalize("//img.example.com/upload/a.jpg", api),
        )
    }

    @Test
    fun rootRelativeCoverResolvesAgainstSourceApiOrigin() {
        assertEquals(
            "https://api.example.com/upload/vod/a.jpg",
            CoverUrl.normalize("/upload/vod/a.jpg", api),
        )
    }

    @Test
    fun relativePathResolvesAgainstSourceApiOrigin() {
        assertEquals(
            "https://api.example.com/upload/vod/a.jpg",
            CoverUrl.normalize("upload/vod/a.jpg", api),
        )
    }

    @Test
    fun relativeCoverKeepsApiPortAndScheme() {
        assertEquals(
            "http://127.0.0.1:8080/upload/a.jpg",
            CoverUrl.normalize("/upload/a.jpg", "http://127.0.0.1:8080/api.php/provide/vod"),
        )
    }

    @Test
    fun blankOrMissingCoverBecomesNull() {
        assertNull(CoverUrl.normalize(null, api))
        assertNull(CoverUrl.normalize("", api))
        assertNull(CoverUrl.normalize("   \t ", api))
    }

    @Test
    fun nonHttpSchemesAreIllegal() {
        assertNull(CoverUrl.normalize("javascript:alert(1)", api))
        assertNull(CoverUrl.normalize("ftp://img.example.com/a.jpg", api))
        assertNull(CoverUrl.normalize("data:image/png;base64,AAAA", api))
    }

    @Test
    fun malformedAbsoluteUrlsAreIllegal() {
        assertNull(CoverUrl.normalize("https://bad host/a.jpg", api))
        assertNull(CoverUrl.normalize("https://", api))
        assertNull(CoverUrl.normalize("//", api))
    }

    @Test
    fun relativeCoverWithoutUsableApiOriginBecomesNull() {
        assertNull(CoverUrl.normalize("/upload/a.jpg", ""))
        assertNull(CoverUrl.normalize("/upload/a.jpg", "not a url"))
        assertNull(CoverUrl.normalize("/upload/a.jpg", "ftp://api.example.com/vod"))
    }

    @Test
    fun absoluteHttpAndHttpsUrlsAreKeptTrimmedAndVerbatim() {
        val api = "https://a.example/api.php/provide/vod"
        assertEquals("https://pic.example/a.jpg", CoverUrl.normalize("https://pic.example/a.jpg", api))
        assertEquals("http://pic.example/a.jpg", CoverUrl.normalize("http://pic.example/a.jpg", api))
        assertEquals(
            "https://ddmf.net//upload/vod/20211002/a.jpg",
            CoverUrl.normalize("https://ddmf.net//upload/vod/20211002/a.jpg", api),
        )
        assertEquals(
            "https://pic.example/a.jpg",
            CoverUrl.normalize("  https://pic.example/a.jpg  ", api),
        )
    }

    @Test
    fun protocolRelativeUrlGetsHttpsSchemeAfterTrim() {
        val api = "https://a.example/api.php/provide/vod"
        assertEquals("https://img.example/cover.jpg", CoverUrl.normalize("//img.example/cover.jpg", api))
        assertEquals("https://img.example/cover.jpg", CoverUrl.normalize(" //img.example/cover.jpg ", api))
    }

    @Test
    fun relativePathsResolveAgainstSourceApiOriginIncludingPortAndQuery() {
        val api = "https://a.example/api.php/provide/vod"
        assertEquals("https://a.example/upload/cover.jpg", CoverUrl.normalize("/upload/cover.jpg", api))
        assertEquals("https://a.example/upload/cover.jpg", CoverUrl.normalize("upload/cover.jpg", api))
        assertEquals(
            "https://a.example:8443/upload/cover.jpg",
            CoverUrl.normalize("/upload/cover.jpg", "https://a.example:8443/api.php/provide/vod?key=x"),
        )
        assertEquals(
            "http://a.example/t/cover.jpg",
            CoverUrl.normalize("t/cover.jpg", "http://a.example/api.php/provide/vod/"),
        )
    }

    @Test
    fun blankNullAndDirtyValuesBecomeNull() {
        val api = "https://a.example/api.php/provide/vod"
        assertNull(CoverUrl.normalize(null, api))
        assertNull(CoverUrl.normalize("", api))
        assertNull(CoverUrl.normalize("   ", api))
        assertNull(CoverUrl.normalize("javascript:alert(1)", api))
        assertNull(CoverUrl.normalize("data:image/png;base64,AAAA", api))
        assertNull(CoverUrl.normalize("ftp://pic.example/a.jpg", api))
        assertNull(CoverUrl.normalize("http://", api))
        assertNull(CoverUrl.normalize("https:///no-host.jpg", api))
        assertNull(CoverUrl.normalize("//", api))
        assertNull(CoverUrl.normalize("not a url", api))
        assertNull(CoverUrl.normalize("https://pic.example/a b.jpg", api))
    }

    @Test
    fun relativePathWithUnusableApiOriginBecomesNull() {
        assertNull(CoverUrl.normalize("/upload/cover.jpg", ""))
        assertNull(CoverUrl.normalize("/upload/cover.jpg", "a.example/api.php"))
        assertNull(CoverUrl.normalize("upload/cover.jpg", "ftp://a.example/api.php"))
    }
}
