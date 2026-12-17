package com.lihuan.bili.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.net.HttpURLConnection
import java.net.URL

/**
 * AI剧 / 漫剧 分区的付费门槛。
 *
 * 关键：**点按钮不能解锁**。解锁名单是一份放在 Gitee 上的 JSON（和 version.json 同一个仓库）：
 *
 *     https://gitee.com/timorsaa/cheers/raw/master/pay_uids.json
 *     {"uids":[243029853, 12345678]}
 *
 * 用户打赏后把 uid 发给作者，作者往这个文件里加一行，App 进分区时拉一次名单，
 * 只有名单里有的 uid 才放行。名单拉不到时只放管理员，其他人照旧挡着。
 */
object PayGate {

    private const val SP = "pay_gate"
    // 键名带 2：24.21 起内置收款码换成作者本人的赞赏码，旧的自定义值一律不再认
    private const val KEY_QR = "ai_qr2"
    private const val KEY_WHITE = "ai_white"
    private const val KEY_REMOTE = "ai_remote_uids"
    private const val KEY_REMOTE_AT = "ai_remote_at"
    private const val KEY_OWNER_DEVICE = "owner_device"

    /** 解锁名单地址：Gitee 为主，GitHub 备用（国内优先走 Gitee） */
    const val REMOTE_URL = "https://gitee.com/timorsaa/cheers/raw/master/pay_uids.json"
    private const val REMOTE_URL_GITHUB = "https://raw.githubusercontent.com/Timorflyness/Cheers/main/pay_uids.json"

    /** 管理员 uid，永远放行 */
    const val OWNER_UID = 243029853L

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 上次拉到的远程解锁名单 */
    fun remoteUids(ctx: Context): Set<Long> {
        val raw = sp(ctx).getString(KEY_REMOTE, "").orEmpty()
        return raw.split(',', '\n', ' ').mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    fun remoteFetchedAt(ctx: Context): Long = sp(ctx).getLong(KEY_REMOTE_AT, 0L)

    /** 拉一次远程名单。网络失败返回 false，本地名单保持原样（不会把已解锁的人踢掉）。
     *  必须在 IO 线程调用。Gitee 优先，失败再回退 GitHub。 */
    fun refreshRemote(ctx: Context): Boolean {
        val body = fetchText(REMOTE_URL) ?: fetchText(REMOTE_URL_GITHUB) ?: return false
        // 不引 JSON 库，直接把文件里的长数字当 uid（注释、键名里的数字都不足 5 位）
        val uids = Regex("\\d{5,}").findAll(body).mapNotNull { it.value.toLongOrNull() }.toSet()
        if (uids.isEmpty()) return false
        sp(ctx).edit()
            .putString(KEY_REMOTE, uids.joinToString(","))
            .putLong(KEY_REMOTE_AT, System.currentTimeMillis())
            .apply()
        return true
    }

    private fun fetchText(url: String): String? = runCatching {
        val conn = (URL("$url?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection)
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.instanceFollowRedirects = true
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
        conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /**
     * 带节流的名单刷新：每次进分区都拉一遍名单既慢又费流量，
     * 60 秒内已经成功拉过就直接用本地那份。
     * ★ 25.09：从 10 分钟收到 60 秒 —— 作者在 Gitee 上把 uid 加回来，App 里要等十分钟
     * 才认，中间这段时间看着就是「改了没用」
     */
    fun refreshRemoteThrottled(ctx: Context, minGapMs: Long = 60_000L): Boolean {
        val gap = System.currentTimeMillis() - remoteFetchedAt(ctx)
        if (gap in 0 until minGapMs && remoteUids(ctx).isNotEmpty()) return true
        return refreshRemote(ctx)
    }

    /** 二维码：内置那张是默认，设置里可以换成相册图或链接 */
    fun qr(ctx: Context): String = sp(ctx).getString(KEY_QR, "").orEmpty()

    fun setQr(ctx: Context, value: String) {
        sp(ctx).edit().putString(KEY_QR, value.trim()).apply()
    }

    /** 本机白名单（本机自己加的 uid） */
    fun whiteList(ctx: Context): Set<Long> {
        val raw = sp(ctx).getString(KEY_WHITE, "").orEmpty()
        return raw.split(',', '\n', ' ').mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    fun addWhite(ctx: Context, uid: Long) {
        val all = whiteList(ctx) + uid
        sp(ctx).edit().putString(KEY_WHITE, all.joinToString(",")).apply()
    }

    fun removeWhite(ctx: Context, uid: Long) {
        val all = whiteList(ctx) - uid
        sp(ctx).edit().putString(KEY_WHITE, all.joinToString(",")).apply()
    }

    fun isWhite(ctx: Context, uid: Long): Boolean = uid > 0L && whiteList(ctx).contains(uid)

    fun isPaid(ctx: Context, uid: Long): Boolean = uid > 0L && remoteUids(ctx).contains(uid)

    /**
     * 要不要挡。
     *
     * ★ 25.12：「管理员 uid 永远放行」这条硬直通删掉了。以前 GitHub 名单里把 uid 删了
     * 照样能进两个分区 —— 因为代码里写死 `mid == OWNER_UID → false`，名单根本没参与判断。
     * 现在一律按「拉到的名单」判：作者本人的 uid 也在 pay_uids.json 里，删了就该被挡。
     * 唯一的例外是**一次都没拉到过名单**（刚装、离线）—— 这时候不挡作者，
     * 免得改个名单把自己锁在门外。
     */
    fun needPay(ctx: Context): Boolean {
        val mid = Session.mid
        val login = Session.isLogin
        // 以前这里还留了个「这台设备登录过管理员 → 以后永远放行」的开关，
        // 结果账号退出了照样不弹二维码。解不解锁只认「当前登录的是哪个 uid」
        if (!login || mid <= 0L) return true
        if (isPaid(ctx, mid)) return false
        if (isWhite(ctx, mid)) return false
        // 名单从没拉到过：作者兜底放行（其余人照旧挡）
        if (mid == OWNER_UID && remoteUids(ctx).isEmpty()) return false
        return true
    }

    // ── 25.08：免费试用 ─────────────────────────────────────────────────────
    // 规则（用户定的）：登录 B 站之后点「抖音」或「AI剧」→ 先弹一个说明窗，
    //   · 点「返回」：只关窗，B 站其他分区不受影响；下次再点这两个分区还弹
    //   · 点「试用」：记下时间，此后 TRIAL_MS 之内直接进，不再弹
    //   · 试用到期：不弹窗，直接落回原来的捐赠墙（PayWall 只多一行「试用已结束」）
    // 已经捐赠 / 白名单 / 管理员：根本不弹（别拿窗打扰支持过的人）

    /**
     * 试用时长。★ 25.63.31：用户改成试用一天 —— 点一次「试用」，24 小时内直接进。
     */
    val TRIAL_MS: Long = 24L * 60 * 60 * 1000

    /**
     * ★ 25.15：试用只剩这么多的时候，进分区提一次「快到期了」——只提一次。
     * 用户定的：两天之内别一直提醒，最后半个小时说一句就够。
     */
    val TRIAL_WARN_MS: Long = 30L * 60 * 1000

    // ★ 25.63.31：试用从两天改成一天 —— 键名升到 3，之前领过的记录作废，
    //   两个分区一起重新弹一次一天试用窗（弹窗里的时长读 trialText()，自动跟着变「1 天」）
    private const val KEY_TRIAL_AT = "trial_at3"
    private const val KEY_TRIAL_WARN = "trial_warn_at3"
    private const val KEY_FORCE_TRIAL = "force_trial"

    /** 点「试用」那一刻的时间戳，0 = 从来没点过（返回不算） */
    fun trialAt(ctx: Context): Long = sp(ctx).getLong(KEY_TRIAL_AT, 0L)

    fun startTrial(ctx: Context) {
        // ★ 25.15：开试用把「快到期提醒过了」的记号一起清掉，别让下一次试用不提醒
        sp(ctx).edit()
            .putLong(KEY_TRIAL_AT, System.currentTimeMillis())
            .remove(KEY_TRIAL_WARN)
            .apply()
    }

    /** 试用还剩多少毫秒；没开始或已到期都是 0 */
    fun trialLeft(ctx: Context): Long {
        val at = trialAt(ctx)
        if (at <= 0L) return 0L
        // 用户把系统时间往回拨也不会多给（拨回来最多也就原样），拨快就直接算到期
        val used = System.currentTimeMillis() - at
        return (TRIAL_MS - used).coerceAtLeast(0L)
    }

    fun trialActive(ctx: Context): Boolean = trialLeft(ctx) > 0L

    /** 试用过且已经到期（要落回捐赠墙，多一行提示） */
    fun trialEnded(ctx: Context): Boolean = trialAt(ctx) > 0L && trialLeft(ctx) <= 0L

    /** 分区门口该出什么：直接进 / 弹试用窗 / 捐赠墙 */
    enum class Gate { OPEN, ASK_TRIAL, PAYWALL }

    fun gate(ctx: Context): Gate {
        val force = forceTrial(ctx)
        val paid = !needPay(ctx)
        val left = trialLeft(ctx)
        val g = when {
            // ★ 25.09：这个开关以前连「能不能进」一起管 —— forceTrial 一开就把「已解锁/管理员」
            // 的直通短路掉了。作者自己开它去验弹窗、试用跑完，就再也进不去了；到 GitHub 上
            // 把 uid 加回来也没用（门禁根本没往下看名单），墙上点「我已捐赠」刷到了照样锁着。
            // 现在开关只管「弹不弹窗」：已解锁的人点一次试用窗就不会再被挡
            paid && force && trialAt(ctx) <= 0L -> Gate.ASK_TRIAL
            paid -> Gate.OPEN
            // 没登录先别弹试用（认不出人，弹了也记不到谁头上），照旧让先登录
            !Session.isLogin || Session.mid <= 0L -> Gate.PAYWALL
            left > 0L -> Gate.OPEN
            trialAt(ctx) <= 0L -> Gate.ASK_TRIAL
            else -> Gate.PAYWALL
        }
        // ★ 25.09：把判定依据写进调试日志。以后再遇到「我都加了还是进不去」，
        // 看这一行就知道卡在哪：uid 对不对、名单拉到几个、开关开没开、试用到期没
        val at = remoteFetchedAt(ctx)
        val whenFetch = if (at > 0L) "${(System.currentTimeMillis() - at) / 60000} 分钟前" else "从没拉到"
        com.lihuan.bili.data.DebugLog.log(
            "GATE",
            "gate=$g uid=${Session.mid} 登录=${Session.isLogin} 免付费=$paid " +
                "预览开关=$force 试用剩=${left / 1000}s 本机名单=${remoteUids(ctx).size}个 拉到=$whenFetch",
        )
        return g
    }

    /** 预览开关：打开后连管理员/已解锁用户也走试用流程（只在设置里，给作者自己验用） */
    fun forceTrial(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FORCE_TRIAL, false)

    fun setForceTrial(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean(KEY_FORCE_TRIAL, on).apply()
    }

    /** 把试用记录清空：下次点这两个分区又会弹一次窗 */
    fun resetTrial(ctx: Context) {
        sp(ctx).edit().remove(KEY_TRIAL_AT).remove(KEY_TRIAL_WARN).apply()
    }

    /** 试用快到期只提醒一次的记号（0 = 还没提醒过） */
    fun trialWarnedAt(ctx: Context): Long = sp(ctx).getLong(KEY_TRIAL_WARN, 0L)

    /**
     * ★ 25.15：该不该提那一句「试用还剩 …」。
     *
     * 用户这句话很明确：点了试用之后两天之内别再弹，**最后半个小时提一次就够了**。
     * 以前每进一次分区（抖音、AI剧各一次）都弹，两天下来能弹几十遍。
     * 现在只有三条同时成立才算到点：还在试用中、剩不到 [TRIAL_WARN_MS]、这次试用还没提醒过。
     */
    fun trialWarnDue(ctx: Context): Boolean {
        val left = trialLeft(ctx)
        if (left <= 0L || left > TRIAL_WARN_MS) return false
        if (trialWarnedAt(ctx) > 0L) return false
        return needPay(ctx)
    }

    /** 提醒过一次就把记号打上，同一次试用不再提第二次 */
    fun markTrialWarned(ctx: Context) {
        sp(ctx).edit().putLong(KEY_TRIAL_WARN, System.currentTimeMillis()).apply()
    }

    /**
     * ★ 25.14：已经靠名单/本机白名单进来的人，试用记录一律作废。
     *
     * 用户这次问的就是这个：GitHub 上明明有他的 uid，界面上还挂着「试用中，还剩 46 小时」——
     * 因为那一次冷启动时名单还没拉到，他被当成「没付过」，点了试用；
     * 等名单到了、人已经进来了，那笔试用却还留着，一直跟着提示。
     * 名单刷新成功后调一次，把这种「白烧掉的试用」清干净。
     */
    fun settleTrial(ctx: Context) {
        if (trialAt(ctx) <= 0L) return
        if (needPay(ctx)) return
        resetTrial(ctx)
        DebugLog.log("GATE", "uid=${Session.mid} 已在名单里，清掉试用记录")
    }

    /**
     * 这次进来是**靠试用**吗？
     *
     * 只有「名单里没有、试用还没过期」才算。名单里有的人（作者本人也一样）
     * 不该再看到「试用中，还剩 …」那条提示 —— 他压根没在用试用。
     * ★ 25.15：这条提示本身也改了策略 —— 只看 [trialWarnDue]，两天里只在最后半小时提一次。
     */
    fun usingTrial(ctx: Context): Boolean = trialLeft(ctx) > 0L && needPay(ctx)

    /** 「10 分钟」「2 天」这种说法，给弹窗和提示共用 */
    fun trialText(): String {
        val ms = TRIAL_MS
        return when {
            ms >= 24L * 60 * 60 * 1000 -> "${ms / (24L * 60 * 60 * 1000)} 天"
            ms >= 60L * 60 * 1000 -> "${ms / (60L * 60 * 1000)} 小时"
            else -> "${(ms + 59_999) / 60_000} 分钟"
        }
    }

    /** 「还剩 8 分 30 秒」 */
    fun leftText(left: Long): String {
        val total = (left + 999) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            h > 0 -> "$h 小时 $m 分"
            m > 0 -> "$m 分 $s 秒"
            else -> "$s 秒"
        }
    }

    /** 保存相册里选的二维码，尽量拿到持久读权限（重启后还能显示） */
    fun takeQrFromUri(ctx: Context, uri: Uri): Boolean {
        val resolver = ctx.contentResolver
        runCatching {
            resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }
        setQr(ctx, uri.toString())
        return true
    }
}
