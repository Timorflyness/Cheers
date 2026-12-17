package com.lihuan.bili.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences("bilicoco", Context.MODE_PRIVATE)
    }

    // 读的时候一律容错：同一个键以前可能被当成 String、后来被写成 Int（或反过来），
    // getString/getInt 类型不对会直接抛 ClassCastException，把 App 卡在启动就闪退。
    // 所以先按期望类型读，读不到就退回原始值再自己转。
    fun str(key: String, def: String = ""): String =
        runCatching { sp.getString(key, def) }.getOrNull()
            ?: (sp.all[key]?.toString() ?: def)

    fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }

    fun bool(key: String, def: Boolean = false): Boolean =
        runCatching { sp.getBoolean(key, def) }.getOrNull()
            ?: (sp.all[key]?.toString()?.toBooleanStrictOrNull() ?: def)

    fun put(key: String, value: Boolean) { sp.edit().putBoolean(key, value).apply() }

    fun int(key: String, def: Int = 0): Int =
        runCatching { sp.getInt(key, def) }.getOrNull()
            ?: (sp.all[key]?.toString()?.toIntOrNull() ?: def)

    fun put(key: String, value: Int) { sp.edit().putInt(key, value).apply() }

    fun long(key: String, def: Long = 0L): Long =
        runCatching { sp.getLong(key, def) }.getOrNull()
            ?: (sp.all[key]?.toString()?.toLongOrNull() ?: def)

    fun put(key: String, value: Long) { sp.edit().putLong(key, value).apply() }

    /** 立刻落盘：设置项这种低频写入用 commit，进程被系统清掉也不会丢 */
    fun flush() { sp.edit().commit() }
    fun putSync(key: String, value: String) { sp.edit().putString(key, value).commit() }
}

/** 全局用户设置，跨页面实时生效。 */
object Settings {
    var darkMode by mutableIntStateOf(0)          // 0 跟随系统, 1 浅色, 2 深色
    var glass by mutableStateOf(true)             // 液态玻璃总开关
    var danmakuEnabled by mutableStateOf(true)
    var danmakuAlpha by mutableIntStateOf(85)     // 0..100
    var danmakuScale by mutableIntStateOf(100)    // 60..180 (%)
    var danmakuSpeed by mutableIntStateOf(100)    // 50..200 (%)
    var danmakuDensity by mutableIntStateOf(100)  // 30..120 (%)
    var danmakuShieldScroll by mutableStateOf(false)
    var danmakuShieldTop by mutableStateOf(false)
    var danmakuShieldBottom by mutableStateOf(false)
    /** ★ 25.63.110：上 / 中 / 下三段弹幕区域，可各自关闭，和官方一样弹幕铺满上中下三处 */
    var danmakuShowTop by mutableStateOf(true)
    var danmakuShowMiddle by mutableStateOf(true)
    var danmakuShowBottom by mutableStateOf(true)
    var defaultQn by mutableIntStateOf(0)
    var backgroundPlay by mutableStateOf(true)
    var autoPlayNext by mutableStateOf(true)
    /** 循环播放：0 单集循环 / 1 列表循环 / 2 不循环（默认和以前的连播行为一致） */
    var loopMode by mutableIntStateOf(1)
    // 进入详情页自动播放：关掉后先停在首帧，点一下画面才播
    var autoPlayEnter by mutableStateOf(true)
    // 信息流封面自动播放：首页推荐顶着的那条、动态页停住后那条，关掉后只留静封面
    var feedAutoPlayHome by mutableStateOf(true)
    var feedAutoPlayDynamic by mutableStateOf(true)
    /**
     * 剪贴板里的 B 站链接：冷启动读一次，读到就弹一张提示卡问「打开播放 / 忽略」。
     * 不再自动跳播放页（那会让用户觉得「一进软件自己放了一条没看过的视频」）。
     */
    var clipOpenVideo by mutableStateOf(true)
    // 信息流列数：1 单列 / 2 双列 / 3 三列；首页、热门、搜索、历史、收藏、UP 空间共用
    var feedColumns by mutableIntStateOf(2)
    var playVertical by mutableStateOf(false)     // 点进视频默认竖屏
    var autoFullscreen by mutableStateOf(false)  // 点开视频直接全屏：进播放页立刻转横屏铺满
    var liveEnabled by mutableStateOf(true)       // 首页「直播」分区开关
    var bangumiEnabled by mutableStateOf(true)    // 首页「番剧」分区开关
    var cinemaEnabled by mutableStateOf(true)     // 首页「影视」分区开关
    var aiDramaEnabled by mutableStateOf(true)    // 首页「AI剧」分区开关（B 站关键词聚合出来的 AI 漫剧/短剧）
    var douyinEnabled by mutableStateOf(true)     // 首页「抖音」分区开关（数据走自建网关，不内置签名）
    /** ★ 25.50：「抖新」分区 —— 独立的一套取数（1280dp 隐藏页 + 页内 fetch，不碰签名） */
    var dy2Enabled by mutableStateOf(true)
    var dySaver by mutableStateOf(true)          // 移动数据下抖音省流量（不预加载下一条、缓冲收紧、自动档压到 720p）
    /** ★ 24.77：抖音弹幕开关（默认开）。关掉连请求都不发，省流量 */
    var dyDanmaku by mutableStateOf(true)
    // 抖音里长按「不感兴趣」过的视频 id（逗号分隔）：之后拉回来的批次直接滤掉，不再推
    var dyNegIds by mutableStateOf("")
    /** ★ 25.49.9：点过「不感兴趣」的作者名（逗号分隔）。同一个人的其它作品也别再推 */
    var dyNegAuthors by mutableStateOf("")
    /** ★ 25.49.9：自己真关注上的作者 sec_uid（逗号分隔）。空间页那颗按钮靠它显示「已关注」 */
    var dyFollowedUids by mutableStateOf("")
    /** ★ 24.86：抖音下载保存到哪个文件夹（SAF 树 Uri，空 = 相册 Movies/Cheers） */
    var dyDlTree by mutableStateOf("")
    /** ★ 25.13：评论区默认排序。0 = 按时间（最新在前），1 = 按热度。每次进评论区都套这个 */
    var cmtSortDefault by mutableIntStateOf(0)
    var feedSource by mutableIntStateOf(0)        // 25.63.33：退回网页端推荐（0）—— 25.63.32 的 App 端流内容更差，用户要求改回
    var recentDays by mutableIntStateOf(60)       // 首页推荐只留发布 N 天内的；0 = 不限时间，服务端给什么推什么
    var hiResAudio by mutableStateOf(true)              // 音质优先：优先吃 Hi-Res 无损 / 192K 音轨
    var verticalFeedOnly by mutableStateOf(true)  // 竖屏上下滑只推竖屏视频，关掉后横屏竖屏混着来
    var liveAlert by mutableStateOf(false)        // 关注的主播开播提醒
    var msgPush by mutableStateOf(false)          // 新私信提醒：App 活着每 90 秒、后台每 15 分钟查一次
    var miniBall by mutableStateOf(true)         // 视频返回后的右下角悬浮圆球
    var hideTabBar by mutableStateOf(false)      // 隐藏手机底栏：动态并进首页顶部分区，搜索/我的挪到右上角
    var tabsAutoHide by mutableStateOf(true)     // 首页往下滑时「推荐/热门/直播」分区栏自动收起，上滑再出来
    var undoRefresh by mutableStateOf(true)      // 首页下拉刷新后浮出「撤销刷新」小弹窗（默认开）
    var relatedOff by mutableStateOf(false)      // 视频详情页不显示「相关推荐」（和 relatedOnlyUp 互斥）
    var relatedOnlyUp by mutableStateOf(false)   // 视频详情页只推当前 UP 自己的视频（和 relatedOff 互斥）
    var continueWatch by mutableStateOf(true)    // 首页顶部「继续观看」卡片（默认开）
    var excavateOn by mutableStateOf(true)       // 考古（沙漏）入口：关掉后首页、视频页都不出现
    var blindOn by mutableStateOf(true)          // 盲盒（骰子）入口：关掉后首页、视频页都不出现
    // 摇一摇开盲盒：停在首页时晃一下手机就甩三张卡（盲盒入口关掉时一起失效）
    // 22.50 起功能下线，字段保留只为读旧配置不炸；界面上已经没有任何入口
    var shakeBlind by mutableStateOf(true)
    // 盲盒音效：甩三张卡、开箱时各响一声；关掉就纯震动
    var blindSoundOn by mutableStateOf(true)
    // 考古挖出来的视频只留这个时长以内的：0 不限 / 30 / 60 / 120（分钟）
    var excavateMaxMin by mutableIntStateOf(0)
    // 搜索无痕模式：开着时不写搜索历史，落地页只留一个搜索框
    var searchIncognito by mutableStateOf(false)
    // 做梦模式：到点弹一张提醒卡，当晚选过「继续观看」就不再打扰
    var nightModeOn by mutableStateOf(false)
    // 生效时间：2230 = 22:30（默认）/ 2330 = 23:30 / 2300 = 23:00 / custom = 用下面那个自定义时间
    var nightModePreset by mutableStateOf("2230")
    // 自定义时间，存成 "23:15" 这种 HH:mm
    var nightModeCustom by mutableStateOf("23:00")
    // 哪一晚已经点过「继续观看」：存成「20261207|1350」，同一天同一时间不再弹，杀了重进也不弹
    var nightDismissed by mutableStateOf("")
    // 连续观看提醒：看满 45 分钟弹一张「起来走两步」的小卡片
    var restReminder by mutableStateOf(true)
    // 播放器底部细进度条：横屏 / 全屏 / 半屏都在最下沿常驻一条蓝色细线，控制条收起也能看进度
    var bottomProgress by mutableStateOf(true)
    // 陪看形象：duck / nailong / dora / pika / mickey / donald / sponge，none 就是不出现
    var duckSkin by mutableStateOf("duck")
    /** 进度条上那只会跟着播放进度挪的小黄鸭，默认开 */
    var duckBar by mutableStateOf(true)
    // 电子宠物（22.81）：默认每天 0 点随机换一只，看满 30 分钟破壳；关掉随机就用上面钉死的那只
    var petRandom by mutableStateOf(true)
    // 屏幕上的蛋总开关（22.84）：关掉就整颗不出现，不影响进度条上那只
    var petOn by mutableStateOf(false)
    // 卡片式风格：开着是白底圆角卡；关掉后视频卡、评论区都变平铺，封面贴边相邻
    var cardStyle by mutableStateOf(true)
    // 卡片式评论：开着是现在这种白底圆角卡；关掉后评论平铺、用细分隔线断开，楼中楼弹窗不变
    var commentCard by mutableStateOf(true)
    // AI 大肥鱼评论：0 关 / 1 只挂 AI 标 / 2 直接折叠隐藏（本地规则，不删不举报）
    var aiCommentMode by mutableIntStateOf(1)
    // 底栏按钮顺序：0 首页 / 1 动态 / 2 我的（4 AI剧 / 5 抖音 固定接在后面）
    var navOrder by mutableStateOf("0,1,2")
    // 底栏里被用户关掉的入口，逗号分隔；至少要留一个
    var navHidden by mutableStateOf("")
    var danmakuArea by mutableIntStateOf(0)      // 弹幕显示区域：0 全屏, 1 1/2, 2 1/3, 3 1/4
    // 播放器手势开关，用户可逐个关掉
    var gestureTap by mutableStateOf(true)        // 单击显隐控制条
    var gestureDoubleTap by mutableStateOf(true)  // 双击播放/暂停
    var gestureDoubleSeek by mutableStateOf(true) // 双击左右两侧快退/快进 10 秒
    var gestureSeek by mutableStateOf(true)       // 左右滑动调进度
    var gestureBrightness by mutableStateOf(true) // 左侧上下滑调亮度
    var gestureVolume by mutableStateOf(true)     // 右侧上下滑调音量
    var gestureLongPress by mutableStateOf(true)  // 长按倍速
    var gestureSwipeFull by mutableStateOf(true)  // 播放区中间下滑进全屏
    var gestureSwipeExit by mutableStateOf(true)  // 播放区中间上滑退出全屏
    var longPressSpeed by mutableIntStateOf(3)   // 长按倍速的档位：2 或 3
    var playSpeed by mutableFloatStateOf(1f)      // 全局倍速：详情页 / 竖屏 feed 共用一份
    var danmakuBlockWords by mutableStateOf("")   // 弹幕屏蔽词，一行一条，/正则/ 视为正则
    var accentColor by mutableIntStateOf(0)      // 主题色 ARGB，0 = 默认 B 站粉
    var tabAccent by mutableStateOf(false)        // 底栏文字跟随主题色：开=文字用主题色，关=保持原来的黑/灰
    var warmLevel by mutableIntStateOf(0)        // 护眼暖色：0 关 1 轻 2 中 3 强
    var directedData by mutableStateOf(false)     // 定向流量（B站卡免流）：开着就允许蜂窝下预加载下一条；关掉只在 Wi‑Fi 预加载
    var subtitleOn by mutableStateOf(false)      // CC 字幕：播放页显示 UP 主上传 / AI 生成的字幕
    // 全局字体缩放：只放大字号（sp），dp 布局不动，列表/卡片会按新字号自己重排
    var fontScale by mutableFloatStateOf(1f)
    // 播放页专用字号：只放大详情页（标题/简介/评论/楼中楼），和全局字号相乘
    var detailFontScale by mutableFloatStateOf(1f)
    // 全局字体粗细：按倍率乘到字重上（1.0 标准，>1 更粗，<1 更细）
    var fontWeight by mutableFloatStateOf(1f)

    fun load() {
        darkMode = Prefs.int("dark_mode", 0)
        glass = Prefs.bool("glass", true)
        danmakuEnabled = Prefs.bool("dm_on", true)
        danmakuAlpha = Prefs.int("dm_alpha", 85)
        danmakuScale = Prefs.int("dm_scale", 100)
        danmakuSpeed = Prefs.int("dm_speed", 100)
        danmakuDensity = Prefs.int("dm_density", 100)
        danmakuShieldScroll = Prefs.bool("dm_shield_scroll", false)
        danmakuShieldTop = Prefs.bool("dm_shield_top", false)
        danmakuShieldBottom = Prefs.bool("dm_shield_bottom", false)
        danmakuShowTop = Prefs.bool("dm_show_top", true)
        danmakuShowMiddle = Prefs.bool("dm_show_mid", true)
        danmakuShowBottom = Prefs.bool("dm_show_bottom", true)
        defaultQn = Prefs.int("default_qn", 0)
        backgroundPlay = Prefs.bool("bg_play", true)
        autoPlayNext = Prefs.bool("auto_next", true)
        loopMode = Prefs.int("loop_mode", 1).coerceIn(0, 2)
        autoPlayEnter = Prefs.bool("auto_play_enter", true)
        feedAutoPlayHome = Prefs.bool("feed_auto_home", true)
        feedAutoPlayDynamic = Prefs.bool("feed_auto_dynamic", true)
        clipOpenVideo = Prefs.bool("clip_open_video", true)
        // 老版本这个键写过 String，新版写的是 Int：两种都认，别再因为类型不同抛异常
        feedColumns = Prefs.int("feed_columns", 0).takeIf { it in 1..3 }
            ?: Prefs.str("feed_columns", "").toIntOrNull()?.coerceIn(1, 3)
            ?: if (Prefs.bool("dual_column", true)) 2 else 1
        playVertical = Prefs.bool("play_vertical", false)
    autoFullscreen = Prefs.bool("auto_fullscreen", false)
        liveEnabled = Prefs.bool("live_enabled", true)
        bangumiEnabled = Prefs.bool("bangumi_enabled", true)
        cinemaEnabled = Prefs.bool("cinema_enabled", true)
        aiDramaEnabled = Prefs.bool("ai_drama_enabled", true)
        douyinEnabled = Prefs.bool("douyin_enabled", true)
        dySaver = Prefs.bool("dy_saver", true)
        dyDanmaku = Prefs.bool("dy_danmaku", true)
        dyNegIds = Prefs.str("dy_neg", "")
        dyNegAuthors = Prefs.str("dy_neg_author", "")
        dyFollowedUids = Prefs.str("dy_followed", "")
        dyDlTree = Prefs.str("dy_dl_tree", "")
        cmtSortDefault = Prefs.int("cmt_sort_default", 0)
        // ★ 25.63.33：App 端推荐流实际刷出来全是没关注、不相关的内容（用户反馈越改越差），
        //   这里强制退回网页端推荐流（之前 25.63.31 及更早的版本一直用的那套）
        feedSource = 0
        // 老版本只有一个「只要两个月内」的开关，迁到新字段：开=60 天，关=不限
        recentDays = Prefs.int(
            "feed_recent_days",
            if (Prefs.bool("feed_recent_only", true)) 60 else 0,
        )
        verticalFeedOnly = Prefs.bool("vertical_feed_only", true)
        hiResAudio = Prefs.bool("hi_res_audio", true)
        liveAlert = Prefs.bool("live_alert", false)
        msgPush = Prefs.bool("msg_push", false)
        miniBall = Prefs.bool("mini_ball", true)
        hideTabBar = Prefs.bool("hide_tab_bar", false)
        tabsAutoHide = Prefs.bool("tabs_auto_hide", true)
        undoRefresh = Prefs.bool("undo_refresh", true)
        relatedOff = Prefs.bool("related_off", false)
        relatedOnlyUp = Prefs.bool("related_only_up", false)
        continueWatch = Prefs.bool("continue_watch", true)
        excavateOn = Prefs.bool("excavate_on", true)
        blindOn = Prefs.bool("blind_on", true)
        shakeBlind = Prefs.bool("shake_blind", true)
        blindSoundOn = Prefs.bool("blind_sound", true)
        searchIncognito = Prefs.bool("search_incognito", false)
        nightModeOn = Prefs.bool("night_mode", false)
        nightModePreset = Prefs.str("night_mode_preset").let {
            if (it in listOf("2230", "2330", "2300", "custom")) it else "2230"
        }
        nightModeCustom = Prefs.str("night_mode_custom").ifBlank { "23:00" }
        nightDismissed = Prefs.str("night_dismissed")
        restReminder = Prefs.bool("rest_reminder", true)
        bottomProgress = Prefs.bool("bottom_progress", true)
        duckSkin = Prefs.str("duck_skin", "duck").let {
            if (it in listOf("duck", "nailong", "dora", "pika", "mickey", "donald", "sponge", "none")) it else "duck"
        }
        // 24.60：进度条上那只小黄鸭默认就是开着的，只有设置里那颗开关能关掉它
        duckBar = Prefs.bool("duck_bar", duckSkin != "none")
        petRandom = Prefs.bool("pet_random", true)
        // 屏幕上的蛋默认关闭，想看的自己去设置里打开（23.32 起默认关一次，之后尊重用户选择）
        petOn = Prefs.bool("pet_on", false)
        if (!Prefs.bool("pet_off_default_2332", false)) {
            petOn = false
            Prefs.put("pet_off_default_2332", true)
            Prefs.put("pet_on", false)
        }
        excavateMaxMin = Prefs.int("excavate_max_min", 0).takeIf { it in listOf(0, 30, 60, 120) } ?: 0
        // 卡片式风格已改成固定样式，老用户存过的 false 不再生效
        cardStyle = true
        commentCard = Prefs.bool("comment_card", true)
        aiCommentMode = Prefs.int("ai_comment_mode", 1).coerceIn(0, 2)
        navOrder = Prefs.str("nav_order").ifBlank { "0,1,2" }
        navHidden = Prefs.str("nav_hidden", "")
        danmakuArea = Prefs.int("dm_area", 0)
        gestureTap = Prefs.bool("g_tap", true)
        gestureDoubleTap = Prefs.bool("g_double", true)
        gestureDoubleSeek = Prefs.bool("g_double_seek", true)
        gestureSeek = Prefs.bool("g_seek", true)
        gestureBrightness = Prefs.bool("g_bright", true)
        gestureVolume = Prefs.bool("g_volume", true)
        gestureLongPress = Prefs.bool("g_long", true)
    gestureSwipeFull = Prefs.bool("g_swipe_full", true)
    gestureSwipeExit = Prefs.bool("g_swipe_exit", true)
        longPressSpeed = Prefs.int("g_long_speed", 3)
        playSpeed = Prefs.str("play_speed", "1").toFloatOrNull()
            ?.takeIf { it in 0.25f..4f } ?: 1f
        danmakuBlockWords = Prefs.str("dm_block", "")
        accentColor = Prefs.int("accent_color", 0)
        tabAccent = Prefs.bool("tab_accent", false)
        warmLevel = Prefs.int("warm_level", 0)
        directedData = Prefs.bool("directed_data3", false)
        subtitleOn = Prefs.bool("subtitle_on", false)
        fontScale = Prefs.str("font_scale", "1.0").toFloatOrNull()?.coerceIn(0.85f, 1.35f) ?: 1f
        detailFontScale = Prefs.str("detail_font_scale", "1.0").toFloatOrNull()?.coerceIn(0.85f, 1.35f) ?: 1f
        fontWeight = Prefs.str("font_weight", "1.0").toFloatOrNull()?.coerceIn(0.8f, 1.4f) ?: 1f
    }

    fun persistAll() {
        Prefs.put("dark_mode", darkMode)
        Prefs.put("glass", glass)
        Prefs.put("dm_on", danmakuEnabled)
        Prefs.put("dm_alpha", danmakuAlpha)
        Prefs.put("dm_scale", danmakuScale)
        Prefs.put("dm_speed", danmakuSpeed)
        Prefs.put("dm_density", danmakuDensity)
        Prefs.put("dm_shield_scroll", danmakuShieldScroll)
        Prefs.put("dm_shield_top", danmakuShieldTop)
        Prefs.put("dm_shield_bottom", danmakuShieldBottom)
        Prefs.put("dm_show_top", danmakuShowTop)
        Prefs.put("dm_show_mid", danmakuShowMiddle)
        Prefs.put("dm_show_bottom", danmakuShowBottom)
        Prefs.put("default_qn", defaultQn)
        Prefs.put("bg_play", backgroundPlay)
        Prefs.put("auto_next", autoPlayNext)
        Prefs.put("loop_mode", loopMode)
        Prefs.put("auto_play_enter", autoPlayEnter)
        Prefs.put("feed_auto_home", feedAutoPlayHome)
        Prefs.put("feed_auto_dynamic", feedAutoPlayDynamic)
        Prefs.put("clip_open_video", clipOpenVideo)
        Prefs.put("feed_columns", feedColumns)
        Prefs.put("dual_column", feedColumns > 1)
        Prefs.put("play_vertical", playVertical)
    Prefs.put("auto_fullscreen", autoFullscreen)
        Prefs.put("live_enabled", liveEnabled)
        Prefs.put("bangumi_enabled", bangumiEnabled)
        Prefs.put("cinema_enabled", cinemaEnabled)
        Prefs.put("ai_drama_enabled", aiDramaEnabled)
        Prefs.put("douyin_enabled", douyinEnabled)
        Prefs.put("dy_saver", dySaver)
        Prefs.put("dy_danmaku", dyDanmaku)
        Prefs.put("dy_neg", dyNegIds)
        Prefs.put("dy_neg_author", dyNegAuthors)
        Prefs.put("dy_followed", dyFollowedUids)
        Prefs.put("dy_dl_tree", dyDlTree)
        Prefs.put("cmt_sort_default", cmtSortDefault)
        Prefs.put("feed_source2", feedSource)
        Prefs.put("feed_recent_days", recentDays)
        Prefs.put("vertical_feed_only", verticalFeedOnly)
        Prefs.put("hi_res_audio", hiResAudio)
        Prefs.put("live_alert", liveAlert)
        Prefs.put("msg_push", msgPush)
        Prefs.put("mini_ball", miniBall)
        Prefs.put("hide_tab_bar", hideTabBar)
        Prefs.put("tabs_auto_hide", tabsAutoHide)
        Prefs.put("undo_refresh", undoRefresh)
        Prefs.put("related_off", relatedOff)
        Prefs.put("related_only_up", relatedOnlyUp)
        Prefs.put("continue_watch", continueWatch)
        Prefs.put("excavate_on", excavateOn)
        Prefs.put("blind_on", blindOn)
        Prefs.put("shake_blind", shakeBlind)
        Prefs.put("blind_sound", blindSoundOn)
        Prefs.put("search_incognito", searchIncognito)
        Prefs.put("night_mode", nightModeOn)
        Prefs.put("night_mode_preset", nightModePreset)
        Prefs.put("night_mode_custom", nightModeCustom)
        Prefs.put("night_dismissed", nightDismissed)
        Prefs.put("rest_reminder", restReminder)
        Prefs.put("bottom_progress", bottomProgress)
        Prefs.put("duck_skin", duckSkin)
        Prefs.put("duck_bar", duckBar)
        Prefs.put("pet_random", petRandom)
        Prefs.put("pet_on", petOn)
        Prefs.put("excavate_max_min", excavateMaxMin)
        Prefs.put("card_style", cardStyle)
        Prefs.put("comment_card", commentCard)
        Prefs.put("ai_comment_mode", aiCommentMode)
        Prefs.put("nav_order", navOrder)
        Prefs.put("nav_hidden", navHidden)
        Prefs.put("dm_area", danmakuArea)
        Prefs.put("g_tap", gestureTap)
        Prefs.put("g_double", gestureDoubleTap)
        Prefs.put("g_double_seek", gestureDoubleSeek)
        Prefs.put("g_seek", gestureSeek)
        Prefs.put("g_bright", gestureBrightness)
        Prefs.put("g_volume", gestureVolume)
        Prefs.put("g_long", gestureLongPress)
    Prefs.put("g_swipe_full", gestureSwipeFull)
    Prefs.put("g_swipe_exit", gestureSwipeExit)
        Prefs.put("g_long_speed", longPressSpeed)
        Prefs.put("play_speed", playSpeed.toString())
        Prefs.put("dm_block", danmakuBlockWords)
        Prefs.put("accent_color", accentColor)
        Prefs.put("tab_accent", tabAccent)
        Prefs.put("warm_level", warmLevel)
        Prefs.put("directed_data3", directedData)
        Prefs.put("subtitle_on", subtitleOn)
        Prefs.put("font_scale", fontScale.toString())
        Prefs.put("detail_font_scale", detailFontScale.toString())
        Prefs.put("font_weight", fontWeight.toString())
    }

    /** 字号这两个滑条单独同步落盘：拖完立刻写盘，不等 apply 的异步任务 */
    fun persistFonts() {
        Prefs.putSync("font_scale", fontScale.toString())
        Prefs.putSync("detail_font_scale", detailFontScale.toString())
        Prefs.putSync("font_weight", fontWeight.toString())
    }

    // ---------------- 底栏入口：0 首页 / 1 动态 / 2 我的 / 4 AI剧 / 5 抖音 ----------------

    /** 当前顺序（老存档里的 3 是「我的」的旧编号，统一并到 2） */
    fun navKeys(): List<Int> {
        val list = navOrder.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .map { if (it == 3) 2 else it }
            .filter { it in 0..2 }
            .distinct()
            .toMutableList()
        // 存档缺项（比如老版本只存了 4 位）就按默认顺序补齐，别让某个入口凭空消失
        listOf(0, 1, 2).forEach { if (it !in list) list.add(it) }
        if (list.isEmpty()) emptyList<Int>()
        return list
    }

    /** 被关掉的底栏入口 */
    fun navHiddenKeys(): Set<Int> =
        navHidden.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..7 }.toSet()

    /** 这个入口现在能不能用（AI剧 / 抖新 还受各自分区开关约束） */
    fun navAvailable(key: Int): Boolean = when (key) {
        4 -> aiDramaEnabled
        5 -> false // 旧「抖音」分区已移除：只保留「抖新」。隐藏签名页仍在，供抖新私信/评论复用。
        6 -> dy2Enabled
        else -> key in 0..2
    }

    /** 底栏最终显示哪些（按顺序），AI剧、抖音 永远排在最后两颗 */
    fun barKeys(): List<Int> {
        val hidden = navHiddenKeys()
        val out = ArrayList<Int>(5)
        navKeys().forEach { if (it !in hidden) out.add(it) }
        if (aiDramaEnabled && 4 !in hidden) out.add(4)
        // 旧「抖音」分区（key 5）已移除，只保留「抖新」（key 6）
        if (dy2Enabled && 6 !in hidden) out.add(6)
        // 兜底：全关掉了至少留第一个能用的
        if (out.isEmpty()) out.add(listOf(0, 1, 2, 4, 5, 6, 7).firstOrNull { navAvailable(it) } ?: 0)
        return out
    }

    /**
     * 开 / 关一个底栏入口。返回 false 表示没关掉 —— 关完就一个都不剩了，
     * 底栏至少得留一颗。调用方给个 toast。
     */
    fun toggleBarKey(key: Int): Boolean {
        val hidden = navHiddenKeys().toMutableSet()
        if (key in hidden) {
            hidden.remove(key)
        } else {
            val remain = navKeys().count { it !in hidden && it != key } +
                (if (aiDramaEnabled && 4 != key) 1 else 0) +
                (if (douyinEnabled && 5 != key) 1 else 0) +
                (if (dy2Enabled && 6 != key) 1 else 0)
            if (remain <= 0) return false
            hidden.add(key)
        }
        navHidden = hidden.sorted().joinToString(",")
        Prefs.put("nav_hidden", navHidden)
        return true
    }

    /** 把某个按钮往前（delta=-1）或往后（delta=1）挪一格，越界就原地不动 */
    fun moveNavKey(key: Int, delta: Int) {
        val list = navKeys().toMutableList()
        val from = list.indexOf(key)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return
        val v = list.removeAt(from)
        list.add(to, v)
        navOrder = list.joinToString(",")
        Prefs.put("nav_order", navOrder)
    }
}




