package com.github.mytv.core.data.repositories.epg

import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.utils.ChannelAlias
import java.io.DataInputStream
import java.io.File
import java.io.InputStream

/**
 * 读取 Rust 侧写出的 `.epgb` v2（小端）。格式与 `rust-core/crates/mytv-core/src/epgb.rs` 一致，
 * 任何校验失败都抛异常，由调用方删除缓存并回退 Kotlin 解析。
 */
object EpgBinary {
    private const val HEADER_SIZE = 72
    private const val VERSION = 2
    private const val CHANNEL_SIZE = 24
    private const val PROGRAMME_SIZE = 28

    /** 0xFFFFFFFF：没有对应的字符串 */
    private const val NO_STRING = -1

    private val MAGIC = byteArrayOf(
        'M'.code.toByte(), 'Y'.code.toByte(), 'T'.code.toByte(), 'V'.code.toByte(),
        'E'.code.toByte(), 'P'.code.toByte(), 'G'.code.toByte(), 0,
    )

    /** 只读头部计数，供设置页展示缓存规模。 */
    fun readCounts(file: File): Pair<Int, Int> = file.inputStream().use { input ->
        val header = ByteArray(20)
        var read = 0
        while (read < header.size) {
            val count = input.read(header, read, header.size - read)
            if (count < 0) break
            read += count
        }
        require(read == header.size) { "epgb 文件过短：$read" }
        for (i in MAGIC.indices) {
            require(header[i] == MAGIC[i]) { "epgb 文件头不匹配" }
        }
        require(u32(header, 8) == VERSION) { "epgb 版本不支持" }
        u32(header, 12) to u32(header, 16)
    }

    /** 文件头魔数与版本是否为当前格式；旧版本（如 v1）缓存按过期处理，直接重新生成。 */
    fun isCurrentVersion(input: InputStream?): Boolean = input != null && runCatching {
        val header = ByteArray(12)
        DataInputStream(input).readFully(header)
        MAGIC.indices.all { header[it] == MAGIC[it] } && u32(header, 8) == VERSION
    }.getOrDefault(false)

    fun read(input: InputStream): EpgList = read(input.readBytes())

    fun read(bytes: ByteArray): EpgList {
        require(bytes.size >= HEADER_SIZE) { "epgb 文件过短：${bytes.size}" }
        for (i in MAGIC.indices) {
            require(bytes[i] == MAGIC[i]) { "epgb 文件头不匹配" }
        }
        val version = u32(bytes, 8)
        require(version == VERSION) { "epgb 版本不支持：$version" }

        val channelCount = u32(bytes, 12)
        val programmeCount = u32(bytes, 16)
        val nameRefCount = u32(bytes, 20)
        val stringCount = u32(bytes, 24)
        require(channelCount >= 0 && programmeCount >= 0 && nameRefCount >= 0 && stringCount >= 0) {
            "epgb 计数非法"
        }

        val channelOffset = u64(bytes, 32)
        val nameRefOffset = u64(bytes, 40)
        val programmeOffset = u64(bytes, 48)
        val stringOffset = u64(bytes, 56)
        val size = bytes.size.toLong()
        require(channelOffset >= HEADER_SIZE && channelOffset <= size) { "epgb 频道段偏移非法" }
        require(nameRefOffset in channelOffset..size) { "epgb 名称段偏移非法" }
        require(programmeOffset in nameRefOffset..size) { "epgb 节目段偏移非法" }
        require(stringOffset in programmeOffset..size) { "epgb 字符串段偏移非法" }
        require(channelOffset + channelCount.toLong() * CHANNEL_SIZE <= nameRefOffset) { "epgb 频道段越界" }
        require(nameRefOffset + nameRefCount.toLong() * 4 <= programmeOffset) { "epgb 名称段越界" }
        require(programmeOffset + programmeCount.toLong() * PROGRAMME_SIZE <= stringOffset) { "epgb 节目段越界" }

        val expectedHash = u64(bytes, 64)
        val actualHash = Xxh64.hash(bytes, channelOffset.toInt(), bytes.size)
        require(expectedHash == actualHash) { "epgb 校验失败" }

        val stringOffsetsStart = stringOffset.toInt() + 4
        val stringDataStart = stringOffsetsStart + (stringCount + 1) * 4
        require(stringDataStart.toLong() <= size) { "epgb 字符串偏移表越界" }

        fun stringAt(index: Int): String {
            require(index in 0 until stringCount) { "epgb 字符串索引越界：$index" }
            val start = stringDataStart + u32(bytes, stringOffsetsStart + index * 4)
            val end = stringDataStart + u32(bytes, stringOffsetsStart + (index + 1) * 4)
            require(start in stringDataStart..end && end <= bytes.size) { "epgb 字符串越界" }
            // 6.0.1 的 CharsetDecoder 对带 arrayOffset 的切片有坑，只走堆数组路径。
            return String(bytes, start, end - start, Charsets.UTF_8)
        }

        // 节目图地址高度重复（同一节目天天同一张图），按字符串索引复用同一个 String 实例。
        val icons = HashMap<Int, String>()

        val channels = ArrayList<Epg>(channelCount)
        for (c in 0 until channelCount) {
            val base = channelOffset.toInt() + c * CHANNEL_SIZE
            val id = stringAt(u32(bytes, base))
            val logoIndex = u32(bytes, base + 4)
            val logo = if (logoIndex == NO_STRING) null else stringAt(logoIndex)
            val nameStart = u32(bytes, base + 8)
            val nameCount = u32(bytes, base + 12)
            val programmeStart = u32(bytes, base + 16)
            val programmeCountOfChannel = u32(bytes, base + 20)
            require(nameStart >= 0 && nameCount >= 0) { "epgb 频道名称段非法" }
            require(programmeStart >= 0 && programmeCountOfChannel >= 0) { "epgb 频道节目段非法" }
            require(nameStart.toLong() + nameCount <= nameRefCount) { "epgb 频道名称段越界" }
            require(programmeStart.toLong() + programmeCountOfChannel <= programmeCount) { "epgb 频道节目段越界" }

            val names = ArrayList<String>(nameCount * 2)
            for (n in 0 until nameCount) {
                val name = stringAt(u32(bytes, nameRefOffset.toInt() + (nameStart + n) * 4))
                names.add(name)
                val standardName = ChannelAlias.standardChannelName(name)
                if (standardName != name) names.add(standardName)
            }

            val programmes = ArrayList<EpgProgramme>(programmeCountOfChannel)
            for (p in 0 until programmeCountOfChannel) {
                val at = programmeOffset.toInt() + (programmeStart + p) * PROGRAMME_SIZE
                val descriptionIndex = u32(bytes, at + 20)
                val iconIndex = u32(bytes, at + 24)
                programmes.add(
                    EpgProgramme(
                        startAt = i64(bytes, at),
                        endAt = i64(bytes, at + 8),
                        title = stringAt(u32(bytes, at + 16)),
                        description = if (descriptionIndex == NO_STRING) null else stringAt(descriptionIndex),
                        icon = if (iconIndex == NO_STRING) null else icons.getOrPut(iconIndex) { stringAt(iconIndex) },
                    )
                )
            }

            channels.add(
                Epg(
                    id = id,
                    channelList = names,
                    logo = logo,
                    programmeList = EpgProgrammeList(programmes),
                )
            )
        }
        return EpgList(channels)
    }

    private fun u32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun u64(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 4].toLong() and 0xFF) shl 32) or
            ((bytes[offset + 5].toLong() and 0xFF) shl 40) or
            ((bytes[offset + 6].toLong() and 0xFF) shl 48) or
            ((bytes[offset + 7].toLong() and 0xFF) shl 56)

    private fun i64(bytes: ByteArray, offset: Int): Long = u64(bytes, offset)
}

/** xxHash64（seed 0），只用于校验 `.epgb` payload。 */
private object Xxh64 {
    private val P1 = 0x9E3779B185EBCA87uL.toLong()
    private val P2 = 0xC2B2AE3D27D4EB4FuL.toLong()
    private val P3 = 0x165667B19E3779F9uL.toLong()
    private val P4 = 0x85EBCA77C2B2AE63uL.toLong()
    private val P5 = 0x27D4EB2F165667C5uL.toLong()

    fun hash(bytes: ByteArray, from: Int, to: Int): Long {
        val length = (to - from).toLong()
        var index = from
        var h: Long

        if (to - from >= 32) {
            var v1 = P1 + P2
            var v2 = P2
            var v3 = 0L
            var v4 = -P1
            val limit = to - 32
            while (index <= limit) {
                v1 = round(v1, readLong(bytes, index))
                v2 = round(v2, readLong(bytes, index + 8))
                v3 = round(v3, readLong(bytes, index + 16))
                v4 = round(v4, readLong(bytes, index + 24))
                index += 32
            }
            h = rotl(v1, 1) + rotl(v2, 7) + rotl(v3, 12) + rotl(v4, 18)
            h = mergeRound(h, v1)
            h = mergeRound(h, v2)
            h = mergeRound(h, v3)
            h = mergeRound(h, v4)
        } else {
            h = P5
        }
        h += length

        while (to - index >= 8) {
            h = rotl(h xor round(0L, readLong(bytes, index)), 27) * P1 + P4
            index += 8
        }
        if (to - index >= 4) {
            h = rotl(h xor (readInt(bytes, index).toLong() and 0xFFFFFFFFL) * P1, 23) * P2 + P3
            index += 4
        }
        while (index < to) {
            h = rotl(h xor (bytes[index].toLong() and 0xFF) * P5, 11) * P1
            index++
        }
        return avalanche(h)
    }

    private fun round(acc: Long, input: Long): Long = rotl(acc + input * P2, 31) * P1

    private fun mergeRound(acc: Long, value: Long): Long =
        (acc xor round(0L, value)) * P1 + P4

    private fun avalanche(hash: Long): Long {
        var h = hash
        h = h xor (h ushr 33)
        h *= P2
        h = h xor (h ushr 29)
        h *= P3
        h = h xor (h ushr 32)
        return h
    }

    private fun rotl(value: Long, bits: Int): Long = (value shl bits) or (value ushr (64 - bits))

    private fun readLong(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 4].toLong() and 0xFF) shl 32) or
            ((bytes[offset + 5].toLong() and 0xFF) shl 40) or
            ((bytes[offset + 6].toLong() and 0xFF) shl 48) or
            ((bytes[offset + 7].toLong() and 0xFF) shl 56)

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}
