package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Logger
import java.io.ByteArrayOutputStream

/** WFD 接收端共用的 ES 出口（MiracastSink / WfdSinkClient 实现，直投 CastMirrorBus） */
internal interface WfdEsSink {
    fun onVideoConfig(width: Int, height: Int, sps: ByteArray, pps: ByteArray)
    fun onVideoEs(data: ByteArray)
    fun onAudioAacConfig(sampleRate: Int, channels: Int, asc: ByteArray)
    fun onAudioAacFrame(data: ByteArray)
}

private const val PAT_PID = 0
private const val STREAM_H264 = 0x1B
private const val STREAM_HEVC = 0x24
private const val STREAM_AAC = 0x0F
private const val TS_PACKET = 188
private const val TS_SYNC = 0x47

private val AAC_RATES = intArrayOf(
    96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350,
)

/** 需解析 chroma_format_idc 等扩展字段的 profile_idc（ITU-T H.264 7.3.2.1.1） */
private val HIGH_PROFILES = intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

/**
 * RTP 头剥离：返回 TS 数据 [offset, length)。动态 PT 的强校验靠 TS 同步字节 0x47；
 * 对端不发 RTP 头（裸 UDP TS）时按 188 对齐识别。
 */
internal object WfdRtp {
    fun payloadRange(b: ByteArray, len: Int): Pair<Int, Int>? {
        if (len >= 12 && (b[0].toInt() and 0xC0) == 0x80) { // RTP v2
            var off = 12 + 4 * (b[0].toInt() and 0x0F) // CSRC
            if ((b[0].toInt() and 0x10) != 0) { // extension
                if (off + 4 > len) return null
                val extLen = ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)
                off += 4 + 4 * extLen
            }
            var length = len
            if ((b[1].toInt() and 0x20) != 0) length -= b[length - 1].toInt() and 0xFF // padding
            if (off + TS_PACKET > length) return null
            if (b[off] != TS_SYNC.toByte()) return null
            return off to length - off
        }
        if (len >= TS_PACKET && b[0] == TS_SYNC.toByte() && len % TS_PACKET == 0) return 0 to len
        return null
    }
}

/** WFD 能力通告（M6），MiracastSink 与 WfdSinkClient 共用 */
internal object WfdCaps {
    const val PUBLIC_METHODS = "org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER"

    /** AAC-LC 48k/44.1k 常见码率；不含 LPCM（未实现） */
    const val AUDIO_CODECS = "AAC 00000001 00000001 00000001 0000000000E7BE00"

    /**
     * CEA 掩码 0x70E1 = 640x480p60 + 720p30/50/60 + 1080p24/25/30
     * （不含 1080p50/60，避免弱盒子被源选满帧率压垮）；H.264 CBP；VESA/HH 不支持。
     */
    const val VIDEO_FORMATS =
        "000070E1 00000000 00000000 00000001 00000000 00000000 00000000 00000000 00000000 00"
}

/** PES 重组缓冲：一个 access unit 的字节流（Video ES 即 Annex-B，帧起=PES 起） */
private class PesBuffer {
    private var buf: ByteArrayOutputStream? = null
    val isNotEmpty: Boolean get() = buf != null
    fun reset() { buf = ByteArrayOutputStream(8192) }
    fun append(p: ByteArray, from: Int, to: Int) { buf?.write(p, from, to - from) }
    fun take(): ByteArray? {
        val b = buf ?: return null
        buf = null
        return if (b.size() > 0) b.toByteArray() else null
    }
}

/** H.264 RBSP 位读取（ue/se 带截断保护） */
private class BitReader(private val data: ByteArray) {
    private var pos = 0
    fun u(n: Int): Int {
        var value = 0
        repeat(n) { value = (value shl 1) or readBit() }
        return value
    }
    private fun readBit(): Int {
        if (pos >= data.size * 8) return 0
        val bit = (data[pos / 8].toInt() shr (7 - pos % 8)) and 1
        pos++
        return bit
    }
    fun ue(): Int {
        var zeros = 0
        while (readBit() == 0 && zeros < 32) zeros++
        return (1 shl zeros) - 1 + u(zeros)
    }
    fun se(): Int {
        val k = ue()
        return if (k % 2 == 0) -(k / 2) else (k + 1) / 2
    }
}

/**
 * WFD 的 MPEG-TS 解包（PAT → PMT → H.264/AAC PES → ES），MiracastSink（P2P 服务端模式）
 * 与 WfdSinkClient（MiLink/局域网客户端模式）共用。
 *
 * 视频等带内 SPS/PPS + IDR 齐才放行（WFD 源按规范在 IDR 前带内发参数集，无需码流外
 * csd；MediaCodec csd-0/csd-1 用提取到的参数集）；音频按首个 ADTS 头推导 ASC 后逐帧剥头。
 * 无 PTS 重排（镜像流近实时）。
 */
internal class WfdTsDemux(
    private val sink: WfdEsSink,
    private val log: Logger,
) {
    private var pmtPid = -1
    private var videoPid = -1
    private var audioPid = -1
    private var pmtLogged = false
    private var hevcLogged = false
    private var adtsWarned = false
    private var videoStarted = false
    private var audioStarted = false
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private val videoPes = PesBuffer()
    private val audioPes = PesBuffer()

    fun feed(data: ByteArray, off: Int, len: Int) {
        var pos = off
        val end = off + len
        while (pos + TS_PACKET <= end) {
            if (data[pos] != TS_SYNC.toByte()) {
                pos = resync(data, pos + 1, end - TS_PACKET)
                if (pos < 0) return
                continue
            }
            handlePacket(data, pos)
            pos += TS_PACKET
        }
    }

    private fun resync(data: ByteArray, from: Int, limit: Int): Int {
        var i = from
        while (i <= limit) {
            if (data[i] == TS_SYNC.toByte()) return i
            i++
        }
        return -1
    }

    private fun handlePacket(p: ByteArray, start: Int) {
        val b1 = p[start + 1].toInt() and 0xFF
        val pid = ((b1 and 0x1F) shl 8) or (p[start + 2].toInt() and 0xFF)
        val pusi = (b1 and 0x40) != 0
        val afc = (p[start + 3].toInt() shr 4) and 0x3
        var payload = start + 4
        if (afc and 0x2 != 0) { // adaptation field
            val afLen = p[start + 4].toInt() and 0xFF
            payload = start + 5 + afLen
            if (payload >= start + TS_PACKET) return // 全 stuffing
        }
        if (afc and 0x1 == 0) return // 无 payload
        when (pid) {
            PAT_PID -> if (pusi) parsePat(p, payload)
            pmtPid -> if (pusi) parsePmt(p, payload)
            videoPid -> pesPacket(p, payload, start + TS_PACKET, pusi, videoPes, true)
            audioPid -> pesPacket(p, payload, start + TS_PACKET, pusi, audioPes, false)
        }
    }

    private fun parsePat(p: ByteArray, payloadStart: Int) {
        runCatching {
            var i = payloadStart + 1 + (p[payloadStart].toInt() and 0xFF) // 跳 pointer_field
            if (p[i].toInt() != 0x00) return // table_id != PAT
            val sectionLen = ((p[i + 1].toInt() and 0x0F) shl 8) or (p[i + 2].toInt() and 0xFF)
            val end = i + 3 + sectionLen - 4 // 去 CRC32
            var j = i + 8 // 表头(3)+TSID(2)+version(1)+sec(1)+last(1)
            while (j + 4 <= end) {
                val program = ((p[j].toInt() and 0xFF) shl 8) or (p[j + 1].toInt() and 0xFF)
                val pid = ((p[j + 2].toInt() and 0x1F) shl 8) or (p[j + 3].toInt() and 0xFF)
                if (program != 0 && pmtPid < 0) {
                    pmtPid = pid
                    log.d("PAT: program ${program} -> PMT pid 0x${Integer.toHexString(pid)}")
                }
                j += 4
            }
        }
    }

    private fun parsePmt(p: ByteArray, payloadStart: Int) {
        runCatching {
            var i = payloadStart + 1 + (p[payloadStart].toInt() and 0xFF)
            if (p[i].toInt() != 0x02) return // table_id != PMT
            val sectionLen = ((p[i + 1].toInt() and 0x0F) shl 8) or (p[i + 2].toInt() and 0xFF)
            val end = i + 3 + sectionLen - 4
            val programInfoLen = ((p[i + 10].toInt() and 0x0F) shl 8) or (p[i + 11].toInt() and 0xFF)
            var j = i + 12 + programInfoLen
            while (j + 5 <= end) {
                val streamType = p[j].toInt() and 0xFF
                val esPid = ((p[j + 1].toInt() and 0x1F) shl 8) or (p[j + 2].toInt() and 0xFF)
                val esInfoLen = ((p[j + 3].toInt() and 0x03) shl 8) or (p[j + 4].toInt() and 0xFF)
                when (streamType) {
                    STREAM_H264 -> if (videoPid < 0) videoPid = esPid
                    STREAM_AAC -> if (audioPid < 0) audioPid = esPid
                    STREAM_HEVC -> if (!hevcLogged) {
                        hevcLogged = true
                        log.w("源为 H.265(HEVC) 视频流，本实现仅支持 H.264，视频不可用")
                    }
                }
                j += 5 + esInfoLen
            }
            if (!pmtLogged && videoPid >= 0) {
                pmtLogged = true
                log.i("PMT: H.264 pid=0x${Integer.toHexString(videoPid)}" +
                    (if (audioPid >= 0) " AAC pid=0x${Integer.toHexString(audioPid)}" else "（无 AAC 音频）"))
            }
        }
    }

    private fun pesPacket(p: ByteArray, payloadStart: Int, packetEnd: Int, pusi: Boolean, buffer: PesBuffer, isVideo: Boolean) {
        if (pusi) {
            if (buffer.isNotEmpty) flushPes(buffer, isVideo)
            // PES 头：00 00 01 SID len(2) flags(2) hdrLen(1)
            if (packetEnd - payloadStart < 9) return
            if (p[payloadStart].toInt() != 0 || p[payloadStart + 1].toInt() != 0 || p[payloadStart + 2].toInt() != 1) return
            val hdrLen = p[payloadStart + 8].toInt() and 0xFF
            val dataStart = payloadStart + 9 + hdrLen
            if (dataStart > packetEnd) return
            buffer.reset()
            buffer.append(p, dataStart, packetEnd)
        } else {
            buffer.append(p, payloadStart, packetEnd)
        }
    }

    private fun flushPes(buffer: PesBuffer, isVideo: Boolean) {
        val es = buffer.take() ?: return
        if (isVideo) videoEs(es) else audioEs(es)
    }

    private fun videoEs(chunk: ByteArray) {
        if (!videoStarted) {
            scanParameterSets(chunk)
            val s = sps
            val q = pps
            if (s == null || q == null || !hasIdr(chunk)) return // 等参数集 + IDR 齐再起播
            videoStarted = true
            val dims = parseSpsSize(s)
            sink.onVideoConfig(dims?.first ?: 1280, dims?.second ?: 720, s, q)
        }
        sink.onVideoEs(chunk)
    }

    /** 扫描带内参数集（NAL 7=SPS/8=PPS），统一存 4 字节起始码版本（MediaCodec csd 约定） */
    private fun scanParameterSets(chunk: ByteArray) {
        val n = chunk.size
        var i = 0
        while (i + 5 <= n) {
            if (chunk[i] == 0.toByte() && chunk[i + 1] == 0.toByte() && chunk[i + 2] == 1.toByte()) {
                val nalType = chunk[i + 3].toInt() and 0x1F
                var next = n
                var j = i + 3
                while (j + 3 <= n) {
                    if (chunk[j] == 0.toByte() && chunk[j + 1] == 0.toByte() && chunk[j + 2] == 1.toByte()) {
                        next = j; break
                    }
                    j++
                }
                if (nalType == 7 || nalType == 8) {
                    var end = next
                    // 吞掉本 NAL 与下一 4 字节起始码之间的前导 0
                    while (end > i + 4 && chunk[end - 1] == 0.toByte()) end--
                    val bodyLen = end - (i + 3)
                    val nal = ByteArray(4 + bodyLen)
                    nal[0] = 0; nal[1] = 0; nal[2] = 0; nal[3] = 1
                    System.arraycopy(chunk, i + 3, nal, 4, bodyLen)
                    if (nalType == 7) sps = nal else pps = nal
                }
                i = next
            } else {
                i++
            }
        }
    }

    private fun hasIdr(chunk: ByteArray): Boolean {
        val n = chunk.size
        var i = 0
        while (i + 5 <= n) {
            if (chunk[i] == 0.toByte() && chunk[i + 1] == 0.toByte() && chunk[i + 2] == 1.toByte()) {
                if ((chunk[i + 3].toInt() and 0x1F) == 5) return true
                i += 3
            } else {
                i++
            }
        }
        return false
    }

    private fun audioEs(chunk: ByteArray) {
        if (!audioStarted) {
            val adts = findAdts(chunk)
            if (adts == null) {
                if (!adtsWarned) {
                    adtsWarned = true
                    log.w("音频 PES 非 ADTS AAC（LPCM 等未实现），音频跳过")
                }
                return
            }
            val (profile, freqIdx, channels) = adts
            if (freqIdx >= AAC_RATES.size || channels == 0 || channels == 7) {
                adtsWarned = true
                log.w("ADTS 频率/声道非法（freqIdx=${freqIdx} ch=${channels}），音频跳过")
                return
            }
            audioStarted = true
            // ADTS profile 字段 +1 = audioObjectType（1=LC -> 2）；GASpecific 3 bit 全 0
            val ascValue = ((profile + 1) shl 11) or (freqIdx shl 7) or (channels shl 3)
            sink.onAudioAacConfig(AAC_RATES[freqIdx], channels, byteArrayOf((ascValue shr 8).toByte(), ascValue.toByte()))
        }
        feedAdtsFrames(chunk)
    }

    private fun findAdts(chunk: ByteArray): Triple<Int, Int, Int>? {
        val n = chunk.size
        var i = 0
        while (i + 7 <= n) {
            if (chunk[i] == 0xFF.toByte() && (chunk[i + 1].toInt() and 0xF6) == 0xF0) {
                // profile 在 ADTS 第 3 字节（i+2）高 2 位；i+1 是同步字+ID/layer，恒为 0xFx
                val profile = (chunk[i + 2].toInt() shr 6) and 0x3
                val freqIdx = (chunk[i + 2].toInt() shr 2) and 0xF
                val channels = ((chunk[i + 2].toInt() and 0x1) shl 2) or ((chunk[i + 3].toInt() shr 6) and 0x3)
                return Triple(profile, freqIdx, channels)
            }
            i++
        }
        return null
    }

    private fun feedAdtsFrames(chunk: ByteArray) {
        val n = chunk.size
        var i = 0
        while (i + 7 <= n) {
            if (chunk[i] != 0xFF.toByte() || (chunk[i + 1].toInt() and 0xF6) != 0xF0) {
                i++
                continue
            }
            val frameLen = ((chunk[i + 3].toInt() and 0x3) shl 11) or
                ((chunk[i + 4].toInt() and 0xFF) shl 3) or
                ((chunk[i + 5].toInt() and 0xFF) shr 5)
            val hdrLen = if ((chunk[i + 1].toInt() and 0x1) == 1) 7 else 9 // protection_absent
            if (frameLen <= hdrLen || i + frameLen > n) break // 残帧/截断，丢弃
            sink.onAudioAacFrame(chunk.copyOfRange(i + hdrLen, i + frameLen))
            i += frameLen
        }
    }

    /** 从带起始码的 SPS 解析像素尺寸；失败返回 null（调用方用名义尺寸，csd 仍真实） */
    private fun parseSpsSize(spsWithStartCode: ByteArray): Pair<Int, Int>? = runCatching {
        val body = spsWithStartCode.copyOfRange(4, spsWithStartCode.size)
        // 去 emulation prevention（00 00 03 -> 00 00）
        val rbsp = ByteArray(body.size)
        var o = 0
        var i = 0
        while (i < body.size) {
            if (i + 2 < body.size && body[i] == 0.toByte() && body[i + 1] == 0.toByte() && body[i + 2] == 3.toByte()) {
                rbsp[o++] = 0; rbsp[o++] = 0; i += 3
            } else {
                rbsp[o++] = body[i]; i++
            }
        }
        val bits = BitReader(rbsp.copyOf(o))
        val profile = bits.u(8)
        bits.u(8) // constraint flags + reserved
        bits.u(8) // level_idc
        bits.ue() // seq_parameter_set_id
        var chromaFormat = 1 // 未指明时默认 4:2:0
        if (profile in HIGH_PROFILES) {
            chromaFormat = bits.ue()
            if (chromaFormat == 3) bits.u(1) // separate_colour_plane
            bits.ue() // bit_depth_luma_minus8
            bits.ue() // bit_depth_chroma_minus8
            bits.u(1) // qpprime_y_zero_transform_bypass
            if (bits.u(1) != 0) return@runCatching null // scaling list 不解析（罕见）
        }
        bits.ue() // log2_max_frame_num_minus4
        when (bits.ue()) { // pic_order_cnt_type
            0 -> bits.ue()
            1 -> { bits.u(1); bits.se(); bits.se() }
        }
        bits.ue() // max_num_ref_frames
        bits.u(1) // gaps_in_frame_num_value_allowed
        val widthMbs = bits.ue() + 1
        val heightMapUnits = bits.ue() + 1
        val frameMbsOnly = bits.u(1)
        if (frameMbsOnly == 0) bits.u(1) // mb_adaptive_frame_field
        bits.u(1) // direct_8x8_inference
        var cropL = 0; var cropR = 0; var cropT = 0; var cropB = 0
        if (bits.u(1) == 1) { cropL = bits.ue(); cropR = bits.ue(); cropT = bits.ue(); cropB = bits.ue() }
        var width = widthMbs * 16
        var height = heightMapUnits * 16 * (2 - frameMbsOnly)
        // crop unit：4:2:0 ->(2,2)；4:2:2 ->(2,1)；4:4:4/mono ->(1,1)
        val cropX = if (chromaFormat == 0 || chromaFormat == 3) 1 else 2
        val cropY = if (chromaFormat == 1) 2 else 1
        width -= (cropL + cropR) * cropX
        height -= (cropT + cropB) * cropY
        if (width <= 0 || height <= 0) null else Pair(width, height)
    }.getOrNull()
}
