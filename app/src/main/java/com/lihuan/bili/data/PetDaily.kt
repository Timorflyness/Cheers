package com.lihuan.bili.data

import com.lihuan.bili.ui.video.PETS
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * 电子宠物（22.81）：一天一颗蛋，半夜 0 点换新。
 *
 * 规则很简单，全在本地算，不联网：
 *  - 每天 0 点清零 -> 变成蛋；
 *  - 当天累计观看满 30 分钟 -> 破壳，随机出一只（设置里可以钉死某一只）；
 *  - 破壳后继续看，界面上的小家伙一点点变大，90 分钟到顶（封了上限，不会长成巨物）；
 *  - 点一下冒一句暖心的短话，每次都不一样。
 *
 * 计时直接用 WatchStats.today()：它本来就是按本地 0 点切日的，不用另开一套计时器，
 * 断网、杀进程、换视频都能接上。
 */
object PetDaily {

    private const val KEY_DAY = "pet_day"          // 上一次抽宠物用的是哪天
    private const val KEY_PET = "pet_pet"          // 那天抽到的形象 id
    private const val KEY_HATCH_DAY = "pet_hatch_day" // 已经庆祝过破壳的日期

    /** 满 30 分钟破壳 */
    const val HATCH_SEC = 30L * 60L
    /** 满 90 分钟长到最大 */
    const val FULL_SEC = 90L * 60L

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)

    fun dayKey(now: Long = System.currentTimeMillis()): String = dayFmt.format(Date(now))

    private fun pool(): List<String> =
        PETS.filter { it.id != "none" && it.id != "egg" }.map { it.id }

    /**
     * 今天该出现谁：
     *  - 设置里钉死了某只 -> 就用那只；
     *  - 否则按「日期」做种子随机，同一天重进也是同一只（不然每次切页面都换脸，像在抽盲盒）。
     */
    fun activePet(): String {
        val fixed = Settings.duckSkin
        // 固定形象且真的选了某只 -> 就用它；选了「关掉」不影响屏幕上的蛋，照样按天随机
        if (!Settings.petRandom && fixed != "none" && fixed != "egg") return fixed
        val day = dayKey()
        val savedDay = Prefs.str(KEY_DAY)
        val savedPet = Prefs.str(KEY_PET)
        if (savedDay == day && savedPet.isNotBlank() && savedPet != "none" && savedPet != "egg") {
            return savedPet
        }
        val ids = pool()
        if (ids.isEmpty()) return "duck"
        val pick = ids[abs(Random(day.hashCode() * 31 + 7).nextInt(ids.size)) % ids.size]
        Prefs.put(KEY_DAY, day)
        Prefs.put(KEY_PET, pick)
        return pick
    }

    /** 今天这个形象叫什么 */
    fun petName(id: String): String =
        PETS.firstOrNull { it.id == id }?.name ?: "小家伙"

    /** 今天已经看了多少秒 */
    fun todaySec(): Long = WatchStats.today()

    /** 蛋已经裂到第几道（0~3），纯看今天看了多久 */
    fun eggCrack(): Int {
        val s = todaySec()
        return when {
            s >= HATCH_SEC - 3L * 60L -> 3   // 差 3 分钟
            s >= HATCH_SEC - 8L * 60L -> 2
            s >= HATCH_SEC - 15L * 60L -> 1
            else -> 0
        }
    }

    fun hatchedToday(): Boolean = todaySec() >= HATCH_SEC

    /** 破壳那一刻要放一次的庆祝动画，每天只放一次 */
    fun needCelebrate(): Boolean =
        hatchedToday() && Prefs.str(KEY_HATCH_DAY) != dayKey()

    fun markCelebrated() {
        Prefs.put(KEY_HATCH_DAY, dayKey())
    }

    /** 破壳进度 0~1，用来画裂纹 */
    fun hatchProgress(): Float = (todaySec().toFloat() / HATCH_SEC).coerceIn(0f, 1f)

    /** 长大系数：破壳后 1.00，满 90 分钟 1.30；蛋阶段 0.92（蛋比宠物小一点） */
    fun scale(): Float {
        if (!hatchedToday()) return 0.92f
        val extra = ((todaySec() - HATCH_SEC).toFloat() / (FULL_SEC - HATCH_SEC)).coerceIn(0f, 1f)
        return 1f + 0.30f * extra
    }

    /** 蛋阶段点一下的提示 */
    fun eggTip(): String {
        val left = HATCH_SEC - todaySec()
        return when {
            left <= 0L -> "我好像要出来了"
            left < 60L -> "还差 ${left} 秒，别走开"
            left < 3L * 60L -> "还差 ${(left + 59) / 60} 分钟，快了"
            left < 10L * 60L -> "还差 ${(left + 59) / 60} 分钟破壳"
            todaySec() <= 0L -> "今天刚变成蛋，陪我看会儿吧"
            else -> "看满半小时就能孵出来，还差 ${(left + 59) / 60} 分钟"
        }
    }

    /** 宠物的暖心短句，一次一句、不重复上一句 */
    private val TIPS = listOf(
        "这集我陪你看到底",
        "坐直一点，腰会舒服些",
        "刚那一下我也笑了",
        "记得喝口水",
        "这作者更新真快",
        "别看太晚，明天还得早起",
        "再往下滑还有更好看的",
        "今天也辛苦了",
        "我给你把进度条守着呢",
        "这段好看，别快进",
        "眼睛累了就歇会儿",
        "你笑了我就放心了",
        "我在这儿，放心看",
        "这弹幕说得挺对",
        "慢慢看，不急",
        "有点困了吧，我看你眨眼慢了",
        "陪你看完这集就去睡",
        "今天看到这儿刚刚好",
    )

    private var lastTip = -1

    fun tip(): String {
        if (TIPS.isEmpty()) return "我在这儿"
        var i = Random.nextInt(TIPS.size)
        if (i == lastTip && TIPS.size > 1) i = (i + 1 + Random.nextInt(TIPS.size - 1)) % TIPS.size
        lastTip = i
        return TIPS[i]
    }
}
