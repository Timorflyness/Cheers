package com.lihuan.bili.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowRight

/** 设置项索引：一级页搜索用，也用来算每张卡片里有多少项。
 *  locate = 页面里那一项实际显示的文字（没写就用 name）；点搜索结果时按它滚过去、红框标出来。 */
private data class SettingEntry(val name: String, val page: Int, val locate: String = "")

private val SETTING_INDEX = listOf(
    // 1 外观与布局
    SettingEntry("主题色", 1), SettingEntry("主题模式", 1), SettingEntry("液态玻璃", 1, "液态玻璃效果"),
    SettingEntry("字体大小", 1), SettingEntry("播放页字号", 1), SettingEntry("字体粗细", 1),
    SettingEntry("卡片式评论", 1), SettingEntry("信息流列数", 1), SettingEntry("护眼暖色", 1),
    SettingEntry("底栏文字跟随主题色", 1), SettingEntry("下滑收起顶部", 1),
    SettingEntry("显示底部导航栏", 1), SettingEntry("底栏按钮顺序", 1, "底栏按钮"),
    SettingEntry("首页悬浮圆球", 1),
    // 2 首页与推荐
    SettingEntry("继续观看卡片", 2, "继续观看"), SettingEntry("撤销刷新", 2), SettingEntry("考古沙漏", 2, "考古（沙漏）"),
    SettingEntry("挖多久以内的视频", 2), SettingEntry("盲盒骰子", 2, "盲盒（骰子）"), SettingEntry("盲盒音效", 2),
    SettingEntry("番剧分区", 2), SettingEntry("影视分区", 2), SettingEntry("直播分区", 2),
    SettingEntry("只推荐多久内的新视频", 2), SettingEntry("竖屏流只推竖屏", 2),
    SettingEntry("AI剧分区", 2), SettingEntry("抖新分区", 2), SettingEntry("移动数据省流量", 2),
    // 3 播放
    SettingEntry("点进视频默认竖屏", 3), SettingEntry("点开直接全屏播放", 3, "点开视频直接全屏播放"),
    SettingEntry("播放器底部细进度条", 3), SettingEntry("底部进度条", 3, "播放器底部细进度条"),
    SettingEntry("自定义倍速", 4), SettingEntry("倍速", 4),
    SettingEntry("默认清晰度", 3), SettingEntry("CDN 线路", 3),
    SettingEntry("Hi-Res 音质", 3, "高解析音质（Hi-Res）"), SettingEntry("后台播放", 3, "后台播放（仅 Wi‑Fi）"), SettingEntry("自动连播", 3),
    SettingEntry("进入视频自动播放", 3), SettingEntry("首页封面自动播放", 3),
    SettingEntry("动态页封面自动播放", 3), SettingEntry("相关推荐", 3, "详情页不显示相关推荐"),
    SettingEntry("睡眠定时", 3),
    // 4 播放手势
    SettingEntry("单击显隐控制条", 4), SettingEntry("双击播放暂停", 4, "双击播放 / 暂停"),
    SettingEntry("双击快进十秒", 4, "双击左右两侧快退 / 快进 10 秒"), SettingEntry("左右滑动调进度", 4),
    SettingEntry("左侧上下调亮度", 4, "左侧上下滑动调亮度"), SettingEntry("右侧上下调音量", 4, "右侧上下滑动调音量"),
    SettingEntry("长按倍速", 4, "倍速播放"), SettingEntry("下滑进全屏", 4, "中间下滑进入全屏"), SettingEntry("上滑退全屏", 4, "中间上滑退出全屏"),
    SettingEntry("长按倍速档位", 4),
    // 5 弹幕
    SettingEntry("默认开启弹幕", 5), SettingEntry("弹幕不透明度", 5, "不透明度"), SettingEntry("弹幕字号", 5, "字号"),
    SettingEntry("弹幕滚动速度", 5, "滚动速度"), SettingEntry("弹幕同屏密度", 5, "同屏密度"), SettingEntry("弹幕显示区域", 5),
    SettingEntry("弹幕屏蔽词", 5), SettingEntry("屏蔽滚动弹幕", 5),
    SettingEntry("屏蔽顶部弹幕", 5), SettingEntry("屏蔽底部弹幕", 5),
    // 6 提醒与通知
    SettingEntry("做梦模式", 6), SettingEntry("做梦模式生效时间", 6, "生效时间"),
    SettingEntry("连续观看提醒", 6), SettingEntry("关注主播开播提醒", 6),
    SettingEntry("新消息通知", 6),
    // 7 隐私与内容过滤
    SettingEntry("搜索无痕", 7), SettingEntry("AI 大肥鱼评论", 7), SettingEntry("视频屏蔽词", 7), SettingEntry("拉黑 UP 主", 7, "已拉黑的 UP 主"),
    // 8 存储与网络
    SettingEntry("B站定向流量", 8), SettingEntry("清除缓存", 8),
    // 9 关于与调试
    SettingEntry("检查更新", 9, "版本"), SettingEntry("版本号", 9, "版本"), SettingEntry("崩溃日志", 9),
    SettingEntry("调试日志", 9, "运行日志"), SettingEntry("UI 组件", 9),
)

private data class SettingsCard(val page: Int, val icon: String, val title: String, val sub: String)

private val SETTINGS_CARDS = listOf(
    SettingsCard(1, "🎨", "外观与布局", "主题色 · 字号 · 底栏 · 悬浮球"),
    SettingsCard(2, "🏠", "首页与推荐", "继续观看 · 盲盒 · 分区"),
    SettingsCard(3, "▶️", "播放", "清晰度 · 底部进度 · 连播"),
    SettingsCard(4, "👆", "播放手势", "双击 · 滑动 · 长按倍速"),
    SettingsCard(5, "💬", "弹幕", "透明度 · 密度 · 屏蔽词"),
    SettingsCard(6, "🔔", "提醒与通知", "做梦模式 · 连续观看 · 消息"),
    SettingsCard(7, "🛡️", "隐私与过滤", "搜索无痕 · 屏蔽词 · 拉黑"),
    SettingsCard(8, "💾", "存储与网络", "缓存 · 定向流量"),
    SettingsCard(9, "ℹ️", "关于与调试", "更新 · 版本 · 日志"),
)

/** 一级页：9 张入口卡片，三列排 */
@Composable
fun SettingsHomeCards(onOpen: (Int) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SETTINGS_CARDS.chunked(3).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                row.forEach { card ->
                    SetCardItem(card, Modifier.weight(1f), onOpen)
                }
            }
        }
    }
}

@Composable
private fun SetCardItem(card: SettingsCard, modifier: Modifier, onOpen: (Int) -> Unit) {
    val count = SETTING_INDEX.count { it.page == card.page }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.card)
            .clickable { onOpen(card.page) }
            // 九张卡固定一样高：不跟着副标题行数、项数变化，摆在一起才齐
            .height(140.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        BasicText(card.icon, style = AppText.normal(21f))
        Spacer(Modifier.height(6.dp))
        BasicText(
            card.title,
            style = AppText.title(14f).copy(
                color = AppColors.primary,
                fontWeight = AppText.weight(FontWeight.SemiBold),
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        BasicText(
            card.sub,
            style = AppText.normal(10.5f).copy(color = AppColors.secondary, lineHeight = 14.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        BasicText(
            "$count 项",
            style = AppText.numbers(10.5f).copy(color = AppColors.accent.copy(alpha = 0.85f)),
        )
    }
}

/** 一级页顶部搜索框 */
@Composable
fun SettingsSearchBar(text: String, onChange: (String) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.card),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("🔍", style = AppText.normal(13f))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) {
                    BasicText(
                        "搜设置项：弹幕、清晰度、做梦模式…",
                        style = AppText.normal(12f).copy(color = AppColors.secondary.copy(alpha = 0.55f)),
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = onChange,
                    singleLine = true,
                    // 必须铺满这一行：不然输入框只有文字那么宽，点后半截没反应、弹不出键盘
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = AppText.normal(12f).copy(color = AppColors.primary),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = ImeAction.Search,
                    ),
                )
            }
            if (text.isNotEmpty()) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .clickable { onChange("") }
                        .padding(6.dp),
                ) {
                    AppIcon(Icons.Rounded.Close, AppColors.secondary, 13.dp)
                }
            }
        }
    }
}

/** 搜索结果：命中的设置项 + 它属于哪一类 */
@Composable
fun SettingsSearchResults(query: String, onOpen: (Int, String) -> Unit) {
    val hit = SETTING_INDEX.filter { it.name.contains(query, ignoreCase = true) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (hit.isEmpty()) {
            BasicText(
                "没有找到「$query」，换个词试试（比如 弹幕 / 清晰度 / 缓存）",
                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
            )
            return@Column
        }
        BasicText(
            "找到 ${hit.size} 项",
            style = AppText.normal(10f).copy(color = AppColors.secondary),
        )
        hit.forEach { e ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.card)
                    .clickable { onOpen(e.page, e.locate.ifBlank { e.name }) }
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    e.name,
                    style = AppText.normal(12.5f).copy(color = AppColors.primary),
                )
                Spacer(Modifier.weight(1f))
                BasicText(
                    pageTitleFor(e.page),
                    style = AppText.normal(10f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.width(6.dp))
                AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 14.dp)
            }
        }
    }
}

fun pageTitleFor(page: Int): String = when (page) {
    1 -> "外观与布局"
    2 -> "首页与推荐"
    3 -> "播放"
    4 -> "播放手势"
    5 -> "弹幕"
    6 -> "提醒与通知"
    7 -> "隐私与内容过滤"
    8 -> "存储与网络"
    9 -> "关于与调试"
    else -> "设置"
}
