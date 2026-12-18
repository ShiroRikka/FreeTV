package com.github.shirorikka.takanashi

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.github.shirorikka.takanashi.data.source.ImageHeadersInterceptor
import okhttp3.OkHttpClient

/**
 * 应用入口：配置进程级 Coil [ImageLoader]，让所有封面图片请求统一携带
 * 浏览器 UA，并对豆瓣图床附加 Referer（见 [ImageHeadersInterceptor]）。
 */
class TakanashiApplication : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor(ImageHeadersInterceptor())
                    .build()
            }
            .build()
}
