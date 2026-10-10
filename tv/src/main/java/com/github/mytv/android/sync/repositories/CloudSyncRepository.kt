package com.github.mytv.android.sync.repositories

import com.github.mytv.android.sync.CloudSyncData

interface CloudSyncRepository {
    suspend fun push(data: CloudSyncData): Boolean
    suspend fun pull(): CloudSyncData
}