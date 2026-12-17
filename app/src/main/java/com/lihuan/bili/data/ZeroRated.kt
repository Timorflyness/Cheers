package com.lihuan.bili.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Proxy

/**
 * 免流的必要条件判断。
 *
 * 运营商是按「域名白名单 + 你的套餐」在网关计费的，任何第三方客户端都查不到账单，
 * 官方 App 那个标识也是「你声明了这张卡有免流 + 当前网络没破坏免流条件」才显示，
 * 并不是真的查到了计费结果。这里只判断会把免流当场搞失效的几件事：
 * 不是蜂窝网、挂着 VPN、设了系统代理、在漫游。
 */
object ZeroRated {

    fun on(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) return false
        val proxy = runCatching { cm.getLinkProperties(network)?.httpProxy }.getOrNull()
        if (proxy != null && proxy != Proxy.NO_PROXY) return false
        return true
    }
}
