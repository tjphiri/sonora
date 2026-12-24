package org.sonorahq.sonora

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.request.crossfade
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.CoverKeyer
import org.sonorahq.sonora.model.CoverMapper

class SonoraApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Core.start(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(CoverMapper)
                add(CoverKeyer)
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("covers"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}
