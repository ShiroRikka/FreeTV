package com.github.shirorikka.takanashi.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [detailMetadata] 的行为测试：详情页元信息只展示存在且非空白的字段，
 * 顺序固定为 年份 · 分类 · 备注；缺失字段不产生占位或多余分隔符。
 */
class DetailMetadataTest {

    @Test
    fun allFieldsPresentKeepsYearCategoryRemarksOrder() {
        assertEquals(
            listOf("2024", "国产动漫", "更新至204集"),
            detailMetadata(year = "2024", category = "国产动漫", remarks = "更新至204集"),
        )
    }

    @Test
    fun missingFieldsAreOmittedWithoutGaps() {
        assertEquals(
            listOf("2024", "国产动漫"),
            detailMetadata(year = "2024", category = "国产动漫", remarks = null),
        )
        assertEquals(
            listOf("更新至204集"),
            detailMetadata(year = null, category = null, remarks = "更新至204集"),
        )
        assertEquals(
            emptyList<String>(),
            detailMetadata(year = null, category = null, remarks = null),
        )
    }

    @Test
    fun blankFieldsAreTreatedAsMissing() {
        assertEquals(
            listOf("2024"),
            detailMetadata(year = "2024", category = "  ", remarks = ""),
        )
        assertEquals(
            emptyList<String>(),
            detailMetadata(year = " ", category = "\t", remarks = "\n"),
        )
    }

    @Test
    fun fieldsAreTrimmed() {
        assertEquals(
            listOf("2024", "国产动漫", "更新至204集"),
            detailMetadata(year = " 2024 ", category = " 国产动漫", remarks = "更新至204集 "),
        )
    }
}
