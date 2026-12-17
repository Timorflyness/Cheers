package com.lihuan.bili.ui.live

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.LiveAlert
import com.lihuan.bili.data.LiveFollow
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Settings
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.HintBox
import com.lihuan.bili.ui.components.LoadingRow
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText

/** 我关注的主播：正在播的排前面，点进去直接进直播间。 */
@Composable
fun LiveFollowsPage(
    onBack: () -> Unit,
    onOpenRoom: (Long, String) -> Unit,
) {
    val context = LocalContext.current
    var list by remember { mutableStateOf<List<LiveFollow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var alert by remember { mutableStateOf(Settings.liveAlert) }

    LaunchedEffect(tick) {
        loading = true
        failed = false
        list = if (Session.isLogin) {
            runCatching { BiliApi.liveFollows(40) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        failed = Session.isLogin && list.isEmpty()
        loading = false
    }

    PageScaffold(
        title = "关注的开播",
        onBack = onBack,
        actions = {
            BasicText(
                if (alert) "提醒已开" else "开播提醒",
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (alert) AppColors.accent.copy(alpha = 0.12f) else AppColors.card)
                    .clickable {
                        val target = !alert
                        alert = target
                        Settings.liveAlert = target
                        Prefs.put("live_alert", target)
                        if (target) {
                            LiveAlert.start(context)
                            LiveAlert.ensureChannel(context)
                            val activity = context as? android.app.Activity
                            if (activity != null && Build.VERSION.SDK_INT >= 33 &&
                                ActivityCompat.checkSelfPermission(
                                    activity,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                ActivityCompat.requestPermissions(
                                    activity,
                                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                                    1001,
                                )
                            }
                        }
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                style = AppText.normal(11.5f).copy(
                    color = if (alert) AppColors.accent else AppColors.secondary,
                ),
            )
        },
    ) { padding ->
        if (!Session.isLogin) {
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                HintBox("登录后可看关注的主播", null, null)
            }
            return@PageScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = padding.calculateTopPadding() + 6.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(list.size, key = { i -> "f" + list[i].mid + "_" + i }) { i ->
                val follow = list[i]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = follow.live && follow.roomId > 0L) {
                            onOpenRoom(follow.roomId, follow.title.ifBlank { follow.uname })
                        }
                        .padding(horizontal = 3.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(52.dp)) {
                        FeedImage(
                            follow.cover.ifBlank { follow.face },
                            Modifier.fillMaxSize(),
                            RoundedCornerShape(12.dp),
                        )
                        if (follow.live) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AppColors.accent)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                BasicText(
                                    "直播中",
                                    style = AppText.numbers(8.5f).copy(color = Color.White),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.size(11.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            follow.uname,
                            style = AppText.title(13.5f).copy(color = AppColors.primary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            if (follow.live) {
                                follow.title.ifBlank { "正在直播" } + "  ·  " + formatCount(follow.online)
                            } else {
                                "未开播"
                            },
                            style = AppText.normal(11.5f).copy(
                                color = if (follow.live) AppColors.accent else AppColors.secondary,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (follow.live) {
                        AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp)
                    }
                }
            }
            if (loading) item { LoadingRow() }
            if (!loading && list.isEmpty()) {
                item { HintBox(if (failed) "关注列表加载失败" else "还没有关注的主播", if (failed) "重试" else null) { tick++ } }
            }
        }
    }
}
