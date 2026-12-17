package com.lihuan.bili.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 已关注 UP 主的本地快照。
 *
 * 三路来源：
 * 1) 本机手动关注/取关的结果——立刻生效，并落盘，重启也记得；
 * 2) 批量关系接口 x/relation/relations（登录态可用）；
 * 3) 批量拿不到时，逐个查 x/web-interface/card 里的 following 字段兜底。
 */
object FollowStore {
    private val map = mutableStateMapOf<Long, Boolean>()

    /** 上次确认时间，用来让"未关注"也能定期重查，换了设备关注了也能对上。 */
    private val checkedAt = HashMap<Long, Long>()

    /** 本机手动改过的 mid，接口回来的旧值不许覆盖它们。 */
    private val local = HashSet<Long>()
    private val queue = LinkedHashSet<Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var job: Job? = null
    private var loaded = false

    fun isFollowing(mid: Long): Boolean {
        load()
        return mid > 0L && map[mid] == true
    }

    /** 本机已知的「关注中」的 UP，用来给「关注的 UP 正在直播」当 uid 池 */
    fun followingMids(): List<Long> = map.filterValues { it }.keys.toList()

    /** 用户点出来的结果：立刻生效 + 落盘。 */
    fun put(mid: Long, following: Boolean) {
        if (mid <= 0L) return
        map[mid] = following
        synchronized(local) { local.add(mid) }
        synchronized(checkedAt) { checkedAt[mid] = System.currentTimeMillis() }
        persist()
    }

    /** 接口回来的结果：只补本机没手动改过的。 */
    fun applyRemote(mid: Long, following: Boolean) {
        if (mid <= 0L) return
        synchronized(local) { if (mid in local) return }
        map[mid] = following
        synchronized(checkedAt) { checkedAt[mid] = System.currentTimeMillis() }
    }

    /**
     * ★ 25.63.38：进首页时同步把这一屏 UP 的关注关系核完再返回。
     * 以前是等页面画出来之后再后台查，所以先看到卡片、过一会儿「已关注」才冒出来。
     * 这里一次批量接口最多 50 个 fid，核完再出列表，红色标签和卡片同一帧出现。
     */
    suspend fun warm(mids: Collection<Long>) {
        load()
        if (!Session.isLogin) return
        val need = mids.filter { it > 0L && map[it] != true }.distinct().take(50)
        if (need.isEmpty()) return
        val res = runCatching { BiliApi.relationArticles(need) }.getOrNull() ?: return
        var changed = false
        res.forEach { (mid, attr) ->
            if (mid > 0L) {
                applyRemote(mid, attr == 2 || attr == 6)
                changed = true
            }
        }
        if (changed) persist()
    }

    /** 服务端一次性给到的关注状态（首页推荐的 is_followed），批量灌进来。 */
    fun applyRemoteBatch(values: Map<Long, Boolean>) {
        if (values.isEmpty()) return
        load()
        values.forEach { (mid, following) -> applyRemote(mid, following) }
        persist()
    }

    fun clear() {
        map.clear()
        synchronized(local) { local.clear() }
        synchronized(queue) { queue.clear() }
        Prefs.put(KEY, "")
    }

    /** 100ms 内的请求合并成一批（最多 50 个 fid），一次网络调用解决整屏。 */
    fun ensure(mids: Collection<Long>) {
        load()
        if (!Session.isLogin) return
        val now = System.currentTimeMillis()
        val unknown = mids.filter { mid ->
            if (mid <= 0L) return@filter false
            if (map[mid] == true) return@filter false
            // null 一定没查过；false 允许 10 分钟后重查一次，别的设备关注了也能亮起来
            val at = synchronized(checkedAt) { checkedAt[mid] ?: 0L }
            at == 0L || now - at > 10 * 60 * 1000L
        }
        if (unknown.isEmpty()) return
        synchronized(queue) { queue.addAll(unknown) }
        if (job != null) return
        job = scope.launch {
            delay(120)
            val ids = synchronized(queue) {
                val snapshot = queue.toList().take(50)
                queue.clear()
                snapshot
            }
            if (ids.isNotEmpty()) {
                val attributes = runCatching { BiliApi.relationArticles(ids) }.getOrNull()
                val known = attributes.orEmpty()
                // 批量接口没答全（风控 / 部分账号）就逐个查：x/relation 单查这条，
                // 视频页的关注状态一直是靠它，能答上来。最多补 12 个，别把列表拖慢。
                var probed = 0
                ids.forEach { mid ->
                    val attribute = known[mid]
                    if (attribute != null) {
                        applyRemote(mid, attribute == 2 || attribute == 6)
                    } else if (probed < 12) {
                        probed++
                        val following = runCatching { BiliApi.followingOf(mid) }.getOrNull()
                        if (following != null) applyRemote(mid, following)
                        if (probed < 12) delay(120)
                    }
                }
            }
            job = null
        }
    }

    private const val KEY = "follow_map"

    private fun load() {
        if (loaded) return
        loaded = true
        val raw = Prefs.str(KEY)
        if (raw.isBlank()) return
        val now = System.currentTimeMillis()
        raw.split(';').forEach { item ->
            val parts = item.split('=')
            if (parts.size != 2) return@forEach
            val mid = parts[0].toLongOrNull() ?: return@forEach
            val value = parts[1].toBoolean()
            map[mid] = value
            // 读出来的只是缓存（不是本机手动改的），服务端结果仍可覆盖；
            // 同时把核对时间记成刚刚，避免一进首页又对每条重新打一次接口
            synchronized(checkedAt) { checkedAt[mid] = now }
        }
    }

    /**
     * ★ 25.63.38：落盘改成存整张表（以前只存 local，远程核对出来的「已关注」
     * 重启就丢，每次进首页都要等接口回来才亮）。上限 500 条，只留最近用到的。
     */
    private fun persist() {
        val snapshot = map.entries.toList().takeLast(500)
            .joinToString(";") { "${it.key}=${it.value}" }
        Prefs.put(KEY, snapshot)
    }
}
