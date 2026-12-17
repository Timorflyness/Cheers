package com.lihuan.bili.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import com.lihuan.bili.data.DownloadStore
import com.lihuan.bili.data.VideoDetail

/**
 * 「下载」：点的时候弹系统「保存到」对话框，用户自己挑本机目录（文件名已填好），
 * 确认后直接把 MP4 写进那个位置 —— 系统文件管理器里一定能看到。
 */
@Composable
fun rememberLocalDownloader(): (VideoDetail, Long, Int) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Triple<VideoDetail, Long, Int>?>(null) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/mp4"),
    ) { uri: Uri? ->
        val job = pending
        pending = null
        if (uri == null || job == null) return@rememberLauncherForActivityResult
        // 记住这个文件的读写权限：以后删除缓存、离线播放都还要用
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        DownloadStore.start(job.first, job.second, job.third, uri)
        val tip = if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            "已开始下载，通知栏可看进度"
        } else {
            "已开始下载（通知栏权限没开，进度看离线缓存页）"
        }
        Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
    }
    return remember(picker, context) {
        { detail, cid, qn ->
            if (detail.bvid.isBlank() || cid <= 0L || qn <= 0) {
                Toast.makeText(context, "还没拿到片源，稍后再试", Toast.LENGTH_SHORT).show()
            } else {
                pending = Triple(detail, cid, qn)
                val name = buildSaveName(detail.title, detail.bvid)
                val launched = runCatching { picker.launch(name) }.isSuccess
                if (!launched) {
                    pending = null
                    Toast.makeText(context, "打开保存对话框失败，稍后再试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

/** 保存对话框里预填的文件名：标题 + bvid，去掉非法字符，别太长 */
private fun buildSaveName(title: String, bvid: String): String {
    val safe = title.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), " ").trim().take(40)
    val prefix = safe.ifBlank { bvid }
    return "${prefix}_$bvid.mp4".take(90)
}
