package com.github.mytv.core.data.repositories.git.parser

import com.github.mytv.core.data.entities.git.GitRelease

/**
 * git发行版解析接口
 */
interface GitReleaseParser {
    /**
     * 是否支持该格式
     */
    fun isSupport(url: String): Boolean

    /**
     * 解析数据
     *
     * [assetTag] 为当前构建变体名（original / disguised / x5offline），用于挑选对应的 APK 资产。
     */
    suspend fun parse(data: String, assetTag: String): GitRelease

    companion object {
        val instances = listOf(
            GithubGitReleaseParser(),
            GiteeGitReleaseParser(),
            CustomGitReleaseParser(),
            DefaultGitReleaseParser(),
        )
    }
}