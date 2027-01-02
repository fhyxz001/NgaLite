package com.ngalite.app

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.ngalite.app.data.BaseConfig
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.ForumRepository
import com.ngalite.app.data.NgaApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class NgaApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // 把已保存的登录 Cookie 注入 OkHttp CookieJar，避免请求时丢失登录态
        NgaApi.setLoginCookies(CookieStore.get())
        // 预加载板块数据
        CoroutineScope(Dispatchers.IO).launch {
            ForumRepository.load(this@NgaApp)
        }
    }

    /** 配置 Coil 全局图片加载器：内存/磁盘缓存 + 动图解码 + 桌面 UA 与防盗链 Referer */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            // 不使用淡入：缓存命中的图片立即显示，减少感知延迟
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .okHttpClient {
                NgaApi.sharedClientBuilder()
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .addInterceptor { chain ->
                        val original = chain.request()
                        val reqBuilder = original.newBuilder()
                            .header("User-Agent", NgaApi.UA)
                        if (NgaApi.isNgaHost(original.url.host)) {
                            reqBuilder.header("Referer", "${BaseConfig.baseUrl}/")
                        }
                        chain.proceed(reqBuilder.build())
                    }
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024) // 150MB
                    .build()
            }
            .build()
    }

    companion object {
        lateinit var instance: NgaApp
            private set

        fun isInitialized(): Boolean = ::instance.isInitialized
    }
}
