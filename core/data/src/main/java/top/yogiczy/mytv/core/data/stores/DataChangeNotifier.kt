package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow

interface DataChangeNotifier {
    val changes: Flow<DataChangeEvent>

    fun notifyChanged(event: DataChangeEvent)
}
