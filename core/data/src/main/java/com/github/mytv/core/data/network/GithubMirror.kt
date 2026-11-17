package com.github.mytv.core.data.network

import com.github.mytv.core.data.utils.SP

/**
 * GitHub 加速镜像清单。
 *
 * 2026-11-17 实测（Release 资产 / `api.github.com` / raw 三类端点）：
 * - 直连：资产与 raw 可用；`api.github.com` 常因共享出口 IP 被限流 403。
 * - gh-proxy.org / gh-proxy.com：三类全通，且代理 `api.github.com`。
 * - ghfile.geekertao.top / ghfast.top / gh.3w.pm：只转发资产与 raw，**不代理 API**。
 * - ghproxy.net：资产可用但 6~22s，仅作兜底。
 *
 * 已剔除（域名不再解析 / TLS 不握手 / 变成落地页）：ghp.ci、hub.gitmirror.com、
 * github.moeyy.xyz、gh.cc、ghproxy.cn、gh-proxy.net、mirror.ghproxy.com、
 * gh-proxy.ygxz.in、gh.llkk.cc、gh.api.99988866.xyz、ghproxy.com。
 *
 * 前缀拼在原 URL 前面；空串表示直连。设置页、原生组件下载与发行版解析共用这一份。
 */
enum class GithubMirror(val label: String, val prefix: String) {
    /** 并发测速所有线路，选最快可达者（原有行为） */
    AUTO("自动测速", ""),
    DIRECT("GitHub 直连", ""),
    PROXY_ORG("gh-proxy.org", "https://gh-proxy.org/"),
    PROXY_COM("gh-proxy.com", "https://gh-proxy.com/"),
    GEEKERTAO("ghfile.geekertao.top", "https://ghfile.geekertao.top/"),
    GHFAST("ghfast.top", "https://ghfast.top/"),
    THREE_W("gh.3w.pm", "https://gh.3w.pm/"),
    PROXY_NET("ghproxy.net", "https://ghproxy.net/"),
    ;

    /** 是否是一条具体代理线路（自动测速与直连另行展开）。 */
    val isProxy: Boolean get() = this != AUTO && this != DIRECT

    companion object {
        /** 与 tv 模块 Configs.KEY.GITHUB_MIRROR 同名，跨进程按 SP 键直接读到。 */
        private const val PREF_KEY = "GITHUB_MIRROR"

        val proxies: List<GithubMirror> = entries.filter { it.isProxy }

        fun fromName(name: String?): GithubMirror = entries.firstOrNull { it.name == name } ?: AUTO

        /** 当前选择的线路；设置页写入后立即生效。 */
        fun selected(): GithubMirror = fromName(SP.getString(PREF_KEY, AUTO.name))

        /**
         * 无法测速的调用方（发行版解析等）直接拼 URL 时用的前缀：
         * 钉住的线路优先，自动测速退到第一条线路，直连返回空串。
         */
        fun prefixForStatic(): String = when (val mirror = selected()) {
            AUTO -> proxies.firstOrNull()?.prefix.orEmpty()
            DIRECT -> ""
            else -> mirror.prefix
        }

        fun save(mirror: GithubMirror) = SP.putString(PREF_KEY, mirror.name)
    }
}
