package com.lihuan.bili.data

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * ★ 25.63.91：抖新「直播间」数据层 —— 改成直接读 live.douyin.com 的服务端渲染页（SSR）。
 *
 * 前两版走「隐藏页 XHR + 站点签名接口」都没通（签名链依赖页面里 webmssdk/secsdk 的运行时状态，
 * WebView 里不好复现）。这次换思路：PC 版直播的分类页
 * `https://live.douyin.com/categorynew/<type>_<partitionId>` 是**服务端渲染**的，
 * 整页 HTML 里就带着 `roomsData.data[]`：每个房间的 room.id_str / title / cover /
 * stream_url.hls_pull_url_map（带签名的 m3u8，四档）/ stats.total_user_str / owner.nickname /
 * web_rid 全都有，连 cookie 都不需要。直接 OkHttp 拉 HTML 解析，零签名、零 WebView。
 */
object DyLive {

    private const val HOST = "https://live.douyin.com"
    private const val PC_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    data class Category(
        val id: String,
        val type: Int,
        val title: String,
        val subs: List<Category> = emptyList(),
    )

    data class Quality(val key: String, val label: String, val hls: String)

    data class Room(
        val webRid: String,
        val roomId: String,
        val title: String,
        val nick: String,
        val cover: String,
        val viewers: String,
        val status: Int = 2,
        val qualities: List<Quality> = emptyList(),
        val defaultKey: String = "",
        // ★ 25.63.98：主播身份（关注按钮要用）
        val uid: String = "",
        val secUid: String = "",
    )

    data class Page(val rooms: List<Room>, val hasMore: Boolean)

    /** 网页端在线时首页的分类（2026-12 抓包，type=4 一级 / 1 二级；URL 为 /categorynew/<type>_<id>） */
    val DEFAULT_CATEGORIES: List<Category> = listOf(
        Category("101", 4, "聊天"),
        Category("102", 4, "音乐"),
        Category(
            "103", 4, "游戏",
            listOf(
                Category("1011032", 1, "三角洲行动"),
                Category("1010045", 1, "王者荣耀"),
                Category("1010032", 1, "和平精英"),
                Category("1010017", 1, "无畏契约"),
                Category("1010014", 1, "英雄联盟"),
                Category("1010042", 1, "火影忍者手游"),
                Category("1010146", 1, "QQ飞车端游"),
                Category("1010055", 1, "金铲铲之战"),
            ),
        ),
        Category("104", 4, "二次元"),
        Category("105", 4, "舞蹈"),
        Category("106", 4, "文化"),
        Category("107", 4, "生活"),
        Category("108", 4, "运动"),
    )

    @Volatile var lastNote: String = ""
        private set

    /** ★ 25.63.93：加载进度（页面加载中直接显示这一行，卡在哪一步一眼能看到） */
    @Volatile var progress: String = ""
        private set

    fun beginLoad(what: String) {
        progress = "$what：请求中…"
        DebugLog.log("LIVE", "开始加载 $what")
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(8, TimeUnit.SECONDS)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 返回 (HTML, 失败原因)；失败时原因非空 */
    private fun getHtmlDetailed(url: String): Pair<String?, String> {
        var detail = ""
        val html = runCatching {
            val b = Request.Builder()
                .url(url)
                .header("User-Agent", PC_UA)
                .header("Referer", "https://live.douyin.com/")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
            // Cookie 只带纯 ASCII 的，防止个别脏值让 OkHttp 直接抛 IllegalArgumentException
            val ck = runCatching { CookieManager.getInstance().getCookie("https://live.douyin.com/") }.getOrNull()
            if (!ck.isNullOrBlank() && ck.all { it.code in 0x20..0x7e }) b.header("Cookie", ck)
            http.newCall(b.build()).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                runCatching { TrafficMeter.addDouyinApi(bytes.size.toLong()) }
                val txt = String(bytes, Charsets.UTF_8)
                when {
                    !resp.isSuccessful -> {
                        detail = "HTTP ${resp.code} 长${txt.length}"
                        null
                    }
                    txt.length < 3000 -> {
                        detail = "页面太短 ${txt.length} 字"
                        null
                    }
                    else -> txt
                }
            }
        }.getOrElse {
            detail = "${it.javaClass.simpleName}:${it.message.orEmpty().take(48)}"
            null
        }
        if (html == null && detail.isBlank()) detail = "空响应"
        return html to detail
    }

    // ── WebView 兜底：用隐藏页照常打开同一个 SSR 地址，把渲染后的 DOM 读回来 ──

    @Volatile private var web: WebView? = null
    private var webCb: ((String?) -> Unit)? = null
    private var webMarker: String = ""
    private var webTries: Int = 0
    @Volatile private var webDiag: String = ""
    private val webHandler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    fun shared(ctx: Context): WebView {
        web?.let { return it }
        val w = WebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = PC_UA
            useWideViewPort = true
            loadWithOverviewMode = true
            blockNetworkImage = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                // 只省流量：图片/字体/媒体一律不给；主文档、JS、CSS、接口照常放行
                val u = request?.url?.toString().orEmpty().lowercase()
                val dest = request?.requestHeaders?.entries
                    ?.firstOrNull { it.key.equals("sec-fetch-dest", true) }?.value?.lowercase().orEmpty()
                if (dest == "image" || dest == "font" || dest == "media" ||
                    Regex("\\.(jpe?g|png|gif|webp|avif|ico|svg|mp4|flv|m3u8|ts)(\\?.*)?$").containsMatchIn(u)
                ) return emptyResp()
                return null
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: android.webkit.WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    webDiag = "主文档错误 ${error?.errorCode}:${error?.description?.take(30)}"
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (request?.isForMainFrame == true) {
                    webDiag = "主文档 HTTP ${errorResponse?.statusCode}"
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                webDiag = "已载入(${url.orEmpty().take(46)})"
                webTries = 0
                pollHtml(view)
            }
        }
        web = w
        return w
    }

    private fun emptyResp(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun pollHtml(view: WebView?) {
        val v = view ?: return
        val cb = webCb ?: return
        var done = false
        runCatching {
            v.evaluateJavascript(
                "(function(){try{return document.documentElement.outerHTML||'';}catch(e){return '';}})()",
            ) { raw ->
                if (done || webCb !== cb) return@evaluateJavascript
                val html = runCatching { DouyinSign.unquote(raw.orEmpty()) }.getOrDefault("")
                if (html.isNotBlank() && (webMarker.isBlank() || html.contains(webMarker))) {
                    done = true
                    finishWeb(html)
                } else if (webTries < 10) {
                    webTries++
                    webDiag = "DOM ${html.length} 字，无 ${webMarker}（重试 $webTries）"
                    webHandler.postDelayed({ if (webCb === cb) pollHtml(v) }, 500L)
                } else {
                    done = true
                    webDiag = "DOM ${html.length} 字，始终没有 ${webMarker}"
                    finishWeb(html.ifBlank { null })
                }
            }
        }.onFailure { finishWeb(null) }
    }

    private fun finishWeb(html: String?) {
        val cb = webCb ?: return
        webCb = null
        runCatching { cb(html) }
    }

    fun detach(w: WebView) {
        if (web === w) {
            web = null
            finishWeb(null)
        }
        runCatching { w.stopLoading() }
        runCatching { w.loadUrl("about:blank") }
        runCatching { w.destroy() }
    }

    private suspend fun webHtml(ctx: Context, url: String, marker: String, waitMs: Long = 15_000L): String? =
        withTimeoutOrNull(waitMs) {
            suspendCancellableCoroutine<String?> { cont ->
                webHandler.post {
                    val w = shared(ctx)
                    webMarker = marker
                    webTries = 0
                    webDiag = "已发起 loadUrl"
                    webCb = { html -> if (cont.isActive) cont.resume(html) }
                    runCatching { w.loadUrl(url) }.onFailure {
                        webDiag = "loadUrl 异常 ${it.message.orEmpty().take(30)}"
                        finishWeb(null)
                    }
                }
            }
        }

    private data class FetchOut(val via: String, val html: String?, val detail: String)

    /**
     * ★ 25.63.93：两条路同时跑，谁先拿到含 marker 的整页 HTML 就用谁。
     * 以前是串行：直连失败/卡住要等满超时才轮到隐藏页，页面就长时间干转圈。
     */
    private suspend fun fetchSsr(ctx: Context, url: String, marker: String): FetchOut {
        progress = "直连 + 隐藏页 同时请求…"
        val ch = Channel<FetchOut>(Channel.UNLIMITED)
        val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        bg.launch {
            val (h, d) = getHtmlDetailed(url)
            val dd = if (h != null && !h.contains(marker)) "页面 ${h.length} 字但无 $marker" else d
            runCatching { ch.trySend(FetchOut("直连", h, dd)) }
            progress = if (h != null && h.contains(marker)) "直连成功 ${h.length} 字" else "直连失败：$dd"
        }
        val fg = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        fg.launch {
            val h = runCatching { webHtml(ctx, url, marker) }.getOrNull()
            val d = webDiag
            runCatching { ch.trySend(FetchOut("隐藏页", h, d)) }
            progress = if (h != null && h.contains(marker)) "隐藏页成功 ${h.length} 字" else "隐藏页失败：$d"
        }
        val fails = ArrayList<String>()
        var winner: FetchOut? = null
        var got = 0
        while (winner == null && got < 2) {
            val r = ch.receiveCatching().getOrNull() ?: break
            got++
            if (r.html != null && r.html.contains(marker)) {
                winner = r
            } else {
                fails.add("${r.via}:${r.detail.ifBlank { "未命中" }}")
            }
        }
        bg.cancel()
        fg.cancel()
        if (winner != null) {
            progress = "[${winner.via}] ${winner.html!!.length} 字"
            DebugLog.log("LIVE", "取数成功 通道=${winner.via} 长度=${winner.html!!.length} 另一路=$fails")
            return FetchOut(winner.via, winner.html, "")
        }
        val d = fails.joinToString("；").ifBlank { "超时" }
        progress = d
        DebugLog.log("LIVE", "取数失败 $d")
        return FetchOut("", null, d)
    }

    /** 逐字符找匹配的右括号（跳过多层转义引号） */
    private fun matchBracket(s: String, openIdx: Int): Int {
        val open = s[openIdx]
        val close = if (open == '{') '}' else ']'
        var depth = 0
        var inStr = false
        var i = openIdx
        while (i < s.length) {
            val c = s[i]
            if (c == '\\') {
                val n = s.getOrNull(i + 1)
                if (n == '"') inStr = !inStr
                i += 2
                continue
            }
            if (!inStr) {
                if (c == open) depth++
                else if (c == close) {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    /** 把 SSR 里被转义了一层（\"）的 JSON 片段还原成可解析文本 */
    private fun unescape(s: String): String {
        var t = s.replace("\\\"", "\"")
        t = t.replace("\\\\", "\\")
        return t
    }

    /** 找 `\"roomsData\":{...}` 并把里面的 data[] 解析成房间列表 */
    private fun parseRoomsFromHtml(html: String): List<Room> {
        val idx = html.indexOf("roomsData")
        if (idx < 0) return emptyList()
        val brace = html.indexOf('{', idx)
        if (brace < 0) return emptyList()
        val end = matchBracket(html, brace)
        if (end < 0) return emptyList()
        val obj = JSONObject(unescape(html.substring(brace, end + 1)))
        val arr = obj.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Room>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            parseRoom(o)?.let { out.add(it) }
        }
        return out
    }

    private fun parseRoom(o: JSONObject): Room? {
        val room = o.optJSONObject("room") ?: return null
        val owner = room.optJSONObject("owner") ?: JSONObject()
        val id = room.optString("id_str")
        val webRid = o.optString("web_rid").ifBlank { owner.optString("web_rid") }.ifBlank { id }
        if (webRid.isBlank()) return null
        val stats = room.optJSONObject("stats") ?: JSONObject()
        val rvs = room.optJSONObject("room_view_stats")
        val viewers = rvs?.optString("display_short").orEmpty()
            .ifBlank { stats.optString("user_count_str") }
            .ifBlank { stats.optString("total_user_str") }
        val title = room.optString("title").ifBlank { owner.optString("nickname") }
        val cover = firstUrl(room.optJSONObject("cover"))
            .ifBlank { o.optString("cover") }
            .ifBlank { firstUrl(owner.optJSONObject("avatar_thumb")) }
        val su = room.optJSONObject("stream_url")
        val qualities = qualitiesOf(su)
        val def = su?.optString("default_resolution").orEmpty().ifBlank { "HD1" }.lowercase()
        return Room(
            webRid = webRid,
            roomId = id,
            title = title,
            nick = owner.optString("nickname"),
            cover = cover,
            viewers = viewers,
            status = room.optInt("status", 2),
            qualities = qualities,
            defaultKey = def,
            uid = owner.optString("id_str"),
            secUid = owner.optString("sec_uid"),
        )
    }

    private fun firstUrl(o: JSONObject?): String {
        if (o == null) return ""
        val arr = o.optJSONArray("url_list") ?: return o.optString("url", "")
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) return s
        }
        return ""
    }

    private fun qualityLabel(key: String): String = when (key.uppercase()) {
        "ORIGIN", "ORIGION", "ORIGIN1" -> "原画"
        "UHD", "FULL_HD1", "BLUE" -> "蓝光"
        "FULL_HD", "HD1", "HD" -> "超清"
        "SD2" -> "高清"
        "SD1", "SD", "LD" -> "标清"
        else -> key
    }

    private fun qualityRank(key: String): Int = when (key.uppercase()) {
        "ORIGIN", "ORIGION", "ORIGIN1" -> 0
        "UHD", "FULL_HD1", "BLUE" -> 1
        "FULL_HD", "HD1", "HD" -> 2
        "SD2" -> 3
        "SD1", "SD", "LD" -> 4
        else -> 9
    }

    /** 从 stream_url 对象里拿 HLS 各档（hls_pull_url_map，或 stream_data 里的 .main.hls） */
    private fun qualitiesOf(su: JSONObject?): List<Quality> {
        if (su == null) return emptyList()
        val m = LinkedHashMap<String, Quality>()
        fun put(key: String, hls: String) {
            var h = hls.trim()
            if (h.isEmpty() || m.containsKey(key.lowercase())) return
            if (!h.contains(".m3u8")) return
            // ★ 网页端给的拉流地址是 http://（明文会被系统拦成 CLEARTEXT_NOT_PERMITTED），
            // 实测同一条地址换成 https 也是 200 且 m3u8 内容一致（分片是相对路径，自动走 https）
            if (h.startsWith("http://")) h = "https://" + h.substring(7)
            else if (h.startsWith("//")) h = "https:" + h
            val k = key.lowercase()
            m[k] = Quality(k, qualityLabel(key), h)
        }
        su.optJSONObject("hls_pull_url_map")?.let { map ->
            for (k in map.keys()) put(k, map.optString(k))
        }
        // 兜底：live_core_sdk_data.pull_data.stream_data（字符串 JSON）里的 data.<档位>.main.hls
        val sdRaw = su.optJSONObject("live_core_sdk_data")
            ?.optJSONObject("pull_data")?.optString("stream_data").orEmpty()
        if (m.isEmpty() && sdRaw.startsWith("{")) {
            runCatching {
                val d = JSONObject(sdRaw).optJSONObject("data") ?: JSONObject()
                for (k in d.keys()) {
                    val main = d.optJSONObject(k)?.optJSONObject("main") ?: continue
                    put(k, main.optString("hls"))
                }
            }
        }
        if (m.isEmpty()) su.optString("hls_pull_url").takeIf { it.isNotBlank() }?.let { put("HD1", it) }
        return m.values.sortedBy { qualityRank(it.key) }
    }

    // ── 对外的两个入口 ─────────────────────────────────────────────────────────

    suspend fun rooms(ctx: Context, cat: Category): Page? {
        val url = "$HOST/categorynew/${cat.type}_${cat.id}"
        lastNote = ""
        apiOffset.clear()
        val f = fetchSsr(ctx, url, "roomsData")
        val html = f.html
        val via = f.via
        if (html == null) {
            lastNote = "取数失败（${f.detail}）"
            DebugLog.log("LIVE", "分类 ${cat.title} $lastNote")
            return null
        }
        val rooms = runCatching { parseRoomsFromHtml(html) }.getOrElse {
            lastNote = "直播分类页解析失败：${it.message}（$via）"
            DebugLog.log("LIVE", lastNote)
            return null
        }
        if (rooms.isEmpty()) {
            lastNote = "这个分类 SSR 里没有房间（页长 ${html.length}，$via）"
            DebugLog.log("LIVE", lastNote)
        } else {
            DebugLog.log("LIVE", "分类 ${cat.title}(${cat.type}_${cat.id}) 取到 ${rooms.size} 间[$via] 首个=${rooms[0].webRid}/${rooms[0].title.take(20)} 档=${rooms[0].qualities.map { it.label }}")
        }
        return Page(rooms, rooms.size >= 10)
    }

    // ── 翻页（★ 25.63.95）：SSR 只给第一页 15 间；后面的页要走网页自己的签名 XHR ──
    // 做法：让隐藏取数页停在分类页上，钩住 XHR/fetch 里 /webcast/web/partition/detail/room 的响应，
    // 再把页面滚到底触发它自己加载下一页，把钩到的数据读回来。不用自己算 a_bogus。

    private const val LIST_HOOK_JS = """
(function(){
 if(window.__dyListHooked) return; window.__dyListHooked=1; window.__dyPages=[]; window.__dyStat={req:0,resp:0,ok:0,err:''};
 function u1(x){
  try{ if(!x) return ''; if(typeof x==='string') return x; var l=x.url_list||x.url; if(l&&l.length) return l[0]||''; return ''; }catch(e){ return ''; }
 }
 function map1(o){
  try{
   if(!o) return null;
   var r=o.room||{}; var ow=r.owner||{};
   var w=o.web_rid||ow.web_rid||r.id_str||''; if(!w) return null;
   var rvs=r.room_view_stats||{}; var st=r.stats||{};
   var v=rvs.display_short||st.user_count_str||st.total_user_str||'';
   var su=r.stream_url||{}; var hs=[];
   try{ var m=su.hls_pull_url_map||{}; for(var k in m){ if(m[k]) hs.push([k,m[k]]); } }catch(e){}
   if(!hs.length){ try{ var sd=su.live_core_sdk_data.pull_data.stream_data; if(sd){ var d=JSON.parse(sd).data||{}; for(var k2 in d){ var h=d[k2]&&d[k2].main&&d[k2].main.hls; if(h) hs.push([k2,h]); } } }catch(e){} }
   if(!hs.length){ try{ if(su.hls_pull_url) hs.push(['HD1',su.hls_pull_url]); }catch(e){} }
   return {w:String(w),i:String(r.id_str||''),t:String(r.title||ow.nickname||''),n:String(ow.nickname||''),c:(u1(r.cover)||u1(o.cover)||u1(ow.avatar_thumb)),v:String(v),d:String(su.default_resolution||'HD1'),s:(typeof r.status==='number'?r.status:2),h:hs};
  }catch(e){ return null; }
 }
 function cap(url,text){
  try{
   if(!url) return; var low=String(url).toLowerCase();
   if(low.indexOf('partition/detail/room')<0) return;
   window.__dyStat.resp++; window.__dyStat.last=low.slice(0,90);
   var j=JSON.parse(text); var d=j&&j.data; if(!d||!d.data||!d.data.length){ window.__dyStat.err='nodata'; return; }
   var arr=[]; for(var i=0;i<d.data.length;i++){ var x=map1(d.data[i]); if(x) arr.push(x); }
   if(arr.length){ window.__dyPages.push({o:d.offset||0,n:d.count||arr.length,d:arr}); window.__dyStat.ok++; }
   else window.__dyStat.err='map0';
  }catch(e){ window.__dyStat.err='parse:'+String(e).slice(0,40); }
 }
 var X=XMLHttpRequest.prototype, oOpen=X.open, oSend=X.send;
 X.open=function(m,u){ this.__u=u; return oOpen.apply(this,arguments); };
 X.send=function(){
  var self=this;
  try{ if(String(this.__u||'').toLowerCase().indexOf('partition/detail/room')>=0 && window.__dyStat) window.__dyStat.req++; }catch(e){}
  this.addEventListener('load', function(){
   try{ if(!self.responseType||self.responseType==='text'){ cap(String(self.__u||''), self.responseText); } else if(self.responseType==='json'){ cap(String(self.__u||''), JSON.stringify(self.response)); } }catch(e){}
  });
  return oSend.apply(this,arguments);
 };
 if(window.fetch){ var of=window.fetch; window.fetch=function(u,opt){
  var url=typeof u==='string'?u:(u&&u.url)||'';
  try{ if(String(url).toLowerCase().indexOf('partition/detail/room')>=0 && window.__dyStat) window.__dyStat.req++; }catch(e){}
  return of.apply(this,arguments).then(function(resp){
   try{ resp.clone().text().then(function(t){ cap(url,t); }); }catch(e){}
   return resp;
  });
 }; }
})()
"""

    private const val LIST_DRAIN_JS =
        "(function(){try{var a=window.__dyPages||[];window.__dyPages=[];return JSON.stringify(a);}catch(e){return '[]';}})()"

    private const val LIST_SCROLL_JS = """
(function(){try{
 var els=[document.scrollingElement,document.documentElement,document.body];
 var all=document.querySelectorAll('*');
 for(var i=0;i<all.length;i++){ var e=all[i]; if(e.scrollHeight>e.clientHeight+60 && e.clientHeight>150) els.push(e); }
 for(var j=0;j<els.length;j++){ var x=els[j]; if(x){ try{ x.scrollTop=x.scrollHeight; }catch(e){} } }
 try{ window.scrollTo(0, document.documentElement.scrollHeight); }catch(e){}
 for(var k=0;k<els.length;k++){ try{ els[k].dispatchEvent(new Event('scroll')); }catch(e){} }
 try{ window.dispatchEvent(new Event('scroll')); }catch(e){}
 return els.length;
}catch(e){ return 0; }})()
"""

    private suspend fun evalJs(w: WebView, js: String): String = suspendCancellableCoroutine { cont ->
        runCatching { w.evaluateJavascript(js) { raw -> if (cont.isActive) cont.resume(raw.orEmpty()) } }
            .onFailure { if (cont.isActive) cont.resume("") }
    }

    private fun parseCompactRoom(o: JSONObject): Room? {
        val w = o.optString("w")
        if (w.isBlank()) return null
        val quals = ArrayList<Quality>()
        val hs = o.optJSONArray("h")
        if (hs != null) {
            for (i in 0 until hs.length()) {
                val p = hs.optJSONArray(i) ?: continue
                val key = p.optString(0)
                var hls = p.optString(1).trim()
                if (key.isBlank() || !hls.contains(".m3u8")) continue
                if (hls.startsWith("http://")) hls = "https://" + hls.substring(7)
                else if (hls.startsWith("//")) hls = "https:" + hls
                val k = key.lowercase()
                if (quals.none { it.key == k }) quals.add(Quality(k, qualityLabel(key), hls))
            }
        }
        val nick = o.optString("n")
        return Room(
            webRid = w,
            roomId = o.optString("i"),
            title = o.optString("t").ifBlank { nick },
            nick = nick,
            cover = o.optString("c"),
            viewers = o.optString("v"),
            status = o.optInt("s", 2),
            qualities = quals.sortedBy { qualityRank(it.key) },
            defaultKey = o.optString("d").ifBlank { "HD1" }.lowercase(),
            uid = o.optString("u"),
            secUid = o.optString("su"),
        )
    }

    /**
     * ★ 25.63.95 翻页：让隐藏页停在当前分类页上滚到底，钩它自己发出的下一页接口。
     * 返回 null 表示这次没拿到更多（lastNote 写原因）。
     */
// ★ 25.63.96：翻页改为在隐藏页里用本地 abogus 签名直接请求分页接口。
    // 之前靠隐藏页自己滚动 + 钩页面自己的 XHR，真机上隐藏页被裁成 1dp、alpha=0，渲染/IO 被冻结，永远等不到下一页。
    // Edge 实测：DYSign.abogus 对 live.douyin.com 的 /webcast/web/partition/detail/room/v2 有效，
    // 参数按标准模板合成（可不带 msToken），offset=15/30/45… 都能稳定返回 15 间。
    private val apiOffset = HashMap<String, Int>()

    @Volatile
    private var signJsCache: String? = null

    private suspend fun liveDocState(w: WebView): String = runCatching {
        DouyinSign.unquote(
            evalJs(w, "(function(){try{return location.origin+'|'+document.readyState+'|'+location.pathname;}catch(e){return 'ERR';}})()"),
        )
    }.getOrDefault("")

    private suspend fun ensureLivePage(w: WebView, fallbackPath: String): Boolean {
        val st0 = liveDocState(w)
        if (st0.startsWith("https://live.douyin.com|") && !st0.contains("|loading|")) return true
        runCatching { w.loadUrl("$HOST$fallbackPath") }
        val t0 = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - t0 < 12_000L) {
            val st = liveDocState(w)
            if (st.startsWith("https://live.douyin.com|") && !st.contains("|loading|")) return true
            kotlinx.coroutines.delay(400)
        }
        return false
    }

    private suspend fun ensureSignJs(ctx: Context, w: WebView): Boolean {
        val has = runCatching {
            DouyinSign.unquote(evalJs(w, "(function(){try{return typeof DYSign==='undefined'?'0':'1';}catch(e){return '0';}})()"))
        }.getOrDefault("0")
        if (has.contains("1")) return true
        val js = signJsCache ?: runCatching {
            ctx.applicationContext.assets.open("douyin_sign.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()?.also { signJsCache = it } ?: return false
        val r = runCatching { evalJs(w, js + ";(function(){return typeof DYSign==='undefined'?'0':'1';})()") }.getOrDefault("0")
        return r.contains("1")
    }

    private fun apiFetchJs(cat: Category, offset: Int): String = """
(function(){
 window.__dyApiRes='';
 try{
  (async function(){
   try{
    var id=${cat.id}, ty=${cat.type}, off=$offset;
    if(typeof DYSign==='undefined'){ return JSON.stringify({err:'nosign'}); }
    var q='aid=6383&app_name=douyin_web&live_id=1&device_platform=web&language=zh-CN&cookie_enabled=true'+
     '&screen_width=1280&screen_height=760&browser_language=zh-CN&browser_platform=Win32'+
     '&browser_name=Chrome&browser_version=130.0.0.0&os_name=Windows&os_version=10'+
     '&count=15&offset='+off+'&partition='+id+'&partition_type='+ty+'&req_from=2';
    var sg=DYSign.abogus(q,'');
    var full='https://live.douyin.com/webcast/web/partition/detail/room/v2?'+q+'&a_bogus='+encodeURIComponent(sg);
    var r=await fetch(full,{credentials:'include'});
    var tx=await r.text();
    var j=null; try{ j=JSON.parse(tx); }catch(e){ return JSON.stringify({err:'json '+r.status}); }
    var d=j&&j.data; if(!d||!d.data) return JSON.stringify({st:r.status,err:'nodata',code:j?j.status_code:-1});
    function u1(x){ try{ if(!x) return ''; if(typeof x==='string') return x; var l=x.url_list||x.url; if(l&&l.length) return l[0]||''; return ''; }catch(e){ return ''; } }
    var arr=[];
    for(var i=0;i<d.data.length;i++){
     try{
      var o=d.data[i]||{}; var rm=o.room||{}; var ow=rm.owner||{};
      var wr=String(o.web_rid||ow.web_rid||rm.id_str||''); if(!wr) continue;
      var rvs=rm.room_view_stats||{}; var stt=rm.stats||{};
      var vv=rvs.display_short||stt.user_count_str||stt.total_user_str||'';
      var su=rm.stream_url||{}; var hs=[];
      try{ var m=su.hls_pull_url_map||{}; for(var k in m){ if(m[k]) hs.push([k,m[k]]); } }catch(e){}
      if(!hs.length){ try{ var sd=su.live_core_sdk_data.pull_data.stream_data; if(sd){ var dd=JSON.parse(sd).data||{}; for(var k2 in dd){ var h=dd[k2]&&dd[k2].main&&dd[k2].main.hls; if(h) hs.push([k2,h]); } } }catch(e){} }
      if(!hs.length){ try{ if(su.hls_pull_url) hs.push(['HD1',su.hls_pull_url]); }catch(e){} }
      arr.push({w:wr,i:String(rm.id_str||''),t:String(rm.title||ow.nickname||''),n:String(ow.nickname||''),c:(u1(rm.cover)||u1(o.cover)||u1(ow.avatar_thumb)),v:String(vv),d:String(su.default_resolution||'HD1'),s:(typeof rm.status==='number'?rm.status:2),h:hs,u:String(ow.id_str||''),su:String(ow.sec_uid||'')});
     }catch(e){}
    }
    var nx=(typeof d.offset==='number'&&d.offset>0)?d.offset:(off+15);
    return JSON.stringify({ok:1,st:r.status,next:nx,cnt:arr.length,rooms:arr});
   }catch(e){ return JSON.stringify({err:String(e).slice(0,60)}); }
  })().then(function(x){ window.__dyApiRes=String(x); }, function(e){ window.__dyApiRes=JSON.stringify({err:'p:'+String(e).slice(0,50)}); });
 }catch(e){ window.__dyApiRes=JSON.stringify({err:'s:'+String(e).slice(0,50)}); }
 return '1';
})()
"""

    suspend fun loadMore(ctx: Context, cat: Category, round: Int): Page? = withContext(Dispatchers.Main) {
        lastNote = ""
        val path = "/categorynew/${cat.type}_${cat.id}"
        val w = runCatching { shared(ctx) }.getOrNull()
        if (w == null) {
            lastNote = "翻页页不可用"
            return@withContext null
        }
        val key = "${cat.type}_${cat.id}"
        val offset = apiOffset[key] ?: 15
        // 1) 隐藏页得在 live.douyin.com 源上（带登录 cookie），否则 fetch 会被跨域/无 cookie 拦掉
        if (!ensureLivePage(w, path)) {
            lastNote = "翻页页没就绪(url=${runCatching { w.url }.getOrNull()})"
            DebugLog.log("LIVE", "分类 ${cat.title}$lastNote")
            return@withContext null
        }
        // 2) 注入本地 abogus 签名脚本（幂等）
        if (!ensureSignJs(ctx, w)) {
            lastNote = "签名脚本注入失败"
            DebugLog.log("LIVE", "分类 ${cat.title}$lastNote")
            return@withContext null
        }
        // 3) 在页面里签名并请求分页接口，轮询取回结果
        runCatching { evalJs(w, apiFetchJs(cat, offset)) }
        var raw = ""
        val t0 = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - t0 < 15_000L) {
            kotlinx.coroutines.delay(300)
            val r = runCatching { evalJs(w, "(function(){try{return String(window.__dyApiRes||'');}catch(e){return '';}})()") }.getOrDefault("")
            val s = runCatching { DouyinSign.unquote(r) }.getOrDefault("").trim()
            if (s.isNotEmpty()) {
                raw = s
                break
            }
        }
        if (raw.isBlank()) {
            lastNote = "翻页请求超时(offset=$offset)"
            DebugLog.log("LIVE", "分类 ${cat.title}$lastNote")
            return@withContext null
        }
        val j = runCatching { JSONObject(raw) }.getOrNull()
        if (j == null) {
            lastNote = "翻页返回无法解析(${raw.take(60)})"
            DebugLog.log("LIVE", "分类 ${cat.title}$lastNote")
            return@withContext null
        }
        if (j.optInt("ok", 0) != 1) {
            lastNote = "翻页失败(offset=$offset ${j.optString("err")} ${j.optInt("code", 0)})".trim()
            DebugLog.log("LIVE", "分类 ${cat.title}$lastNote")
            return@withContext null
        }
        val next = j.optInt("next", offset + 15)
        apiOffset[key] = next
        val arr = j.optJSONArray("rooms") ?: org.json.JSONArray()
        val uniq = LinkedHashMap<String, Room>()
        for (i in 0 until arr.length()) {
            val ro = arr.optJSONObject(i) ?: continue
            val rm = parseCompactRoom(ro) ?: continue
            if (!uniq.containsKey(rm.webRid)) uniq[rm.webRid] = rm
        }
        val list = uniq.values.toList()
        DebugLog.log("LIVE", "分类 ${cat.title} offset=$offset 翻页 +${list.size} 间 → next=$next")
        if (list.isEmpty()) {
            lastNote = "没有更多直播了"
            return@withContext Page(emptyList(), false)
        }
        Page(list, list.size >= 10 && next > offset)
    }

    /**
     * 进房：列表里自带的流地址直接能用；万一某间没有 hls（或过期了），再抓一次房间页
     * `https://live.douyin.com/<web_rid>`（同样是 SSR，里面也有 hls_pull_url_map）刷新。
     */
    suspend fun resolve(ctx: Context, room: Room): Room {
        if (room.qualities.isNotEmpty()) return room
        lastNote = ""
        val url = "$HOST/${room.webRid}"
        val f = fetchSsr(ctx, url, "stream_url")
        val html = f.html ?: run {
            lastNote = "刷新流地址失败（${f.detail}）"
            DebugLog.log("LIVE", "刷新房间 ${room.webRid} 失败：${f.detail}")
            return room
        }
        val qs = runCatching { parseQualitiesFromRoomHtml(html) }.getOrNull().orEmpty()
        DebugLog.log("LIVE", "刷新房间 ${room.webRid}[${f.via}] 档=${qs.map { it.label }}")
        if (qs.isEmpty()) return room
        return room.copy(qualities = qs)
    }

    private fun parseQualitiesFromRoomHtml(html: String): List<Quality> {
        val idx = html.indexOf("stream_url")
        if (idx < 0) return emptyList()
        val brace = html.indexOf('{', idx)
        if (brace < 0) return emptyList()
        val end = matchBracket(html, brace)
        if (end < 0) return emptyList()
        val su = JSONObject(unescape(html.substring(brace, end + 1)))
        return qualitiesOf(su)
    }

    // ── 弹幕：隐藏页打开房间页，钩住聊天 DOM 把文字捞回来 ──────────────────────

    // ★ 25.63.96：PC 直播间聊天区是 DOM 列表（.webcast-chatroom___item / ___nickname），
    // 以前靠 MutationObserver 只看「新增节点的文字」，还硬要求带冒号，结果真实聊天（昵称和内容分两个 span、
    // 没有冒号）全被丢掉。现在改成每轮扫描列表里的消息项，按「昵称：正文」拼好，按已见去重。
    private const val DM_HOOK_JS = """
(function(){
 if(window.__dyDmHooked) return; window.__dyDmHooked=1;
 var bad=/^(关注|已关注|分享|礼物|更多|榜单|粉丝团|粉丝团点亮|直播回放|说点什么|说点什么\.\.\.|发送|登录|下载|下载客户端|客户端|全部|聊天|观众|在线|在线观众|主播|公告|热榜|小时榜|人气榜|更多直播|展开|收起|举报|屏蔽|清屏|连麦|设置|倍速|超清|高清|标清|原画|蓝光|流畅|进入直播间|关注主播|\+关注|送礼|点赞|点亮|看过|新粉|粉丝|欢迎|来了|进入|取消了关注|关注了主播|来了)$/;
 function ok(t){
  if(!t) return false; t=t.replace(/\s+/g,' ').trim();
  if(t.length<2||t.length>120) return false;
  if(bad.test(t)) return false;
  if(/[{}]/.test(t) || /;\s*$/.test(t)) return false;
  if(/(font-family|font-size|font-weight|line-height|letter-spacing|text-overflow|white-space|word-break|pointer-events|user-select|box-sizing|background|border|display\s*:|position\s*:|opacity|z-index|padding|margin|transform|transition|animation|@media|@font-face|url\(|var\(--|-webkit-|rgba?\(|px\b)/i.test(t)) return false;
  if(/^(需先登录|需先|登录后|说点什么|在线观众|[0-9]+$)/.test(t)) return false;
  return true;
 }
 window.__dyDmSeen=window.__dyDmSeen||[];
 function clean(t){ return (t||'').replace(/\s+/g,' ').trim(); }
 function nickOf(it){
  try{
   var ns=it.querySelectorAll('.webcast-chatroom___nickname,.webcast-chatroom__nickname');
   for(var i=0;i<ns.length;i++){
    var c=ns[i].cloneNode(true);
    var rm=c.querySelectorAll('.webcast-chatroom___badge,.webcast-chatroom___badge-item,.webcast-chatroom___fans_club_name,.webcast-chatroom___fans_club_name_wrap,.webcast-chatroom___ponit-nine-badge,.webcast-chatroom___pref-blue,.webcast-chatroom___emoji-icon,.webcast-chatroom___gift-icon,.webcast-chatroom___gift-count,img');
    for(var k=0;k<rm.length;k++){ if(rm[k].parentNode) rm[k].parentNode.removeChild(rm[k]); }
    var t=clean(c.textContent).replace(/[：:]\s*$/,'').trim();
    if(t) return t.slice(0,40);
   }
  }catch(e){}
  return '';
 }
 function bodyOf(it){
  try{
   var dv=it.querySelector('.webcast-chatroom___display-text');
   if(dv){
    var c0=dv.cloneNode(true);
    var r0=c0.querySelectorAll('.webcast-chatroom___nickname,.webcast-chatroom__nickname,.webcast-chatroom___badge,.webcast-chatroom___fans_club_name,.webcast-chatroom___pref-blue,.webcast-chatroom___gift-icon,.webcast-chatroom___gift-count');
    for(var k0=0;k0<r0.length;k0++){ if(r0[k0].parentNode) r0[k0].parentNode.removeChild(r0[k0]); }
    var t0=clean(c0.textContent);
    if(t0) return t0;
   }
  }catch(e){}
  try{
   var ce=it.querySelector('.webcast-chatroom__content');
   if(ce){ var t1=clean(ce.textContent); if(t1) return t1; }
  }catch(e){}
  try{
   var c=it.cloneNode(true);
   var rm=c.querySelectorAll('.webcast-chatroom___nickname,.webcast-chatroom__nickname,.webcast-chatroom___badge,.webcast-chatroom___fans_club_name,.webcast-chatroom___fans_club_name_wrap,.webcast-chatroom___ponit-nine-badge,.webcast-chatroom___pref-blue,.webcast-chatroom___emoji-icon,.webcast-chatroom___gift-icon,.webcast-chatroom___gift-count,img[alt]');
   for(var k=0;k<rm.length;k++){ if(rm[k].parentNode) rm[k].parentNode.removeChild(rm[k]); }
   var t2=clean(c.textContent);
   if(t2) return t2;
  }catch(e){}
  return '';
 }
 window.__dyScan=function(){
  try{
   var out=[]; var seen=window.__dyDmSeen;
   var items=document.querySelectorAll('.webcast-chatroom___item');
   for(var i=0;i<items.length;i++){
    var it=items[i];
    var txt=clean(it.innerText||it.textContent||'');
    if(!txt) continue;
    var nick=nickOf(it);
    var body=bodyOf(it);
    if(!nick && body && txt.length>body.length && txt.slice(-body.length)===body){
     var cand=txt.slice(0,txt.length-body.length).replace(/[：:]\s*$/,'').trim();
     if(cand.length>0&&cand.length<=28&&!/^(说点什么|在线观众|直播互动|全部)$/.test(cand)) nick=cand;
    }
    if(!body && nick){ body=txt.indexOf(nick)>=0? txt.replace(nick,'').trim():''; }
    if(body.length>140) body=body.slice(0,140);
    if(!nick && !body) continue;
    var parts = nick && body ? (nick+'\u0002'+body) : (nick ? nick : body);
    var chk = nick && body ? (nick+' '+body) : parts;
    if(!ok(chk)) continue;
    if(seen.indexOf(parts)>=0) continue;
    seen.push(parts); out.push(parts);
   }
   if(seen.length>240) seen=seen.slice(seen.length-240);
   window.__dyDmSeen=seen;
   return out.join('\u0001');
  }catch(e){ return ''; }
 };
 window.__dyDiag=function(){
  try{
   var n=document.querySelectorAll('.webcast-chatroom___item').length;
   var t=(document.body&&document.body.innerText)||'';
   return [n, t.indexOf('需先')>=0?'needlogin':'', document.querySelector('.webcast-chatroom___list')?'list':'nolist', t.length].join('|');
  }catch(e){ return 'ERR'; }
 };
 setInterval(function(){
  try{ var vs=document.querySelectorAll('video'); for(var i=0;i<vs.length;i++){ try{ vs[i].muted=true; if(!vs[i].paused) vs[i].pause(); }catch(e){} } }catch(e){}
 },2000);
})()
"""

    @Volatile var roomWeb: WebView? = null
    private var dmPoller: Runnable? = null
    private val dmHandler = Handler(Looper.getMainLooper())

    /**
     * 打开房间页（隐藏）用来收弹幕。每 1.2 秒把钩到的增量文字通过 [onLines] 回调出去。
     * 离开直播间务必调 [stopDanmaku]（它会 destroy 这只页，彻底断掉它的网络）。
     */
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    fun startDanmaku(ctx: Context, webRid: String, onLines: (List<String>) -> Unit) {
        stopDanmaku()
        val w = WebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            userAgentString = PC_UA
            useWideViewPort = true
            loadWithOverviewMode = true
            blockNetworkImage = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        val started = SystemClock.elapsedRealtime()
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val u = request?.url?.toString().orEmpty()
                if (u.isBlank()) return null
                val low = u.lowercase()
                val hdrs = request?.requestHeaders
                fun hdr(name: String): String {
                    if (hdrs == null) return ""
                    for ((k, v) in hdrs) if (k.equals(name, true)) return v
                    return ""
                }
                if (!TrafficMeter.isForeground()) return dmEmpty()
                val dest = hdr("sec-fetch-dest").lowercase()
                val accept = hdr("accept").lowercase()
                if (dest == "video" || dest == "audio" || hdr("range").startsWith("bytes=") ||
                    low.contains(".flv") || low.contains(".m3u8") || low.contains("douyinvod") ||
                    low.contains("douyincdn") || low.contains("livepull")
                ) return dmEmpty()
                if (dest == "image" || dest == "font" || accept.startsWith("image/") ||
                    Regex("\\.(jpe?g|png|gif|webp|avif|ico|svg)(\\?.*)?$").containsMatchIn(low)
                ) return dmEmpty()
                val host = runCatching { android.net.Uri.parse(u).host }.getOrNull()?.lowercase().orEmpty()
                val hostOk = host.endsWith("douyin.com") || host.endsWith("bytetos.com") ||
                    host.endsWith("douyinstatic.com") || host.endsWith("bytegoofy.com") ||
                    host.endsWith("yhgfb-cn-static.com") || host.endsWith("bytescm.com") ||
                    host.endsWith("snssdk.com")
                if (!hostOk) return dmEmpty()
                val warm = SystemClock.elapsedRealtime() - started < 30_000L
                // 房间页自己的 IM 通道（弹幕）：一直放
                if (low.contains("/webcast/") || low.contains("/bytelink/") || low.contains("/aweme/")) return null
                if (request?.isForMainFrame == true) return if (warm) null else dmEmpty()
                val isJs = low.endsWith(".js") || low.contains(".js?")
                val isCss = low.endsWith(".css") || low.contains(".css?")
                if (isJs || isCss) return if (warm) null else dmEmpty()
                return if (warm) null else dmEmpty()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view == null) return
                runCatching { view.evaluateJavascript(DM_HOOK_JS, null) }
                runCatching { view.evaluateJavascript(DouyinSign.QUIET_JS, null) }
                DebugLog.log("LIVE", "弹幕页就绪 ${url.orEmpty().take(70)}")
            }

            private fun dmEmpty(): WebResourceResponse =
                WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }
        roomWeb = w
        // ★ 25.63.96：以前这 WebView 根本没挂进窗口（没有尺寸/不可见），聊天区是虚拟列表，
        // 不布局就渲染不出 .webcast-chatroom___item，于是只能抓到偶尔的一条点赞消息。
        // 这里把它垫到 Activity 内容区最底层（ComposeView 下面、整屏被不透明界面盖住），
        // 真正挂到窗口里按屏幕尺寸渲染，不挡触摸、用户也看不见。
        attachBehindContent(ctx, w)
        w.loadUrl("$HOST/$webRid")
        val poll = object : Runnable {
            var diagOnce = false
            override fun run() {
                val v = roomWeb ?: return
                runCatching {
                    v.evaluateJavascript(
                        "(function(){try{return window.__dyScan?window.__dyScan():'';}catch(e){return '';}})()",
                    ) { r ->
                        val txt = DouyinSign.unquote(r.orEmpty())
                        if (txt.isNotBlank()) {
                            val lines = txt.split('\u0001').map { it.trim() }
                                .filter { it.isNotEmpty() && !dmJunk(it) }
                            if (lines.isNotEmpty()) runCatching { onLines(lines) }
                        }
                    }
                }
                if (!diagOnce) {
                    diagOnce = true
                    runCatching {
                        v.evaluateJavascript(
                            "(function(){try{return window.__dyDiag?window.__dyDiag():'';}catch(e){return '';}})()",
                        ) { r ->
                            runCatching { DebugLog.log("LIVE", "弹幕页诊断 items|login|list|body=${DouyinSign.unquote(r.orEmpty())}") }
                        }
                    }
                }
                if (roomWeb === v) dmHandler.postDelayed(this, 1_000L)
            }
        }
        dmPoller = poll
        dmHandler.postDelayed(poll, 2_500L)
    }

    private val dmJunkRe = Regex(
        "(font-family|font-size|font-weight|line-height|letter-spacing|text-overflow|white-space|word-break|pointer-events|user-select|box-sizing|background|border|display\\s*:|position\\s*:|opacity|z-index|padding|margin|transform|transition|animation|@media|@font-face|url\\(|var\\(--|-webkit-|rgba?\\(|px\\b)",
        RegexOption.IGNORE_CASE,
    )

    // ★ 25.63.98：只留用户发的弹幕/聊天。进房提示（xxx 来了）、点赞、关注、送礼、分享这些系统消息全部丢掉。
    private fun dmJunk(t: String): Boolean {
        if (t.contains('{') || t.contains('}') || t.endsWith(";") || dmJunkRe.containsMatchIn(t)) return true
        val sep = t.indexOf('\u0002')
        val body = (if (sep >= 0) t.substring(sep + 1) else t).trim()
        if (body.isEmpty()) return true
        if (body == "来了" || Regex("^来了[!！。.~～]*$").matches(body)) return true
        if (body.contains("为主播点赞了") || body.contains("点亮了")) return true
        if (body.contains("关注了主播") || body.contains("取消了关注") || body.contains("分享了本次直播")) return true
        if (body.startsWith("送出") || body.startsWith("送给主播")) return true
        // 没拆出昵称的老格式：整行像「某某 来了」也当进房提示丢掉
        if (sep < 0 && Regex("^[^\\s]{1,26}\\s+来了[!！。.~～]*$").matches(body)) return true
        if (sep < 0 && body.contains(" 来了")) return true
        return false
    }

    private fun attachBehindContent(ctx: Context, w: WebView) {
        runCatching {
            var c: Context? = ctx
            while (c != null && c !is Activity) c = (c as? ContextWrapper)?.baseContext
            val content = (c as? Activity)?.findViewById<ViewGroup>(android.R.id.content) ?: return@runCatching
            (w.parent as? ViewGroup)?.removeView(w)
            w.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            content.addView(w, 0)
        }
    }

    fun stopDanmaku() {
        dmPoller?.let { runCatching { dmHandler.removeCallbacks(it) } }
        dmPoller = null
        val w = roomWeb
        roomWeb = null
        runCatching { (w?.parent as? ViewGroup)?.removeView(w) }
        runCatching { w?.loadUrl("about:blank") }
        runCatching { w?.destroy() }
    }
}