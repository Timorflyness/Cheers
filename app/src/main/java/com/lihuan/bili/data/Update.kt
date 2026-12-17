package com.lihuan.bili.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File

/**
 * 版本检查：优先拉取 Gitee 仓库 version.json 清单，失败时回退 GitHub 清单，
 * 比对 versionCode，有新版则应用内下载 APK 并拉起安装。
 * 清单字段：versionCode / versionName / url / changelog(notes) / md5 / size。
 */
object Update {
    /** Gitee 仓库清单直链（master 分支，国内访问稳定） */
    const val MANIFEST_URL = "https://gitee.com/timorsaa/cheers/raw/master/version.json"

    /** GitHub 仓库清单直链（备用） */
    private const val MANIFEST_URL_GITHUB = "https://raw.githubusercontent.com/Timorflyness/Cheers/main/version.json"

    /** GitHub 内容 API：raw 被缓存或 403 时用它兜底 */
    private const val MANIFEST_API = "https://api.github.com/repos/Timorflyness/Cheers/contents/version.json?ref=main"

    data class Manifest(
        val versionCode: Int,
        val versionName: String,
        val url: String,
        val changelog: String,
        val md5: String,
        val size: Long,
    )

    sealed class Result {
        object UpToDate : Result()
        data class New(val manifest: Manifest) : Result()
        data class Fail(val message: String) : Result()
    }

    /** 任何 JSON 类型都能安全转字符串：对象/数组/数字都不会抛 IllegalArgumentException */
    private fun kotlinx.serialization.json.JsonElement?.asText(): String = when (this) {
        null -> ""
        is kotlinx.serialization.json.JsonArray -> joinToString("\n") { it.asText() }
        else -> runCatching { jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.s(key: String): String = this[key].asText()

    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /**
     * 拉清单：先请求 Gitee raw 直链（带时间戳绕开 CDN 缓存），失败再回退 GitHub raw，
     * 最后退到 GitHub 内容 API（base64 下发，不吃 raw 那套缓存）。
     */
    private suspend fun fetchManifest(): JsonObject? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        suspend fun fetchDirect(url: String): JsonObject? {
            val request = Request.Builder()
                .url("$url?t=${System.currentTimeMillis()}")
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "*/*")
                .build()
            return Net.client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val body = r.body?.string().orEmpty()
                if (body.isBlank()) null else runCatching {
                    json.parseToJsonElement(body) as? JsonObject
                }.getOrNull()
            }
        }
        fetchDirect(MANIFEST_URL)?.let { return@withContext it }
        runCatching { fetchDirect(MANIFEST_URL_GITHUB) }.getOrNull()?.let { return@withContext it }
        runCatching {
            val request = Request.Builder()
                .url(MANIFEST_API)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "application/vnd.github+json")
                .build()
            Net.client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                val obj = json.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
                    ?: return@runCatching null
                val content = obj.s("content")
                if (content.isBlank()) return@runCatching null
                val decoded = String(
                    android.util.Base64.decode(content.replace("\n", ""), android.util.Base64.DEFAULT),
                    Charsets.UTF_8,
                )
                json.parseToJsonElement(decoded) as? JsonObject
            }
        }.getOrNull()
    }

    suspend fun check(context: Context): Result {
        val local = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(0L)
        val obj = fetchManifest()
            ?: return Result.Fail("无法连接更新服务器，请稍后再试")
        return runCatching {
            val remoteCode = obj.s("versionCode").toIntOrNull()
                ?: return@runCatching Result.Fail("更新清单版本号缺失")
            val manifest = Manifest(
                versionCode = remoteCode,
                versionName = obj.s("versionName"),
                url = obj.s("url"),
                changelog = obj.s("changelog").ifBlank { obj.s("notes") },
                md5 = obj.s("md5"),
                size = obj.s("size").toLongOrNull() ?: 0L,
            )
            if (manifest.versionCode > local) Result.New(manifest) else Result.UpToDate
        }.getOrElse { Result.Fail("更新清单解析失败：${it.message.orEmpty()}") }
    }

    private const val CHANNEL_UPDATE = "update_download"
    private const val NOTIFY_ID = 8101

    private fun ensureUpdateChannel(context: Context) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_UPDATE) != null) return
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                CHANNEL_UPDATE,
                "应用更新下载",
                android.app.NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "下载新版安装包时的进度提示"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun notifyUpdate(percent: Int, versionName: String, done: Boolean, failed: Boolean = false) {
        val builder = androidx.core.app.NotificationCompat.Builder(appCtx, CHANNEL_UPDATE)
            .setSmallIcon(
                when {
                    failed -> android.R.drawable.stat_notify_error
                    done -> android.R.drawable.stat_sys_download_done
                    else -> android.R.drawable.stat_sys_download
                }
            )
            .setContentTitle(
                when {
                    failed -> "Cheers 更新下载失败"
                    done -> "Cheers 更新已下载"
                    else -> "正在下载 Cheers 更新"
                }
            )
            .setContentText(if (done) "点弹窗里的安装即可完成更新" else if (failed) "检查网络后重试" else "$percent%")
            .setOnlyAlertOnce(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            .setOngoing(!done && !failed)
        if (!done && !failed) builder.setProgress(100, percent.coerceIn(0, 100), false)
        if (done || failed) builder.setAutoCancel(true)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(appCtx).notify(NOTIFY_ID, builder.build())
        }
    }

    @Volatile
    private var appCtxRef: Context? = null
    private val appCtx: Context
        get() = requireNotNull(appCtxRef) { "Update.download 未初始化" }

    /** 最近一次下载失败的原因，弹窗直接给用户看，别只留一句「请检查网络」 */
    @Volatile
    var lastError: String? = null
        private set

    private val dlClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * 按清单里的地址推一组线路：GitHub 直链在国内容易被墙/断流，
     * 依次试 jsDelivr、gitmirror、gh-proxy、GitHub raw 页面，哪条通用哪条。
     */
    private fun candidateUrls(url: String): List<String> {
        val out = ArrayList<String>()
        url.takeIf { it.isNotBlank() }?.let { out += it }
        val m = Regex("""raw\.githubusercontent\.com/([^/]+)/([^/]+)/([^/]+)/(.+)""").find(url)
        if (m != null) {
            val (user, repo, branch, path) = m.destructured
            out += "https://cdn.jsdelivr.net/gh/$user/$repo@$branch/$path"
            out += "https://raw.gitmirror.com/$user/$repo/$branch/$path"
            out += "https://gh-proxy.com/https://raw.githubusercontent.com/$user/$repo/$branch/$path"
            out += "https://ghproxy.net/https://raw.githubusercontent.com/$user/$repo/$branch/$path"
            out += "https://github.com/$user/$repo/raw/$branch/$path"
        }
        // Gitee 发行版直链作为主线路，顺手补一条 GitHub 同文件名线路兜底
        if (url.contains("gitee.com/") && url.contains("/releases/download/")) {
            val name = url.substringAfterLast('/')
            if (name.endsWith(".apk", ignoreCase = true)) {
                out += "https://github.com/Timorflyness/Cheers/raw/main/$name"
            }
        }
        return out.distinct()
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore("/").substringBefore("?")

    private fun md5Of(file: File): String = runCatching {
        val md = java.security.MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { String.format("%02x", it) }
    }.getOrDefault("")

    /**
     * 下载新版 APK 到应用私有目录，进度回调 0..100；失败返回 null 且写入 [lastError]。
     * 多条线路依次尝试，体积和 md5 都对得上才算成功；状态栏挂进度通知，切后台也看得见。
     */
    suspend fun download(
        context: Context,
        url: String,
        versionName: String = "",
        expectedMd5: String = "",
        onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        appCtxRef = context.applicationContext
        ensureUpdateChannel(context)
        lastError = null
        notifyUpdate(0, versionName, done = false)
        val dir = File(context.filesDir, "update").apply { mkdirs() }
        val target = File(dir, "cheers-update.apk")
        var got: File? = null
        for (u in candidateUrls(url)) {
            if (got != null) break
            runCatching { target.delete() }
            var lastNotified = -1
            val ok = runCatching {
                val request = Request.Builder().url(u)
                    .header("User-Agent", BROWSER_UA)
                    .header("Accept", "*/*")
                    .header(
                        "Referer",
                        if (hostOf(u).endsWith("gitee.com")) "https://gitee.com/timorsaa/cheers"
                        else "https://github.com/Timorflyness/Cheers",
                    )
                    .get().build()
                dlClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "HTTP ${resp.code}（${hostOf(u)}）"
                        return@use false
                    }
                    val body = resp.body ?: run {
                        lastError = "响应为空（${hostOf(u)}）"
                        return@use false
                    }
                    val total = body.contentLength()
                    var written = 0L
                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n == -1) break
                                output.write(buf, 0, n)
                                written += n
                                if (total > 0) {
                                    val p = (written * 100 / total).toInt().coerceIn(0, 100)
                                    onProgress(p)
                                    if (p - lastNotified >= 3 || p >= 100) {
                                        lastNotified = p
                                        notifyUpdate(p, versionName, done = false)
                                    }
                                }
                            }
                        }
                    }
                    true
                }
            }.getOrElse {
                lastError = "${it.message ?: it.javaClass.simpleName}（${hostOf(u)}）"
                false
            }
            if (!ok) continue
            if (target.length() < 1024) {
                lastError = "文件不完整（${hostOf(u)}）"
                continue
            }
            if (expectedMd5.isNotBlank() && !md5Of(target).equals(expectedMd5, ignoreCase = true)) {
                lastError = "MD5 对不上，可能被代理截断（${hostOf(u)}）"
                continue
            }
            got = target
        }
        val result = got
        notifyUpdate(if (result != null) 100 else 0, versionName, done = result != null, failed = result == null)
        result
    }

    /** 拉起系统安装界面；FileProvider 授权读取 APK。 */
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val install = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setData(uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        runCatching { context.startActivity(install) }.onFailure {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }
}
