package com.lihuan.bili.ui.mine

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import com.lihuan.bili.data.Cdn
import com.lihuan.bili.data.Prefs
import com.lihuan.bili.data.Settings
import com.lihuan.bili.data.SleepTimer
import com.lihuan.bili.ui.components.PageScaffold
import com.lihuan.bili.ui.components.UpdateDialog
import com.lihuan.bili.ui.components.CouiInputDialog
import com.lihuan.bili.ui.components.AppIcon
import com.lihuan.bili.ui.components.appVersionName
import com.lihuan.bili.ui.theme.AppColors
import com.lihuan.bili.ui.theme.AppText
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text

@Composable
fun SettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var crashLog by remember { mutableStateOf<String?>(null) }
    var cacheSize by remember { androidx.compose.runtime.mutableLongStateOf(-1L) }
    var clearingCache by remember { mutableStateOf(false) }
    var debugLog by remember { mutableStateOf<String?>(null) }
    var cdnDialog by remember { mutableStateOf(false) }
    var recentDialog by remember { mutableStateOf(false) }
    var recentCustom by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf(false) }
    val sleepAt = SleepTimer.at
    var blockDialog by remember { mutableStateOf(false) }
    var videoBlockDialog by remember { mutableStateOf(false) }
    var upBlockDialog by remember { mutableStateOf(false) }
    var upBlockVersion by remember { mutableIntStateOf(0) }
    var payQrDialog by remember { mutableStateOf(false) }
    var payQrLinkDialog by remember { mutableStateOf(false) }
    var payWhiteDialog by remember { mutableStateOf(false) }
    var payWhiteInput by remember { mutableStateOf(false) }
    var payVer by remember { mutableIntStateOf(0) }
    // 这两个设置项只给管理员看：登录的 uid 必须正好是管理员
    val sessionVer = com.lihuan.bili.data.Session.stateVersion
    val adminNow = remember(sessionVer) {
        com.lihuan.bili.data.Session.isLogin &&
            com.lihuan.bili.data.Session.mid == com.lihuan.bili.data.PayGate.OWNER_UID
    }
    val pickQr = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            com.lihuan.bili.data.PayGate.takeQrFromUri(context, uri)
            payVer++
            android.widget.Toast.makeText(context, "二维码已保存", android.widget.Toast.LENGTH_SHORT).show()
        }
        payQrDialog = false
    }
    var pickerOpen by remember { mutableStateOf(false) }
    var blockText by remember { mutableStateOf(Settings.danmakuBlockWords) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        cacheSize = com.lihuan.bili.data.CacheCleaner.size(context)
    }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateSummary by remember { mutableStateOf("") }
    var updateNew by remember { mutableStateOf<com.lihuan.bili.data.Update.Manifest?>(null) }

    fun checkUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        updateSummary = "正在检查…"
        scope.launch {
            val result = com.lihuan.bili.data.Update.check(context)
            checkingUpdate = false
            when (result) {
                is com.lihuan.bili.data.Update.Result.UpToDate -> updateSummary = "已是最新版本"
                is com.lihuan.bili.data.Update.Result.New -> {
                    updateSummary = "发现新版本 ${result.manifest.versionName}"
                    updateNew = result.manifest
                }
                is com.lihuan.bili.data.Update.Result.Fail -> updateSummary = result.message
            }
        }
    }
    // 一级页 ⇄ 二级页：0 = 入口列表，1..9 = 各分类
    var page by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    // ★ 设置搜索定位：跳页后滚到目标项并红框标出来
    val settingsList = rememberLazyListState()
    var findTarget by remember { mutableStateOf("") }
    var findTick by remember { mutableIntStateOf(0) }
    var hiPage by remember { mutableIntStateOf(-1) }
    var hiRect by remember { mutableStateOf<Rect?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var listTopY by remember { mutableFloatStateOf(0f) }
    val composeView = LocalView.current
    val densityHolder = LocalDensity.current
    val dpi = densityHolder.density
    val pageTitles = listOf(
        "设置", "外观与布局", "首页与推荐", "播放", "播放手势",
        "弹幕", "提醒与通知", "隐私与内容过滤", "存储与网络", "关于与调试",
    )
    // 二级页里按系统返回键：先回一级页，不要直接退出设置
    androidx.activity.compose.BackHandler(enabled = page != 0) {
        page = 0
        hiRect = null
        findTarget = ""
    }

    // ★ 从搜索结果点进来：等目标页铺好后，在语义树里找到那一项，滚到可见位置再红框标出
    // ★ 25.63.10：红框只在目标页上显示；一返回上一级页立刻清掉，不再把红框留在原来的位置。
    LaunchedEffect(findTick, page) {
        val needle = findTarget
        if (needle.isBlank() || page != hiPage) {
            hiRect = null
            return@LaunchedEffect
        }
        hiRect = null
        delay(220)
        // 换页后先把列表拉回顶部，再从顶往下找（避免还停在上一个页面的滚动位置）
        runCatching { settingsList.scrollToItem(0) }
        delay(90)
        fun locate(): Rect? = runCatching {
            val root = (composeView as? androidx.compose.ui.node.RootForTest)
                ?.semanticsOwner?.rootSemanticsNode ?: return@runCatching null
            val n = findSettingNode(root, needle) ?: return@runCatching null
            val p = n.positionInRoot
            val sz = n.size
            Rect(p.x, p.y, p.x + sz.width, p.y + sz.height)
        }.getOrNull()
        var rect = locate()
        if (rect == null) {
            var tries = 0
            while (rect == null && tries < 24) {
                runCatching { settingsList.scrollBy(520f * dpi) }
                delay(70)
                rect = locate()
                tries++
            }
        }
        val r = rect ?: return@LaunchedEffect
        val delta = r.top - listTopY - 92f * dpi
        if (kotlin.math.abs(delta) > 6f) {
            runCatching { settingsList.animateScrollBy(delta) }
            delay(200)
        }
        val shown = locate() ?: r
        if (page != hiPage) return@LaunchedEffect
        hiRect = shown
        delay(2800)
        if (page == hiPage) hiRect = null
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.boundsInRoot().topLeft }) {
    PageScaffold(
        title = pageTitles.getOrElse(page) { "设置" },
        onBack = {
            if (page != 0) {
                page = 0
                hiRect = null
                findTarget = ""
            } else onBack()
        },
    ) { padding ->
        LazyColumn(
            state = settingsList,
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { listTopY = it.boundsInRoot().top },
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 28.dp,
            ),
        ) {
            if (page == 0) {
                item { SettingsSearchBar(search) { search = it } }
                item {
                    if (search.isNotBlank()) {
                        SettingsSearchResults(search) { target, locate ->
                            search = ""
                            hiPage = target
                            page = target
                            findTarget = locate
                            findTick++
                        }
                    } else {
                        SettingsHomeCards { page = it }
                    }
                }
            }
            item {
                if (page == 1) Group(title = "外观") {
                    SettingTitle("主题色")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 调色盘：想用什么色自己调，不将就这 8 个预设
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .drawBehind {
                                    drawCircle(
                                        brush = androidx.compose.ui.graphics.Brush.sweepGradient(
                                            listOf(
                                                Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF34C759),
                                                Color(0xFF32ADE6), Color(0xFF5856D6), Color(0xFFAF52DE),
                                                Color(0xFFFF3B30),
                                            )
                                        )
                                    )
                                }
                                .border(2.dp, Color.White, CircleShape)
                                .clickable {
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                    pickerOpen = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x66000000)),
                            )
                        }
                        com.lihuan.bili.data.CoverColor.presets.forEachIndexed { index, preset ->
                            // 第一个「B站粉」就是默认色，存 0 方便以后换默认值
                            val value = if (index == 0) 0 else preset.second
                            val selected = Settings.accentColor == value
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.second))
                                    .then(
                                        if (selected) Modifier.border(2.dp, AppColors.primary, CircleShape)
                                        else Modifier
                                    )
                                    .clickable {
                                        Settings.accentColor = value
                                        Settings.persistAll()
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) AppIcon(Icons.Rounded.Check, Color.White, 16.dp)
                            }
                        }
                    }
                    BasicText(
                        "想要更贴视频的配色：播放页右上角三点菜单里点「用封面配色」，会从当前这条视频的封面里取一个颜色当主题色",
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Divider()
                    SettingTitle("主题模式")
                    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                        SegmentedControl(
                            modifier = Modifier.fillMaxWidth(),
                            labels = listOf("跟随系统", "浅色", "深色"),
                            selectedIndex = Settings.darkMode,
                            onSelected = {
                                Settings.darkMode = it
                                Prefs.put("dark_mode", it)
                            },
                        )
                    }
                    Divider()
                    Item(
                        title = { Text(text = "液态玻璃效果", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = if (com.lihuan.bili.data.GlassTier.weak) {
                                    "打开：悬浮胶囊液态玻璃底栏（当前机型已自动降级为半透明实底）；关闭：传统通栏底栏"
                                } else {
                                    "打开：悬浮胶囊液态玻璃底栏；关闭：传统通栏底栏（图标在上、文字在下）"
                                },
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.glass, onCheckedChange = {
                                Settings.glass = it
                                Prefs.put("glass", it)
                            })
                        },
                    )
                    Divider()
                    SliderSetting(
                        title = "字体大小",
                        valueText = "${kotlin.math.round(Settings.fontScale * 100f).toInt()}%",
                        value = Settings.fontScale,
                        range = 0.85f..1.35f,
                        onChange = {
                            Settings.fontScale = kotlin.math.round(it * 100f) / 100f
                            Prefs.put("font_scale", Settings.fontScale.toString())
                        },
                        onFinished = { Settings.persistFonts() },
                    )
                    BasicText(
                        "只放大字号，按钮、封面、间距都不动；调大以后标题会自己换行、卡片按新行高重排。范围 85%–135%",
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Divider()
                    SliderSetting(
                        title = "播放页字号",
                        valueText = "${kotlin.math.round(Settings.detailFontScale * 100f).toInt()}%",
                        value = Settings.detailFontScale,
                        range = 0.85f..1.35f,
                        onChange = {
                            Settings.detailFontScale = kotlin.math.round(it * 100f) / 100f
                            Prefs.put("detail_font_scale", Settings.detailFontScale.toString())
                        },
                        onFinished = { Settings.persistFonts() },
                    )
                    BasicText(
                        "只作用于视频详情页：标题、简介、UP 信息、评论区和楼中楼回复，其它页面不受影响。和上面的全局字号相乘",
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Divider()
                    SliderSetting(
                        title = "字体粗细",
                        valueText = "${kotlin.math.round(Settings.fontWeight * 100f).toInt()}%",
                        value = Settings.fontWeight,
                        range = 0.8f..1.4f,
                        onChange = {
                            Settings.fontWeight = kotlin.math.round(it * 100f) / 100f
                            Prefs.put("font_weight", Settings.fontWeight.toString())
                        },
                        onFinished = { Settings.persistFonts() },
                    )
                    BasicText(
                        "全局生效：标题、正文、数字、按钮上的字都按这个倍率加粗/变细，100% 是标准。范围 80%–140%，调完立刻能看到变化",
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Divider()
                    Item(
                        title = { Text(text = "卡片式评论", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "开着是白底圆角卡片；关掉后评论平铺、用细线分隔。" +
                                    "楼中楼回复、横屏详情页和竖屏视频评论区一起生效",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = Settings.commentCard,
                                onCheckedChange = {
                                    Settings.commentCard = it
                                    Prefs.put("comment_card", it)
                                },
                            )
                        },
                    )
                    Divider()
                    SettingTitle("信息流列数")
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        SegmentedControl(
                            modifier = Modifier.fillMaxWidth(),
                            labels = listOf("单列", "双列", "三列"),
                            selectedIndex = (Settings.feedColumns - 1).coerceIn(0, 2),
                            onSelected = {
                                Settings.feedColumns = it + 1
                                Prefs.put("feed_columns", Settings.feedColumns)
                                Prefs.put("dual_column", Settings.feedColumns > 1)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            },
                        )
                    }
                    BasicText(
                        "全站生效：首页、热门、搜索、历史、收藏、UP 空间、下载、评论区列表；三列时卡片更密，单列是大图卡片",
                        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp),
                        style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                    )
                    Divider()
                    Item(
                        title = { Text(text = "护眼暖色", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "整屏压一层很淡的暖光，晚上刷久了不那么刺眼",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.warmLevel > 0, onCheckedChange = {
                                Settings.warmLevel = if (it) 2 else 0
                                Settings.persistAll()
                            })
                        },
                    )
                    if (Settings.warmLevel > 0) {
                        Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                            SegmentedControl(
                                modifier = Modifier.fillMaxWidth(),
                                labels = listOf("轻", "中", "强"),
                                selectedIndex = (Settings.warmLevel - 1).coerceIn(0, 2),
                                onSelected = {
                                    Settings.warmLevel = it + 1
                                    Settings.persistAll()
                                },
                            )
                        }
                    }
                }
                if (page == 6) Group(title = "提醒与通知") {
                    Divider()
                    Item(
                        title = { Text(text = "做梦模式", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "到点弹一张夜色提醒卡：只有「继续观看」和「关机睡觉」两个选择，正在看视频也会弹并自动暂停；点过「继续观看」后到第二天早上都不再弹。默认 22:30",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.nightModeOn, onCheckedChange = {
                                Settings.nightModeOn = it
                                Settings.persistAll()
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    if (Settings.nightModeOn) {
                        SettingTitle("生效时间")
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            SegmentedControl(
                                modifier = Modifier.fillMaxWidth(),
                                labels = listOf("22:30", "23:30", "23:00", "自定义"),
                                selectedIndex = when (Settings.nightModePreset) {
                                    "2230" -> 0
                                    "2330" -> 1
                                    "2300" -> 2
                                    else -> 3
                                },
                                onSelected = { idx ->
                                    Settings.nightModePreset = when (idx) {
                                        0 -> "2230"
                                        1 -> "2330"
                                        2 -> "2300"
                                        else -> "custom"
                                    }
                                    Settings.persistAll()
                                    // 切档位和改自定义时间一个口径：没到点就等那一刻弹，已经过了今晚不再补弹
                                    com.lihuan.bili.data.NightMode.onScheduleChanged()
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                },
                            )
                        }
                        if (Settings.nightModePreset == "custom") {
                            // 输入缓冲：打字时只改 buf，不写进设置，
                            // 免得时间还没输完（比如刚敲到「23」）就被当成生效时间，把弹窗糊到脸上
                            var buf by remember { mutableStateOf(Settings.nightModeCustom) }
                            val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                            val focus = androidx.compose.ui.platform.LocalFocusManager.current
                            val commit = {
                                val clean = buf
                                if (com.lihuan.bili.data.NightMode.parseMinutes(clean) != null) {
                                    Settings.nightModeCustom = clean
                                    Settings.persistAll()
                                    com.lihuan.bili.data.NightMode.setEditing(false)
                                    // 新时间还没到 → 到那一刻精确弹；已经过了 → 今晚不再补弹一张
                                    com.lihuan.bili.data.NightMode.onScheduleChanged()
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                }
                                // 确认完直接把键盘收起来，不用再点一下屏幕
                                focus.clearFocus()
                                kb?.hide()
                            }
                            androidx.compose.runtime.DisposableEffect(Unit) {
                                onDispose { com.lihuan.bili.data.NightMode.setEditing(false) }
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 12.dp, bottom = 12.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    "每天",
                                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .width(96.dp)
                                        .background(
                                            AppColors.card,
                                            RoundedCornerShape(10.dp),
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    androidx.compose.foundation.text.BasicTextField(
                                        value = buf,
                                        onValueChange = { raw ->
                                            com.lihuan.bili.data.NightMode.setEditing(true)
                                            // 手机数字键盘打不出冒号：只收数字，按 23:15 的格式自己补
                                            val digits = raw.filter { it.isDigit() }.take(4)
                                            buf = when {
                                                digits.length <= 2 -> digits
                                                digits.length == 3 -> {
                                                    val h2 = digits.substring(0, 2).toIntOrNull() ?: 99
                                                    if (h2 <= 23) {
                                                        digits.substring(0, 2) + ":" + digits[2]
                                                    } else {
                                                        digits[0] + ":" + digits.substring(1)
                                                    }
                                                }
                                                else -> digits.substring(0, 2) + ":" + digits.substring(2)
                                            }
                                        },
                                        singleLine = true,
                                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                                        ),
                                        textStyle = AppText.numbers(14f).copy(color = AppColors.primary),
                                        decorationBox = { inner ->
                                            if (buf.isEmpty()) {
                                                BasicText(
                                                    "23:15",
                                                    style = AppText.numbers(14f).copy(color = AppColors.secondary.copy(alpha = 0.4f)),
                                                )
                                            }
                                            inner()
                                        },
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AppColors.primary.copy(alpha = 0.16f))
                                        .clickable { commit() }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    BasicText(
                                        "确定",
                                        style = AppText.normal(12f).copy(
                                            color = AppColors.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 12.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppColors.card)
                                .clickable { com.lihuan.bili.data.NightMode.requestPreview() }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        "试一下弹窗",
                                        style = AppText.normal(12.5f).copy(color = AppColors.primary),
                                    )
                                    BasicText(
                                        "现在立刻弹一次，看看样子；按「继续观看」就回来",
                                        style = AppText.normal(10f).copy(color = AppColors.secondary),
                                    )
                                }
                                BasicText(
                                    "马上弹",
                                    style = AppText.normal(11f).copy(color = AppColors.accent),
                                )
                            }
                        }
                    }
                    Divider()
                    Item(
                        title = { Text(text = "连续观看提醒", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "一路看满 45 分钟弹一张「起来走两步」的小卡片，可以起身活动、再给 10 分钟或者直接关掉；中途停够 10 分钟会重新计时",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.restReminder, onCheckedChange = {
                                Settings.restReminder = it
                                Settings.persistAll()
                                if (it) com.lihuan.bili.data.WatchRest.acknowledge()
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                }
                if (page == 1) Group(title = "布局与界面") {
                    Divider()
                    Item(
                        title = { Text(text = "底栏文字跟随主题色", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "开启后底部导航的文字用上面选的主题色；关闭就是原来的黑/灰",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.tabAccent, onCheckedChange = {
                                Settings.tabAccent = it
                                Settings.persistAll()
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "下滑收起顶部", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页往下滑时整块顶部（标题、品牌标、搜索/我的和分区栏）一起收起，往上滑或回到顶部再出现", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.tabsAutoHide, onCheckedChange = {
                                Settings.tabsAutoHide = it
                                Prefs.put("tabs_auto_hide", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "撤销刷新", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页下拉刷新出新内容后，右下角浮出「撤销刷新」小弹窗，点一下回到刷新前那一屏；关掉就不弹", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.undoRefresh, onCheckedChange = {
                                Settings.undoRefresh = it
                                Prefs.put("undo_refresh", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "显示底部导航栏", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "关掉后隐藏底部入口：动态并入首页顶部分区，「我的」和搜索挪到右上角；AI剧、抖音 固定排在分区最后两个", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = !Settings.hideTabBar, onCheckedChange = {
                                Settings.hideTabBar = !it
                                Prefs.put("hide_tab_bar", Settings.hideTabBar)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    NavOrderEditor()
                    Divider()
                    Item(
                        title = { Text(text = "首页悬浮圆球", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "视频返回后右下角的小窗圆球，关闭后不再悬浮", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.miniBall, onCheckedChange = {
                                Settings.miniBall = it
                                Prefs.put("mini_ball", it)
                                if (!it) com.lihuan.bili.ui.components.MiniReturn.hide()
                            })
                        },
                    )
                }

            }

            item {
                if (page == 2) Group(title = "首页与推荐") {
                    Item(
                        title = { Text(text = "继续观看", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页顶部那张大卡：接着上次看到的位置往下看。关掉就不显示，观看进度仍然照常记录", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.continueWatch, onCheckedChange = {
                                Settings.continueWatch = it
                                Prefs.put("continue_watch", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "考古（沙漏）", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页右上角的沙漏、视频页评论旁的小沙漏：从观看历史深处挖一条很久以前看过的。关掉后这两处都不出现", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.excavateOn, onCheckedChange = {
                                Settings.excavateOn = it
                                Prefs.put("excavate_on", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    if (Settings.excavateOn) {
                        SettingTitle("挖多久以内的视频")
                        Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                            SegmentedControl(
                                modifier = Modifier.fillMaxWidth(),
                                labels = listOf("30 分钟", "1 小时", "2 小时", "不限"),
                                selectedIndex = when (Settings.excavateMaxMin) {
                                    30 -> 0
                                    60 -> 1
                                    120 -> 2
                                    else -> 3
                                },
                                onSelected = {
                                    Settings.excavateMaxMin = listOf(30, 60, 120, 0)[it]
                                    Prefs.put("excavate_max_min", Settings.excavateMaxMin)
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                },
                            )
                        }
                    }
                    Divider()
                    Item(
                        title = { Text(text = "盲盒（骰子）", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页右上角的骰子、视频页评论旁的小骰子：一次甩三张卡，视频 / UP 主 / 盲盒任挑一张。关掉后这两处都不出现", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.blindOn, onCheckedChange = {
                                Settings.blindOn = it
                                Prefs.put("blind_on", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "盲盒音效", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "甩出三张卡、点盲盒卡开箱时各「叮」一声；关掉只剩震动，深夜刷不吵", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.blindSoundOn, onCheckedChange = {
                                Settings.blindSoundOn = it
                                Prefs.put("blind_sound", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "番剧分区", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页「番剧」分区，关闭后这个分区不再出现", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.bangumiEnabled, onCheckedChange = {
                                Settings.bangumiEnabled = it
                                Prefs.put("bangumi_enabled", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "影视分区", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页「影视」分区（电影 / 纪录片 / 电视剧），关闭后不再出现", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.cinemaEnabled, onCheckedChange = {
                                Settings.cinemaEnabled = it
                                Prefs.put("cinema_enabled", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "AI剧分区", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页「AI剧」分区，内容来自红果「AI剧」榜单（推荐榜 / 热播榜 / 新剧榜…），点开能看简介并跳去红果", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.aiDramaEnabled, onCheckedChange = {
                                Settings.aiDramaEnabled = it
                                Prefs.put("ai_drama_enabled", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "抖新分区", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页「抖新」分区（独立取数 + 原生竖屏上下滑）。关掉后底栏的抖新入口消失", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.dy2Enabled, onCheckedChange = {
                                Settings.dy2Enabled = it
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "移动数据省流量", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "只在移动数据下生效：不预加载下一条、缓冲收紧到 1 秒多、自动档压到 720p。Wi-Fi 上仍按你记的清晰度和预加载走", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.dySaver, onCheckedChange = {
                                Settings.dySaver = it
                                Prefs.put("dy_saver", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "直播分区", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "首页「直播」分区，关闭后不再出现；番剧、影视、追更各自独立", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.liveEnabled, onCheckedChange = {
                                Settings.liveEnabled = it
                                Prefs.put("live_enabled", it)
                            })
                        },
                    )
                    Divider()
                    // ★ 25.63.67：B 站首页推荐到底吃哪一路，交给用户自己选
                    Item(
                        title = { Text(text = "首页推荐走 App 端", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = if (Settings.feedSource == 1) {
                                    "现在用官方 App 首页那套推荐流：首屏也会混进你关注的 UP（第 3 格起每 5 格一条）"
                                } else {
                                    "现在用网页端首页推荐（PC 那套 rcmd）：偏热门拼盘，不掺关注；打开这个开关就换 App 端"
                                },
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = Settings.feedSource == 1,
                                onCheckedChange = {
                                    Settings.feedSource = if (it) 1 else 0
                                    Prefs.put("feed_source2", Settings.feedSource)
                                    com.lihuan.bili.ui.components.Haptics.tick()
                                },
                            )
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "只推荐多久内的新视频", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = if (Settings.recentDays > 0) {
                                    "首页推荐只留发布 ${Settings.recentDays} 天内的，老视频不会混进来；点这里改成别的天数或直接不限"
                                } else {
                                    "不限时间，服务端给什么就推什么；点这里改成只看最近多少天内发布的"
                                },
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BasicText(
                                    recentDaysText(Settings.recentDays),
                                    style = AppText.numbers(13f).copy(color = AppColors.secondary),
                                )
                                Spacer(Modifier.width(4.dp))
                                AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp)
                            }
                        },
                        onClick = { recentDialog = true },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "竖屏流只推竖屏", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "开启后上下滑都是竖屏视频；关掉就和以前一样横竖混排", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.verticalFeedOnly, onCheckedChange = {
                                Settings.verticalFeedOnly = it
                                Prefs.put("vertical_feed_only", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                }

            }

            item {
                if (page == 3) Group(title = "播放") {
                    Item(
                        title = { Text(text = "点进视频默认竖屏", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "开启后从首页点开视频直接进竖屏播放，可随时切回横屏", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.playVertical, onCheckedChange = {
                                Settings.playVertical = it
                                Prefs.put("play_vertical", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "点开视频直接全屏播放", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "开启后从任何入口点开视频，播放页直接转成横屏全屏；退出全屏仍能看详情和评论，跟「默认竖屏」各管各的", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.autoFullscreen, onCheckedChange = {
                                Settings.autoFullscreen = it
                                Prefs.put("auto_fullscreen", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "播放器底部细进度条", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "横屏 / 全屏 / 半屏都在画面最下沿常驻一条淡蓝细线，控制条收起、画面全黑时也看得出播到哪了", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.bottomProgress, onCheckedChange = {
                                Settings.bottomProgress = it
                                Prefs.put("bottom_progress", it)
                            })
                        },
                    )
                    Divider()
                    PetSkinSection()
                    Divider()
                    Item(
                        title = { Text(text = "默认清晰度", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "当前：${qualityTitle(Settings.defaultQn)} · 默认 1080P，大会员可选 8K / HDR / 4K",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { qualityDialog = true },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "CDN 线路", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "当前：${Cdn.label()}。哪个快就钉哪个", kind = CouiTextKind.ItemSummary) },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { cdnDialog = true },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "高解析音质（Hi-Res）", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "优先吃 Hi-Res 无损 / 192K 音轨；大会员+支持 FLAC 的设备才有无损，否则自动退到最高码率音轨",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.hiResAudio, onCheckedChange = {
                                Settings.hiResAudio = it
                                Prefs.put("hi_res_audio", it)
                                // 音轨选择是在取流时定的，改完把缓存清了，下一条生效
                                com.lihuan.bili.data.BiliApi.clearSourceCache()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "后台播放（仅 Wi‑Fi）", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "退出页面后继续播放音频", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.backgroundPlay, onCheckedChange = {
                                Settings.backgroundPlay = it
                                Prefs.put("bg_play", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "自动连播", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "播放结束后自动播放相关推荐", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.autoPlayNext, onCheckedChange = {
                                Settings.autoPlayNext = it
                                Prefs.put("auto_next", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "进入视频自动播放", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "点开视频直接开声播放；关掉后先停在首帧（封面/第一帧画面），点一下画面才开始播，适合先看标题简介", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.autoPlayEnter, onCheckedChange = {
                                Settings.autoPlayEnter = it
                                Prefs.put("auto_play_enter", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "首页封面自动播放", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "停在推荐顶部时，最上面那条视频封面静音播放；关掉后只留静止封面，滑走再回来也不会自己播", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.feedAutoPlayHome, onCheckedChange = {
                                Settings.feedAutoPlayHome = it
                                Prefs.put("feed_auto_home", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "动态页封面自动播放", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "滑动停住后，屏幕上第一张视频动态静音播放；关掉后动态里的视频只会停在封面上", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.feedAutoPlayDynamic, onCheckedChange = {
                                Settings.feedAutoPlayDynamic = it
                                Prefs.put("feed_auto_dynamic", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "复制链接后进 App 提示打开", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "冷启动会读一次剪贴板，里面有 BV 号或 b23.tv 链接就弹一张卡问「打开播放 / 忽略」（同一条只问一次，不会自己播）", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.clipOpenVideo, onCheckedChange = {
                                Settings.clipOpenVideo = it
                                Prefs.put("clip_open_video", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "详情页不显示相关推荐", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "视频播放页下面不再有「相关推荐」这一块；和下面那个开关互斥，两个都关就按原来的推荐算法给", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.relatedOff, onCheckedChange = {
                                Settings.relatedOff = it
                                // 两个不能同时开：开这个就把「只推这个 UP」关掉
                                if (it && Settings.relatedOnlyUp) {
                                    Settings.relatedOnlyUp = false
                                    Prefs.put("related_only_up", false)
                                }
                                Prefs.put("related_off", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "相关推荐只推这个 UP", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "打开后下面只放当前 UP 主自己的视频；和上面那个开关互斥，两个都关就按原来的推荐算法给", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.relatedOnlyUp, onCheckedChange = {
                                Settings.relatedOnlyUp = it
                                if (it && Settings.relatedOff) {
                                    Settings.relatedOff = false
                                    Prefs.put("related_off", false)
                                }
                                Prefs.put("related_only_up", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "评论区默认按热度", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "关着：每次进评论区都是「按时间」，最新在前。开着：默认「按热度」，热门在前。页面上那颗切换按钮照旧能临时改，只影响当次", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.cmtSortDefault == 1, onCheckedChange = {
                                Settings.cmtSortDefault = if (it) 1 else 0
                                Prefs.put("cmt_sort_default", Settings.cmtSortDefault)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "睡眠定时", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = if (sleepAt > 0L) SleepTimer.summary() else "到点自动暂停播放",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { sleepDialog = true },
                    )
                    Divider()
                }

            }

            item {
                if (page == 4) Group(title = "播放手势") {
                    SettingTitle("播放器手势")
                    Divider()
                    GestureSwitch("单击显隐控制条", Settings.gestureTap) {
                        Settings.gestureTap = it
                        Prefs.put("g_tap", it)
                    }
                    Divider()
                    GestureSwitch("双击播放 / 暂停", Settings.gestureDoubleTap) {
                        Settings.gestureDoubleTap = it
                        Prefs.put("g_double", it)
                    }
                    Divider()
                    GestureSwitch("双击左右两侧快退 / 快进 10 秒", Settings.gestureDoubleSeek) {
                        Settings.gestureDoubleSeek = it
                        Prefs.put("g_double_seek", it)
                    }
                    Divider()
                    GestureSwitch("左右滑动调进度", Settings.gestureSeek) {
                        Settings.gestureSeek = it
                        Prefs.put("g_seek", it)
                    }
                    Divider()
                    GestureSwitch("左侧上下滑动调亮度", Settings.gestureBrightness) {
                        Settings.gestureBrightness = it
                        Prefs.put("g_bright", it)
                    }
                    Divider()
                    GestureSwitch("右侧上下滑动调音量", Settings.gestureVolume) {
                        Settings.gestureVolume = it
                        Prefs.put("g_volume", it)
                    }
                    Divider()
                    GestureSwitch("长按 ${Settings.longPressSpeed}× 倍速播放", Settings.gestureLongPress) {
                        Settings.gestureLongPress = it
                        Prefs.put("g_long", it)
                    }
                    Divider()
                    GestureSwitch("中间下滑进入全屏", Settings.gestureSwipeFull) {
                        Settings.gestureSwipeFull = it
                        Prefs.put("g_swipe_full", it)
                    }
                    Divider()
                    GestureSwitch("中间上滑退出全屏", Settings.gestureSwipeExit) {
                        Settings.gestureSwipeExit = it
                        Prefs.put("g_swipe_exit", it)
                    }
                    Divider()
                    SettingTitle("长按倍速档位")
                    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                        SegmentedControl(
                            modifier = Modifier.fillMaxWidth(),
                            labels = listOf("2×", "3×"),
                            selectedIndex = if (Settings.longPressSpeed == 2) 0 else 1,
                            onSelected = {
                                Settings.longPressSpeed = if (it == 0) 2 else 3
                                Prefs.put("g_long_speed", Settings.longPressSpeed)
                            },
                        )
                    }
                }

            }

            item {
                if (page == 5) Group(title = "弹幕") {
                    Item(
                        title = { Text(text = "默认开启弹幕", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            Switch(checked = Settings.danmakuEnabled, onCheckedChange = {
                                Settings.danmakuEnabled = it
                                Prefs.put("dm_on", it)
                            })
                        },
                    )
                    Divider()
                    SliderSetting(
                        title = "不透明度",
                        valueText = "${Settings.danmakuAlpha}%",
                        value = Settings.danmakuAlpha / 100f,
                        range = 0.2f..1f,
                        onChange = { Settings.danmakuAlpha = (it * 100).toInt() },
                        onFinished = { Prefs.put("dm_alpha", Settings.danmakuAlpha) },
                    )
                    Divider()
                    SliderSetting(
                        title = "字号",
                        valueText = "${Settings.danmakuScale}%",
                        value = Settings.danmakuScale / 100f,
                        range = 0.7f..1.8f,
                        onChange = { Settings.danmakuScale = (it * 100).toInt() },
                        onFinished = { Prefs.put("dm_scale", Settings.danmakuScale) },
                    )
                    Divider()
                    SliderSetting(
                        title = "滚动速度",
                        valueText = "${Settings.danmakuSpeed}%",
                        value = Settings.danmakuSpeed / 100f,
                        range = 0.5f..2f,
                        onChange = { Settings.danmakuSpeed = (it * 100).toInt() },
                        onFinished = { Prefs.put("dm_speed", Settings.danmakuSpeed) },
                    )
                    Divider()
                    SliderSetting(
                        title = "同屏密度",
                        valueText = "${Settings.danmakuDensity}%",
                        value = Settings.danmakuDensity / 100f,
                        range = 0.3f..1.2f,
                        onChange = { Settings.danmakuDensity = (it * 100).toInt() },
                        onFinished = { Prefs.put("dm_density", Settings.danmakuDensity) },
                    )
                    Divider()
                    SettingTitle("弹幕显示区域")
                    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                        SegmentedControl(
                            modifier = Modifier.fillMaxWidth(),
                            labels = listOf("全屏", "1/2", "1/3", "1/4"),
                            selectedIndex = Settings.danmakuArea,
                            onSelected = {
                                Settings.danmakuArea = it
                                Prefs.put("dm_area", it)
                            },
                        )
                    }
                    Divider()
                    SettingTitle("上中下弹幕区")
                    Item(
                        title = { Text(text = "上方区域", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "顶部固定弹幕 + 上方滚动弹幕", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.danmakuShowTop, onCheckedChange = {
                                Settings.danmakuShowTop = it
                                Prefs.put("dm_show_top", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "中间区域", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "中间区域的滚动弹幕", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.danmakuShowMiddle, onCheckedChange = {
                                Settings.danmakuShowMiddle = it
                                Prefs.put("dm_show_mid", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "下方区域", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "底部固定弹幕 + 下方滚动弹幕", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.danmakuShowBottom, onCheckedChange = {
                                Settings.danmakuShowBottom = it
                                Prefs.put("dm_show_bottom", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "弹幕屏蔽词", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            val count = Settings.danmakuBlockWords.lines().count { it.trim().isNotEmpty() }
                            Text(
                                text = if (count > 0) "已启用 $count 条，命中即不显示" else "关键词一行一条，/正则/ 用斜杠包起来",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        onClick = {
                            blockText = Settings.danmakuBlockWords
                            blockDialog = true
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "屏蔽滚动弹幕", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            Switch(checked = Settings.danmakuShieldScroll, onCheckedChange = {
                                Settings.danmakuShieldScroll = it
                                Prefs.put("dm_shield_scroll", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "屏蔽顶部弹幕", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            Switch(checked = Settings.danmakuShieldTop, onCheckedChange = {
                                Settings.danmakuShieldTop = it
                                Prefs.put("dm_shield_top", it)
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "屏蔽底部弹幕", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            Switch(checked = Settings.danmakuShieldBottom, onCheckedChange = {
                                Settings.danmakuShieldBottom = it
                                Prefs.put("dm_shield_bottom", it)
                            })
                        },
                    )
                }

            }

            item {
                if (page == 7) Group(
                    title = "隐私与内容过滤",
                    footer = "只作用于信息流：推荐、热门、搜索、竖屏流。收藏夹和历史记录里你自己存的东西不会被藏起来。",
                ) {
                    Item(
                        title = { Text(text = "搜索无痕", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "开着搜索不记历史，也不参与推荐；关掉恢复正常的搜索记录", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.searchIncognito, onCheckedChange = {
                                Settings.searchIncognito = it
                                Prefs.put("search_incognito", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "AI 大肥鱼评论", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = when (Settings.aiCommentMode) {
                                    0 -> "已关闭：所有评论原样显示"
                                    2 -> "折叠隐藏：本地规则命中的疑似 AI 评论直接不显示"
                                    else -> "只挂 AI 标：命中的评论名字后显示蓝色 AI 标（点这里切换模式）"
                                } + " · 纯本地判断，不删评论不举报",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            BasicText(
                                when (Settings.aiCommentMode) { 0 -> "关闭"; 2 -> "隐藏"; else -> "标记" },
                                style = AppText.normal(12f).copy(color = if (Settings.aiCommentMode == 0) AppColors.secondary else AppColors.accent),
                            )
                        },
                        onClick = {
                            Settings.aiCommentMode = (Settings.aiCommentMode + 1) % 3
                            Prefs.put("ai_comment_mode", Settings.aiCommentMode)
                            com.lihuan.bili.ui.components.Haptics.tick()
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "视频屏蔽词", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = if (com.lihuan.bili.data.BlockRules.wordCount() > 0) {
                                    "已设 ${com.lihuan.bili.data.BlockRules.wordCount()} 条；标题或 UP 名命中就不出现在信息流"
                                } else {
                                    "一行一条，命中标题或 UP 名就隐藏；用 /关键词/ 包起来按正则匹配"
                                },
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { videoBlockDialog = true },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "已拉黑的 UP 主", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "在首页长按视频可以拉黑 UP；这里统一查看和解封",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            BasicText(
                                "${com.lihuan.bili.data.FeedHide.upIds().size} 个",
                                style = AppText.normal(12f).copy(color = AppColors.secondary),
                            )
                        },
                        onClick = {
                            upBlockVersion += 1
                            upBlockDialog = true
                        },
                    )
                }

            }

            item {
                if (page == 6) Group(title = "通知") {
                    Item(
                        title = { Text(text = "关注主播开播提醒", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "每 10 分钟检查一次关注列表，新开播发通知", kind = CouiTextKind.ItemSummary) },
                        trailing = {
                            Switch(checked = Settings.liveAlert, onCheckedChange = { on ->
                                Settings.liveAlert = on
                                Prefs.put("live_alert", on)
                                if (on) {
                                    com.lihuan.bili.data.LiveAlert.start(context)
                                    com.lihuan.bili.data.LiveAlert.ensureChannel(context)
                                    val activity = context as? android.app.Activity
                                    if (activity != null && android.os.Build.VERSION.SDK_INT >= 33 &&
                                        androidx.core.app.ActivityCompat.checkSelfPermission(
                                            activity,
                                            android.Manifest.permission.POST_NOTIFICATIONS,
                                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                    ) {
                                        androidx.core.app.ActivityCompat.requestPermissions(
                                            activity,
                                            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                                            1001,
                                        )
                                    }
                                }
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "新消息通知", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "收到新私信 / 回复时弹通知；App 在前台约 1 分钟查一次，后台每 15 分钟查一次",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            Switch(checked = Settings.msgPush, onCheckedChange = { on ->
                                Settings.msgPush = on
                                Prefs.put("msg_push", on)
                                com.lihuan.bili.ui.components.Haptics.tick()
                                if (on) {
                                    com.lihuan.bili.data.MsgPush.ensureChannel(context)
                                    com.lihuan.bili.data.MsgPush.schedule(context)
                                    com.lihuan.bili.data.MsgPush.start(context)
                                    val activity = context as? android.app.Activity
                                    if (activity != null && android.os.Build.VERSION.SDK_INT >= 33 &&
                                        androidx.core.app.ActivityCompat.checkSelfPermission(
                                            activity,
                                            android.Manifest.permission.POST_NOTIFICATIONS,
                                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                    ) {
                                        androidx.core.app.ActivityCompat.requestPermissions(
                                            activity,
                                            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                                            1002,
                                        )
                                    }
                                } else {
                                    com.lihuan.bili.data.MsgPush.cancel(context)
                                }
                            })
                        },
                    )
                }

            }

            item {
                if (page == 8) Group(title = "存储与网络") {
                    Item(
                        title = { Text(text = "B站定向流量", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            Switch(checked = Settings.directedData, onCheckedChange = {
                                Settings.directedData = it
                                Prefs.put("directed_data3", it)
                                com.lihuan.bili.ui.components.Haptics.tick()
                            })
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "清除缓存", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = when {
                                    clearingCache -> "正在清理…"
                                    cacheSize < 0L -> "封面、播放片段和临时文件"
                                    else -> "封面、播放片段和临时文件，当前 ${com.lihuan.bili.data.CacheCleaner.format(cacheSize)}"
                                },
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = {
                            BasicText(
                                "清理",
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(enabled = !clearingCache) {
                                        clearingCache = true
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                        scope.launch {
                                            val freed = runCatching {
                                                com.lihuan.bili.data.CacheCleaner.clear(context)
                                            }.getOrDefault(0L)
                                            cacheSize = com.lihuan.bili.data.CacheCleaner.size(context)
                                            clearingCache = false
                                            android.widget.Toast.makeText(
                                                context,
                                                "已清理 ${com.lihuan.bili.data.CacheCleaner.format(freed)}，封面会重新加载",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                style = AppText.normal(12.5f).copy(color = AppColors.accent),
                            )
                        },
                    )
                }

            }

            item {
                if (page == 9) Group(
                    title = "关于与调试",
                    footer = "Cheers 是基于公开接口的第三方客户端，内容版权归哔哩哔哩与原作者所有。",
                ) {
                    Item(
                        title = { Text(text = "版本", kind = CouiTextKind.ItemTitle) },
                        trailing = {
                            BasicText(appVersionName(context), style = AppText.numbers(13f).copy(color = AppColors.secondary))
                        },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "运行日志", kind = CouiTextKind.ItemTitle) },
                        summary = {
                            Text(
                                text = "抖音分区慢/拉伸/全屏乱转时，点这里「复制」直接发我",
                                kind = CouiTextKind.ItemSummary,
                            )
                        },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { debugLog = com.lihuan.bili.data.DebugLog.snapshot() },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "崩溃日志", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "上次异常退出的堆栈，反馈问题时直接发我", kind = CouiTextKind.ItemSummary) },
                        trailing = { AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 18.dp) },
                        onClick = { crashLog = readCrashLog(context) },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "UI 组件", kind = CouiTextKind.ItemTitle) },
                        summary = { Text(text = "COUI-Kit · AndroidLiquidGlass", kind = CouiTextKind.ItemSummary) },
                    )
                }
            }
        }
    }

    // 搜索定位的红框（约 3 秒后自动消失）
    hiRect?.let { r ->
        val left = r.left - rootOrigin.x
        val topY = r.top - rootOrigin.y
        val pad = 6f * dpi
        Box(
            Modifier
                .offset { IntOffset((left - pad).toInt(), (topY - pad).toInt()) }
                .size(
                    with(densityHolder) { (r.width + pad * 2).toDp() },
                    with(densityHolder) { (r.height + pad * 2).toDp() },
                )
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x22FF3B30))
                .border(2.dp, Color(0xFFFF3B30), RoundedCornerShape(12.dp)),
        )
    }
    }

        if (recentDialog) {
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { recentDialog = false },
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { recentDialog = false },
                ),
                title = "只推荐多久内的新视频",
                message = "只影响首页推荐流。问不到发布时间的条目会被丢掉，宁可少一条也不放超期的老视频；选「不限」就完全按服务端给。",
                content = {
                    Column(Modifier.fillMaxWidth().height(320.dp).verticalScroll(rememberScrollState())) {
                        listOf(7, 30, 60, 90, 180, 365, 0).forEach { days ->
                            val on = Settings.recentDays == days
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (on) AppColors.accent.copy(alpha = 0.12f)
                                        else androidx.compose.ui.graphics.Color.Transparent
                                    )
                                    .clickable {
                                        Settings.recentDays = days
                                        Prefs.put("feed_recent_days", days)
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                        recentDialog = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    recentDaysText(days),
                                    style = AppText.normal(13.5f).copy(
                                        color = if (on) AppColors.accent else AppColors.primary,
                                    ),
                                )
                                Spacer(Modifier.weight(1f))
                                if (on) {
                                    BasicText("已选", style = AppText.numbers(11f).copy(color = AppColors.accent))
                                }
                            }
                        }
                        Divider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    recentDialog = false
                                    recentCustom = true
                                }
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText("自定义天数…", style = AppText.normal(13.5f).copy(color = AppColors.primary))
                            Spacer(Modifier.weight(1f))
                            AppIcon(Icons.Rounded.KeyboardArrowRight, AppColors.secondary, 16.dp)
                        }
                    }
                },
            )
        }

        if (recentCustom) {
            CouiInputDialog(
                title = "自定义天数",
                initial = if (Settings.recentDays > 0) Settings.recentDays.toString() else "",
                placeholder = "填数字，例如 45；填 0 等于不限",
                singleLine = true,
                maxLength = 4,
                confirmText = "保存",
                onConfirm = { text ->
                    val n = text.trim().toIntOrNull()
                    if (n != null) {
                        Settings.recentDays = n.coerceIn(0, 3650)
                        Prefs.put("feed_recent_days", Settings.recentDays)
                        com.lihuan.bili.ui.components.Haptics.tick()
                    }
                    recentCustom = false
                },
                onDismiss = { recentCustom = false },
            )
        }

        if (cdnDialog) {
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { cdnDialog = false },
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { cdnDialog = false },
                ),
                title = "CDN 线路",
                message = "同一路视频 B 站会发多份地址，选中的线路不存在时自动回退默认",
                content = {
                    Column(Modifier.fillMaxWidth().height(340.dp).verticalScroll(rememberScrollState())) {
                        Cdn.lines.forEach { line ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (Cdn.key == line.key) AppColors.accent.copy(alpha = 0.12f)
                                        else androidx.compose.ui.graphics.Color.Transparent
                                    )
                                    .clickable {
                                        Cdn.put(line.key)
                                        cdnDialog = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    line.label,
                                    style = AppText.normal(13.5f).copy(
                                        color = if (Cdn.key == line.key) AppColors.accent else AppColors.primary,
                                    ),
                                )
                                Spacer(Modifier.weight(1f))
                                if (Cdn.key == line.key) {
                                    BasicText(
                                        "已选",
                                        style = AppText.numbers(11f).copy(color = AppColors.accent),
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }

        if (payQrDialog) {
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { payQrDialog = false },
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { payQrDialog = false },
                ),
                title = "AI区打赏二维码",
                message = "这张码会整张铺在 AI 区的付费页上。用户打赏后点「我已打赏」即解锁，一次解锁永久有效",
                content = {
                    Column(Modifier.fillMaxWidth()) {
                        PayOptionRow("从相册选择图片") {
                            payQrDialog = false
                            pickQr.launch(arrayOf("image/*"))
                        }
                        PayOptionRow("填图片链接") {
                            payQrDialog = false
                            payQrLinkDialog = true
                        }
                        if (com.lihuan.bili.data.PayGate.qr(context).isNotBlank()) {
                            PayOptionRow("清除二维码") {
                                com.lihuan.bili.data.PayGate.setQr(context, "")
                                payVer++
                                payQrDialog = false
                            }
                        }
                    }
                },
            )
        }

        if (payQrLinkDialog) {
            CouiInputDialog(
                title = "二维码图片链接",
                initial = com.lihuan.bili.data.PayGate.qr(context),
                placeholder = "直接贴图片地址，例如 https://…/qr.png",
                singleLine = true,
                maxLength = 512,
                confirmText = "保存",
                onConfirm = { text ->
                    com.lihuan.bili.data.PayGate.setQr(context, text)
                    payVer++
                    payQrLinkDialog = false
                },
                onDismiss = { payQrLinkDialog = false },
            )
        }

        if (payWhiteDialog) {
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { payWhiteDialog = false },
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "添加 UID",
                    onClick = {
                        payWhiteDialog = false
                        payWhiteInput = true
                    },
                ),
                dismissAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { payWhiteDialog = false },
                ),
                title = "AI区白名单 UID",
                message = "点一行可移除（管理员 243029853 不可移除）",
                content = {
                    val list = remember(payVer) { com.lihuan.bili.data.PayGate.whiteList(context) }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        list.sorted().forEach { uid ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        com.lihuan.bili.data.PayGate.removeWhite(context, uid)
                                        payVer++
                                    }
                                    .pointerInput(uid) {
                                        detectTapGestures(onLongPress = {
                                            runCatching {
                                                val cm = context.getSystemService(
                                                    android.content.Context.CLIPBOARD_SERVICE
                                                ) as android.content.ClipboardManager
                                                cm.setPrimaryClip(
                                                    android.content.ClipData.newPlainText("uid", uid.toString())
                                                )
                                                android.widget.Toast.makeText(
                                                    context, "已复制 uid $uid", android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        })
                                    }
                                    .padding(horizontal = 10.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    uid.toString(),
                                    style = AppText.numbers(13.5f).copy(color = AppColors.primary),
                                )
                                if (uid == com.lihuan.bili.data.PayGate.OWNER_UID) {
                                    Spacer(Modifier.width(8.dp))
                                    BasicText(
                                        "管理员",
                                        style = AppText.normal(11f).copy(color = AppColors.accent),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (uid != com.lihuan.bili.data.PayGate.OWNER_UID) {
                                    BasicText(
                                        "移除",
                                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }

        if (payWhiteInput) {
            CouiInputDialog(
                title = "添加白名单 UID",
                initial = "",
                placeholder = "填 B 站 uid，例如 243029853",
                singleLine = true,
                maxLength = 12,
                confirmText = "添加",
                onConfirm = { text ->
                    val uid = text.trim().toLongOrNull()
                    if (uid != null && uid > 0) {
                        com.lihuan.bili.data.PayGate.addWhite(context, uid)
                        payVer++
                    }
                    payWhiteInput = false
                },
                onDismiss = { payWhiteInput = false },
            )
        }

        if (pickerOpen) {
            ColorPickerDialog(
                initial = if (Settings.accentColor != 0) Color(Settings.accentColor) else Color(0xFFFB7299),
                onConfirm = { picked ->
                    Settings.accentColor = picked.toArgb()
                    Settings.persistAll()
                    pickerOpen = false
                },
                onDismiss = { pickerOpen = false },
            )
        }

        if (videoBlockDialog) {
            CouiInputDialog(
                title = "视频屏蔽词",
                initial = com.lihuan.bili.data.BlockRules.rawWords(),
                placeholder = "一行一条，命中标题或 UP 名就不显示；/关键词/ 包起来按正则",
                singleLine = false,
                maxLength = 2000,
                onConfirm = { text ->
                    com.lihuan.bili.data.BlockRules.setWords(text)
                    videoBlockDialog = false
                },
                onDismiss = { videoBlockDialog = false },
            )
        }

        if (upBlockDialog) {
            UpBlockDialog(
                version = upBlockVersion,
                onDismiss = {
                    upBlockDialog = false
                    upBlockVersion += 1
                },
            )
        }

        if (blockDialog) {
            CouiInputDialog(
                title = "弹幕屏蔽词",
                initial = blockText,
                placeholder = "一行一条，命中就不显示；用 /关键词/ 包起来按正则匹配",
                singleLine = false,
                maxLength = 2000,
                onConfirm = { text ->
                    Settings.danmakuBlockWords = text
                    Prefs.put("dm_block", text)
                },
                onDismiss = { blockDialog = false },
            )
        }

        crashLog?.let { log ->
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { crashLog = null },
                title = "崩溃日志",
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { crashLog = null },
                ),
                content = {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        BasicText(log, style = AppText.normal(11.5f).copy(color = AppColors.secondary))
                    }
                },
            )
        }

        debugLog?.let { log ->
            com.itos.coui.dialog.Dialog(
                onDismissRequest = { debugLog = null },
                title = "调试日志",
                confirmAction = com.itos.coui.dialog.CouiDialogAction(
                    text = "关闭",
                    onClick = { debugLog = null },
                ),
                content = {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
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
                                            "日志已复制到剪贴板（${log.length} 字符），直接粘贴发我即可",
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
                                    debugLog = null
                                },
                            )
                            BasicText(
                                "导出分享",
                                style = AppText.normal(13f).copy(color = AppColors.accent),
                                modifier = Modifier.clickable {
                                    runCatching {
                                        val file = com.lihuan.bili.data.DebugLog.exportFile() ?: return@runCatching
                                        val uri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file,
                                        )
                                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(android.content.Intent.createChooser(intent, "导出调试日志"))
                                    }
                                },
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            BasicText(log, style = AppText.normal(11.5f).copy(color = AppColors.secondary))
                        }
                    }
                },
            )
        }

        UpdateDialog(updateNew) { updateNew = null }

        if (qualityDialog) {
            Dialog(onDismissRequest = { qualityDialog = false }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(AppColors.card)
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                ) {
                    BasicText(
                        "默认清晰度",
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "新打开的视频优先用这个清晰度，视频本身没有该档位时自动降一档",
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                    )
                    Spacer(Modifier.height(8.dp))
                    qualityOptions.forEach { (qn, label, note) ->
                        val selected = Settings.defaultQn == qn
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) AppColors.accent.copy(alpha = 0.10f)
                                    else androidx.compose.ui.graphics.Color.Transparent
                                )
                                .clickable {
                                    Settings.defaultQn = qn
                                    Prefs.put("default_qn", qn)
                                    qualityDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    label,
                                    style = AppText.normal(14f).copy(
                                        color = if (selected) AppColors.accent else AppColors.primary,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    ),
                                )
                                if (note.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    BasicText(note, style = AppText.normal(10.5f).copy(color = AppColors.secondary))
                                }
                            }
                            if (selected) BasicText("✓", style = AppText.normal(15f).copy(color = AppColors.accent))
                        }
                    }
                }
            }
        }

        if (sleepDialog) {
            Dialog(onDismissRequest = { sleepDialog = false }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(AppColors.card)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    BasicText(
                        "睡眠定时",
                        style = AppText.title(15f).copy(color = AppColors.primary, fontWeight = AppText.weight(FontWeight.SemiBold)),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "播放到时间自动暂停，退出播放页也会继续计时",
                        style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                    )
                    Spacer(Modifier.height(6.dp))
                    listOf(15, 30, 60, 90).forEach { minutes ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    SleepTimer.set(minutes)
                                    sleepDialog = false
                                }
                                .padding(horizontal = 6.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "$minutes 分钟",
                                style = AppText.normal(13.5f).copy(color = AppColors.primary),
                            )
                            Spacer(Modifier.weight(1f))
                            if (sleepAt > 0L && SleepTimer.leftSeconds() in (minutes * 60 - 30)..(minutes * 60)) {
                                BasicText("当前", style = AppText.numbers(11f).copy(color = AppColors.accent))
                            }
                        }
                    }
                    Divider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                SleepTimer.cancel()
                                sleepDialog = false
                            }
                            .padding(horizontal = 6.dp, vertical = 12.dp),
                    ) {
                        BasicText(
                            "关闭定时",
                            style = AppText.normal(13.5f).copy(color = androidx.compose.ui.graphics.Color(0xFFE55353)),
                        )
                    }
                }
            }
        }
}

/** 推荐时间范围的显示文案：0 是不限，整年半年单独说，其余按天 */
private fun recentDaysText(days: Int): String = when {
    days <= 0 -> "不限"
    days == 180 -> "半年"
    days == 365 -> "一年"
    else -> "$days 天"
}

/** 组内的小标题：主题色、弹幕显示区域这种，比 Item 轻一档 */
@Composable
private fun SettingTitle(text: String) {    BasicText(
        text,
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 8.dp),
        style = AppText.normal(12f).copy(color = AppColors.secondary),
    )
}

/** 默认清晰度档位：qn / 标题 / 说明。 */
private val qualityOptions = listOf(
    Triple(0, "自动（推荐）", "Wi-Fi 取片源最高档，移动网络最高 1080P"),
    Triple(127, "8K 超高清", "大会员可用，需要设备与片源支持，不可用时自动降级"),
    Triple(126, "杜比视界", "大会员可用，需要杜比视界设备与片源支持"),
    Triple(125, "HDR 真彩", "大会员可用，需要 HDR 屏幕与片源支持，不可用时自动降级"),
    Triple(120, "4K 超高清", "大会员可用，不可用时自动降级"),
    Triple(116, "1080P 60帧", "大会员可用，不可用时自动降级"),
    Triple(80, "1080P 高清", ""),
    Triple(64, "720P 高清", ""),
    Triple(32, "480P 清晰", ""),
    Triple(16, "360P 流畅", ""),
)

private fun qualityTitle(qn: Int): String =
    qualityOptions.firstOrNull { it.first == qn }?.second ?: "1080P 高清"

private fun readCrashLog(context: android.content.Context): String = runCatching {
    java.io.File(context.filesDir, "crash_last.txt").readText()
}.getOrNull()?.takeIf { it.isNotBlank() } ?: "没有崩溃记录：还没崩过。有的话这里会显示上次退出的堆栈。"

@Composable
private fun NavOrderEditor() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val names = mapOf(0 to "首页", 1 to "动态", 2 to "搜索", 4 to "AI剧", 5 to "抖音", 6 to "抖新")
    val base = Settings.navKeys()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(text = "底栏按钮", kind = CouiTextKind.ItemTitle)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "右边开关控制显不显示，箭头换位置；AI剧、抖音固定排在最后两颗，但至少要留一个入口",
            kind = CouiTextKind.ItemSummary,
        )
        Spacer(Modifier.height(6.dp))
        val hidden = Settings.navHiddenKeys()
        (base + listOf(4, 5, 6)).filter { Settings.navAvailable(it) }.forEachIndexed { pos, key ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "${if (key <= 2) pos + 1 else "·"}. ${names[key] ?: ""}",
                    style = AppText.normal(14f).copy(
                        color = if (key in hidden) AppColors.secondary.copy(alpha = 0.5f)
                        else AppColors.primary,
                    ),
                )
                Spacer(Modifier.weight(1f))
                if (key <= 2) {
                    val at = base.indexOf(key)
                    NavArrow(up = true, enabled = at > 0) { Settings.moveNavKey(key, -1) }
                    Spacer(Modifier.width(4.dp))
                    NavArrow(up = false, enabled = at < base.lastIndex) { Settings.moveNavKey(key, 1) }
                    Spacer(Modifier.width(8.dp))
                }
                Switch(
                    checked = key !in hidden,
                    onCheckedChange = {
                        com.lihuan.bili.ui.components.Haptics.tick()
                        if (!Settings.toggleBarKey(key)) {
                            android.widget.Toast.makeText(
                                ctx, "至少要留一个入口", android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun NavArrow(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled) {
                com.lihuan.bili.ui.components.Haptics.tick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = if (up) "↑" else "↓",
            style = AppText.normal(16f).copy(
                color = if (enabled) AppColors.accent else AppColors.secondary.copy(alpha = 0.3f),
            ),
        )
    }
}

@Composable
private fun GestureSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Item(
        title = { Text(text = title, kind = CouiTextKind.ItemTitle) },
        trailing = {
            Switch(checked = checked, onCheckedChange = onChange)
        },
    )
}

@Composable
private fun SliderSetting(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(title, style = AppText.normal(15f).copy(color = AppColors.primary))
            Spacer(Modifier.weight(1f))
            BasicText(valueText, style = AppText.numbers(13f).copy(color = AppColors.secondary))
        }
        Spacer(Modifier.height(2.dp))
        Slider(
            modifier = Modifier.fillMaxWidth(),
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = true,
            onValueChangeFinished = onFinished,
        )
    }
}

/**
 * 设置页的细滑条：4dp 轨道 + 16dp 小圆点。
 * 拖拽带阻尼（手指走 2 格，值只走 1 格），点轨道可直接跳过去；
 * 比原来那种又粗又灵的胶囊条好控，调 1% 不会一滑就飞。
 */
@Composable
private fun SlimSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    val accent = AppColors.accent
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinished)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(range, span) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    // 按下直接定位（比「必须拖」好按）
                    change(range.start + (down.position.x / width).coerceIn(0f, 1f) * span)
                    var lastX = down.position.x
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        pressed = ch.pressed
                        if (pressed) {
                            val dx = ch.position.x - lastX
                            lastX = ch.position.x
                            if (kotlin.math.abs(dx) > 0.2f) {
                                // 阻尼 0.55：手指走的距离只换算成一半多一点的值
                                val delta = dx / width * span * 0.55f
                                val next = (current + delta).coerceIn(range.start, range.endInclusive)
                                change(next)
                                ch.consume()
                            }
                        }
                    }
                    finish()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(AppColors.secondary.copy(alpha = 0.18f)),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(accent),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(16.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, accent, CircleShape),
            )
        }
    }
}

/**
 * 已拉黑的 UP：显示名字和 mid，可单个解除或一次清空。
 * 名字现拉一次 card 接口，拉不到就退化显示 mid，不影响解封。
 */
@Composable
private fun UpBlockDialog(version: Int, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var ids by remember(version) {
        mutableStateOf(com.lihuan.bili.data.FeedHide.upIds().toList())
    }
    var names by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(ids) {
        if (ids.isEmpty()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val map = HashMap<Long, String>()
        ids.take(30).forEach { mid ->
            runCatching { com.lihuan.bili.data.BiliApi.userCard(mid)?.name }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { map[mid] = it }
        }
        names = map
        loading = false
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(AppColors.card)
                .padding(vertical = 16.dp),
        ) {
            BasicText(
                "已拉黑的 UP 主",
                modifier = Modifier.padding(horizontal = 18.dp),
                style = AppText.title(15f).copy(color = AppColors.primary),
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (ids.isEmpty()) "还没有拉黑任何人" else "共 ${ids.size} 个，解除后重新出现在信息流",
                modifier = Modifier.padding(horizontal = 18.dp),
                style = AppText.normal(11.5f).copy(color = AppColors.secondary),
            )
            Spacer(Modifier.height(10.dp))
            if (ids.isNotEmpty()) {
                Column(
                    Modifier
                        .height(((ids.size.coerceAtMost(6)) * 52).dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    ids.forEach { mid ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    names[mid] ?: if (loading) "加载中…" else "UP $mid",
                                    style = AppText.normal(13f).copy(color = AppColors.primary),
                                    maxLines = 1,
                                )
                                BasicText(
                                    "mid $mid",
                                    style = AppText.numbers(10.5f).copy(color = AppColors.secondary),
                                )
                            }
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AppColors.accent.copy(alpha = 0.12f))
                                    .clickable {
                                        com.lihuan.bili.data.FeedHide.unhideUp(mid)
                                        ids = ids - mid
                                        com.lihuan.bili.ui.components.Haptics.tick()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                BasicText(
                                    "解除",
                                    style = AppText.normal(11.5f).copy(color = AppColors.accent),
                                )
                            }
                        }
                    }
                }
                if (ids.size > 1) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        BasicText(
                            "全部解除",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    ids.forEach { com.lihuan.bili.data.FeedHide.unhideUp(it) }
                                    ids = emptyList()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AppColors.accent)
                        .clickable { onDismiss() }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    BasicText("完成", style = AppText.normal(12.5f).copy(color = Color.White))
                }
            }
        }
    }
}

/**
 * 自定义主题色：上面一块「饱和度 × 明度」面板，下面一条色相。
 * 拖哪儿取哪儿，右下角实时预览，确认才落到设置里。
 */
@Composable
private fun PayOptionRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = AppText.normal(13.5f).copy(color = AppColors.primary))
    }
}

@Composable
private fun ColorPickerDialog(
    initial: Color,
    onConfirm: (Color) -> Unit,
    onDismiss: () -> Unit,
) {
    val hsv = remember(initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(if (hsv[0] < 0f) 330f else hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1].takeIf { it > 0.15f } ?: 0.75f) }
    var value by remember { mutableFloatStateOf(hsv[2].takeIf { it > 0.15f } ?: 0.95f) }
    val picked = Color.hsv(hue, sat, value)
    // 直接填色值：#RRGGBB 六个字符齐了就立刻上色（比拖面板快得多）
    var hexText by remember { mutableStateOf("#%06X".format(0xFFFFFF and picked.toArgb())) }
    LaunchedEffect(picked) {
        val digits = hexText.filter { it.isLetterOrDigit() }
        val typed = if (digits.length == 6) digits.toLongOrNull(16) else null
        if (typed == null || typed != (0xFFFFFFL and picked.toArgb().toLong())) {
            hexText = "#%06X".format(0xFFFFFF and picked.toArgb())
        }
    }

    var panelW by remember { mutableIntStateOf(1) }
    var panelH by remember { mutableIntStateOf(1) }
    var hueW by remember { mutableIntStateOf(1) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(AppColors.card)
                .padding(18.dp),
        ) {
            BasicText("自定义主题色", style = AppText.title(15f).copy(color = AppColors.primary))
            Spacer(Modifier.height(4.dp))
            BasicText(
                "拖动面板挑颜色，下方色条换色调",
                style = AppText.normal(11f).copy(color = AppColors.secondary),
            )
            Spacer(Modifier.height(12.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(168.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .onSizeChanged { panelW = it.width.coerceAtLeast(1); panelH = it.height.coerceAtLeast(1) }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            sat = (offset.x / panelW).coerceIn(0f, 1f)
                            value = (1f - offset.y / panelH).coerceIn(0f, 1f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                sat = (offset.x / panelW).coerceIn(0f, 1f)
                                value = (1f - offset.y / panelH).coerceIn(0f, 1f)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                sat = (change.position.x / panelW).coerceIn(0f, 1f)
                                value = (1f - change.position.y / panelH).coerceIn(0f, 1f)
                            },
                        )
                    }
                    .drawBehind {
                        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        val cx = sat * size.width
                        val cy = (1f - value) * size.height
                        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.5.dp.toPx()))
                        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                    },
            )

            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clip(RoundedCornerShape(50))
                    .onSizeChanged { hueW = it.width.coerceAtLeast(1) }
                    .pointerInput(Unit) {
                        detectTapGestures { offset -> hue = (offset.x / hueW * 360f).coerceIn(0f, 359f) }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset -> hue = (offset.x / hueW * 360f).coerceIn(0f, 359f) },
                            onDrag = { change, _ ->
                                change.consume()
                                hue = (change.position.x / hueW * 360f).coerceIn(0f, 359f)
                            },
                        )
                    }
                    .drawBehind {
                        drawRect(
                            Brush.horizontalGradient(
                                (0..6).map { Color.hsv(it * 60f, 1f, 1f) }
                            )
                        )
                    },
            )

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(picked)
                        .border(1.dp, Color(0x1F000000), RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    BasicText("色值 · 也可直接手输", style = AppText.normal(10.5f).copy(color = AppColors.secondary))
                    androidx.compose.foundation.text.BasicTextField(
                        value = hexText,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isLetterOrDigit() }.take(6).uppercase()
                            hexText = "#$digits"
                            val v = if (digits.length == 6) digits.toLongOrNull(16) else null
                            if (v != null) {
                                val c = Color(0xFF000000L or v)
                                val arr = FloatArray(3)
                                android.graphics.Color.colorToHSV(c.toArgb(), arr)
                                hue = arr[0]
                                sat = arr[1]
                                value = arr[2]
                            }
                        },
                        singleLine = true,
                        textStyle = AppText.numbers(13f).copy(color = AppColors.primary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                BasicText(
                    "取消",
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    style = AppText.normal(12.5f).copy(color = AppColors.secondary),
                )
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(picked)
                        .clickable { onConfirm(picked) }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    BasicText("应用", style = AppText.normal(12.5f).copy(color = Color.White))
                }
            }
        }
    }
}

/**
 * 陪看形象选择（22.77）：一排小预览，点哪个播放器底部就换成哪个；
 * 选「关掉」这一整只就不出现。预览直接复用播放器那套手绘造型，不另做素材。
 */
@Composable
private fun PetSkinSection() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
    ) {
        BasicText(
            "陪看形象",
            style = AppText.normal(14f).copy(
                color = AppColors.primary,
                fontWeight = AppText.weight(FontWeight.Medium),
            ),
        )
        Spacer(Modifier.height(3.dp))
        BasicText(
            "上面这排兼管两件事：进度条上那只用什么形象；出壳的小家伙钉死成哪一只（选「每天随机」就是每天 0 点换一只）",
            style = AppText.normal(11.5f).copy(color = AppColors.secondary),
        )
        Spacer(Modifier.height(10.dp))
        // 进度条上那只要不要出现：原来只有横排最右边那张「关掉」卡，得横着滑到底
        // 才找得到，等于没有开关。这里给一个直接能按的总开关（25 版）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "进度条上的陪看形象",
                    style = AppText.normal(13f).copy(color = AppColors.primary),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    "关掉后进度条上那只就不出现，横屏/竖屏/全屏都不画；下面那排只管它长什么样",
                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = Settings.duckBar,
                onCheckedChange = { on ->
                    Settings.duckBar = on
                    if (on && Settings.duckSkin == "none") Settings.duckSkin = "duck"
                    Prefs.put("duck_bar", Settings.duckBar)
                    Prefs.put("duck_skin", Settings.duckSkin)
                    com.lihuan.bili.ui.components.Haptics.tick()
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        // 屏幕上的蛋总开关（22.84）：跟进度条那只完全分开，谁关都不影响对方
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "屏幕上的蛋",
                    style = AppText.normal(13f).copy(color = AppColors.primary),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    "关掉就整颗都不出现（蛋和小家伙一起），进度条上那只不受影响",
                    style = AppText.normal(10.5f).copy(color = AppColors.secondary),
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = Settings.petOn, onCheckedChange = {
                Settings.petOn = it
                Prefs.put("pet_on", it)
                com.lihuan.bili.ui.components.Haptics.tick()
            })
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // 第一格是「每天随机」：一天一只，0 点换新；点下面任意一只就是钉死它
            val items = listOf(com.lihuan.bili.ui.video.PetSpec("random", "每天随机")) +
                com.lihuan.bili.ui.video.PETS
            items.forEach { spec ->
                val on = if (spec.id == "random") {
                    Settings.petRandom
                } else {
                    !Settings.petRandom && Settings.duckSkin == spec.id
                }
                Column(
                    Modifier
                        .width(60.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (spec.id == "random") {
                                Settings.petRandom = true
                                Prefs.put("pet_random", true)
                            } else {
                                Settings.petRandom = false
                                Settings.duckSkin = spec.id
                                Prefs.put("pet_random", false)
                                Prefs.put("duck_skin", spec.id)
                            }
                            com.lihuan.bili.ui.components.Haptics.tick()
                        }
                        .padding(top = 5.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (on) AppColors.accent.copy(alpha = 0.16f) else AppColors.card)
                            .then(
                                if (on) Modifier.border(1.5.dp, AppColors.accent, RoundedCornerShape(13.dp))
                                else Modifier,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.lihuan.bili.ui.video.PetPreview(
                            if (spec.id == "random") "egg" else spec.id,
                            40.dp,
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        spec.name,
                        style = AppText.normal(9.5f).copy(color = if (on) AppColors.accent else AppColors.secondary),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 在 Compose 语义树里找文字包含 needle 的最深节点（设置项标题） */
private fun findSettingNode(
    node: androidx.compose.ui.semantics.SemanticsNode?,
    needle: String,
): androidx.compose.ui.semantics.SemanticsNode? {
    if (node == null) return null
    val kids = runCatching { node.children }.getOrDefault(emptyList())
    for (c in kids) {
        findSettingNode(c, needle)?.let { return it }
    }
    val texts = runCatching {
        node.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
    }.getOrNull()
    if (texts != null && texts.any { it.text.contains(needle) }) return node
    return null
}
