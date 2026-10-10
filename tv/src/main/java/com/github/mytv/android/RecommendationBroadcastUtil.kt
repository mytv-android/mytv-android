package com.github.mytv.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.tvprovider.media.tv.TvContractCompat
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.loadPrograms

class RecommendationBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (intent.action != TvContractCompat.ACTION_INITIALIZE_PROGRAMS) return
            DefaultChannelRecommendationJobService.startJob(context)
        } catch (e: Exception) {
            Logger.create("RecommendationBroadcastReceiver").e("onReceive failed ${e}")
        }
    }
}

class ProgramRemovedReceiver : BroadcastReceiver() {
    private val logger = Logger.create("ProgramRemovedReceiver")
    override fun onReceive(c: Context, i: Intent) {
        try {
            if (i.action == TvContractCompat.ACTION_PREVIEW_PROGRAM_BROWSABLE_DISABLED) {
                logger.d("Received ACTION_PREVIEW_PROGRAM_BROWSABLE_DISABLED")
                // save content ids
                val contents = loadPrograms(c.contentResolver, loadDefaultChannelId())
                contents.filter { !it.isBrowsable }
                    .map { it.title }
                    .toList()
                    .let {
                        logger.d(it.toString())
                        saveDeletedIds(it)
                    }
            }
        } catch (e: Exception) {
            logger.e("onReceive failed ${e}")
        }
    }
}