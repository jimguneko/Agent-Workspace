package com.bubu.agentworkspace.ai.adapter

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * Builds an isolated [OkHttpClient] per agent instance (no shared connection pool
 * or proxy state across agents), optionally routing through a per-agent HTTP or
 * SOCKS proxy URL such as `http://127.0.0.1:8080`, `socks5://127.0.0.1:1080`, or
 * `127.0.0.1:8080`.
 */
object ProxyClientBuilder {

    fun build(proxyUrl: String? = null): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
        parseProxy(proxyUrl)?.let { builder.proxy(it) }
        return builder.build()
    }

    fun parseProxy(raw: String?): Proxy? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            val uri = URI(withScheme)
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val port = if (uri.port > 0) uri.port else 8080
            val type = if (uri.scheme.orEmpty().startsWith("socks", ignoreCase = true)) {
                Proxy.Type.SOCKS
            } else {
                Proxy.Type.HTTP
            }
            Proxy(type, InetSocketAddress.createUnresolved(host, port))
        }.getOrNull()
    }

    fun classifyHttpError(code: Int): String = when {
        code == 401 || code == 403 -> "http_401"
        code == 429 -> "http_429"
        code in 400..499 -> "http_4xx"
        code >= 500 -> "http_5xx"
        else -> "http_error"
    }
}
