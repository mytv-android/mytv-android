package com.github.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow

interface DataChangeNotifier {
    val changes: Flow<DataChangeEvent>

    fun notifyChanged(event: DataChangeEvent)
}
