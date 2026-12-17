package com.lihuan.bili.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 调试日志：排查黑屏 / 加载慢 / 流量异常时，把关键链路（接口、取流、播放器状态、错误）
 * 按时间记下来，设置页可直接查看并导出分享。内存只留最近 2000 条，不写本地直到导出。
 */
object DebugLog {

    private val lines = CopyOnWriteArrayList<String>()
    private var appCtx: Context? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.CHINA)

    fun attach(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    @Synchronized
    fun log(tag: String, msg: String) {
        val line = "${timeFmt.format(Date())}  [$tag] $msg"
        lines.add(line)
        while (lines.size > 2000) lines.removeAt(0)
    }

    fun api(name: String, url: String, code: Int, ms: Long) {
        val short = runCatching {
            val u = java.net.URL(url)
            (u.host + u.path).take(64)
        }.getOrElse { url.take(40) }
        log("API", "$name  $short  code=$code  ${ms}ms")
    }

    fun player(tag: String, msg: String) = log("PLAY", "$tag  $msg")

    private fun DouyinPlayHintName(): String =
        com.lihuan.bili.ui.home.DouyinPlayHint.profile.let { if (it < 0) "未定" else "第${it + 1}套" }

    fun snapshot(): String = buildString {
        appendLine("Cheers 调试日志（最近 ${lines.size} 条）")
        appendLine("版本：${appCtx?.let { com.lihuan.bili.ui.components.appVersionName(it) } ?: "?"}")
        appendLine("网络：${appCtx?.let { if (Net.isUnmetered(it)) "Wi‑Fi/不计费" else "移动网络/计费" } ?: "未知"}")
        appendLine("登录：B站${if (Session.isLogin) "已登录" else "未登录"} / 抖音${if (DouyinSign.loggedIn()) "已登录" else "未登录"}（请求头:${DouyinPlayHintName()}）")
        appendLine("————————————————————")
        lines.forEach { appendLine(it) }
    }

    fun clear() {
        lines.clear()
    }

    /** 导出成文件，供系统分享发出来。 */
    fun exportFile(): File? = runCatching {
        val ctx = appCtx ?: return null
        val file = File(ctx.filesDir, "debug_log.txt")
        file.writeText(snapshot())
        file
    }.getOrNull()
}
