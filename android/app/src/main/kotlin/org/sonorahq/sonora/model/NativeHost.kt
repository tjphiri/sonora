package org.sonorahq.sonora.model

import android.content.Context

/**
 * Hands the core the app's folders and context. Its name and package are part of the core's
 * library, so neither can change.
 */
object NativeHost {
    init {
        System.loadLibrary("sonora_core")
    }

    /** Has to run once, before the core starts. */
    @JvmStatic
    external fun attach(context: Context, files: String, caches: String)
}
