package com.lihuan.bili.ui.mine

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lihuan.bili.R
import com.lihuan.bili.data.BiliApi
import com.lihuan.bili.data.MsgUnread
import com.lihuan.bili.data.Session
import com.lihuan.bili.data.Update
import com.lihuan.bili.data.UserInfo
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.CouiConfirmDialog
import com.lihuan.bili.ui.components.UpdateDialog
import com.lihuan.bili.ui.messages.MsgBadge
import com.lihuan.bili.ui.components.appVersionName
import com.lihuan.bili.ui.components.FeedImage
import com.lihuan.bili.ui.components.formatCount
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import kotlinx.coroutines.launch

@Composable
fun MinePage(
    padding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenCollection: (String, String, Long) -> Unit,
    onOpenMessages: () -> Unit,
    onOpenRelations: (Long, String, String) -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenScan: () -> Unit = {},
    onOpenMyDynamics: () -> Unit = {},
) {
    val context = LocalContext.current
    val version = Session.stateVersion
    var user by remember { mutableStateOf<UserInfo?>(null) }
    var loading by remember { mutableStateOf(false) }
    var syncFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var unread by remember { mutableStateOf(MsgUnread()) }
    var confirmLogout by remember { mutableStateOf(false) }
    // 抖音账号退出/登录都放在这一页（用户要求别放进视频页，也别埋进设置里）
    var confirmDyLogout by remember { mutableStateOf(false) }
    var dyLoginOpen by remember { mutableStateOf(false) }
    var scanOpen by remember { mutableStateOf(false) }
    var debugLogText by remember { mutableStateOf<String?>(null) }
    // 每次重组现读一次：从抖音分区登录完切回来，这一行立刻就是「已登录」
    val dyLogged = com.lihuan.bili.data.DouyinSign.loggedIn()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateManifest by remember { mutableStateOf<Update.Manifest?>(null) }
    val scope = rememberCoroutineScope()

    fun doCheckUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            when (val r = Update.check(context)) {
                is Update.Result.New -> updateManifest = r.manifest
                is Update.Result.UpToDate ->
                    android.widget.Toast.makeText(context, "已经是最新版本", android.widget.Toast.LENGTH_SHORT).show()
                is Update.Result.Fail ->
                    android.widget.Toast.makeText(context, r.message, android.widget.Toast.LENGTH_LONG).show()
            }
            checkingUpdate = false
        }
    }

    suspend fun refreshUnread() {
        if (!Session.isLogin) {
            MsgBadge.count = 0
            return
        }
        val u = runCatching { BiliApi.msgUnread() }.getOrNull() ?: return
        unread = u
        // 回复/at/点赞（扣掉清除基线）+ 还没点开的私信
        val chat = runCatching { BiliApi.chatSessions() }.getOrDefault(emptyList())
        MsgBadge.count = MsgBadge.from(u) + MsgBadge.chatUnread(chat)
    }

    LaunchedEffect(version, Session.profileVersion, retry) {
        if (Session.isLogin) {
            loading = true
            syncFailed = false
            user = runCatching { BiliApi.nav() }.getOrNull()
            user?.let { Session.putSelf(it.name, it.face) }
            // 系统通知（sys）在本 App 没有可读入口，计进角标只会永远清不掉；只算回复/at/点赞 + 私信
            refreshUnread()
            loading = false
            syncFailed = user == null
        } else {
            user = null
            unread = MsgUnread()
            MsgBadge.count = 0
            syncFailed = false
        }
    }

    // 停在这一页时每 30 秒看一眼：来了新消息，头像旁铃铛自己就冒红点，不用重进页面
    LaunchedEffect(version, Session.profileVersion) {
        while (Session.isLogin) {
            kotlinx.coroutines.delay(30_000)
            refreshUnread()
        }
    }

    // 关掉底栏后 pagesPad.bottom 是 0，最后一行会直接被手势条压住（截图里
    // 「离线缓存」那行就卡在屏幕最底下），这里自己补一个导航条高度
    val navBottomDp = with(androidx.compose.ui.platform.LocalDensity.current) {
        if (com.lihuan.bili.data.Settings.hideTabBar) {
            androidx.compose.foundation.layout.WindowInsets.navigationBars
                .getBottom(this).toDp()
        } else 0.dp
    }
    Column(
        Modifier
            .fillMaxSize()
            // ★ 25.49.20：自己铺一层页面底色。以前这里是透明的，浅色模式下
            // 底栏关掉从右上角进「我的」，透出来的是下面那页（抖音/首页那段深色底），
            // 于是白卡片浮在一片深蓝上 —— 用户截图里那个「页面不对」就是它
            .background(AppColors.page)
            .verticalScroll(rememberScrollState())
            .padding(start = 0.dp, end = 0.dp, top = padding.calculateTopPadding())
            .padding(bottom = padding.calculateBottomPadding() + navBottomDp + 24.dp),
    ) {
        ProfileCard(
            user = user,
            loading = loading,
            loggedIn = Session.isLogin,
            syncFailed = syncFailed,
            onLogin = onOpenLogin,
            onRetry = { retry++ },
            onOpenRelation = { kind, title ->
                val mid = user?.mid ?: Session.mid
                if (mid > 0L) onOpenRelations(mid, kind, title)
            },
            unread = MsgBadge.count,
            onOpenMessages = onOpenMessages,
        )

        // 抖音账号：这一行放在「我的」最外层，不管 B 站账号登没登都看得见。
        // 以前它埋在「账号」分组里、分组还要 Session.isLogin 才出现，
        // 没登 B 站账号的人在这一页根本找不到抖音入口（用户反馈的原话）
        Group(title = "抖音") {
            MineRow(
                icon = { AppIcon(Icons.Rounded.PlayArrow, AppColors.primary, 20.dp) },
                title = if (dyLogged) "退出抖音登录" else "登录抖音",
                summary = if (dyLogged) {
                    "已登录抖音：点赞、关注、评论都算在你自己账号上"
                } else {
                    "点这里扫码登录，登录完抖音分区就能正常刷了"
                },
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = {
                    if (dyLogged) confirmDyLogout = true else dyLoginOpen = true
                },
            )
        }

        // 扫一扫：放「我的」页面最外层，紧挨着抖音登录下方
        Group(title = "扫一扫") {
            MineRow(
                icon = { AppIcon(Icons.Rounded.QrCodeScanner, AppColors.primary, 20.dp) },
                title = "扫一扫",
                summary = "扫电脑网页上的 B 站登录二维码，直接确认登录",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { scanOpen = true },
            )
        }

        var laterCount by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
        LaunchedEffect(Unit) {
            runCatching { BiliApi.watchLaterCount() }.onSuccess { laterCount = it }
        }
        Group(title = "我的内容") {
            // 自己的动态：转发、投稿、图文都在这，放在观看历史上方
            MineRow(
                icon = { AppIcon(Icons.Rounded.ViewAgenda, AppColors.primary, 20.dp) },
                title = "我的动态",
                summary = if (Session.isLogin) "自己发过和转过的动态" else "登录后查看",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = onOpenMyDynamics,
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Outlined.History, AppColors.primary, 20.dp) },
                title = "观看历史",
                summary = "继续上次的观看进度",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { onOpenCollection("history", "观看历史", 0L) },
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Outlined.Schedule, AppColors.primary, 20.dp) },
                title = "稍后再看",
                summary = when {
                    laterCount < 0 -> "队列里攒着的视频"
                    laterCount == 0 -> "还没有加入的视频"
                    else -> "共 $laterCount 条"
                },
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { onOpenCollection("watchlater", "稍后再看", 0L) },
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Outlined.StarBorder, AppColors.primary, 20.dp) },
                title = "收藏夹",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { onOpenCollection("fav", "收藏夹", 0L) },
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Outlined.BarChart, AppColors.primary, 20.dp) },
                title = "观看数据",
                summary = "今天看了多久、最常看谁的",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = onOpenStats,
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Outlined.List, AppColors.primary, 20.dp) },
                title = "离线缓存",
                summary = "已下载的视频可离线播放",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = onOpenDownloads,
            )
        }

        Group(title = "设置") {
            MineRow(
                icon = { AppIcon(Icons.Rounded.Settings, AppColors.primary, 20.dp) },
                title = "播放器与弹幕设置",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = onOpenSettings,
            )
            Divider()
            MineRow(
                icon = { AppIcon(Icons.Rounded.Refresh, AppColors.primary, 20.dp) },
                title = "检查更新",
                summary = if (checkingUpdate) "正在检查…" else "当前版本 " + appVersionName(context),
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { doCheckUpdate() },
            )
            Divider()
            // 从设置页搬到「我的」最外层：出问题时用户第一时间要找的就是它
            MineRow(
                icon = { AppIcon(Icons.Outlined.List, AppColors.primary, 20.dp) },
                title = "调试日志",
                summary = "记录接口、取流、播放器状态；遇到黑屏/卡顿先复现一次再来复制",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = { debugLogText = com.lihuan.bili.data.DebugLog.snapshot() },
            )
        }

        Group(title = "支持") {
            MineRow(
                icon = { AppIcon(Icons.Rounded.ChatBubbleOutline, AppColors.primary, 20.dp) },
                title = "加入QQ群",
                summary = "1087762919 · 反馈 bug、交流功能建议",
                trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                onClick = {
                    val pm = context.packageManager
                    val qqInstalled = runCatching {
                        pm.getPackageInfo("com.tencent.mobileqq", 0)
                        true
                    }.getOrDefault(false)
                    // 主路径：scheme 直接拉起手机 QQ 的群名片
                    val scheme = android.net.Uri.parse(
                        "mqqapi://card/show_pslcard?src_type=internal&version=1" +
                            "&card_type=group&uin=1087762919&source=qrcode"
                    )
                    var launched = false
                    if (qqInstalled) {
                        launched = runCatching {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, scheme)
                                .addCategory(android.content.Intent.CATEGORY_DEFAULT)
                            context.startActivity(intent)
                            true
                        }.getOrDefault(false)
                    }
                    if (!launched) {
                        // 兜底：浏览器打开 QQ 群加群页
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://qm.qq.com/cgi-bin/qm/qr?gid=1087762919"),
                                )
                            )
                        }.onFailure {
                            android.widget.Toast.makeText(context, "未检测到 QQ，请复制群号 1087762919 手动加入", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                },
            )
        }

        if (Session.isLogin) {
            Group(title = "账号") {
                MineRow(
                    icon = { AppIcon(Icons.Rounded.Person, AppColors.primary, 20.dp) },
                    title = "退出登录",
                    summary = "退出后需重新登录才能同步收藏与历史",
                    onClick = { confirmLogout = true },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        DonateCard()
        Spacer(Modifier.height(14.dp))
        BasicText(
            "Cheers · " + appVersionName(context),
            modifier = Modifier.fillMaxWidth(),
            style = AppText.normal(11.5f).copy(
                color = AppColors.secondary.copy(alpha = 0.6f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            ),
        )
    }

    UpdateDialog(updateManifest) { updateManifest = null }

    if (scanOpen) {
        Dialog(
            onDismissRequest = { scanOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            com.lihuan.bili.ui.scan.WebScanPage(onClose = { scanOpen = false })
        }
    }

    if (dyLoginOpen) {
        com.lihuan.bili.ui.home.DouyinLoginDialog(
            onClose = {
                dyLoginOpen = false
                runCatching { com.lihuan.bili.data.DouyinSign.persistCookies() }
                // 换号了：先把匿名那批旧流扔掉（旧列表的播放地址是按旧会话签的），
                // 再预取一页，切回抖音分区就是新账号的现成视频。
                // 注意：这里**不能**重载签名页 —— loadUrl 会把 ready 打回 false，
                // 正在算的 a_bogus 要干等 20 秒，界面就卡在「正在刷抖音…」
                com.lihuan.bili.ui.home.DouyinCache.reset()
                com.lihuan.bili.ui.home.DouyinWarm.pull()
                android.widget.Toast.makeText(context, "抖音登录成功", android.widget.Toast.LENGTH_SHORT).show()
            },
            onCancel = { dyLoginOpen = false },
        )
    }

    if (confirmDyLogout) {
        CouiConfirmDialog(
            title = "退出抖音登录？",
            message = "只清抖音这边的登录状态，B 站账号不受影响；退出后抖音分区要重新扫码才能点赞、关注、评论。",
            confirmText = "退出",
            onConfirm = {
                confirmDyLogout = false
                com.lihuan.bili.data.DouyinSign.logout()
                com.lihuan.bili.ui.home.DouyinCache.reset()
                // ★ 25.63.42：退出后把抖新「我的」的收藏/点赞/作品本机缓存、游标、资料头一起清掉，
                //   否则号退了网格还铺着上一个号的数据（用户明确说「这不应该」）。
                com.lihuan.bili.ui.home.dy2ClearLocalAccount(context)
                android.widget.Toast.makeText(context, "已退出抖音登录", android.widget.Toast.LENGTH_SHORT).show()
            },
            onDismiss = { confirmDyLogout = false },
        )
    }

    if (confirmLogout) {
        CouiConfirmDialog(
            title = "退出登录？",
            message = "退出后收藏、历史、关注都需要重新登录才能同步；本机播放记录仍会保留。",
            confirmText = "退出",
            onConfirm = {
                confirmLogout = false
                Session.clear()
                MsgBadge.count = 0
            },
            onDismiss = { confirmLogout = false },
        )
    }

    debugLogText?.let { log ->
        Dialog(onDismissRequest = { debugLogText = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppColors.card)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                BasicText(
                    "调试日志",
                    style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BasicText(
                        "复制",
                        style = AppText.normal(13f).copy(color = AppColors.accent),
                        modifier = Modifier.clickable {
                            runCatching {
                                val cm = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE
                                ) as android.content.ClipboardManager
                                cm.setPrimaryClip(
                                    android.content.ClipData.newPlainText("Cheers 调试日志", log)
                                )
                                android.widget.Toast.makeText(
                                    context,
                                    "日志已复制（${log.length} 字符），直接粘贴发我就行",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                    BasicText(
                        "清空",
                        style = AppText.normal(13f).copy(color = AppColors.accent),
                        modifier = Modifier.clickable {
                            com.lihuan.bili.data.DebugLog.clear()
                            debugLogText = null
                        },
                    )
                    BasicText(
                        "关闭",
                        style = AppText.normal(13f).copy(color = AppColors.secondary),
                        modifier = Modifier.clickable { debugLogText = null },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    BasicText(log, style = AppText.normal(11.5f).copy(color = AppColors.secondary))
                }
            }
        }
    }
}

/**
 * 自己画的列表行：COUI 的 Item 内部挂着 couiButtonFeedback 的按压遮罩，
 * 三指下滑截屏时手指落在几行上，整块卡片就被按成一坨深灰（LocalIndication 关不掉它）。
 * 这里用 indication = null 的 clickable，按下去不会有任何底色变化，版式仍照 COUI 的行距走。
 */
@Composable
private fun MineRow(
    icon: @Composable () -> Unit,
    title: String,
    summary: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                title,
                style = AppText.title(15f).copy(
                    color = AppColors.primary,
                    fontWeight = AppText.weight(FontWeight.Medium),
                ),
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                BasicText(
                    summary,
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.size(8.dp))
            trailing()
        }
    }
}

@Composable
private fun DonateCard() {
    var zoom by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(AppColors.card)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            "自愿捐赠",
            style = AppText.title(16f).copy(
                color = AppColors.primary,
                fontWeight = AppText.weight(FontWeight.SemiBold),
            ),
        )
        Spacer(Modifier.height(5.dp))
        BasicText(
            "token 回血，感谢各位兄弟 🙏",
            style = AppText.normal(12.5f).copy(color = AppColors.secondary),
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .size(172.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(androidx.compose.ui.graphics.Color.White)
                .clickable { zoom = true }
                .padding(6.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.wechat_qr),
                contentDescription = "微信收款码",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            "微信扫一扫 · 纯自愿，不影响任何功能",
            style = AppText.normal(11f).copy(color = AppColors.secondary.copy(alpha = 0.7f)),
        )
    }

    if (zoom) {
        Dialog(onDismissRequest = { zoom = false }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.card)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(androidx.compose.ui.graphics.Color.White)
                        .padding(8.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.wechat_qr),
                        contentDescription = "微信收款码",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                Spacer(Modifier.height(12.dp))
                BasicText(
                    "长按识别，或微信扫一扫",
                    style = AppText.normal(12f).copy(color = AppColors.secondary),
                )
            }
        }
    }
}

@Composable
private fun ProfileCard(
    user: UserInfo?,
    loading: Boolean,
    loggedIn: Boolean,
    syncFailed: Boolean,
    onLogin: () -> Unit,
    onRetry: () -> Unit,
    onOpenRelation: (String, String) -> Unit,
    unread: Int = 0,
    onOpenMessages: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(AppColors.card)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp)) {
                if (user != null && user.face.isNotBlank()) {
                    FeedImage(user.face, Modifier.fillMaxSize(), CircleShape)
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(AppColors.accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(Icons.Rounded.Person, AppColors.accent, 26.dp)
                    }
                }
            }
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                if (user == null) {
                    BasicText(
                        when {
                            loading -> "加载中…"
                            loggedIn && syncFailed -> "登录信息同步失败"
                            loggedIn -> "正在同步账号信息…"
                            else -> "未登录"
                        },
                        style = AppText.title(18f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        if (loggedIn) "点击右侧按钮重新同步" else "登录后可同步收藏、历史与关注动态",
                        style = AppText.normal(12f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            user.name,
                            modifier = Modifier.weight(1f, fill = false),
                            style = AppText.title(18f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.size(6.dp))
                        BasicText(
                            "LV${user.level}",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AppColors.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                            style = AppText.numbers(10f).copy(color = AppColors.accent),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "UID ${user.mid}",
                        style = AppText.numbers(11.5f).copy(color = AppColors.secondary),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            // 外层不裁剪，角标才能完整露在铃铛右上角
            Box(Modifier.size(38.dp)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .clickable(enabled = loggedIn, onClick = onOpenMessages),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(Icons.Outlined.Notifications, AppColors.secondary, 20.dp)
                }
                // 未读角标：回复/at/点赞加起来有数才出现，超过 99 显示 99+
                if (unread > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 7.dp, y = (-3).dp)
                            .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.accent)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (unread > 99) "99+" else unread.toString(),
                            style = AppText.numbers(9f).copy(color = androidx.compose.ui.graphics.Color.White),
                            maxLines = 1,
                        )
                    }
                }
            }
            // 登录后那颗「已登录」其实没用，还把这行的宽度吃掉一大块（名字被截、UID 折两行），
            // 只有未登录时要那颗「登录 / 重新同步」按钮
            if (user == null) {
                Spacer(Modifier.size(4.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable {
                            if (loggedIn) onRetry() else onLogin()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    BasicText(
                        if (loggedIn) "重新同步" else "登录",
                        style = AppText.normal(12.5f, FontWeight.Medium)
                            .copy(color = androidx.compose.ui.graphics.Color.White),
                    )
                }
            }
        }

        if (user != null) {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatCell("关注", formatCount(user.following), Modifier.weight(1f)) {
                    onOpenRelation("following", "关注")
                }
                StatCell("粉丝", formatCount(user.follower), Modifier.weight(1f)) {
                    onOpenRelation("fans", "粉丝")
                }
                StatCell("硬币", formatCount(user.coins), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(AppColors.primary.copy(alpha = 0.04f))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(value, style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)))
        Spacer(Modifier.height(2.dp))
        BasicText(label, style = AppText.normal(11f).copy(color = AppColors.secondary))
    }
}
