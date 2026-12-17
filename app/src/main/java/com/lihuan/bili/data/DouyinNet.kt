package com.lihuan.bili.data

import android.content.Context
import com.lihuan.douyin.core.Aweme
import com.lihuan.douyin.core.DouyinClient
import com.lihuan.douyin.core.DouyinHttp
import com.lihuan.douyin.core.FeedPage
import com.lihuan.douyin.core.Ttwid
import com.lihuan.douyin.core.WebViewSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 抖音接口库（`:dycore`，源码在 F:\workbuddy\douyin-core）在 Cheers 里的唯一入口。
 *
 * 为什么单独包一层，而不是让 UI 直接用 [DouyinClient]：
 * 1. **签名页只有一份**：库自己养一只隐藏 WebView 算 a_bogus，不能每个调用点 new 一个；
 * 2. **UA 必须用 [DouyinSign.API_UA]**：库默认写的是 Chrome/135，而 Cheers 这份
 *    `assets/douyin_sign.js` 的指纹是 Chrome/150，UA 对不上服务端会直接判风险；
 * 3. **只在兜底时用**：正常拉流仍然走 `DouyinApi`（那条路带 uifid 头、楼中楼、
 *    清晰度档位这些调了十几个版本的东西），这里的货只用来「网页路挂了别让用户干等」。
 *
 * ★ 25.49.37 新增。调用点只有两处：
 * - [DouyinApi.get] 被风控（空 body / 2096 / 2483）时，先来这里换一套 ttwid 身份重试
 *   （纯 HTTP，不导航页面 —— 老做法 healToHome 要去开一次真首页，导航风暴和流量峰值都是它）；
 * - [DouyinApi.feed] 整条网页路失败时，来这里直接拉一页顶上（见 [page]）。
 */
object DouyinNet {

    private var app: Context? = null

    @Volatile
    private var signer: WebViewSigner? = null

    @Volatile
    private var client: DouyinClient? = null

    @Volatile
    private var lastHealAt: Long = 0L

    /** 是否已经建过（建过就说明那只隐藏 WebView 已经在内存里） */
    val ready: Boolean get() = client != null

    fun attach(ctx: Context) {
        app = ctx.applicationContext
    }

    /** 懒建：第一次真要用的时候才加载 33KB 的 abogus 脚本 + 起那只隐藏 WebView */
    private fun ensure(): DouyinClient? {
        client?.let { return it }
        val ctx = app ?: return null
        synchronized(this) {
            client?.let { return it }
            return runCatching {
                val js = ctx.assets.open("douyin_sign.js").bufferedReader().use { it.readText() }
                val s = WebViewSigner(ctx, js)
                // ★ UA 一定要跟着 Cheers 那份脚本走（Chrome/150），别用库里的默认值
                val c = DouyinClient(DouyinHttp(s, DouyinSign.API_UA))
                signer = s
                client = c
                DebugLog.log("DYCORE", "接口库就绪（UA=${DouyinSign.API_UA.takeLast(24)}）")
                c
            }.getOrElse {
                DebugLog.log("DYCORE", "接口库初始化失败 ${it.javaClass.simpleName}: ${it.message?.take(120)}")
                null
            }
        }
    }

    /** 进场前预热一下，省掉第一包的 300~800ms（脚本注入） */
    suspend fun warmUp() {
        val c = ensure() ?: return
        runCatching { signer?.warmUp() }
        DebugLog.log("DYCORE", "预热完成 client=${c.hashCode()}")
    }

    /**
     * 直接拉一页推荐流（网页路失败时的兜底）。
     *
     * @return null 表示库没起来 / 这次也失败，调用方按原逻辑报错
     */
    suspend fun page(cursor: Int, count: Int, refreshIndex: Int): FeedPage? {
        val c = ensure() ?: return null
        return runCatching { c.page(cursor, count, refreshIndex) }
            .onFailure {
                DebugLog.log(
                    "DYCORE",
                    "兜底拉流失败 cursor=$cursor ${it.javaClass.simpleName}: ${it.message?.take(100)}",
                )
            }
            .getOrNull()
    }

    /** 刚刚换过 ttwid 吗（[ms] 毫秒内）。用来判断「换身份这招已经试过了」，别再重复烧流量 */
    fun healedWithin(ms: Long): Boolean = android.os.SystemClock.elapsedRealtime() - lastHealAt < ms

    /**
     * 按视频 id 反查详情（主要是拿作者的 sec_uid）。
     *
     * 兜底流 / 旧缓存里的条目可能没带作者 sec_uid，UP 主空间那页就只剩
     * 「这条没带作者 sec_uid」一句报错 —— 先用详情接口把 sec_uid 补回来，
     * 空间页照常能进。拿不到返回 null。
     */
    suspend fun detail(awemeId: String): DouyinApi.Post? {
        if (awemeId.isBlank()) return null
        val c = ensure() ?: return null
        val a = runCatching { c.videoDetail(awemeId) }
            .onFailure {
                DebugLog.log("DYCORE", "反查详情失败 $awemeId ${it.message?.take(80)}")
            }
            .getOrNull() ?: return null
        return toPost(a)
    }

    /**
     * 换一套匿名身份（ttwid）给网页路重试用。
     *
     * 和老 [DouyinSign.healToHome] 的区别：这里**一个页面都不导航**，就是打一次
     * `ttwid.bytedance.com` 的注册接口把 ttwid 换掉再写回 CookieManager。
     * 25.49.34 之后签名页是空白文档，healToHome 等于把它重新拉回真首页 ——
     * 那一下既会有导航风暴，也会把网页自己的预加载带起来（收工对账差的 113MB 就在这一段）。
     *
     * @return true 表示换到了新身份，可以照原样重试一次
     */
    suspend fun heal(): Boolean {
        // ★ 25.63.77：已经登录的账号不许换 ttwid。ttwid 是抖音的设备匿名身份，
        //   换了等于「同一个 sessionid 突然从新设备发请求」，正是风控要求重新验证的典型特征，
        //   用户看到的现象就是「刚登上，过一会儿又被踢」。
        if (DouyinSign.loggedIn()) {
            DebugLog.log("DYCORE", "已登录，跳过换 ttwid（换身份会触发风控重验证）")
            return false
        }
        // 30 秒内只换一次：一页 12 条里连着被风控时，别每一条都去注册一个 ttwid
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHealAt < 30_000L) return false
        lastHealAt = now
        ensure()
        val ttwid = withContext(Dispatchers.IO) {
            runCatching { Ttwid.bootstrap(DouyinSign.API_UA) }.getOrNull()
        }
        if (ttwid.isNullOrBlank()) {
            DebugLog.log("DYCORE", "换 ttwid 失败（接口没给）")
            return false
        }
        val ok = runCatching {
            android.webkit.CookieManager.getInstance().apply {
                setCookie("https://www.douyin.com", ttwid)
                flush()
            }
            true
        }.getOrDefault(false)
        // 顺手让签名页自己那只 WebView 也认这份 cookie（空白文档下不吃也行，双保险）
        runCatching { signer?.refresh() }
        DebugLog.log("DYCORE", "换 ttwid ${if (ok) "成功" else "失败"} ${ttwid.take(28)}…")
        return ok
    }

    /**
     * 库的条目 → Cheers 的 [DouyinApi.Post]。
     *
     * 缺的字段（清晰度档位表、作者 sec_uid、画面宽高）一律留空：兜底流只保证「能播、有封面、
     * 标题对」，档位表本来就只有 play_addr 那一条，宽高没有时播放器会退到按封面比例摆。
     */
    fun toPost(a: Aweme): DouyinApi.Post? {
        // ★ 和网页路同一套过滤：CDN 直链必 403，别让它当第一条去喂播放器
        val urls = a.playUrls.filterNot { com.lihuan.bili.ui.home.deadCdnUrl(it) }
            .ifEmpty { a.playUrls }
        if (urls.isEmpty()) return null
        return DouyinApi.Post(
            id = a.id,
            title = a.desc,
            cover = a.cover,
            play = urls.first(),
            playList = urls.drop(1),
            author = a.authorName,
            authorAvatar = a.authorAvatar,
            // ★ 25.63.13：以前没带作者的 sec_uid，兜底流里点 UP 主进空间就是「这条没带作者 sec_uid」
            secUid = a.authorSecUid,
            likes = count(a.digg),
            comments = count(a.comment),
            createTime = if (a.createTime in 1..99_999_999_999L) a.createTime * 1000 else a.createTime,
        )
    }

    private fun count(n: Int): String = when {
        n <= 0 -> ""
        n < 10_000 -> n.toString()
        else -> String.format(java.util.Locale.US, "%.1f万", n / 10_000.0)
    }
}
