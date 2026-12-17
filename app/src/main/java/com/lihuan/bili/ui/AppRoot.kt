package com.lihuan.bili.ui

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lihuan.bili.data.BiliApi
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.lihuan.bili.data.SearchUser
import com.lihuan.bili.data.Update
import com.lihuan.bili.AppController
import com.lihuan.bili.ui.components.ImageViewerHost
import com.lihuan.bili.ui.components.UpdateDialog
import com.lihuan.bili.ui.collection.CollectionPage
import com.lihuan.bili.ui.live.LiveFollowsPage
import com.lihuan.bili.ui.live.LivePage
import com.lihuan.bili.ui.login.LoginPage
import com.lihuan.bili.ui.messages.MessagesPage
import com.lihuan.bili.ui.mine.DownloadsPage
import com.lihuan.bili.ui.mine.SettingsPage
import com.lihuan.bili.ui.relations.RelationsPage
import com.lihuan.bili.ui.search.SearchPage
import com.lihuan.bili.ui.shell.MainShell
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.CoCoBiliTheme
import com.lihuan.bili.ui.theme.LocalAppDark
import com.lihuan.bili.ui.user.UserPage
import com.lihuan.bili.ui.video.VideoPage
import com.lihuan.bili.ui.web.WebPage

sealed interface Screen {
    data object Shell : Screen
    data class Portrait(
        val bvid: String,
        val title: String = "",
        val cover: String = "",
    ) : Screen
    data class PortraitComments(
        val bvid: String,
        val aid: Long,
        val title: String = "",
    ) : Screen
    data class Video(
        val bvid: String,
        val title: String = "",
        val showComment: Boolean = false,
    ) : Screen
    data class Live(val roomId: Long, val title: String = "") : Screen
    data object Settings : Screen
    data object Login : Screen
    data object Search : Screen
    data class SearchQuery(val query: String) : Screen
    data class Web(val url: String, val title: String = "") : Screen
    /** 专栏 / 图文原生阅读页（官方那种封面+标题+正文，不走 WebView） */
    data class Article(
        val url: String,
        val title: String = "",
        /** 从哪一层进来的：返回就回这一层，不再靠全局变量，避免串层 */
        val from: Screen = Screen.Shell,
    ) : Screen
    /** 番剧 / 影视 一季详情（选集页） */
    data class Pgc(val seasonId: Long, val title: String = "") : Screen
    /** 动态详情：完整正文 + 全部配图 + 评论区，从动态流/空间页点卡片进来 */
    data class DynamicDetail(
        val entry: com.lihuan.bili.data.DynamicEntry,
        val from: Screen = Screen.Shell,
    ) : Screen
    /** 番剧 / 影视排行榜：kind = 番剧 / 影视 */
    data class PgcRank(val kind: String = "番剧") : Screen
    data class Collection(val kind: String, val title: String, val mediaId: Long = 0L) : Screen
    data class User(val user: SearchUser) : Screen
    data object Messages : Screen
    data class Chat(val mid: Long, val name: String, val face: String = "") : Screen
    data class Relations(val mid: Long, val kind: String, val title: String) : Screen
    data object Downloads : Screen
    data object Stats : Screen
    data object MyDynamics : Screen
    data object Region : Screen
    data object LiveFollows : Screen
    /** 直播「全部标签」页：分区图标墙，点一个回直播页并切过去 */
    data object LiveTags : Screen
}

/** 只要是 B 站的专栏/图文地址，就绝不进 WebView（网页会自己跳 bilibili:// 唤端，闪个不停还退不出去）。 */
private fun isArticleLink(url: String): Boolean {
    val u = url.lowercase()
    if (Regex("/read/cv\\d+").containsMatchIn(u)) return true
    if (u.contains("bilibili://article/")) return true
    if (u.contains("/opus/")) return true
    if (u.contains("bilibili://opus/")) return true
    return false
}

@Composable
fun AppRoot() {
    CoCoBiliTheme {
        val dark = LocalAppDark.current

        var screen by remember { mutableStateOf<Screen>(Screen.Shell) }

        // —— 显式导航栈 ——
        // 以前的坑：靠「screen 变没变」去猜这是一次进入还是一次返回，谁都能直接改 screen，
        // 一帧里改两次、或者页面自己写 screen = 某页，历史就错位了，于是手势返回
        // 一会儿落到动态、一会儿落到我的，就是不回搜索。
        // 现在只有两个入口：push() 进下一页，pop 退一层。栈顶就是当前页，
        // 返回永远等于"把栈顶弹掉、回到下面那一层"，从哪来就回哪去。
        val stack = remember { mutableStateListOf<Screen>(Screen.Shell) }
        // 从搜索点进空间页时记住「当时是搜索的哪一屏」（搜索框 or 结果页），
        // 空间页压在它上面不销毁，返回时回到那一屏，而不是被重建回搜索首页
        var searchFrom by remember { mutableStateOf<Screen>(Screen.Shell) }

        // 一次手势只退一层：系统侧滑偶尔会投递两次返回，同一瞬间连弹两层就"退多了"
        var lastPopAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        fun backAllowed(): Boolean =
            android.os.SystemClock.elapsedRealtime() - lastPopAt >= 400L

        /** 进下一页（唯一的"往前走"入口） */
        fun push(next: Screen) {
            if (next == screen) return
            if (stack.isEmpty()) stack.add(Screen.Shell)
            stack.add(next)
            if (stack.size > 32) stack.removeAt(1)
            screen = next
        }

        /** 回到栈里已经有的那一层（比如点 UP 头像回到来源空间页），没有就正常进 */
        fun jumpTo(target: Screen) {
            val idx = stack.indexOfLast { it == target }
            if (idx >= 0) {
                while (stack.size - 1 > idx) stack.removeAt(stack.size - 1)
                screen = stack.last()
            } else {
                push(target)
            }
        }

        /** 退一层（唯一的"返回"入口） */
        fun backOne(fallback: Screen = Screen.Shell) {
            if (!backAllowed()) return
            lastPopAt = android.os.SystemClock.elapsedRealtime(); NavClock.markPop()
            if (stack.size > 1) {
                stack.removeAt(stack.size - 1)
                screen = stack.last()
            } else if (fallback != screen) {
                stack.clear()
                stack.add(fallback)
                screen = fallback
            }
            if (screen is Screen.Shell) searchFrom = Screen.Shell
            // 已经退出播放页：把"续播位置"一起清掉。否则残留的 resumeBvid 会让
            // 下一次进同一条视频时莫名从中间开始（看着像刚退掉的视频又自己回来了）
            if (screen !is Screen.Video && screen !is Screen.Portrait) {
                com.lihuan.bili.AppController.resumeBvid = null
                com.lihuan.bili.AppController.resumeMs = 0L
                com.lihuan.bili.AppController.resumeFromStart = false
            }
        }

        // 这条视频是从哪一页点开的（首页/搜索/空间/收藏夹/我的动态…）：
        // 退出视频链时要落回它，而不是一律甩回首页
        var videoFrom by remember { mutableStateOf<Screen>(Screen.Shell) }
        // 视频页里再点视频（相关推荐 / 评论 BV）：记住上一条播到哪、以及它更外层的来源页，
        // 返回时一级一级退回上一条视频并接着播
        val videoSeek = remember { mutableMapOf<String, Long>() }
        val videoBackOrigin = remember { mutableMapOf<String, Screen>() }

        // 退出整条视频链（竖屏返回、以及「下面已经没有更上一级视频」时）：落回"点开第一条视频之前"的那一页
        fun exitVideoChain() {
            var i = stack.size - 1
            while (i > 0 && (stack[i] is Screen.Video || stack[i] is Screen.Portrait)) i--
            while (stack.size - 1 > i) stack.removeAt(stack.size - 1)
            if (stack.isEmpty()) stack.add(Screen.Shell)
            // 落点必须是「点开这条视频之前的那一页」：我的动态 / 观看历史 / 空间 / 搜索…
            // 以前只认栈顶下面那层，来源页要是没留在栈里（从二级页点进来的视频，
            // 退出时会一路滑到首页，看着像返回落到了「我的」），这里按 videoFrom 补回来
            val origin = videoFrom
            if (stack.last() is Screen.Shell && origin !== Screen.Shell &&
                origin !is Screen.Video && origin !is Screen.Portrait
            ) {
                stack.add(origin)
            }
            screen = stack.last()
            if (screen is Screen.Shell) searchFrom = Screen.Shell
            com.lihuan.bili.AppController.resumeBvid = null
            com.lihuan.bili.AppController.resumeMs = 0L
            com.lihuan.bili.AppController.resumeFromStart = false
        }

        fun backOutVideo() {
            if (!backAllowed()) return
            lastPopAt = android.os.SystemClock.elapsedRealtime(); NavClock.markPop()
            exitVideoChain()
        }

        // ★ 25.63.93：视频详情页返回 —— 一级一级往上退。
        // 点相关推荐/评论 BV 进下一条视频时每一层都压进了栈（[来源页, 视频A, 视频B, …]），
        // 以前这里一下把整条视频链全弹掉、直接回首页/搜索；现在只弹掉当前这一层：
        // 栈顶下一层若还是视频，就回到那一条并接着它上次播到的位置继续；
        // 下面没有视频了，才整链退出回到来源页（首页/搜索/收藏夹…）。
        var videoResumeReturn by remember { mutableStateOf(false) }
        fun backVideoLevel() {
            if (!backAllowed()) return
            lastPopAt = android.os.SystemClock.elapsedRealtime(); NavClock.markPop()
            val cur = screen as? Screen.Video
            if (cur != null && stack.size > 1 && stack.last() == cur) stack.removeAt(stack.size - 1)
            val below = stack.lastOrNull()
            if (cur != null && below is Screen.Video) {
                com.lihuan.bili.AppController.resumeBvid = below.bvid
                com.lihuan.bili.AppController.resumeMs = videoSeek.remove(below.bvid) ?: 0L
                com.lihuan.bili.AppController.resumeFromStart = false
                // 还原上一级视频更外层的来源页（首页/搜索/空间…），下次再退才能落回它
                videoBackOrigin.remove(cur.bvid)?.let { videoFrom = it }
                videoResumeReturn = true
                screen = below
                return
            }
            videoResumeReturn = false
            exitVideoChain()
        }
        // 剪贴板：在外面（B 站官方 App）复制了视频链接，切回本 App 就弹一张卡问要不要播。
        // 冷启动读一次；之后每次窗口重新拿到焦点（从别的 App 切回来）再读一次 ——
        // 以前只认冷启动，用户复制完直接切回来是拿不到提示的，非得杀进程重进。
        val clipCtx = LocalContext.current
        var clipDone by remember { androidx.compose.runtime.mutableStateOf(false) }
        // 剪贴板里读到的 B 站视频（bv + 原文摘要）：不再直接跳，先弹一张卡问一句
        var clipAsk by remember { androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null) }
        var clipTick by remember { androidx.compose.runtime.mutableStateOf(0) }
        // 从后台回前台（窗口重新拿到焦点）就 tick 一次，触发下面的重新扫描
        val rootView = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.DisposableEffect(rootView) {
            val l = android.view.ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) clipTick += 1
            }
            rootView.viewTreeObserver.addOnWindowFocusChangeListener(l)
            onDispose {
                runCatching { rootView.viewTreeObserver.removeOnWindowFocusChangeListener(l) }
            }
        }
        // ★ 25.14：一起床就把云端解锁名单拉一遍（失败就算了，不影响别的）。
        // 以前是等点进「抖音 / AI剧」那一刻才拉，名单没到之前只能按本地旧名单判门口 ——
        // 作者 uid 明明在 GitHub 上，却先被当成没付过、弹出试用窗，点一下两年的试用就白烧了。
        // 顺手 settleTrial：名单里已经有的人，试用记录直接清掉（别再弹「试用中」）
        androidx.compose.runtime.LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(500)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.lihuan.bili.data.PayGate.refreshRemoteThrottled(clipCtx, 5 * 60_000L) }
            }
            runCatching { com.lihuan.bili.data.PayGate.settleTrial(clipCtx) }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            if (clipDone) return@LaunchedEffect
            // 设置里关掉就完全不管剪贴板；开着也只是「提示」，不自动播
            if (!com.lihuan.bili.data.Settings.clipOpenVideo) {
                clipDone = true
                return@LaunchedEffect
            }
            // 冷启动那一两秒窗口还没焦点，剪贴板会读到空串，所以重试几次
            repeat(4) { attempt ->
                kotlinx.coroutines.delay(if (attempt == 0) 350L else 650L)
                if (clipDone) return@LaunchedEffect
                if (screen !is Screen.Shell) return@LaunchedEffect
                val hit = clipReadBv(clipCtx)
                if (hit != null) {
                    clipDone = true
                    clipAsk = hit
                    return@LaunchedEffect
                }
            }
            clipDone = true
        }
        // 热启动：从 B 站复制完链接直接切回来，这里立刻扫一遍（同一条只问一次）
        androidx.compose.runtime.LaunchedEffect(clipTick) {
            if (clipTick == 0) return@LaunchedEffect
            if (!com.lihuan.bili.data.Settings.clipOpenVideo) return@LaunchedEffect
            if (clipAsk != null) return@LaunchedEffect
            kotlinx.coroutines.delay(180L)
            val hit = clipReadBv(clipCtx) ?: return@LaunchedEffect
            com.lihuan.bili.data.DebugLog.log("CLIP", "回到前台读到剪贴板 ${hit.first}，弹提示")
            clipAsk = hit
        }

        // 这一次进竖屏是不是从右下角圆球点开的（决定要不要从球的位置展开）
        var portraitOpenFromBall by remember { mutableStateOf(false) }
        // 从圆球点开竖屏时，球里那只热播放器直接交给竖屏第一页
        var portraitStartPlayer by remember {
            mutableStateOf<androidx.media3.exoplayer.ExoPlayer?>(null)
        }
        // 视频/竖屏自己管状态栏图标（黑底白图标），其余页面按主题来：
        // 浅色页面用深色图标，深色页面用浅色图标——以前离开视频页没恢复，白图标压在白色首页上看不清
        SystemBars(
            dark,
            screen is Screen.Video || screen is Screen.Portrait || screen is Screen.Live ||
                com.lihuan.bili.AppController.aiOpen || com.lihuan.bili.AppController.douyinOpen,
        )
        // 从视频页点 UP 头像进空间时，返回要回到那个视频，而不是一路退回首页
        var userFrom by remember { mutableStateOf<Screen>(Screen.Shell) }
        // 从空间/动态里点开专栏、图文：返回要回原页面，而不是直接甩回首页
        var webFrom by remember { mutableStateOf<Screen>(Screen.Shell) }
        var pgcFrom by remember { mutableStateOf<Screen>(Screen.Shell) }
        var portraitFrom by remember { mutableStateOf<Screen?>(null) }
        // 这条视频链最初的来源页（UP 空间、收藏夹、搜索、动态…）。
        // 竖屏是从详情页转进来的话，videoFrom 里还记着原页面；返回时按它落回去，
        // 同时让来源页一直留在下面不销毁 —— 否则返回的头一帧会先露出首页
        val videoOrigin: Screen? = when (val s = screen) {
            is Screen.Video -> videoFrom
            is Screen.Portrait -> if (portraitFrom is Screen.Video) videoFrom else portraitFrom
            else -> null
        }
        // 首页「竖屏」卡片点进来的展开动画：记下卡片在窗口里的矩形和封面，播完清空
        var heroFrom by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        var heroCover by remember { mutableStateOf("") }
        var heroKey by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val appScope = androidx.compose.runtime.rememberCoroutineScope()
        // 点开视频的那一刻就把详情和片源抢回来：进页面直接出画面，不用先看封面、再等转圈
        val warmVideo: (String) -> Unit = { bvid ->
            if (bvid.isNotBlank()) {
                appScope.launch {
                    runCatching { com.lihuan.bili.data.BiliApi.prefetchVideo(bvid) }
                }
            }
        }
        // 竖屏里点评论：评论是独立整页，返回要回到竖屏（从记录的位置接着播）
        var commentsFrom by remember { mutableStateOf<Screen?>(null) }

        // 全站链接出口：动态正文、评论区、文章正文里点到的链接都汇到这里，
        // 站内视频进播放页、专栏/图文进原生阅读页、其余开网页
        androidx.compose.runtime.SideEffect {
            com.lihuan.bili.ui.components.LinkOpener.handler = { link ->
                val from = screen
                val bv = Regex("BV[0-9A-Za-z]{10}").find(link)?.value
                // @人：正文/评论里点 @xxx 统一走这个口子。
                // bilibili://user/<mid>?name=xxx 直接进空间；只有名字没有 mid 的先去搜一下再进
                val atMid = Regex("""bilibili://(?:user|space)/(\d{3,})""")
                    .find(link)?.groupValues?.getOrNull(1)?.toLongOrNull()
                val atName = runCatching {
                    java.net.URLDecoder.decode(
                        link.substringAfter("name=", "").substringBefore("&"),
                        "UTF-8",
                    )
                }.getOrDefault("")
                when {
                    // 只带名字（老评论 / 富文本里没给 mid）：按名字搜一次，取第一个用户的 mid
                    atMid == null && link.startsWith("bilibili://user?name=") && atName.isNotBlank() -> {
                        appScope.launch {
                            val users = runCatching { BiliApi.search(atName, 1) }
                                .getOrNull()?.users.orEmpty()
                            val hit = users.firstOrNull()
                            if (hit != null && hit.mid > 0L) {
                                userFrom = from
                                push(Screen.User(hit.copy(name = hit.name.ifBlank { atName })))
                            }
                        }
                    }
                    atMid != null && atMid > 0L -> {
                        userFrom = from
                        push(
                            Screen.User(
                                SearchUser(mid = atMid, name = atName),
                            ),
                        )
                    }
                    bv != null -> {
                        warmVideo(bv)
                        if (from is Screen.Video) {
                            // 视频页里点评论/简介里的 BV：同样记下上一条的进度和来源，返回一级一级退
                            videoSeek[from.bvid] = com.lihuan.bili.player.PlayerHolder.position()
                            videoBackOrigin[bv] = videoFrom
                        }
                        videoResumeReturn = false
                        videoFrom = from
                        push(Screen.Video(bv))
                    }
                    isArticleLink(link) -> push(Screen.Article(link, "", from))
                    link.startsWith("http") -> {
                        webFrom = from
                        push(Screen.Web(link, ""))
                    }
                }
            }
        }

        // 启动后静默检查 Gitee 仓库更新；有新版弹出应用内下载安装弹窗
        var updateManifest by remember { mutableStateOf<Update.Manifest?>(null) }

        // 通知 / 灵动岛 / 系统媒体卡点进来：直接落到正在播放的视频
        val pendingVideo = AppController.pendingVideo
        LaunchedEffect(pendingVideo) {
            if (pendingVideo != null) {
                AppController.pendingVideo = null
                // 刚返回过的这一下别接通知跳转：否则"退出来又自己进了一条视频"
                if (!backAllowed()) return@LaunchedEffect
                val current = screen
                if (current is Screen.Video && current.bvid == pendingVideo.first) return@LaunchedEffect
                com.lihuan.bili.ui.components.MiniReturn.hide()
                videoFrom = if (current is Screen.Video) Screen.Shell else current
                push(Screen.Video(pendingVideo.first, pendingVideo.second))
            }
        }

        // 点了新消息通知：直接落到消息页（已经在消息页就不重复压栈）
        val pendingMessages = AppController.pendingMessages
        LaunchedEffect(pendingMessages) {
            if (pendingMessages) {
                AppController.pendingMessages = false
                val current = screen
                if (current is Screen.Messages || current is Screen.Chat) return@LaunchedEffect
                push(Screen.Messages)
            }
        }

        // 返回手势的实时进度（0..1）：Android 13+ 打开预测性返回后，侧滑返回时整层跟手缩小，
        // 手势中途松手会自己弹回去，滑到底才真的退到首页
        var backProgress by remember { mutableFloatStateOf(0f) }

        // 护眼暖色：整窗盖一层很淡的暖光，不改系统色温、不影响别家 App
        val warmAlpha = when (com.lihuan.bili.data.Settings.warmLevel) {
            1 -> 0.05f
            2 -> 0.09f
            3 -> 0.14f
            else -> 0f
        }
        // 做梦模式：到点弹一次提醒（不压暗屏幕）。
        // 「今晚已经应答」= 内存里记的那一晚 + 配置里存的那一晚，任一对上就不再弹；
        // 所以点过「继续观看」之后整晚都安静，杀进程重进也一样，改生效时间也不会再返弹。
        val night = com.lihuan.bili.data.rememberNightActive()
        val nightCtx = androidx.compose.ui.platform.LocalContext.current
        // 设置页点「试一下」只弹一次，弹完就清标记，不会因为界面重建又冒出来
        val previewAsked = com.lihuan.bili.data.NightMode.previewAsked
        // 正在设置页敲自定义时间时先按住，等点了「确定」再按新时间精确弹
        val editingTime = com.lihuan.bili.data.NightMode.editingTime
        val wantNightDialog = previewAsked ||
            (night.value && !editingTime && !com.lihuan.bili.data.NightMode.answeredNow())
        // 弹窗一出来就先把正在放的声音按住：详情页 / 竖屏 / 直播 / 首页预览全都按一遍，
        // 而且记下来「本来在播」，点「继续观看」时接着放
        androidx.compose.runtime.LaunchedEffect(wantNightDialog) {
            if (wantNightDialog) {
                runCatching { com.lihuan.bili.player.PlayerHolder.pauseForNight() }
                runCatching { com.lihuan.bili.ui.home.FeedPreview.pauseForNight() }
            }
        }
        // 弹窗是独立的 Dialog 窗口，压在视频页上面也看得见；两个选项之外没有退路
        if (wantNightDialog) {
            com.lihuan.bili.ui.components.NightDialog(
                onContinue = {
                    // 记成「今晚已应答」：内存 + 配置双写，这一晚不再弹，重启也不弹
                    if (night.value) com.lihuan.bili.data.NightMode.markAnswered()
                    com.lihuan.bili.data.NightMode.clearPreview()
                    // 刚才是因为弹窗才停的，选「继续观看」就自动接着播
                    runCatching { com.lihuan.bili.player.PlayerHolder.resumeAfterNight() }
                    runCatching { com.lihuan.bili.ui.home.FeedPreview.resumeAfterNight() }
                },
                onSleep = {
                    if (night.value) com.lihuan.bili.data.NightMode.markAnswered()
                    com.lihuan.bili.data.NightMode.clearPreview()
                    com.lihuan.bili.data.NightMode.quitApp(nightCtx)
                },
            )
        }
        // 连续观看提醒：真的在播（详情页/竖屏/直播/首页封面预览）才算时间，
        // 每 5 秒喂一次；看满 45 分钟弹一张暖色小卡片
        androidx.compose.runtime.LaunchedEffect(Unit) {
            while (true) {
                val petPlaying = com.lihuan.bili.player.PlayerHolder.isPlaying ||
                    com.lihuan.bili.ui.home.FeedPreview.isPlaying
                com.lihuan.bili.data.WatchRest.tick(petPlaying)
                // 屏幕上那只小家伙也看这个：在播片就更容易抱爆米花看片，刚暂停就歪头等你
                com.lihuan.bili.data.PetSignal.update(
                    playingNow = petPlaying,
                    wantsPlayNow = com.lihuan.bili.player.PlayerHolder.wantsPlay ||
                        com.lihuan.bili.ui.home.FeedPreview.isPlaying,
                )
                kotlinx.coroutines.delay(5_000)
            }
        }
        val restWanted = com.lihuan.bili.data.WatchRest.wanted
        if (restWanted && !wantNightDialog) {
            com.lihuan.bili.ui.components.RestCard(
                minutes = (com.lihuan.bili.data.WatchRest.watchedMs / 60_000L).toInt().coerceAtLeast(45),
                onWalk = {
                    // 起身活动过，重新算一轮
                    com.lihuan.bili.data.WatchRest.acknowledge()
                    runCatching { com.lihuan.bili.ui.components.Haptics.tick() }
                },
                onSnooze = {
                    com.lihuan.bili.data.WatchRest.snooze()
                    runCatching { com.lihuan.bili.ui.components.Haptics.tick() }
                },
                onDisable = {
                    com.lihuan.bili.data.WatchRest.disable()
                    android.widget.Toast
                        .makeText(nightCtx, "已关闭连续观看提醒，可在设置里重新打开", android.widget.Toast.LENGTH_SHORT)
                        .show()
                },
            )
        }
        // 兜底返回：只给「自己没有 BackHandler」的那几页用。
        // 这里以前写的是 enabled = screen != Shell，问题很大：OnBackPressedDispatcher
        // 后来者优先，而 setEnabled(true) 会把回调重新排到队尾——从首页进直播/视频时，
        // 这个兜底刚好在这一刻被重新启用，就排到了直播页/播放页自己的回调后面，
        // 一次返回直接走它 => 直播页没有收回动画、不落小球，一下就甩回首页。
        // 现在只在真正没有页面级 BackHandler 的屏上启用（设置/登录/收藏夹/下载/关注直播/
        // 关注列表/统计/消息/竖屏评论），其余页面各管各的。
        val needBackFallback = screen is Screen.Settings || screen is Screen.Login ||
            screen is Screen.Collection || screen is Screen.Downloads ||
            screen is Screen.LiveFollows || screen is Screen.LiveTags || screen is Screen.Relations ||
            screen is Screen.Stats || screen is Screen.Messages ||
            screen is Screen.MyDynamics ||
            screen is Screen.PortraitComments
        androidx.activity.compose.BackHandler(enabled = needBackFallback) { backOne() }


        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = backProgress
                    if (p > 0f) {
                        // 跟手缩放 + 轻微左移、变淡，就是系统「返回上一级」那种退后感
                        val s = 1f - 0.055f * p
                        scaleX = s
                        scaleY = s
                        translationX = -6.dp.toPx() * p
                        alpha = 1f - 0.10f * p
                    }
                }
                .background(AppColors.page)
                .drawWithContent {
                    drawContent()
                    if (warmAlpha > 0f) {
                        drawRect(androidx.compose.ui.graphics.Color(0xFFFF9A3C).copy(alpha = warmAlpha))
                    }
                },
        ) {
            // 首页常驻：视频页以浮层形式盖在上面，返回时底层列表与封面保持原样，不重新加载
            MainShell(
                // 只有首页真的在最上面时它才接管返回键（见 MainShell 里 backEnabled 的说明）
                backEnabled = screen === Screen.Shell,
                onOpenVideo = { bvid, title ->
                    warmVideo(bvid)
                    videoFrom = Screen.Shell
                    push(Screen.Video(bvid, title))
                },
                onOpenUser = { mid, name, face ->
                    userFrom = Screen.Shell
                    push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                },
                onOpenLive = { roomId, title -> push(Screen.Live(roomId, title)) },
                onOpenWeb = { url, title ->
                    val from = screen
                    if (isArticleLink(url)) {
                        push(Screen.Article(url, title, from))
                    } else {
                        webFrom = from
                        push(Screen.Web(url, title))
                    }
                },
                onOpenDynamic = { entry ->
                    val from = screen
                    push(Screen.DynamicDetail(entry, from))
                },
                onOpenSettings = { push(Screen.Settings) },
                onOpenLogin = { push(Screen.Login) },
                onOpenCollection = { kind, title, mediaId ->
                    push(Screen.Collection(kind, title, mediaId))
                },
                onOpenPgc = { seasonId, title ->
                    pgcFrom = Screen.Shell
                    push(Screen.Pgc(seasonId, title))
                },
                onOpenPgcRank = { kind ->
                    push(Screen.PgcRank(kind))
                },
                onOpenSearch = { push(Screen.Search) },
                onOpenTag = { tag -> push(Screen.SearchQuery(tag)) },
                onOpenMessages = { push(Screen.Messages) },
                onOpenComments = { bvid, title ->
                    warmVideo(bvid)
                    videoFrom = Screen.Shell
                    push(Screen.Video(bvid, title, showComment = true))
                },
                onOpenRelations = { mid, kind, title -> push(Screen.Relations(mid, kind, title)) },
                onOpenPortrait = { item ->
                    // 首页标了「竖屏」的卡片：点进去直接竖屏播放，不先进详情页
                    // 先把卡片矩形记下来，竖屏页盖上来之前用它做一次"卡片长满全屏"的展开
                    if (com.lihuan.bili.ui.NavGeo.valid) {
                        heroFrom = com.lihuan.bili.ui.NavGeo.rect
                        heroCover = item.cover
                        heroKey += 1
                    }
                    // 点击的这一刻就开始拉取流，等竖屏页取流时直接命中缓存，省掉一次往返
                    appScope.launch {
                        runCatching { BiliApi.prefetchPlay(item.bvid, item.cid) }
                    }
                    com.lihuan.bili.ui.video.PortraitMeta.put(item)
                    portraitOpenFromBall = false
                    portraitStartPlayer = null
                    portraitFrom = Screen.Shell
                    com.lihuan.bili.ui.components.MiniReturn.releaseHandoff()
                    com.lihuan.bili.ui.components.MiniReturn.hide()
                    // 竖屏页自己会带着展开进度进场（从卡片矩形长到全屏），所以立刻切屏，
                    // 第一帧看到的就是"卡片位置上的竖屏页"，不再有首页干等的一段
                    push(Screen.Portrait(item.bvid, item.title, item.cover))
                },
                onOpenLiveFollows = { push(Screen.LiveFollows) },
                onOpenLiveTags = { push(Screen.LiveTags) },
                onOpenDownloads = { push(Screen.Downloads) },
                onOpenStats = { push(Screen.Stats) },
                onOpenMyDynamics = { push(Screen.MyDynamics) },
            )

            // 二级页面：淡入上浮呈现
            AnimatedVisibility(
                visible = screen is Screen.Settings,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                SettingsPage(onBack = { backOne(Screen.Shell) })
            }

            AnimatedVisibility(
                visible = screen is Screen.Login,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                LoginPage(onBack = { backOne(Screen.Shell) })
            }

            AnimatedVisibility(
                visible = screen is Screen.Collection || videoOrigin is Screen.Collection,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val collection = (screen as? Screen.Collection) ?: (videoOrigin as? Screen.Collection)
                if (collection != null) {
                    CollectionPage(
                        kind = collection.kind,
                        title = collection.title,
                        mediaId = collection.mediaId,
                        onBack = { backOne(Screen.Shell) },
                        onOpenVideo = { bvid ->
                            warmVideo(bvid)
                            videoFrom = screen
                            push(Screen.Video(bvid))
                        },
                    )
                }
            }

            // 空间页/它的文章、动态详情压在搜索页上面时，搜索页本身还留在下面
            val searchUnder = (screen is Screen.User &&
                (searchFrom is Screen.Search || searchFrom is Screen.SearchQuery)) ||
                ((screen as? Screen.Article)?.from is Screen.User &&
                    (searchFrom is Screen.Search || searchFrom is Screen.SearchQuery)) ||
                ((screen as? Screen.DynamicDetail)?.from is Screen.User &&
                    (searchFrom is Screen.Search || searchFrom is Screen.SearchQuery))
            AnimatedVisibility(
                visible = screen is Screen.Search || screen is Screen.SearchQuery ||
                    // 从搜索进视频/竖屏时搜索页留在下面不销毁：返回时能直接看到刚才的关键词和结果，
                    // 不用重新请求一遍（以前一进视频就销毁，回来等于重新搜一次）
                    videoOrigin is Screen.Search || videoOrigin is Screen.SearchQuery ||
                    searchUnder,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val keyword = ((screen as? Screen.SearchQuery) ?: (searchFrom as? Screen.SearchQuery))
                    ?.query.orEmpty()
                SearchPage(
                    initialQuery = keyword,
                    // 压在空间/文章/动态详情/视频下面时交还返回键，否则一次返回会被它抢走两层
                    backActive = screen is Screen.Search || screen is Screen.SearchQuery,
                    onBack = { backOne() },
                    onOpenVideo = { bvid, title ->
                        warmVideo(bvid)
                        videoFrom = screen
                        push(Screen.Video(bvid, title))
                    },
                    onOpenUser = { user ->
                        // 记住搜索这一屏，返回时整页原样还在（关键词、结果、滚动位置）
                        searchFrom = screen
                        // 空间页的返回兜底就是搜索页，不是首页
                        userFrom = screen
                        push(Screen.User(user))
                    },
                    onOpenPgc = { id, title ->
                        pgcFrom = screen
                        push(Screen.Pgc(id, title))
                    },
                )
            }

            AnimatedVisibility(
                visible = screen is Screen.Web,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val web = screen as? Screen.Web
                if (web != null) {
                    WebPage(url = web.url, title = web.title, onBack = { backOne(webFrom) })
                }
            }

            AnimatedVisibility(
                visible = screen is Screen.PgcRank,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val rank = screen as? Screen.PgcRank
                if (rank != null) {
                    com.lihuan.bili.ui.pgc.PgcRankPage(
                        kind = rank.kind,
                        onBack = { backOne(Screen.Shell) },
                        onOpenSeason = { id, t ->
                            // 从榜单点进某一季：返回时回到榜单，不是直接回首页
                            pgcFrom = Screen.PgcRank(rank.kind)
                            push(Screen.Pgc(id, t))
                        },
                    )
                }
            }

            AnimatedVisibility(
                // 从选集页点进播放后，选集页留在底下不销毁，返回时直接回到这一季的剧集列表
                visible = screen is Screen.Pgc || videoOrigin is Screen.Pgc,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val pgc = (screen as? Screen.Pgc) ?: (videoOrigin as? Screen.Pgc)
                if (pgc != null) {
                    com.lihuan.bili.ui.pgc.PgcDetailPage(
                        seasonId = pgc.seasonId,
                        title = pgc.title,
                        // 在播放页底下时交还返回键
                        backActive = screen is Screen.Pgc,
                        onBack = {
                            // 走统一退层：从搜索/榜单点进来的回那一屏，从首页点进来的回首页
                            backOne(if (pgcFrom is Screen.Shell) Screen.Shell else pgcFrom)
                        },
                        onOpenEpisode = { bvid, title, epId ->
                            // 记住这集对应的 ep_id：番剧取流要走 pgc 接口，播放页只拿得到 bvid
                            com.lihuan.bili.data.PgcCtx.put(bvid, epId)
                            videoFrom = screen
                            push(Screen.Video(bvid, title))
                        },
                        onOpenVideo = { bvid, title ->
                            videoFrom = screen
                            push(Screen.Video(bvid, title))
                        },
                    )
                }
            }

            AnimatedVisibility(
                // 进私信 / 播放时消息页留在底下不销毁：返回直接复用原来那份列表，
                // 不然每次返回都要重新拉一遍、先闪一屏骨架
                visible = screen is Screen.Messages || screen is Screen.Chat ||
                    videoOrigin is Screen.Messages,
                // 直接出现，不做任何位移/淡入：之前那点向上滑动（it/14）在真机上看着就是
                // 「点进去弹一下」，而且滑动中间那条缝会把底下的「我的」露出来
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                MessagesPage(
                    onBack = { backOne(Screen.Shell) },
                    onOpenVideo = { bvid, title ->
                        userFrom = Screen.Messages
                        videoFrom = screen
                        push(Screen.Video(bvid, title))
                    },
                    onOpenUser = { mid, name, face ->
                        userFrom = Screen.Messages
                        push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                    },
                    onOpenChat = { mid, name, face -> push(Screen.Chat(mid, name, face)) },
                    onOpenVideoAtComment = { bvid, title, rpid, root ->
                        // 记下要定位的评论，视频页起来后自己滚过去
                        AppController.pendingComment = rpid to root
                        userFrom = Screen.Messages
                        videoFrom = screen
                        push(Screen.Video(bvid, title))
                    },
                )
            }

            AnimatedVisibility(
                visible = screen is Screen.Chat,
                enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 12 },
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 12 },
            ) {
                val chat = screen as? Screen.Chat
                if (chat != null) {
                    com.lihuan.bili.ui.messages.ChatPage(
                        mid = chat.mid,
                        name = chat.name,
                        face = chat.face,
                        onBack = { backOne(Screen.Messages) },
                        onOpenVideo = { bvid, title ->
                            if (bvid.isNotBlank()) {
                                // 私信里点分享的视频卡片：进视频页，返回落消息页
                                userFrom = Screen.Messages
                                videoFrom = Screen.Messages
                                push(Screen.Video(bvid, title))
                            }
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = screen is Screen.Relations,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val relations = screen as? Screen.Relations
                if (relations != null) {
                    RelationsPage(
                        mid = relations.mid,
                        kind = relations.kind,
                        title = relations.title,
                        onBack = { backOne(Screen.Shell) },
                        onOpenUser = { mid, name, face ->
                            userFrom = Screen.Relations(relations.mid, relations.kind, relations.title)
                            push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = screen is Screen.Downloads,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                DownloadsPage(
                    onBack = { backOne(Screen.Shell) },
                    onOpenVideo = { bvid, cid ->
                        // 从离线缓存点进来：直接把要播的那一分P带过去，播放页优先读本地文件
                        if (cid > 0L) com.lihuan.bili.AppController.resumeCid = cid
                        videoFrom = screen
                        push(Screen.Video(bvid))
                    },
                )
            }

            AnimatedVisibility(
                visible = screen is Screen.LiveFollows,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                LiveFollowsPage(
                    onBack = { backOne(Screen.Shell) },
                    onOpenRoom = { roomId, title -> push(Screen.Live(roomId, title)) },
                )
            }

            AnimatedVisibility(
                visible = screen is Screen.LiveTags,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                com.lihuan.bili.ui.live.LiveTagsPage(onBack = { backOne(Screen.Shell) })
            }

            AnimatedVisibility(
                // 从空间点进视频后，空间页要像搜索页那样留在视频底下，
                // 否则关闭动画缩回去时底层只剩常驻首页，收错背景、看着发飘
                // 文章页同理：空间页留在下面不销毁，返回时还是在刚才那个 tab、那个位置
                visible = screen is Screen.User || videoOrigin is Screen.User ||
                    (screen as? Screen.Article)?.from is Screen.User ||
                    (screen as? Screen.DynamicDetail)?.from is Screen.User,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val user = screen as? Screen.User
                val retainedUser = videoOrigin as? Screen.User
                val articleUser = (screen as? Screen.Article)?.from as? Screen.User
                val detailUser = (screen as? Screen.DynamicDetail)?.from as? Screen.User
                val targetUser = user ?: retainedUser ?: articleUser ?: detailUser
                if (targetUser != null) {
                    UserPage(
                        user = targetUser.user,
                        // 视频/文章/动态详情压在上面时，空间页不能抢返回键
                        backActive = screen is Screen.User,
                        onBack = {
                            // 退一层就够：空间页可能是从搜索、动态、视频点进来的
                            backOne(userFrom)
                        },
                        onOpenVideo = { bvid, title ->
                            warmVideo(bvid)
                            videoFrom = screen
                            push(Screen.Video(bvid, title))
                        },
                        onOpenWeb = { url, title ->
                            val from = Screen.User(targetUser.user)
                            if (isArticleLink(url)) {
                                push(Screen.Article(url, title, from))
                            } else {
                                webFrom = from
                                push(Screen.Web(url, title))
                            }
                        },
                        onOpenDynamic = { entry ->
                            val from = Screen.User(targetUser.user)
                            push(Screen.DynamicDetail(entry, from))
                        },
                    )
                }
            }

            // 动态详情：压在动态流/空间页上面，返回原样回到刚才那条的位置
            AnimatedVisibility(
                visible = screen is Screen.DynamicDetail,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val detail = screen as? Screen.DynamicDetail
                if (detail != null) {
                    com.lihuan.bili.ui.dynamic.DynamicDetailPage(
                        entry = detail.entry,
                        onBack = { backOne(detail.from) },
                        onOpenUser = { mid, name, face ->
                            userFrom = detail.from
                            push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                        },
                    )
                }
            }

            // 文章页放最后：压在空间页/搜索结果上面，返回时底下那层原样还在
            AnimatedVisibility(
                visible = screen is Screen.Article,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                val article = screen as? Screen.Article
                if (article != null) {
                    com.lihuan.bili.ui.article.ArticlePage(
                        url = article.url,
                        titleHint = article.title,
                        // 回进来时的那一层（空间动态 tab），绝不甩回首页
                        onBack = { backOne(article.from) },
                        onOpenLink = { link ->
                            val from = article
                            val bv = Regex("BV[0-9A-Za-z]{10}").find(link)?.value
                            if (bv != null) {
                                warmVideo(bv)
                                videoFrom = from
                                push(Screen.Video(bv))
                            } else if (link.startsWith("http")) {
                                webFrom = from
                                push(Screen.Web(link, ""))
                            }
                        },
                    )
                }
            }

            // 我的动态：自己发过 / 转过的动态，和「观看历史」同一层。
            // 它画在视频层下面（见下面的视频块），并且从这一页点开视频时继续留在组合里不销毁：
            // 视频收回时直接露出原来那一屏列表，不会再先闪一下「我的」页、再跳回我的动态
            val myDynUnderMedia = (screen is Screen.Video && videoFrom is Screen.MyDynamics) ||
                (screen is Screen.Portrait && portraitFrom is Screen.MyDynamics)
            AnimatedVisibility(
                visible = screen is Screen.MyDynamics || myDynUnderMedia,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                com.lihuan.bili.ui.dynamic.MyDynamicsPage(
                    onBack = { backOne(Screen.Shell) },
                    onOpenVideo = { bv, title ->
                        // 和动态流完全同一条路：先抢详情/片源，再按卡片的矩形展开
                        warmVideo(bv)
                        videoFrom = Screen.MyDynamics
                        push(Screen.Video(bv, title))
                    },
                    onOpenPortrait = { item ->
                        com.lihuan.bili.ui.video.PortraitMeta.put(item)
                        portraitOpenFromBall = false
                        portraitStartPlayer = null
                        portraitFrom = Screen.MyDynamics
                        com.lihuan.bili.ui.components.MiniReturn.releaseHandoff()
                        com.lihuan.bili.ui.components.MiniReturn.hide()
                        push(Screen.Portrait(item.bvid, item.title, item.cover))
                    },
                    onOpenUser = { mid, name, face ->
                        userFrom = Screen.MyDynamics
                        push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                    },
                    onOpenWeb = { url, title ->
                        val from = Screen.MyDynamics
                        if (isArticleLink(url)) {
                            push(Screen.Article(url, title, from))
                        } else {
                            webFrom = from
                            push(Screen.Web(url, title))
                        }
                    },
                    // 转发/图文动态点进去看原文：走 App 内动态详情页，不跳 WebView
                    onOpenDynamic = { e -> push(Screen.DynamicDetail(e, Screen.MyDynamics)) },
                )
            }

            // 视频返回后落在右下角的小卡：点一下直接展开回播放页（设置里可关）
            if (screen !is Screen.Video && screen !is Screen.Live &&
                com.lihuan.bili.data.Settings.miniBall
            ) {
                com.lihuan.bili.ui.components.MiniReturnBubble(
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) { bounds ->
                    // 刚做完一次返回手势的这一下不接：手指还停在屏幕边上，
                    // 球又正好落在那一片，偶尔会被当成"点了小球"而立刻弹回播放页
                    if (!backAllowed()) return@MiniReturnBubble
                    if (bounds.width > 0f && bounds.height > 0f) {
                        NavGeo.remember(bounds, com.lihuan.bili.ui.components.MiniReturn.cover)
                    }
                    videoFrom = screen
                    com.lihuan.bili.ui.components.MiniReturn.hide()
                    val ballBvid = com.lihuan.bili.ui.components.MiniReturn.bvid
                    val ballTitle = com.lihuan.bili.ui.components.MiniReturn.title
                    val ballCover = com.lihuan.bili.ui.components.MiniReturn.cover
                    // 从哪来回哪去：竖屏收出来的球，点开回竖屏继续滑；详情页收出来的球才回详情页
                    if (com.lihuan.bili.ui.components.MiniReturn.origin ==
                        com.lihuan.bili.ui.components.MiniReturn.Origin.PORTRAIT
                    ) {
                        // 球里那只播放器还没释放：直接交给竖屏第一页，画面是热的，不会先黑一下
                        val hot = com.lihuan.bili.ui.components.MiniReturn.handoff
                        runCatching {
                            if (hot != null) {
                                com.lihuan.bili.ui.video.PortraitSeek.put(
                                    ballBvid, hot.currentPosition,
                                )
                            }
                        }
                        com.lihuan.bili.ui.components.MiniReturn.dropHandoff()
                        portraitStartPlayer = hot
                        portraitOpenFromBall = true
                        portraitFrom = screen
                        push(Screen.Portrait(ballBvid, ballTitle, ballCover))
                    } else if (com.lihuan.bili.ui.components.MiniReturn.origin ==
                        com.lihuan.bili.ui.components.MiniReturn.Origin.LIVE
                    ) {
                        // 直播收出来的球：回原房间，播放器还在播，不用重新拉流
                        val room = com.lihuan.bili.ui.components.MiniReturn.roomId
                        com.lihuan.bili.ui.components.MiniReturn.dropHandoff()
                        // 把球的矩形交给直播页当进场起点，展开动画才和视频页一致；
                        // 不记这一笔，直播页拿不到起点就是"啪"一下整屏黑
                        if (bounds.width > 0f && bounds.height > 0f) {
                            NavGeo.remember(bounds, ballCover)
                        }
                        if (room > 0L) push(Screen.Live(room, ballTitle))
                    } else {
                        com.lihuan.bili.ui.components.MiniReturn.releaseHandoff()
                        // 从圆球点开：来源就是球底下这一页，别沿用上一条视频链的来源页
                        videoFrom = screen
                        push(Screen.Video(ballBvid, ballTitle))
                    }
                }
            }

            // 视频 / 直播：自身带「从卡片展开、返回收回」动画，动画结束后才移出组合
            val video = screen as? Screen.Video
            SideEffect {
                AppController.videoOpen = video != null
                AppController.mediaPageOpen = video != null || screen is Screen.Portrait
                AppController.portraitOpen = screen is Screen.Portrait
            }
            if (video != null) {
                // ★ 25.63.93：栈里这一层的下面一层还是视频 → 说明是从上一条视频点进来的。
                // 返回时一级一级退回上一条视频页，而不是一下弹回首页/搜索
                val vIdx = stack.indexOfLast { it == video }
                val hasPrevVideo = vIdx > 0 && stack[vIdx - 1] is Screen.Video
                // 平板/折叠屏展开态且从首页进来：左列表右详情，不再整屏盖住首页。
                // 只认「最短边 ≥ 600dp」的平板/折叠屏：直板机横过来宽度也过 720，以前会在这个瞬间被切成分栏，
                // 竖屏点全屏→转横屏→看到的却是分栏详情，就是这个原因
                val cfgNow = LocalConfiguration.current
                val splitBase = videoFrom is Screen.Shell &&
                    cfgNow.smallestScreenWidthDp >= 600 && cfgNow.screenWidthDp >= 720
                // 分栏里点了全屏：这一层铺满整窗，左侧列表不再露出来
                var paneFull by remember(video.bvid) { mutableStateOf(false) }
                // 播放页正在播收回动画：这段时间不拦点击，动画被打断也不会把整层卡死
                var videoClosing by remember { mutableStateOf(false) }
                val split = splitBase && !paneFull
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (split || videoClosing) Modifier else Modifier.blockClicks())
                ) {
                    Box(
                        modifier = if (split) {
                            Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .fillMaxWidth(0.62f)
                                .shadow(18.dp, RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                                .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                                .background(AppColors.card)
                        } else {
                            Modifier.fillMaxSize()
                                .then(if (splitBase) Modifier.background(AppColors.card) else Modifier)
                        }
                    ) {
                    // 详情页专用字号：只作用于播放页（标题/简介/评论区/楼中楼），其它页面仍用全局字号
                    com.lihuan.bili.ui.DetailFontScale {
                    VideoPage(
                        bvid = video.bvid,
                        initialComment = video.showComment,
                        paneMode = splitBase,
                        paneFull = paneFull,
                        onPaneFull = { paneFull = it },
                        onClosingChange = { videoClosing = it },
                        // 返回走「收回」动画：开着小球就落成右下角圆球，关了就收回后回上一层。
                        // 但下面还有上一条视频（相关推荐/评论 BV 链）时直接切回上一条视频页，不落球、不收回
                        minimizeOnBack = !splitBase && !hasPrevVideo,
                        // 第一次进这个视频（首页、搜索、收藏夹、UP 空间、动态…）遇到竖屏视频就直接进竖屏播放；
                        // 只有「视频页/竖屏页里再点详情」不算，否则两个页面会互相弹；
                        // 从上一条视频退回来的也不自动再跳竖屏（否则刚退回来又被弹进竖屏页）
                        autoPortrait = !videoResumeReturn &&
                            videoFrom !is Screen.Video && videoFrom !is Screen.Portrait,
                        onBack = {
                            // 一级一级往上退：下面还有视频就回上一条（接着上次进度播），
                            // 没有视频了才整链退出回到来源页
                            backVideoLevel()
                        },
                        onOpenVideo = { next ->
                            val current = screen
                            videoResumeReturn = false
                            if (current is Screen.Video) {
                                // 链式进视频：记住当前这条的进度，以及它更外层的来源
                                videoSeek[current.bvid] = com.lihuan.bili.player.PlayerHolder.position()
                                videoBackOrigin[next] = videoFrom
                                videoFrom = current
                            } else {
                                videoFrom = Screen.Shell
                            }
                            push(Screen.Video(next))
                        },
                        // 合集/分P 换集：来源页保持不变。以前这里也走 onOpenVideo，
                        // 于是 videoFrom 变成了「上一个视频」，minimizeOnBack 判成 false，
                        // 按返回直接闪回首页、既没有收回动画也不会落成右下角那个球
                        onSwitchEpisode = { next ->
                            videoResumeReturn = false
                            val current = screen
                            if (current is Screen.Video && next.isNotBlank() && next != current.bvid) {
                                videoSeek[current.bvid] = com.lihuan.bili.player.PlayerHolder.position()
                                videoBackOrigin[next] = videoFrom
                                videoFrom = current
                                push(Screen.Video(next))
                            }
                        },
                        onOpenUser = { mid, name, face ->
                            // 不能把 userFrom 记成当前这个 Video，否则 User→Video→User 互相指，返回键永远退不出去
                            val from = videoFrom
                            when {
                                // 点开的正好就是视频来源那个人的空间：直接回去，别再叠一层
                                from is Screen.User && from.user.mid == mid -> jumpTo(from)
                                from is Screen.User || from is Screen.Video -> {
                                    userFrom = Screen.Shell
                                    push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                                }
                                else -> {
                                    userFrom = from
                                    push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                                }
                            }
                        },
                        onOpenTag = { tag ->
                            // 点简介下面的标签 = 按这个标签搜，直接进搜索页
                            push(Screen.SearchQuery(tag))
                        },
                        onOpenPortrait = { title, cover ->
                            // 右下角竖屏按钮：整屏上下滑的竖屏 feed
                            // 先标记保留主播放器：详情页离场时别释放，竖屏第一条复用这条流
                            com.lihuan.bili.player.PlayerHolder.preserveOnLeave = true
                            portraitOpenFromBall = false
                            portraitStartPlayer = null
                            portraitFrom = screen
                            // 圆球里要是还留着上一段的播放器（竖屏收球后没关掉就点开了新视频），
                            // 这里先收掉，别让它跟着一起响
                            com.lihuan.bili.ui.components.MiniReturn.releaseHandoff()
                            com.lihuan.bili.ui.components.MiniReturn.hide()
                            com.lihuan.bili.ui.video.PortraitSeek.put(
                                video.bvid,
                                com.lihuan.bili.player.PlayerHolder.position(),
                            )
                            push(Screen.Portrait(video.bvid, title, cover))
                        },
                    )
                    }
                    }
                }
            }

            // 观看数据：二级页面，和设置同一套淡入上浮
            AnimatedVisibility(
                visible = screen is Screen.Stats,
                enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 },
                exit = fadeOut(tween(140)),
            ) {
                com.lihuan.bili.ui.mine.StatsPage(onBack = { backOne(Screen.Shell) })
            }

            val portrait = screen as? Screen.Portrait
            if (portrait != null) {
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.fillMaxSize().blockClicks()
                ) {
                    // 从首页竖屏卡片进来时，整个竖屏页（而不是一张封面）从卡片矩形长到全屏：
                    // 放大过程中里面已经是真画面，不会出现"先放大一张图、再换成播放页"的两段感
                    val fromRect = heroFrom
                    val heroP = remember(heroKey) {
                        androidx.compose.animation.core.Animatable(if (fromRect == null) 1f else 0f)
                    }
                    LaunchedEffect(heroKey) {
                        if (heroFrom != null) {
                            heroP.animateTo(
                                1f,
                                androidx.compose.animation.core.tween(
                                    com.lihuan.bili.ui.OpenDuration,
                                    easing = com.lihuan.bili.ui.OpenEasing,
                                ),
                            )
                            heroFrom = null
                        }
                    }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val fullW = with(density) { maxWidth.toPx() }
                    val fullH = with(density) { maxHeight.toPx() }
                    // 和横屏详情页同一套：整页当作一个共享元素，只改这一层的缩放/位移/裁剪，
                    // 宽高用同一个比例（卡片宽 / 屏宽），所以永远不会被拉扁拉长
                    val cardW = (fromRect?.width ?: fullW).coerceAtLeast(1f)
                    val cardH = (fromRect?.height ?: (fullW * 9f / 16f)).coerceAtLeast(1f)
                    val cardLeft = fromRect?.left ?: 0f
                    val cardTop = fromRect?.top ?: 0f
                    val startScale = (cardW / fullW).coerceIn(0.2f, 1f)
                    // 不垫整屏黑底：首页常驻在下面，竖屏页缩成小球那几帧四周露出的应该是
                    // 首页（和横屏详情页一致），而不是一整块黑。之前这层黑底把首页全挡住，
                    // 就是"退小球时整个背景黑一帧"的来源。竖屏页自己的黑底会随收起淡出。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val v = heroP.value
                                if (v < 1f) {
                                    val s = startScale + (1f - startScale) * v
                                    scaleX = s
                                    scaleY = s
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                                    translationX = cardLeft * (1f - v)
                                    translationY = cardTop * (1f - v)
                                    clip = v < 0.999f
                                    // 裁剪高度从卡片高度长到全屏，高度也是按同一个比例换算，
                                    // 所以"卡片那么高"到"整屏"之间不会出现被压扁的一帧
                                    shape = PortraitHeroShape(
                                        height = (cardH + (fullH - cardH) * v) / s,
                                        radius = 16f * (1f - v) / s,
                                    )
                                }
                            },
                    ) {
                    // 竖屏播放页同样属于「播放页」：字号跟着播放页字号走，评论区与楼中楼一起放大
                    com.lihuan.bili.ui.DetailFontScale {
                    com.lihuan.bili.ui.video.PortraitPage(
                        openFromBall = portraitOpenFromBall,
                        startPlayer = portraitStartPlayer,
                        start = com.lihuan.bili.ui.video.PortraitMeta.get(portrait.bvid)?.let { meta ->
                            com.lihuan.bili.ui.video.PortraitItem(
                                bvid = portrait.bvid,
                                aid = meta.aid,
                                cid = meta.cid,
                                title = portrait.title.ifBlank { meta.title },
                                cover = portrait.cover.ifBlank { meta.cover },
                                upMid = meta.upMid,
                                upName = meta.upName,
                                upFace = meta.upFace,
                                views = meta.views,
                                durationSec = meta.durationSec,
                                pubDate = meta.pubDate,
                            )
                        } ?: com.lihuan.bili.ui.video.PortraitItem(
                            bvid = portrait.bvid,
                            title = portrait.title,
                            cover = portrait.cover,
                        ),
                        // 从详情页切进来时接着详情页播到的位置播
                        startMs = com.lihuan.bili.ui.video.PortraitSeek.get(portrait.bvid),
                        onBack = { backBvid, backMs ->
                            // 竖屏按返回不回详情页，但要回到这条视频链真正的来源页：
                            // 从搜索点进来的回搜索（搜索关键词和结果都还在），
                            // 从首页卡片/首页竖屏进来的回首页。以前这里一律写死 Screen.Shell，
                            // 所以搜索 → 视频 → 竖屏全屏 → 返回，直接落到首页
                            com.lihuan.bili.AppController.resumeBvid = backBvid
                            com.lihuan.bili.AppController.resumeMs = backMs
                            // 竖屏这一层收掉就结束，别让它留在“来源”里，否则下次返回又会弹出竖屏
                            portraitFrom = null
                            // 和详情页一样：一下退到进视频/竖屏之前的那一页（首页/搜索/空间），
                            // 不在竖屏↔详情之间来回弹
                            backOutVideo()
                        },
                        onOpenUser = { mid, name, face ->
                            portraitFrom = screen
                            push(Screen.User(SearchUser(mid = mid, name = name, face = face)))
                        },
                        onOpenDetail = { bvid, ms ->
                            // 竖屏页右下角「详情页」：回到这个视频的详情播放页，接着播
                            com.lihuan.bili.AppController.resumeBvid = bvid
                            com.lihuan.bili.AppController.resumeMs = ms
                            // 「详情页」不是又叠一层：它要接的是这条视频链真正的来源。
                            // 以前这里把 videoFrom 写成 Screen.Portrait，从详情页按返回就被弹回竖屏，
                            // 而且 videoOrigin 会算成首页 —— 用户看到的就是“首页闪一下又回竖屏”。
                            // 竖屏是从横屏详情切进来的，就沿用那次进视频的来源（首页/搜索/收藏/UP 空间）；
                            // 竖屏是从首页竖屏卡片直接进来的，就回首页
                            videoFrom = when (val src = portraitFrom) {
                                is Screen.Video -> videoFrom
                                null, is Screen.Portrait -> Screen.Shell
                                else -> src
                            }
                            portraitFrom = null
                            push(Screen.Video(bvid))
                        },
                    )
                    }
                    }
                }
            }

            val portraitComments = screen as? Screen.PortraitComments
            if (portraitComments != null) {
                Box(Modifier.fillMaxSize().blockClicks()) {
                    com.lihuan.bili.ui.DetailFontScale {
                    com.lihuan.bili.ui.video.PortraitCommentsPage(
                        aid = portraitComments.aid,
                        title = portraitComments.title,
                        onBack = { backOne() },
                    )
                    }
                }
            }
            val live = screen as? Screen.Live
            if (live != null) {
                Box(Modifier.fillMaxSize().blockClicks()) {
                    // 直播页自己的收回动画跑完才回调这里：按历史栈退一层回到进直播前的页面
                    // （动态页点进来的回动态），右下角小球由 LivePage 自己亮出来
                    LivePage(roomId = live.roomId, onBack = { backOne() })
                }
            }

            // 不做任何全屏遮罩：转屏交给系统动画，页面自己不等转屏就切布局

            // 剪贴板提示卡：屏幕正中一张白卡，问一句要不要播（同一条只问一次）
            clipAsk?.let { (bv, brief) ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color(0x59000000))
                        .clickable { clipAsk = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 34.dp)
                            .shadow(26.dp, androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                            .background(androidx.compose.ui.graphics.Color(0xFFFFFFFF))
                            .clickable { }
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(11.dp))
                                    .background(androidx.compose.ui.graphics.Color(0xFFFB7299)),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.foundation.text.BasicText(
                                    "B",
                                    style = androidx.compose.ui.text.TextStyle(
                                        color = androidx.compose.ui.graphics.Color.White,
                                        fontSize = 19.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    ),
                                )
                            }
                            Spacer(Modifier.padding(end = 11.dp))
                            Column(Modifier.weight(1f)) {
                                androidx.compose.foundation.text.BasicText(
                                    "发现一条 B 站视频",
                                    style = androidx.compose.ui.text.TextStyle(
                                        color = androidx.compose.ui.graphics.Color(0xFF17181B),
                                        fontSize = 15.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    ),
                                )
                                Spacer(Modifier.height(3.dp))
                                androidx.compose.foundation.text.BasicText(
                                    "从剪贴板里读到的，要现在看吗",
                                    style = androidx.compose.ui.text.TextStyle(
                                        color = androidx.compose.ui.graphics.Color(0xFF8A8D96),
                                        fontSize = 11.5.sp,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .background(androidx.compose.ui.graphics.Color(0xFFF4F5F7))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            androidx.compose.foundation.text.BasicText(
                                brief.ifBlank { bv },
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = androidx.compose.ui.text.TextStyle(
                                    color = androidx.compose.ui.graphics.Color(0xFF3A3D45),
                                    fontSize = 12.5.sp,
                                ),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                    .background(androidx.compose.ui.graphics.Color(0xFFF1F2F5))
                                    .clickable { clipAsk = null }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.foundation.text.BasicText(
                                    "忽略",
                                    style = androidx.compose.ui.text.TextStyle(
                                        color = androidx.compose.ui.graphics.Color(0xFF6B6E77),
                                        fontSize = 13.5.sp,
                                    ),
                                )
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                    .background(androidx.compose.ui.graphics.Color(0xFFFB7299))
                                    .clickable {
                                        clipAsk = null
                                        videoFrom = Screen.Shell
                                        push(Screen.Video(bv))
                                    }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.foundation.text.BasicText(
                                    "打开播放",
                                    style = androidx.compose.ui.text.TextStyle(
                                        color = androidx.compose.ui.graphics.Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            // 全局看图浮层：评论/动态里的图片点开就是它，左右滑、长按存相册
            ImageViewerHost()

            // 全局分享面板：必须画在底栏之上。画在动态页里会被外壳的底栏压住，
            // 之前「取消」按钮直接被底栏盖掉，点都点不到
            val shareDynamic = com.lihuan.bili.ui.dynamic.DynamicShare.entry
            if (shareDynamic != null) {
                com.lihuan.bili.ui.dynamic.DynamicShareSheet(shareDynamic) {
                    com.lihuan.bili.ui.dynamic.DynamicShare.close()
                }
            }

            // 上次崩溃信息（仅崩溃后下次启动出现），方便把真实堆栈反馈出来
            val context = LocalContext.current
            var crashText by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                val file = java.io.File(context.filesDir, "crash_last.txt")
                if (file.exists()) {
                    crashText = runCatching { file.readText() }.getOrNull()
                }
            }

            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(1200)
                when (val r = Update.check(context)) {
                    is Update.Result.New -> updateManifest = r.manifest
                    else -> {}
                }
            }
            val crash = crashText
            if (crash != null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color(0xE6000000))
                        .padding(horizontal = 18.dp, vertical = 46.dp),
                ) {
                    androidx.compose.foundation.text.BasicText(
                        "上次崩溃信息（截图或复制给开发者）",
                        style = androidx.compose.ui.text.TextStyle(
                            color = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                            fontSize = 13.sp,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(androidx.compose.ui.graphics.Color(0xFF161618))
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        androidx.compose.foundation.text.BasicText(
                            crash,
                            style = androidx.compose.ui.text.TextStyle(
                                color = androidx.compose.ui.graphics.Color(0xFFE6E6E6),
                                fontSize = 10.sp,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            ),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.align(Alignment.End),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                    Box(
                        Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .background(androidx.compose.ui.graphics.Color(0x33FFFFFF))
                            .clickable {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", crash))
                                android.widget.Toast.makeText(context, "已复制崩溃信息", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        androidx.compose.foundation.text.BasicText(
                            "复制",
                            style = androidx.compose.ui.text.TextStyle(
                                color = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                                fontSize = 13.sp,
                            ),
                        )
                    }
                    Box(
                        Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .background(androidx.compose.ui.graphics.Color(0x33FFFFFF))
                            .clickable {
                                crashText = null
                                runCatching { java.io.File(context.filesDir, "crash_last.txt").delete() }
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        androidx.compose.foundation.text.BasicText(
                            "关闭",
                            style = androidx.compose.ui.text.TextStyle(
                                color = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                                fontSize = 13.sp,
                            ),
                        )
                    }
                    }
                }
            }

            // 电子宠物（22.82）：挂在整屏最上面的一颗蛋 / 一只小家伙。
            // 所有页面共用一颗，能拖到屏幕任意位置、记得住落点；只吃自己那一小块的手势，
            // 点在它身上不会穿透去点下面的封面。zIndex 压在底栏、播放页之上。
            com.lihuan.bili.ui.video.FloatingPet(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f),
            )

            UpdateDialog(updateManifest) { updateManifest = null }
        }

        // 统一返回规则：页面自己的 BackHandler 先响应（回上一层），都处理不了才回首页。
        // 这条已挪到最前面注册（见 Box 之前），这里的旧实现留空不再注册。
    }
}

@Composable
private fun Modifier.blockClicks(): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return clickable(interactionSource = interaction, indication = null, onClickLabel = null) {}
}

@Composable
private fun SystemBars(dark: Boolean, videoLike: Boolean = false) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        com.lihuan.bili.ui.components.Haptics.attach(view)
        val activity = view.context as? Activity ?: return@SideEffect
        val window = activity.window
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        val controller = WindowCompat.getInsetsController(window, view)
        // 视频/竖屏/AI 剧场/直播都是黑底，图标一律白；其它页面必须跟着主题走
        if (!videoLike) {
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        } else {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }
}

/** 竖屏进场/退出的裁剪形状：高度随进度长，圆角随进度收，只在展开中生效 */
private data class PortraitHeroShape(val height: Float, val radius: Float) :
    androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val h = height.coerceIn(0f, size.height)
        val r = radius.coerceIn(0f, size.width / 2f)
        val path = androidx.compose.ui.graphics.Path()
        path.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = h,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r.coerceAtMost(h / 2f)),
            )
        )
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}











/**
 * 读一次剪贴板，命中 B 站视频就返回（bv to 原文摘要）；没有/看过/读不到都返回 null。
 * 冷启动和「从别的 App 切回来」两处共用，同一条文本靠 ClipGate 去重，只问一次。
 */
internal suspend fun clipReadBv(ctx: android.content.Context): Pair<String, String>? {
    val text = runCatching {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.text?.toString().orEmpty()
    }.getOrNull().orEmpty()
    if (text.isBlank()) return null
    if (com.lihuan.bili.data.ClipGate.seen(text)) return null
    var bv = Regex("BV[0-9A-Za-z]{10}").find(text)?.value
    if (bv == null) {
        val url = Regex("""https?://[^\s\u3000]+""").find(text)?.value
        if (url != null && (url.contains("b23.tv") || url.contains("bili2233"))) {
            bv = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.lihuan.bili.data.BiliApi.resolveShortLink(url)
            }?.let { Regex("BV[0-9A-Za-z]{10}").find(it)?.value }
        }
    }
    if (bv == null) return null
    return bv to text.replace(Regex("\\s+"), " ").trim().take(60)
}

