package com.lihuan.bili

import android.app.Application
import com.lihuan.bili.data.Cdn
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.player.PlayerHolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

class BiliApp : Application(), coil.ImageLoaderFactory {

    /** 缓存超过这个水位就自动清一次 */
    private val AUTO_CLEAN_BYTES = 500L * 1024 * 1024

    /** 全局只建一个 Coil 实例：内存缓存按 28% 堆算，磁盘缓存固定一份，列表来回滑不重复解码。 */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        // ★ 25.49.16：把 Coil 的取图也接上计数（以前它自己建 client，一字节都不进账）
        .callFactory(com.lihuan.bili.data.NetBytes.imageClient)
        .memoryCache {
            coil.memory.MemoryCache.Builder(this).maxSizePercent(0.28).build()
        }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(512L * 1024 * 1024)
                .build()
        }
        .crossfade(false)
        .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // 系统喊内存紧时先丢封面缓存，比等 OOM 再回收更稳
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            com.lihuan.bili.ui.components.CoverCache.clear()
        }
        // 退到后台顺手看一眼缓存水位，超了就在后台悄悄收掉
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            autoCleanCache()
        }
    }

    /**
     * 缓存到 500 MB 就自动清一次（只清缓存目录，不动离线下载），
     * 清完在主线程提示一句，省得用户以为封面全挂了。
     */
    private fun autoCleanCache() {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val size = runCatching { com.lihuan.bili.data.CacheCleaner.size(this@BiliApp) }
                .getOrDefault(0L)
            if (size < AUTO_CLEAN_BYTES) return@launch
            val freed = runCatching { com.lihuan.bili.data.CacheCleaner.clear(this@BiliApp) }
                .getOrDefault(0L)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching {
                    android.widget.Toast.makeText(
                        this@BiliApp,
                        "缓存超过 500 MB，已自动清理 ${com.lihuan.bili.data.CacheCleaner.format(freed)}",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        com.lihuan.bili.data.Net.attach(this)
        // ★ 25.63.109：WebView 的会话 Cookie 可能被系统回收掉，启动先把本地快照补回去
        runCatching { com.lihuan.bili.data.DouyinSign.restoreCookiesIfNeeded() }
        Session.load()
        Settings.load()
        Cdn.load()
        PlayerHolder.attach(this)
        com.lihuan.bili.data.DebugLog.attach(this)
        com.lihuan.bili.data.DouyinNet.attach(this)
        com.lihuan.bili.data.WatchStats.attach(this)
        com.lihuan.bili.data.TrafficMeter.attach(this)
        com.lihuan.bili.data.DownloadStore.init(this)
        com.lihuan.bili.data.LastWatch.load()
        // 冷启动先看一眼缓存水位
        autoCleanCache()

        // 新消息提醒：开着才排后台闹钟，App 活着时另有一条 90 秒的小轮询
        if (Settings.msgPush) {
            com.lihuan.bili.data.MsgPush.schedule(this)
            com.lihuan.bili.data.MsgPush.start(this)
        }

        // 启动时悄悄拉一次自己的昵称/头像并缓存，发评论时才能立刻带上头像
        if (Session.isLogin) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching {
                    com.lihuan.bili.data.BiliApi.nav()?.let { Session.putSelf(it.name, it.face) }
                }
            }
        }

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = buildString {
                    appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
                    appendLine(error.toString())
                    error.stackTrace.take(40).forEach { appendLine("    at $it") }
                    var cause = error.cause
                    var depth = 0
                    while (cause != null && depth < 3) {
                        appendLine("Caused by: $cause")
                        cause.stackTrace.take(16).forEach { appendLine("    at $it") }
                        cause = cause.cause
                        depth++
                    }
                }
                File(filesDir, "crash_last.txt").writeText(text)
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
