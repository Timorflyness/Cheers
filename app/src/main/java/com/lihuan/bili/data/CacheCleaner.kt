package com.lihuan.bili.data

import android.content.Context
import coil.imageLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设置里的「清除缓存」：封面的磁盘缓存、播放过的片段、临时文件。
 * 只动缓存目录，不碰登录态、设置、下载好的视频和调试日志。
 */
object CacheCleaner {

    private fun dirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { total += dirSize(it) }
        return total
    }

    /** 缓存总大小（字节）。走 IO，调用方自己放协程里 */
    suspend fun size(context: Context): Long = withContext(Dispatchers.IO) {
        runCatching { dirSize(context.cacheDir) }.getOrDefault(0L)
    }

    fun format(bytes: Long): String = when {
        bytes <= 0L -> "0 MB"
        bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        bytes < 1024L * 1024L * 1024L -> String.format("%.1f MB", bytes / 1048576.0)
        else -> String.format("%.2f GB", bytes / 1073741824.0)
    }

    /** 清掉缓存，返回释放的字节数 */
    suspend fun clear(context: Context): Long = withContext(Dispatchers.IO) {
        val before = runCatching { dirSize(context.cacheDir) }.getOrDefault(0L)

        // 封面：内存 + 磁盘都清，磁盘必须走 Coil 自己的 clear，直接删目录会把它的日志搞坏
        runCatching { context.imageLoader.memoryCache?.clear() }
        runCatching { context.imageLoader.diskCache?.clear() }

        // 接口的磁盘缓存（OkHttp）也交给它自己清，顺带把内存里的只读缓存一起丢
        runCatching { Net.client.cache?.evictAll() }
        HttpCache.clear()

        // 缓存目录里剩下的杂物（更新包、临时抽帧、分享用的临时文件）。
        // image_cache 已经由 Coil 处理过，这里跳过，免得留下一个空壳目录让 Coil 找不到索引
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name == "image_cache") return@forEach
            runCatching { child.deleteRecursively() }
        }

        val after = runCatching { dirSize(context.cacheDir) }.getOrDefault(0L)
        (before - after).coerceAtLeast(0L)
    }
}
