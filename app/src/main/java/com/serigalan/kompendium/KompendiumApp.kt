package com.serigalan.kompendium

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.serigalan.kompendium.data.Store
import com.serigalan.kompendium.data.Wiki

open class KompendiumApp : Application(), ImageLoaderFactory {

    lateinit var store: Store
        private set

    private val wiki by lazy { createWiki() }

    /** Tests replace the network with canned Wikipedia answers. */
    protected open fun createWiki(): Wiki = Wiki()

    private val images by lazy {
        ImageLoader.Builder(this)
            .okHttpClient(wiki.client)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(64L * 1024 * 1024).build() }
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun onCreate() {
        super.onCreate()
        store = Store(
            files = filesDir,
            prefs = getSharedPreferences("kompendium", MODE_PRIVATE),
            wiki = wiki,
            clearImages = {
                images.memoryCache?.clear()
                images.diskCache?.clear()
            },
        )
    }

    override fun newImageLoader(): ImageLoader = images
}
