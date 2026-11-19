package com.github.mytv.android.ui.screensold.videoplayer

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.SP
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer

/**
 * 轨道选择记忆：按线路 URL 记忆用户通过面板手动选择的视频轨/音轨/字幕。
 *
 * 仅存轨道的稳定描述字段（不含各内核私有、跨会话不稳定的 index）。召回时凭这些字段
 * 与 [VideoPlayer.Metadata] 的轨道列表做匹配——复用了 [VideoPlayer.Metadata.Video] 等已
 * 自定义的 equals（忽略 index / isSelected），因此天然跨 Media3 / IJK / VLC 且跨会话稳定。
 *
 * LRU 缓冲 [MAX_ENTRIES] 条，写入时淘汰最旧。
 */
object TrackSelectionMemoryStore {
    private const val SP_KEY = "VIDEO_PLAYER_TRACK_MEMORY"
    private const val MAX_ENTRIES = 500

    @Serializable
    data class Entry(
        val key: String,
        val video: VideoKey? = null,
        val audio: AudioKey? = null,
        val subtitle: SubtitleKey? = null,
    )

    @Serializable
    data class VideoKey(
        val width: Int? = null,
        val height: Int? = null,
        val frameRate: Float? = null,
        val fieldsPerSecond: Float? = null,
        val scanType: String? = null,
        val bitrate: Int? = null,
        val mimeType: String? = null,
        val language: String? = null,
    ) {
        fun toMetadata() = VideoPlayer.Metadata.Video(
            width = width,
            height = height,
            frameRate = frameRate,
            fieldsPerSecond = fieldsPerSecond,
            scanType = scanType?.let {
                runCatching { VideoPlayer.Metadata.Video.ScanType.valueOf(it) }
                    .getOrDefault(VideoPlayer.Metadata.Video.ScanType.UNKNOWN)
            } ?: VideoPlayer.Metadata.Video.ScanType.UNKNOWN,
            bitrate = bitrate,
            mimeType = mimeType,
            language = language,
        )

        companion object {
            fun from(track: VideoPlayer.Metadata.Video) = VideoKey(
                width = track.width,
                height = track.height,
                frameRate = track.frameRate,
                fieldsPerSecond = track.fieldsPerSecond,
                scanType = track.scanType.name,
                bitrate = track.bitrate,
                mimeType = track.mimeType,
                language = track.language,
            )
        }
    }

    @Serializable
    data class AudioKey(
        val channels: Int? = null,
        val sampleRate: Int? = null,
        val bitrate: Int? = null,
        val mimeType: String? = null,
        val language: String? = null,
    ) {
        fun toMetadata() = VideoPlayer.Metadata.Audio(
            channels = channels,
            sampleRate = sampleRate,
            bitrate = bitrate,
            mimeType = mimeType,
            language = language,
        )

        companion object {
            fun from(track: VideoPlayer.Metadata.Audio) = AudioKey(
                channels = track.channels,
                sampleRate = track.sampleRate,
                bitrate = track.bitrate,
                mimeType = track.mimeType,
                language = track.language,
            )
        }
    }

    @Serializable
    data class SubtitleKey(
        val bitrate: Int? = null,
        val mimeType: String? = null,
        val language: String? = null,
        val title: String? = null,
    ) {
        fun toMetadata() = VideoPlayer.Metadata.Subtitle(
            bitrate = bitrate,
            mimeType = mimeType,
            language = language,
            title = title,
        )

        companion object {
            fun from(track: VideoPlayer.Metadata.Subtitle) = SubtitleKey(
                bitrate = track.bitrate,
                mimeType = track.mimeType,
                language = track.language,
                title = track.title,
            )
        }
    }

    private var cache: MutableList<Entry>? = null

    private fun load(): MutableList<Entry> {
        cache?.let { return it }
        val raw = SP.getString(SP_KEY, "")
        val list = if (raw.isBlank()) {
            mutableListOf()
        } else {
            runCatching { Globals.json.decodeFromString<List<Entry>>(raw) }
                .getOrDefault(emptyList())
                .toMutableList()
        }
        cache = list
        return list
    }

    private fun persist(list: List<Entry>) {
        SP.putString(SP_KEY, Globals.json.encodeToString(list))
    }

    @Synchronized
    fun get(key: String): Entry? {
        if (key.isBlank()) return null
        return load().firstOrNull { it.key == key }
    }

    @Synchronized
    private fun update(key: String, transform: (Entry) -> Entry) {
        if (key.isBlank()) return
        val list = load()
        val updated = transform(list.firstOrNull { it.key == key } ?: Entry(key))
        list.removeAll { it.key == key }
        if (updated.video != null || updated.audio != null || updated.subtitle != null) {
            list.add(updated)
            while (list.size > MAX_ENTRIES) list.removeAt(0)
        }
        persist(list)
    }

    fun putVideo(key: String, track: VideoPlayer.Metadata.Video?) =
        update(key) { it.copy(video = track?.let(VideoKey::from)) }

    fun putAudio(key: String, track: VideoPlayer.Metadata.Audio?) =
        update(key) { it.copy(audio = track?.let(AudioKey::from)) }

    fun putSubtitle(key: String, track: VideoPlayer.Metadata.Subtitle?) =
        update(key) { it.copy(subtitle = track?.let(SubtitleKey::from)) }
}
