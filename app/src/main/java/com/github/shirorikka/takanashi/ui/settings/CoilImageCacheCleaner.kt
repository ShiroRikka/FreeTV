package com.github.shirorikka.takanashi.ui.settings

import coil.ImageLoader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [ImageCacheCleaner] 的生产实现：在 IO 线程清理 Coil 的内存缓存与磁盘缓存。 */
class CoilImageCacheCleaner(
    private val imageLoader: ImageLoader,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ImageCacheCleaner {

    override suspend fun clear() {
        withContext(ioDispatcher) {
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
    }
}
