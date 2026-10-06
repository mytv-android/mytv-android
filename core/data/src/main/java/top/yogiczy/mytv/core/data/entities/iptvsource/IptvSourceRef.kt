package top.yogiczy.mytv.core.data.entities.iptvsource

import kotlinx.serialization.Serializable

/**
 * 聚合配置引用的订阅源：按 name+url 身份引用订阅源列表中的源，
 * 被引用源的其他字段（地址、UA、代理等）随后续编辑自动生效
 */
@Serializable
data class IptvSourceRef(
    val name: String = "",
    val url: String = "",
) {
    companion object {
        fun of(source: IptvSource) = IptvSourceRef(name = source.name, url = source.url)
    }
}
