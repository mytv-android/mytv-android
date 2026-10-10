package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.iptvsource.IptvSource
import androidx.compose.runtime.Composable
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun IptvSource.TagName(): String {
    return if (sourceType == 1) stringResource(R.string.iptv_source_local)
        else if (sourceType == 2) "XTREAM"
        else if (sourceType == 3) "STALKER PORTAL"
        else if (sourceType == IptvSource.SOURCE_TYPE_AGGREGATE) stringResource(R.string.iptv_source_aggregate)
        else stringResource(R.string.iptv_source_remote)
}

@Composable
fun getHybridWebViewUrlTagName(id: Int): String {
    return when (id) {
        0 -> stringResource(R.string.ui_hybrid_type_webview)
        1 -> stringResource(R.string.ui_hybrid_type_cctv)
        2 -> stringResource(R.string.ui_hybrid_type_yangshipin)
        3 -> stringResource(R.string.ui_hybrid_type_official_site)
        else -> stringResource(R.string.ui_hybrid_type_unknown)
    }
}