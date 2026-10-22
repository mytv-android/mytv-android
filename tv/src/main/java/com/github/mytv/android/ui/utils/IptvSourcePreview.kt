package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.iptv.IptvSourceSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** 预览与提交都按同一份输入核对；不包含仅在提交时应用的展示设置。 */
data class IptvSourcePreviewRequest(
    val source: IptvSource,
    val cacheTime: Long,
    val channelAlias: String = "",
    val globalProxy: String = "",
    val proxyRules: String = "",
)

class IptvSourcePreview(
    val channels: ChannelGroupList,
    internal val request: IptvSourcePreviewRequest,
    snapshot: IptvSourceSnapshot? = null,
) {
    private var snapshot = snapshot

    internal fun matches(current: IptvSourcePreviewRequest, sources: List<IptvSource>): Boolean =
        request == current && sources.any { it == current.source }

    @Synchronized
    internal fun takeSnapshot(): IptvSourceSnapshot? = snapshot.also { snapshot = null }
}

/** 只属于一次面板生命周期；不缓存其他订阅，不在后台线程读写 UI 状态。 */
internal class IptvSourcePreviewRequests(
    private val scope: CoroutineScope,
    private val load: suspend (IptvSourcePreviewRequest) -> IptvSourcePreview,
) {
    private var request: IptvSourcePreviewRequest? = null
    private var job: Job? = null
    private var generation = 0L

    fun select(
        next: IptvSourcePreviewRequest,
        onLoading: () -> Unit,
        onLoaded: (IptvSourcePreview) -> Unit,
        onFailure: () -> Unit,
    ) {
        if (request == next) return
        request = next
        val currentGeneration = ++generation
        job?.cancel()
        onLoading()
        job = scope.launch {
            try {
                val result = load(next)
                currentCoroutineContext().ensureActive()
                if (generation == currentGeneration) onLoaded(result)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                if (generation == currentGeneration) onFailure()
            }
        }
    }

    fun cancel() {
        generation++
        job?.cancel()
        job = null
        request = null
    }
}
