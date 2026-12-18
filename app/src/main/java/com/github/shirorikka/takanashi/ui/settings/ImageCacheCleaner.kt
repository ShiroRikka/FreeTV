package com.github.shirorikka.takanashi.ui.settings

/** 图片缓存清理边界：生产实现清理 Coil 的内存与磁盘缓存，测试可注入替身。 */
fun interface ImageCacheCleaner {
    suspend fun clear()
}
