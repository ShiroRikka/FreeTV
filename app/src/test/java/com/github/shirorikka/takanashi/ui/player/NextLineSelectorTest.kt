package com.github.shirorikka.takanashi.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [PlayerLogic.nextLineIndex] 的行为测试："重试并切换线路"按钮的目标线路选择逻辑。
 *
 * 规则（票 #5 验收标准）：某条线路播放失败后点击"重试并切换线路"，
 * 从失败线路的**下一条**开始找未失败的线路（循环回绕）；全部线路都已
 * 失败时返回 null，UI 据此显示"全部线路失败"的明确提示，用户不会被困
 * 在错误页。
 */
class NextLineSelectorTest {

    @Test
    fun movesToNextLineAfterFailure() {
        // 3 条线路，第 0 条失败 → 重试目标为第 1 条
        assertEquals(1, PlayerLogic.nextLineIndex(lineCount = 3, current = 0, failed = setOf(0)))
    }

    @Test
    fun skipsAlreadyFailedLines() {
        // 第 0、1 条都失败，当前在第 1 条 → 跳过它们，目标为第 2 条
        assertEquals(2, PlayerLogic.nextLineIndex(lineCount = 3, current = 1, failed = setOf(0, 1)))
    }

    @Test
    fun wrapsAroundToFirstUnfailedLine() {
        // 第 2 条（最后一条）失败 → 回绕到第 0 条
        assertEquals(0, PlayerLogic.nextLineIndex(lineCount = 3, current = 2, failed = setOf(2)))
        // 第 0、2 条失败，当前在第 2 条 → 回绕后唯一未失败的是第 1 条
        assertEquals(1, PlayerLogic.nextLineIndex(lineCount = 3, current = 2, failed = setOf(0, 2)))
        // 第 0、1 条失败，当前在第 0 条 → 顺序扫描直接到第 2 条
        assertEquals(2, PlayerLogic.nextLineIndex(lineCount = 3, current = 0, failed = setOf(0, 1)))
    }

    @Test
    fun returnsNullWhenEveryLineHasFailed() {
        // 全部线路失败 → null：UI 显示明确失败提示而非继续错误页
        assertNull(PlayerLogic.nextLineIndex(lineCount = 2, current = 0, failed = setOf(0, 1)))
        assertNull(PlayerLogic.nextLineIndex(lineCount = 3, current = 1, failed = setOf(0, 1, 2)))
    }

    @Test
    fun singleLineFailureMeansAllLinesFailed() {
        // 只有一条线路：它失败即"全部线路失败"
        assertNull(PlayerLogic.nextLineIndex(lineCount = 1, current = 0, failed = setOf(0)))
    }

    @Test
    fun invalidInputsReturnNull() {
        // 线路数为 0 / 负数：无从重试
        assertNull(PlayerLogic.nextLineIndex(lineCount = 0, current = 0, failed = emptySet()))
        assertNull(PlayerLogic.nextLineIndex(lineCount = -1, current = 0, failed = emptySet()))
    }

    @Test
    fun failedIndexesOutsideRangeAreIgnored() {
        // 脏数据：failed 含越界索引不应导致越界或死循环
        assertEquals(1, PlayerLogic.nextLineIndex(lineCount = 3, current = 0, failed = setOf(0, 7, -2)))
    }
}