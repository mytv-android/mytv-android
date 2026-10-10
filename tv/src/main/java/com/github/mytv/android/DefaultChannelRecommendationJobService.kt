package com.github.mytv.android

import android.annotation.TargetApi
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.TvContractCompat
import com.github.mytv.core.data.utils.SP
import com.github.mytv.android.R
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.utils.createChannel
import com.github.mytv.core.data.utils.createWatchNextProgram
import com.github.mytv.core.data.utils.createPrograms
import com.github.mytv.core.data.utils.loadChannels
import com.github.mytv.core.data.utils.insertChannel
import com.github.mytv.core.data.utils.insertProgramToWatchNext
import com.github.mytv.core.data.utils.bulkInsertPrograms
import com.github.mytv.core.data.utils.deleteAllPrograms
import com.github.mytv.core.data.utils.deleteWatchNextPrograms
import com.github.mytv.core.data.utils.Logger
import java.util.concurrent.TimeUnit

private const val DEFAULT_CHANNEL_ID_KEY = "default_channel_id"
private const val DELETED_IDS = "deleted_ids"

fun saveDefaultChannelId(channelId: Long) {
    SP.putLong(DEFAULT_CHANNEL_ID_KEY, channelId)
}

fun loadDefaultChannelId(): Long {
    return SP.getLong(DEFAULT_CHANNEL_ID_KEY, -1L)
}

fun saveDeletedIds(ids: List<String>) {
    SP.putString(DELETED_IDS, ids.joinToString(","))
}

fun loadDeletedIds(): List<String> {
    val idsStr = SP.getString(DELETED_IDS, "")
    return idsStr.split(",")
}

fun clearDeletedIds() {
    SP.remove(DELETED_IDS)
}

class DefaultChannelRecommendationJobService : JobService() {
    private val log = Logger.create("DefaultChannelRecommendationJobService")
    companion object {
        @JvmStatic
        fun startJob(c: Context) {
            try{
                val channels = loadChannels(c.contentResolver)
                var defaultChannelId = loadDefaultChannelId()
                if (channels.isEmpty()) {
                    val channel = createChannel(c.getString(R.string.app_name))
                    defaultChannelId = insertChannel(c.contentResolver, channel)
                    saveDefaultChannelId(defaultChannelId)
                    updateChannelLogo(c, defaultChannelId)
                    setDefaultChannel(c, defaultChannelId)
                }
                scheduleProgramJob(c, defaultChannelId)
            } catch (e: Exception){
                Logger.create("DefaultChannelRecommendationJobService").d("startJob failed ${e}, ${e.stackTraceToString()}")
            }
        }

        private fun updateChannelLogo(c: Context, channelId: Long){
            val res = c.resources
            val logoId = R.drawable.tv_logo
            val logoUri = Uri.parse(
                ContentResolver.SCHEME_ANDROID_RESOURCE + "://" +
                    res.getResourcePackageName(logoId) + "/" +
                    res.getResourceTypeName(logoId) + "/" +
                    res.getResourceEntryName(logoId)
            )
            ChannelLogoUtils.storeChannelLogo(c, channelId, logoUri)
        }

        private fun setDefaultChannel(c: Context, channelId: Long) {
            TvContractCompat.requestChannelBrowsable(c, channelId)
        }

        private fun scheduleProgramJob(c: Context, channelId: Long) {
            val service = ComponentName(c, DefaultChannelRecommendationJobService::class.java)
            val scheduler = c.getSystemService(
                Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val jobId = JobIdManager.getJobId(JobIdManager.TYPE_CHANNEL_PROGRAMS, channelId.toInt())
            val builder = JobInfo.Builder(jobId, service)
            scheduler.schedule(builder.setPeriodic(TimeUnit.MINUTES.toMillis(15)).build())
        }
    }

    /**
     * Clear all data and reinsert programs. If deleted program is exist, do not reinsert it.
     */
    override fun onStartJob(params: JobParameters?): Boolean {
        try{
            val defaultChannelId = loadDefaultChannelId()
            val programs = createPrograms(defaultChannelId, Configs.iptvChannelFavoriteList)
            deleteAllPrograms(contentResolver)
            val deletedIds = loadDeletedIds()
            programs.filter { !deletedIds.contains(it.internalProviderId) }
                .let {
                    bulkInsertPrograms(contentResolver, it)
                    jobFinished(params, true)
                }
            deleteWatchNextPrograms(contentResolver)
            createWatchNextProgram(Configs.iptvChannelLastPlay)?.let {
                insertProgramToWatchNext(contentResolver, it)
            }
        } catch (e: Exception){
            log.d("onStartJob failed ${e}, ${e.stackTraceToString()}")
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        try{
            jobFinished(params, false)
        } catch (e: Exception){
            log.d("onStopJob failed ${e}, ${e.stackTraceToString()}")
        }
        return false
    }
}