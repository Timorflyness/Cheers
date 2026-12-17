package com.lihuan.bili.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 投屏专用的小代理。
 *
 * B 站的视频直链在电视上是"裸"访问：没有 Referer、没有浏览器 UA，
 * CDN 要么直接 403，要么限速到几 KB/s —— 电视上看到的就是「视频正在加载…8Kb/s」一直转。
 * 手机端播放器是带着 Referer 和 UA 去拉的，所以手机能播、电视不能。
 *
 * 这里在手机上开一个局域网 HTTP 服务：电视来要字节，我们带着 Referer/UA 去 B 站取，
 * 原样转发（含 Range 分段，电视可以拖动进度条）。电视只认一个普通的 http://手机IP:端口/x.mp4。
 */
object CastProxy {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private data class Target(val url: String, val referer: String)

    private val targets = ConcurrentHashMap<String, Target>()
    private val seq = AtomicInteger(0)

    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    private var port = 0

    @Volatile
    var lastProblem: String? = null
        private set

    /** 把一个直链注册进来，返回给电视用的地址；起不来就返回 null（调用方退回直链）。 */
    fun serve(url: String, referer: String = "https://www.bilibili.com/"): String? {
        if (url.isBlank()) return null
        val p = ensureStarted() ?: run {
            lastProblem = "手机没能开起投屏代理（端口被占用或网络受限）"
            return null
        }
        val ip = localAddress() ?: run {
            lastProblem = "读不到手机的局域网地址，检查 Wi-Fi"
            return null
        }
        val id = "v" + seq.incrementAndGet()
        targets[id] = Target(url, referer)
        lastProblem = null
        return "http://$ip:$p/$id.mp4"
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        port = 0
        targets.clear()
    }

    /* ---------------- 服务端 ---------------- */

    @Synchronized
    private fun ensureStarted(): Int? {
        if (port > 0) return port
        return runCatching {
            val s = ServerSocket(0)
            server = s
            port = s.localPort
            Thread({
                while (server === s) {
                    val client = try {
                        s.accept()
                    } catch (e: Exception) {
                        break
                    }
                    Thread { handle(client) }.apply { isDaemon = true }.start()
                }
            }, "cheers-cast-proxy").apply { isDaemon = true }.start()
            port
        }.getOrNull()
    }

    private fun handle(client: Socket) {
        runCatching {
            client.soTimeout = 20000
            val input = BufferedInputStream(client.getInputStream())
            val requestLine = readLine(input) ?: return@runCatching
            val parts = requestLine.split(" ")
            if (parts.size < 2) return@runCatching
            val method = parts[0].uppercase()
            val path = parts[1]
            var range: String? = null
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val key = line.substring(0, idx).trim()
                if (key.equals("Range", ignoreCase = true)) range = line.substring(idx + 1).trim()
            }
            val id = path.substringBefore('?').trim('/').substringBefore('.')
            val target = targets[id]
            val out = BufferedOutputStream(client.getOutputStream(), 64 * 1024)
            if (target == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return@runCatching
            }
            val conn = (URL(target.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 25000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", target.referer)
                setRequestProperty("Accept", "*/*")
                // 别让中间层压缩/分块，电视要的是原始字节和准确的 Content-Length
                setRequestProperty("Accept-Encoding", "identity")
                if (!range.isNullOrBlank()) setRequestProperty("Range", range)
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val msg = "upstream $code"
                out.write(
                    ("HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain\r\n" +
                        "Content-Length: ${msg.toByteArray().size}\r\nConnection: close\r\n\r\n$msg").toByteArray(),
                )
                out.flush()
                conn.disconnect()
                return@runCatching
            }
            val head = StringBuilder()
            head.append(if (code == 206) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            head.append("Content-Type: ").append(conn.contentType ?: "video/mp4").append("\r\n")
            head.append("Accept-Ranges: bytes\r\n")
            conn.getHeaderField("Content-Length")?.takeIf { it.isNotBlank() }
                ?.let { head.append("Content-Length: ").append(it).append("\r\n") }
            conn.getHeaderField("Content-Range")?.takeIf { it.isNotBlank() }
                ?.let { head.append("Content-Range: ").append(it).append("\r\n") }
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray())
            out.flush()
            if (method != "HEAD") {
                runCatching {
                    conn.inputStream.use { src -> copy(src, out) }
                    out.flush()
                }
            }
            runCatching { conn.disconnect() }
        }.onFailure { }
        runCatching { client.close() }
    }

    private fun copy(src: InputStream, dst: BufferedOutputStream) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = try {
                src.read(buf)
            } catch (e: Exception) {
                break
            }
            if (n <= 0) break
            dst.write(buf, 0, n)
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > 4096) return sb.toString()
        }
    }

    /** 手机在局域网里的 IPv4（优先 wlan 网卡） */
    private fun localAddress(): String? {
        val nifs = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        val found = ArrayList<Pair<String, String>>()
        for (nif in nifs) {
            val up = runCatching { nif.isUp }.getOrDefault(false)
            val loop = runCatching { nif.isLoopback }.getOrDefault(true)
            if (!up || loop) continue
            val addrs = runCatching { nif.inetAddresses.toList() }.getOrDefault(emptyList())
            for (a in addrs) {
                if (a is Inet4Address && a.isSiteLocalAddress) {
                    found.add(nif.name.orEmpty() to a.hostAddress.orEmpty())
                }
            }
        }
        return found.firstOrNull { it.first.startsWith("wlan") }?.second
            ?: found.firstOrNull()?.second
    }
}
