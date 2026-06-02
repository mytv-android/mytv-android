package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * In-process implementation of [DataChangeNotifier].
 *
 * Uses a [MutableSharedFlow] with extra buffer capacity so that
 * [notifyChanged] never suspends. Events carry only domain/version/ids
 * and never transport payloads.
 *
 * Cross-process wiring via the existing SP ContentProvider notification
 * will be added in a later compatibility layer.
 */
class ContentProviderDataChangeNotifier : DataChangeNotifier {

    private val _changes = MutableSharedFlow<DataChangeEvent>(extraBufferCapacity = 64)

    override val changes: Flow<DataChangeEvent> = _changes

    override fun notifyChanged(event: DataChangeEvent) {
        _changes.tryEmit(event)
    }
}
