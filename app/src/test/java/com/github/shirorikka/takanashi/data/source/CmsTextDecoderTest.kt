package com.github.shirorikka.takanashi.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.Charset

class CmsTextDecoderTest {

    @Test
    fun decodesUtf8AndTrimsAndStripsBom() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "  你好 {\"a\":1}  ".toByteArray(Charsets.UTF_8)
        assertEquals("你好 {\"a\":1}", CmsTextDecoder.decode(bytes, "application/json"))
    }

    @Test
    fun decodesGbkBytesWhenCharsetProvided() {
        val gbk = Charset.forName("GBK")
        val bytes = "{\"vod_name\":\"庆余年\"}".toByteArray(gbk)
        assertEquals("{\"vod_name\":\"庆余年\"}", CmsTextDecoder.decode(bytes, "application/json; charset=GBK"))
        assertEquals("{\"vod_name\":\"庆余年\"}", CmsTextDecoder.decode(bytes, "text/html; charset=\"gbk\""))
    }

    @Test
    fun fallsBackToGb18030WhenUtf8IsInvalid() {
        val bytes = "{\"vod_name\":\"庆余年\"}".toByteArray(Charset.forName("GBK"))
        assertEquals("{\"vod_name\":\"庆余年\"}", CmsTextDecoder.decode(bytes, contentType = null))
    }

    @Test
    fun validUtf8TakesPriorityOverGbFallback() {
        assertEquals("正常中文", CmsTextDecoder.decode("正常中文".toByteArray(Charsets.UTF_8), null))
    }

    @Test
    fun unknownCharsetFallsBackToStrictUtf8ThenGb18030() {
        assertNull(CmsTextDecoder.charsetFromContentType("application/json; charset=no-such-charset"))
        assertEquals(
            "{\"vod_name\":\"庆余年\"}",
            CmsTextDecoder.decode(
                "{\"vod_name\":\"庆余年\"}".toByteArray(Charsets.UTF_8),
                "application/json; charset=bogus",
            ),
        )
    }
}
