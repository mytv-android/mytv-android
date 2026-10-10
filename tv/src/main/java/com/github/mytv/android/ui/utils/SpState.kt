package com.github.mytv.android.ui.utils

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import com.github.mytv.core.data.utils.SP
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class SpState<T>(
    private val key: String,
    private val default: T,
    private val reader: (key: String, default: T) -> T,
    private val writer: (key: String, value: T) -> Unit,
) : ReadWriteProperty<Any?, T> {

    private var cached: T by mutableStateOf(reader(key, default))

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = cached

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (cached != value) {
            cached = value
            writer(key, value)
            SpStateRegistry.notifyChanged(key)
        }
    }

    fun refresh() {
        val newValue = reader(key, default)
        if (cached != newValue) {
            cached = newValue
        }
    }

    init {
        SpStateRegistry.register(key, this)
    }

    companion object {
        fun boolean(key: String, default: Boolean = false): SpState<Boolean> =
            SpState(key, default, { k, d -> SP.getBoolean(k, d) }, { k, v -> SP.putBoolean(k, v) })

        fun int(key: String, default: Int = 0): SpState<Int> =
            SpState(key, default, { k, d -> SP.getInt(k, d) }, { k, v -> SP.putInt(k, v) })

        fun long(key: String, default: Long = 0L): SpState<Long> =
            SpState(key, default, { k, d -> SP.getLong(k, d) }, { k, v -> SP.putLong(k, v) })

        fun float(key: String, default: Float = 0f): SpState<Float> =
            SpState(key, default, { k, d -> SP.getFloat(k, d) }, { k, v -> SP.putFloat(k, v) })

        fun string(key: String, default: String = ""): SpState<String> =
            SpState(key, default, { k, d -> SP.getString(k, d) }, { k, v -> SP.putString(k, v) })

        fun stringSet(key: String, default: Set<String> = emptySet()): SpState<Set<String>> =
            SpState(key, default, { k, d -> SP.getStringSet(k, d) }, { k, v -> SP.putStringSet(k, v) })

        fun <T> json(key: String, default: T, encode: (T) -> String, decode: (String) -> T): SpState<T> =
            SpState(
                key, default,
                { k, d ->
                    val raw = SP.getString(k, "")
                    if (raw.isEmpty()) d else decode(raw)
                },
                { k, v -> SP.putString(k, encode(v)) }
            )

        inline fun <reified T> enumInt(
            key: String,
            default: T,
            crossinline toValue: (T) -> Int,
            crossinline fromValue: (Int) -> T,
        ): SpState<T> =
            SpState(
                key, default,
                { k, d -> fromValue(SP.getInt(k, toValue(d))) },
                { k, v -> SP.putInt(k, toValue(v)) }
            )
    }
}

object SpStateRegistry {
    private val delegates = mutableMapOf<String, MutableList<SpState<*>>>()
    private val _changeFlow = MutableSharedFlow<Set<String>>(extraBufferCapacity = Int.MAX_VALUE)
    val changeFlow: SharedFlow<Set<String>> = _changeFlow

    fun register(key: String, delegate: SpState<*>) {
        delegates.getOrPut(key) { mutableListOf() }.add(delegate)
    }

    fun notifyChanged(key: String) {
        _changeFlow.tryEmit(setOf(key))
    }

    fun refreshKeys(keys: Set<String>) {
        keys.forEach { key -> delegates[key]?.forEach { it.refresh() } }
    }

    fun refreshAll() {
        delegates.values.flatten().forEach { it.refresh() }
    }
}
