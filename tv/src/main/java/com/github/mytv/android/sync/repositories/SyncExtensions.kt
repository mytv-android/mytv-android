package com.github.mytv.android.sync.repositories

import android.util.Base64

internal fun String.encodedConfigContent(): String {
    return Base64.encodeToString(this.toByteArray(), Base64.NO_WRAP)
}

internal fun String.decodedConfigContent(): String {
    if (this.isEmpty()) return this
    return try {
        Base64.decode(this, Base64.NO_WRAP).toString(Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        this
    }
}
