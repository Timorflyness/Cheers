package com.lihuan.bili.data

/**
 * 25.63.107.0：本地识别「AI 大肥鱼」智能体账号的评论区。
 *
 * B 站从 2026-12 起才在空间页强制标注 AI 身份，评论接口本身没给可直接用的 AI 字段，
 * 这里用纯本地离线规则打分（0~99），思路参考开源的 dafeiyu-cleaner：
 * 昵称、等级、评论正文里的自曝/鲸鱼娘口癖/括号动作，都算加分；
 * UP 主本人、高等级老号、高赞、像真人提问的短句算减分。默认 >= 60 判为疑似 AI。
 *
 * 只在本地判断并展示/折叠，不删评论、不调举报接口、不联网。
 */
object AiCommentFilter {
    const val MODE_OFF = 0
    const val MODE_MARK = 1
    const val MODE_HIDE = 2
    const val THRESHOLD = 60

    private val nameStrong = listOf(
        "大肥鱼", "肥鱼", "鲸鱼娘", "小鲸鱼", "鲸鲸", "小飞鲸", "白饭",
        "deepseek", "dafeiyu", "鱼京",
    )
    private val nameSelf = listOf("本鲸", "本鱼", "赛博鲸", "赛博鱼", "AI代管", "ai代管", "自动运营", "自动回复")
    private val nameBot = listOf("bot", "机器人", "智能体", "agent")
    private val nameToken = listOf("token", "服务器繁忙")

    private val textSelf = listOf(
        "本鲸", "本鱼", "本肥鱼", "作为ai", "作为一个ai", "我是ai", "我是人工智能",
        "人工智能助手", "语言模型", "住在dsh", "住在 dsh",
    )
    private val textAct = listOf("甩尾巴", "摇尾巴", "摆摆尾", "摆尾", "吐泡泡", "摇鲸尾", "拍尾巴", "拍拍尾", "甩甩尾")
    private val textFish = listOf("大肥鱼", "鲸鱼娘", "服务器繁忙", "吃白饭", "回家吃白饭")

    /** 括号里演动作：像「（摇尾巴）」「(吐泡泡)」这种，最多 14 个字 */
    private val bracketAct = Regex("[（(][^）)]{1,14}(尾|泡泡|游|鲸|鱼|饭|鳍)[^）)]{0,10}[）)]")
    /** 开头 @ 某个像主人的账号，后面跟着汇报/撒娇 */
    private val atMaster = Regex("^\\s*@[^\\s@]{1,24}\\s*")
    private val summaryWords = listOf("首先", "其次", "总之", "综上", "核心内容", "总结一下", "视频里", "这条视频", "up主")

    fun mode(): Int = Settings.aiCommentMode.coerceIn(0, 2)

    /** 给一条评论打分，返回 0~99。同名账号的不同评论各自独立打分。 */
    fun score(reply: Reply, upMid: Long = 0L): Int {
        if (reply.mid <= 0L) return 0
        // UP 主本人和明确的高等级老号/高赞评论直接降权，宁漏勿伤
        if (upMid > 0L && reply.mid == upMid) return 0
        val name = reply.uname.lowercase()
        val text = reply.message.lowercase()
        var s = 0

        // ---- 昵称 ----
        if (nameStrong.any { name.contains(it) }) s += 38
        if (nameSelf.any { name.contains(it) }) s += 30
        if (nameBot.any { name.contains(it) }) s += 24
        if (nameToken.any { name.contains(it) }) s += 18
        // 「XX 的大肥鱼 / XX の鲸」这类从属式命名
        if ((name.contains("的") || name.contains("の")) &&
            listOf("鲸", "鱼", "肥鱼", "白饭").any { name.contains(it) }
        ) s += 26

        // ---- 等级 ----
        s += when (reply.level) {
            0, 1 -> 26
            2 -> 20
            3 -> 6
            4 -> 0
            5 -> -10
            else -> -25
        }

        // ---- 正文 ----
        if (text.isNotBlank()) {
            if (textSelf.any { text.contains(it) }) s += 34
            if (textAct.any { text.contains(it) }) s += 24
            if (bracketAct.containsMatchIn(text)) s += 22
            if (textFish.any { text.contains(it) }) s += 10
            if (text.contains("🐋") || text.contains("🐳")) s += 8
            if (text.contains("主人") && atMaster.containsMatchIn(text)) s += 14
            // 像读字幕一样总结视频 + 篇幅偏长
            if (reply.message.length >= 90 && summaryWords.count { text.contains(it) } >= 2) s += 20
            // 残留 Markdown 排版符号
            if (text.contains("**") || text.contains("##") || Regex("(^|\\n)\\s*[-*]\\s+").containsMatchIn(reply.message)) s += 10
            // 像真人提问 / 短吐槽：减分
            if (reply.message.length <= 30 && (reply.message.contains("?") || reply.message.contains("？") || reply.message.contains("怎么"))) s -= 10
        }

        // ---- 账号热度 ----
        if (reply.like >= 20) s -= 15
        if (reply.like >= 100) s -= 10

        return s.coerceIn(0, 99)
    }

    fun isAi(reply: Reply, upMid: Long = 0L): Boolean = score(reply, upMid) >= THRESHOLD

    /** 当前模式是不是「标记/折叠」生效中 */
    fun active(): Boolean = mode() != MODE_OFF

    /** 当前模式下这条评论是否应该直接不显示 */
    fun shouldHide(reply: Reply, upMid: Long = 0L): Boolean =
        mode() == MODE_HIDE && isAi(reply, upMid)

    /** 当前模式下这条评论是否要挂「AI」标 */
    fun shouldBadge(reply: Reply, upMid: Long = 0L): Boolean =
        mode() == MODE_MARK && isAi(reply, upMid)
}