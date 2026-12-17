package com.github.shirorikka.freetv.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [PosterUrls.normalize] 的纯函数规格测试：封面规整规则来自采集站协议实测
 * （issue #9 第 4 节）。详情与搜索须采用同一套规则。
 */
class PosterUrlsTest {

    private val api = "https://a.example/api.php/provide/vod"

    @Test
    fun absoluteHttpAndHttpsUrlsAreKeptTrimmedAndVerbatim() {
        assertEquals("https://pic.example/a.jpg", PosterUrls.normalize("https://pic.example/a.jpg", api))
        assertEquals("http://pic.example/a.jpg", PosterUrls.normalize("http://pic.example/a.jpg", api))
        // 实测 ddmf.net 的封面路径带双斜杠，原样可用，不要改写
        assertEquals(
            "https://ddmf.net//upload/vod/20211002/a.jpg",
            PosterUrls.normalize("https://ddmf.net//upload/vod/20211002/a.jpg", api),
        )
        assertEquals(
            "https://pic.example/a.jpg",
            PosterUrls.normalize("  https://pic.example/a.jpg  ", api),
        )
    }

    @Test
    fun protocolRelativeUrlGetsHttpsScheme() {
        assertEquals(
            "https://img.example/cover.jpg",
            PosterUrls.normalize("//img.example/cover.jpg", api),
        )
        assertEquals("https://img.example/cover.jpg", PosterUrls.normalize(" //img.example/cover.jpg ", api))
    }

    @Test
    fun relativePathsResolveAgainstSourceApiOrigin() {
        assertEquals(
            "https://a.example/upload/cover.jpg",
            PosterUrls.normalize("/upload/cover.jpg", api),
        )
        assertEquals(
            "https://a.example/upload/cover.jpg",
            PosterUrls.normalize("upload/cover.jpg", api),
        )
        // api 自带端口/查询串/路径时只取 scheme://host[:port]
        assertEquals(
            "https://a.example:8443/upload/cover.jpg",
            PosterUrls.normalize("/upload/cover.jpg", "https://a.example:8443/api.php/provide/vod?key=x"),
        )
        assertEquals(
            "http://a.example/t/cover.jpg",
            PosterUrls.normalize("t/cover.jpg", "http://a.example/api.php/provide/vod/"),
        )
    }

    @Test
    fun blankNullAndDirtyValuesBecomeNull() {
        assertNull(PosterUrls.normalize(null, api))
        assertNull(PosterUrls.normalize("", api))
        assertNull(PosterUrls.normalize("   ", api))
        assertNull(PosterUrls.normalize("javascript:alert(1)", api))
        assertNull(PosterUrls.normalize("data:image/png;base64,AAAA", api))
        assertNull(PosterUrls.normalize("ftp://pic.example/a.jpg", api))
        assertNull(PosterUrls.normalize("http://", api))
        assertNull(PosterUrls.normalize("https:///no-host.jpg", api))
        assertNull(PosterUrls.normalize("//", api))
        assertNull(PosterUrls.normalize("not a url", api))
        assertNull(PosterUrls.normalize("https://pic.example/a b.jpg", api))
    }

    @Test
    fun relativePathWithoutUsableApiOriginBecomesNull() {
        assertNull(PosterUrls.normalize("/upload/cover.jpg", ""))
        assertNull(PosterUrls.normalize("/upload/cover.jpg", "a.example/api.php"))
        assertNull(PosterUrls.normalize("upload/cover.jpg", "ftp://a.example/api.php"))
    }
}
