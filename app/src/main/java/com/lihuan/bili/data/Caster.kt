package com.lihuan.bili.data

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 一个很轻的 DLNA 投屏：SSDP 找同一局域网里的 MediaRenderer，
 * 取它的 AVTransport 控制地址，把整段 mp4 直链推过去再发 Play。
 * 不引第三方库，也不用 Miracast / 系统投屏。
 */
object Caster {

    data class Device(
        val name: String,
        val control: String,
        val udn: String = "",
    )

    /** 当前正在投的那台；没投就是 null。 */
    var active: Device? = null
        private set

    /** 上一次搜索失败的原因（给界面提示用），成功就清空。 */
    var lastProblem: String? = null
        private set

    const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"

    suspend fun discover(context: Context): List<Device> = withContext(Dispatchers.IO) {
        val lock = multicastLock(context)
        val socket = runCatching { DatagramSocket() }.getOrNull() ?: return@withContext emptyList()
        try {
            socket.soTimeout = 1000
            val group = InetAddress.getByName("239.255.255.250")
            // 电视对 ST 的脾气不一样：有的只回 AVTransport，有的要 ssdp:all / rootdevice 才应答。
            // 三样都发一轮，轮两遍，覆盖大部分国产电视。
            val targets = listOf(AVT, "upnp:rootdevice", "ssdp:all")
            var sent = false
            repeat(2) {
                for (st in targets) {
                    val msg = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: 239.255.255.250:1900\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 2\r\n")
                        append("ST: $st\r\n")
                        append("\r\n")
                    }
                    val bytes = msg.toByteArray()
                    // Android 17 没给「本地网络」权限时这里会抛 EPERM，不能让它把整个 App 带崩
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, 1900)) }
                        .onSuccess { sent = true }
                    runCatching { Thread.sleep(70) }
                }
            }
            if (!sent) {
                lastProblem = "系统拦下了局域网组播，检查「本地网络」权限"
                return@withContext emptyList()
            }
            val locations = LinkedHashMap<String, String>()
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline) {
                val buf = ByteArray(2048)
                val packet = DatagramPacket(buf, buf.size)
                val text = try {
                    socket.receive(packet)
                    String(buf, 0, packet.length)
                } catch (e: SocketTimeoutException) {
                    continue
                } catch (e: Exception) {
                    break
                }
                val location = header(text, "LOCATION") ?: continue
                if (location.isBlank()) continue
                locations[location] = header(text, "USN").orEmpty()
            }
            val out = ArrayList<Device>()
            for (location in locations.keys) {
                val device = describe(location) ?: continue
                if (out.none { it.control == device.control }) out.add(device)
            }
            lastProblem = if (out.isEmpty()) "同一 Wi-Fi 下没有电视应答（电视可能不支持或没开投屏）" else null
            out
        } finally {
            runCatching { socket.close() }
            runCatching { lock?.release() }
        }
    }

    /** 推流并起播，返回 (是否成功, 给用户看的提示)。 */
    suspend fun push(
        context: Context,
        bvid: String,
        cid: Long,
        qn: Int,
        title: String,
        device: Device,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (bvid.isBlank() || cid <= 0L) return@withContext false to "当前视频还没准备好，稍后再投"
        val tried = LinkedHashSet<Int>()
        var url = ""
        val list = listOf(qn, 80, 64, 32).filter { it > 0 }
        for (q in list) {
            if (!tried.add(q)) continue
            val c = BiliApi.cacheUrl(bvid, cid, q)?.url.orEmpty()
            if (c.isNotBlank()) {
                url = c
                break
            }
        }
        if (url.isBlank()) return@withContext false to "取不到视频地址，无法投屏"
        // 不要把 B 站直链直接丢给电视：电视不带 Referer/UA，CDN 会限速到几 KB/s，
        // 电视上永远停在「视频正在加载…」。改成走手机上的小代理，由我们带齐请求头去取。
        val proxied = CastProxy.serve(url)
        val finalUrl = proxied ?: url
        return@withContext try {
            setUri(device, finalUrl, title.ifBlank { "Cheers" })
            play(device)
            active = device
            val warn = if (proxied == null) "（直连，可能在电视上卡住）" else ""
            true to "已投到 ${device.name}$warn，手机保持与电视同一 Wi-Fi"
        } catch (e: Exception) {
            active = null
            false to (e.message ?: "电视没有接受这次投屏")
        }
    }

    suspend fun stop(device: Device? = active): Boolean = withContext(Dispatchers.IO) {
        val d = device ?: return@withContext false
        val ok = runCatching {
            soap(d.control, "Stop", "<InstanceID>0</InstanceID>")
        }.isSuccess
        if (ok) active = null
        runCatching { CastProxy.stop() }
        ok
    }

    /* ---------------- SSDP / 设备描述 ---------------- */

    private fun describe(location: String): Device? {
        val xml = httpGet(location, 3500) ?: return null
        val doc = parse(xml) ?: return null
        val friendly = doc.getElementsByTagName("friendlyName").item(0)?.textContent.orEmpty()
        val udn = doc.getElementsByTagName("UDN").item(0)?.textContent.orEmpty()
        val services = doc.getElementsByTagName("service")
        var control = ""
        for (i in 0 until services.length) {
            val service = services.item(i) as? Element ?: continue
            val type = child(service, "serviceType")
            if (!type.contains("AVTransport", ignoreCase = true)) continue
            val raw = child(service, "controlURL")
            if (raw.isNotBlank()) {
                control = resolve(location, raw)
                break
            }
        }
        if (control.isBlank()) return null
        return Device(friendly.ifBlank { "电视" }, control, udn)
    }

    private fun resolve(base: String, rel: String): String {
        val clean = rel.trim().replace("&amp;", "&")
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val u = URL(base)
        val port = if (u.port > 0) ":${u.port}" else ""
        return if (clean.startsWith("/")) {
            "${u.protocol}://${u.host}$port$clean"
        } else {
            val path = u.path.orEmpty()
            val dir = if (path.contains('/')) path.substringBeforeLast('/') else ""
            "${u.protocol}://${u.host}$port$dir/$clean"
        }
    }

    private fun child(parent: Element, tag: String): String {
        val nodes = parent.getElementsByTagName(tag)
        return nodes.item(0)?.textContent.orEmpty()
    }

    /* ---------------- SOAP ---------------- */

    private fun setUri(device: Device, url: String, title: String) {
        val didl = buildString {
            append("&lt;DIDL-Lite xmlns=&quot;urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/&quot; ")
            append("xmlns:dc=&quot;http://purl.org/dc/elements/1.1/&quot; ")
            append("xmlns:upnp=&quot;urn:schemas-upnp-org:metadata-1-0/upnp/&quot;&gt;")
            append("&lt;item id=&quot;1&quot; parentID=&quot;0&quot; restricted=&quot;1&quot;&gt;")
            append("&lt;dc:title&gt;").append(esc(title)).append("&lt;/dc:title&gt;")
            append("&lt;upnp:class&gt;object.item.videoItem&lt;/upnp:class&gt;")
            append("&lt;res protocolInfo=&quot;http-get:*:video/mp4:*&quot;&gt;")
            append(esc(url))
            append("&lt;/res&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;")
        }
        soap(
            device.control,
            "SetAVTransportURI",
            "<CurrentURI>${esc(url)}</CurrentURI>" +
                "<CurrentURIMetaData>${didl}</CurrentURIMetaData>",
        )
    }

    private fun play(device: Device) {
        soap(device.control, "Play", "<Speed>1</Speed>")
    }

    private fun soap(control: String, action: String, inner: String): String {
        val body = "<?xml version=\"1.0\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$AVT\"><InstanceID>0</InstanceID>$inner</u:$action></s:Body></s:Envelope>"
        val conn = URL(control).openConnection() as HttpURLConnection
        conn.connectTimeout = 4000
        conn.readTimeout = 5000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
        conn.setRequestProperty("SOAPACTION", "\"$AVT#$action\"")
        conn.setRequestProperty("User-Agent", "Cheers-Cast")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IOException("电视拒绝了 $action（$code）")
        if (text.contains("<UPnPError", ignoreCase = true)) throw IOException("电视拒绝了 $action")
        return text
    }

    /* ---------------- 杂项 ---------------- */

    private fun httpGet(url: String, timeout: Int): String? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeout
        conn.readTimeout = timeout
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "Cheers-Cast")
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        stream?.bufferedReader()?.use { it.readText() }
    }.getOrNull()

    private fun header(text: String, key: String): String? {
        val regex = Regex("(?im)^${Regex.escape(key)}\\s*:\\s*(.+)$")
        return regex.find(text)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun parse(xml: String): org.w3c.dom.Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isExpandEntityReferences = false
        val builder = factory.newDocumentBuilder()
        builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }.getOrNull()

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    /** Android 17 的本地网络运行时权限；老系统直接算已授权 */
    const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    fun needsLocalNetworkPermission(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 37) return false
        return context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun multicastLock(context: Context): WifiManager.MulticastLock? = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifi.createMulticastLock("cheers-cast").apply {
            setReferenceCounted(false)
            acquire()
        }
    }.getOrNull()
}
