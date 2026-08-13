package tv.danmaku.ijk.media.player;

import android.os.Bundle;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Locale;

@SuppressWarnings("SameParameterValue")
public class IjkMediaMeta {
    public static final int IJKM_SCHEMA_VERSION = 2;
    public static final String IJKM_KEY_SCHEMA_VERSION = "schema_version";
    public static final String IJKM_KEY_NATIVE_INSTANCE_ID = "native_instance_id";
    public static final String IJKM_KEY_SOURCE_GENERATION = "source_generation";
    public static final String IJKM_KEY_VIDEO_COMPONENT_EPOCH = "video_component_epoch";
    public static final String IJKM_KEY_AUDIO_COMPONENT_EPOCH = "audio_component_epoch";
    public static final String IJKM_KEY_REVISION = "revision";
    public static final String IJKM_KEY_SNAPSHOT_STATE = "snapshot_state";
    public static final String IJKM_VAL_SNAPSHOT_STATE_EMPTY = "empty";
    public static final String IJKM_VAL_SNAPSHOT_STATE_OPENING = "opening";
    public static final String IJKM_VAL_SNAPSHOT_STATE_SOURCE_READY = "source_ready";
    public static final String IJKM_VAL_SNAPSHOT_STATE_COMPONENTS_READY = "components_ready";
    public static final String IJKM_VAL_SNAPSHOT_STATE_RUNNING = "running";
    public static final String IJKM_VAL_SNAPSHOT_STATE_ENDED = "ended";
    public static final String IJKM_VAL_SNAPSHOT_STATE_ERROR = "error";
    public static final String IJKM_KEY_VIDEO_DECODER_MODULE = "video_decoder_module";
    public static final String IJKM_KEY_VIDEO_DECODER_IMPL = "video_decoder_impl";
    public static final String IJKM_KEY_AUDIO_DECODER_MODULE = "audio_decoder_module";
    public static final String IJKM_KEY_AUDIO_DECODER_IMPL = "audio_decoder_impl";
    public static final String IJKM_KEY_AUDIO_OUTPUT_BACKEND = "audio_output_backend";
    public static final String IJKM_KEY_AUDIO_OUTPUT_ENCODING = "audio_output_encoding";
    public static final String IJKM_KEY_AUDIO_ENCODED_PASSTHROUGH = "audio_encoded_passthrough";
    public static final String IJKM_KEY_AUDIO_PASSTHROUGH_REQUESTED = "audio_passthrough_requested";
    public static final String IJKM_KEY_AUDIO_PASSTHROUGH_SOURCE_FORMAT = "audio_passthrough_source_format";
    public static final String IJKM_KEY_AUDIO_DIRECT_BITSTREAM_SUPPORTED = "audio_direct_bitstream_supported";
    public static final String IJKM_KEY_AUDIO_PASSTHROUGH_CONFIGURED = "audio_passthrough_configured";
    public static final String IJKM_KEY_AUDIO_PASSTHROUGH_REJECTION_REASON = "audio_passthrough_rejection_reason";
    public static final String IJKM_KEY_AUDIO_OUTPUT_WRITE_OBSERVED = "audio_output_write_observed";
    public static final String IJKM_KEY_MEDIACODEC_SELECTED = "mediacodec_selected";
    public static final String IJKM_KEY_MEDIACODEC_NAME = "mediacodec_name";
    public static final String IJKM_KEY_MEDIACODEC_FORMAT_SUPPORTED = "mediacodec_format_supported";
    public static final String IJKM_KEY_MEDIACODEC_CONFIGURED = "mediacodec_configured";
    public static final String IJKM_KEY_MEDIACODEC_STARTED = "mediacodec_started";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_MIME = "mediacodec_input_mime";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_PROFILE = "mediacodec_input_profile";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_LEVEL = "mediacodec_input_level";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_COLOR_STANDARD = "mediacodec_input_color_standard";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_COLOR_TRANSFER = "mediacodec_input_color_transfer";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_COLOR_RANGE = "mediacodec_input_color_range";
    public static final String IJKM_KEY_MEDIACODEC_INPUT_HDR_STATIC_INFO = "mediacodec_input_hdr_static_info";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_FORMAT_OBSERVED = "mediacodec_output_format_observed";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_WIDTH = "mediacodec_output_width";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_HEIGHT = "mediacodec_output_height";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_FORMAT = "mediacodec_output_color_format";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_STANDARD = "mediacodec_output_color_standard";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_TRANSFER = "mediacodec_output_color_transfer";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_RANGE = "mediacodec_output_color_range";
    public static final String IJKM_KEY_MEDIACODEC_OUTPUT_HDR_STATIC_INFO = "mediacodec_output_hdr_static_info";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_PROFILE_CONFIGURED = "mediacodec_hdr10_plus_profile_configured";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_TRANSPORT = "mediacodec_hdr10_plus_transport";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_IN_BAND_PRESENT = "mediacodec_hdr10_plus_in_band_present";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_IN_BAND_INJECTED = "mediacodec_hdr10_plus_in_band_injected";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_AU_QUEUED = "mediacodec_hdr10_plus_au_queued";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_OUTPUT_OBSERVED = "mediacodec_hdr10_plus_output_observed";
    public static final String IJKM_KEY_MEDIACODEC_HDR10_PLUS_SURFACE_SUBMITTED = "mediacodec_hdr10_plus_surface_submitted";
    public static final String IJKM_KEY_MEDIACODEC_DOVI_DIRECT_CONFIGURED = "mediacodec_dovi_direct_configured";
    public static final String IJKM_KEY_MEDIACODEC_DOVI_OUTPUT_OBSERVED = "mediacodec_dovi_output_observed";
    public static final String IJKM_KEY_MEDIACODEC_DOVI_SURFACE_SUBMITTED = "mediacodec_dovi_surface_submitted";
    public static final String IJKM_KEY_SOFTWARE_TONEMAP_CONFIGURED = "software_tonemap_configured";
    public static final String IJKM_KEY_SOFTWARE_TONEMAP_OUTPUT_SWAP_OBSERVED = "software_tonemap_output_swap_observed";
    public static final String IJKM_KEY_SOFTWARE_TONEMAP_TRANSFER = "software_tonemap_transfer";
    public static final String IJKM_KEY_SURFACE_SUBMITTED = "surface_submitted";
    // media meta
    public static final String IJKM_KEY_FORMAT = "format";
    public static final String IJKM_KEY_DURATION_US = "duration_us";
    public static final String IJKM_KEY_START_US = "start_us";
    public static final String IJKM_KEY_BITRATE = "bitrate";
    public static final String IJKM_KEY_VIDEO_STREAM = "video";
    public static final String IJKM_KEY_AUDIO_STREAM = "audio";
    public static final String IJKM_KEY_TIMEDTEXT_STREAM = "timedtext";

    // stream meta
    public static final String IJKM_KEY_TYPE = "type";
    public static final String IJKM_VAL_TYPE__VIDEO = "video";
    public static final String IJKM_VAL_TYPE__AUDIO = "audio";
    public static final String IJKM_VAL_TYPE__TIMEDTEXT = "timedtext";
    public static final String IJKM_VAL_TYPE__UNKNOWN = "unknown";
    public static final String IJKM_KEY_LANGUAGE = "language";
    public static final String IJKM_KEY_TITLE = "title";
    public static final String IJKM_KEY_STREAM_INDEX = "index";

    public static final String IJKM_KEY_CODEC_NAME = "codec_name";
    public static final String IJKM_KEY_CODEC_PROFILE = "codec_profile";
    public static final String IJKM_KEY_CODEC_LEVEL = "codec_level";
    public static final String IJKM_KEY_CODEC_LONG_NAME = "codec_long_name";
    public static final String IJKM_KEY_CODEC_PIXEL_FORMAT = "codec_pixel_format";
    public static final String IJKM_KEY_CODEC_PROFILE_ID = "codec_profile_id";
    public static final String IJKM_KEY_BIT_DEPTH = "bit_depth";
    public static final String IJKM_KEY_COLOR_PRIMARIES = "color_primaries";
    public static final String IJKM_KEY_COLOR_TRANSFER = "color_transfer";
    public static final String IJKM_KEY_COLOR_MATRIX = "color_matrix";
    public static final String IJKM_KEY_COLOR_RANGE = "color_range";
    public static final String IJKM_KEY_HDR_FORMAT = "hdr_format";
    public static final String IJKM_KEY_MASTERING_DISPLAY_PRESENT = "mastering_display_present";
    public static final String IJKM_KEY_MASTERING_DISPLAY_RED_X = "mastering_display_red_x";
    public static final String IJKM_KEY_MASTERING_DISPLAY_RED_Y = "mastering_display_red_y";
    public static final String IJKM_KEY_MASTERING_DISPLAY_GREEN_X = "mastering_display_green_x";
    public static final String IJKM_KEY_MASTERING_DISPLAY_GREEN_Y = "mastering_display_green_y";
    public static final String IJKM_KEY_MASTERING_DISPLAY_BLUE_X = "mastering_display_blue_x";
    public static final String IJKM_KEY_MASTERING_DISPLAY_BLUE_Y = "mastering_display_blue_y";
    public static final String IJKM_KEY_MASTERING_DISPLAY_WHITE_X = "mastering_display_white_x";
    public static final String IJKM_KEY_MASTERING_DISPLAY_WHITE_Y = "mastering_display_white_y";
    public static final String IJKM_KEY_MASTERING_DISPLAY_MIN_LUMINANCE = "mastering_display_min_luminance";
    public static final String IJKM_KEY_MASTERING_DISPLAY_MAX_LUMINANCE = "mastering_display_max_luminance";
    public static final String IJKM_KEY_CONTENT_LIGHT_PRESENT = "content_light_present";
    public static final String IJKM_KEY_MAX_CLL = "max_cll";
    public static final String IJKM_KEY_MAX_FALL = "max_fall";
    public static final String IJKM_KEY_HDR10_PLUS_PRESENT = "hdr10_plus_present";
    public static final String IJKM_KEY_HDR10_PLUS_TRANSPORT = "hdr10_plus_transport";
    public static final String IJKM_KEY_DOVI_PRESENT = "dovi_present";
    public static final String IJKM_KEY_DOVI_PROFILE = "dovi_profile";
    public static final String IJKM_KEY_DOVI_LEVEL = "dovi_level";
    public static final String IJKM_KEY_DOVI_RPU_PRESENT = "dovi_rpu_present";
    public static final String IJKM_KEY_DOVI_EL_PRESENT = "dovi_el_present";
    public static final String IJKM_KEY_DOVI_BL_PRESENT = "dovi_bl_present";
    public static final String IJKM_KEY_DOVI_BL_SIGNAL_COMPATIBILITY_ID = "dovi_bl_signal_compatibility_id";
    public static final String IJKM_KEY_ATMOS_PRESENT = "atmos_present";
    public static final String IJKM_KEY_ATMOS_EVIDENCE = "atmos_evidence";

    // stream: video
    public static final String IJKM_KEY_WIDTH = "width";
    public static final String IJKM_KEY_HEIGHT = "height";
    public static final String IJKM_KEY_FPS_NUM = "fps_num";
    public static final String IJKM_KEY_FPS_DEN = "fps_den";
    public static final String IJKM_KEY_TBR_NUM = "tbr_num";
    public static final String IJKM_KEY_TBR_DEN = "tbr_den";
    public static final String IJKM_KEY_SAR_NUM = "sar_num";
    public static final String IJKM_KEY_SAR_DEN = "sar_den";
    public static final String IJKM_KEY_FIELD_ORDER = "field_order";
    // stream: audio
    public static final String IJKM_KEY_SAMPLE_RATE = "sample_rate";
    public static final String IJKM_KEY_CHANNEL_COUNT = "channel_count";
    public static final String IJKM_KEY_CHANNEL_LAYOUT = "channel_layout";

    public static final String IJKM_KEY_STREAMS = "streams";

    public static final long AV_CH_FRONT_LEFT = 0x00000001;
    public static final long AV_CH_FRONT_RIGHT = 0x00000002;
    public static final long AV_CH_FRONT_CENTER = 0x00000004;
    public static final long AV_CH_LOW_FREQUENCY = 0x00000008;
    public static final long AV_CH_BACK_LEFT = 0x00000010;
    public static final long AV_CH_BACK_RIGHT = 0x00000020;
    public static final long AV_CH_FRONT_LEFT_OF_CENTER = 0x00000040;
    public static final long AV_CH_FRONT_RIGHT_OF_CENTER = 0x00000080;
    public static final long AV_CH_BACK_CENTER = 0x00000100;
    public static final long AV_CH_SIDE_LEFT = 0x00000200;
    public static final long AV_CH_SIDE_RIGHT = 0x00000400;
    public static final long AV_CH_TOP_CENTER = 0x00000800;
    public static final long AV_CH_TOP_FRONT_LEFT = 0x00001000;
    public static final long AV_CH_TOP_FRONT_CENTER = 0x00002000;
    public static final long AV_CH_TOP_FRONT_RIGHT = 0x00004000;
    public static final long AV_CH_TOP_BACK_LEFT = 0x00008000;
    public static final long AV_CH_TOP_BACK_CENTER = 0x00010000;
    public static final long AV_CH_TOP_BACK_RIGHT = 0x00020000;
    public static final long AV_CH_STEREO_LEFT = 0x20000000;
    public static final long AV_CH_STEREO_RIGHT = 0x40000000;
    public static final long AV_CH_WIDE_LEFT = 0x0000000080000000L;
    public static final long AV_CH_WIDE_RIGHT = 0x0000000100000000L;
    public static final long AV_CH_SURROUND_DIRECT_LEFT = 0x0000000200000000L;
    public static final long AV_CH_SURROUND_DIRECT_RIGHT = 0x0000000400000000L;
    public static final long AV_CH_LOW_FREQUENCY_2 = 0x0000000800000000L;
    public static final long AV_CH_TOP_SIDE_LEFT = 0x0000001000000000L;
    public static final long AV_CH_TOP_SIDE_RIGHT = 0x0000002000000000L;
    public static final long AV_CH_BOTTOM_FRONT_CENTER = 0x0000004000000000L;
    public static final long AV_CH_BOTTOM_FRONT_LEFT = 0x0000008000000000L;
    public static final long AV_CH_BOTTOM_FRONT_RIGHT = 0x0000010000000000L;

    public static final long AV_CH_LAYOUT_MONO = (AV_CH_FRONT_CENTER);
    public static final long AV_CH_LAYOUT_STEREO = (AV_CH_FRONT_LEFT | AV_CH_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_2POINT1 = (AV_CH_LAYOUT_STEREO | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_2_1 = (AV_CH_LAYOUT_STEREO | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_SURROUND = (AV_CH_LAYOUT_STEREO | AV_CH_FRONT_CENTER);
    public static final long AV_CH_LAYOUT_3POINT1 = (AV_CH_LAYOUT_SURROUND | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_4POINT0 = (AV_CH_LAYOUT_SURROUND | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_4POINT1 = (AV_CH_LAYOUT_4POINT0 | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_2_2 = (AV_CH_LAYOUT_STEREO
            | AV_CH_SIDE_LEFT | AV_CH_SIDE_RIGHT);
    public static final long AV_CH_LAYOUT_QUAD = (AV_CH_LAYOUT_STEREO
            | AV_CH_BACK_LEFT | AV_CH_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_5POINT0 = (AV_CH_LAYOUT_SURROUND
            | AV_CH_SIDE_LEFT | AV_CH_SIDE_RIGHT);
    public static final long AV_CH_LAYOUT_5POINT1 = (AV_CH_LAYOUT_5POINT0 | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_5POINT0_BACK = (AV_CH_LAYOUT_SURROUND
            | AV_CH_BACK_LEFT | AV_CH_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_5POINT1_BACK = (AV_CH_LAYOUT_5POINT0_BACK | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_6POINT0 = (AV_CH_LAYOUT_5POINT0 | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_6POINT0_FRONT = (AV_CH_LAYOUT_2_2
            | AV_CH_FRONT_LEFT_OF_CENTER | AV_CH_FRONT_RIGHT_OF_CENTER);
    public static final long AV_CH_LAYOUT_HEXAGONAL = (AV_CH_LAYOUT_5POINT0_BACK | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_3POINT1POINT2 = (AV_CH_LAYOUT_3POINT1
            | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_6POINT1 = (AV_CH_LAYOUT_5POINT1 | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_6POINT1_BACK = (AV_CH_LAYOUT_5POINT1_BACK | AV_CH_BACK_CENTER);
    public static final long AV_CH_LAYOUT_6POINT1_FRONT = (AV_CH_LAYOUT_6POINT0_FRONT | AV_CH_LOW_FREQUENCY);
    public static final long AV_CH_LAYOUT_7POINT0 = (AV_CH_LAYOUT_5POINT0
            | AV_CH_BACK_LEFT | AV_CH_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_7POINT0_FRONT = (AV_CH_LAYOUT_5POINT0
            | AV_CH_FRONT_LEFT_OF_CENTER | AV_CH_FRONT_RIGHT_OF_CENTER);
    public static final long AV_CH_LAYOUT_7POINT1 = (AV_CH_LAYOUT_5POINT1
            | AV_CH_BACK_LEFT | AV_CH_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_7POINT1_WIDE = (AV_CH_LAYOUT_5POINT1
            | AV_CH_FRONT_LEFT_OF_CENTER | AV_CH_FRONT_RIGHT_OF_CENTER);
    public static final long AV_CH_LAYOUT_7POINT1_WIDE_BACK = (AV_CH_LAYOUT_5POINT1_BACK
            | AV_CH_FRONT_LEFT_OF_CENTER | AV_CH_FRONT_RIGHT_OF_CENTER);
    public static final long AV_CH_LAYOUT_5POINT1POINT2_BACK = (AV_CH_LAYOUT_5POINT1_BACK
            | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_OCTAGONAL = (AV_CH_LAYOUT_5POINT0
            | AV_CH_BACK_LEFT | AV_CH_BACK_CENTER | AV_CH_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_CUBE = (AV_CH_LAYOUT_QUAD
            | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT
            | AV_CH_TOP_BACK_LEFT | AV_CH_TOP_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_5POINT1POINT4_BACK = (AV_CH_LAYOUT_5POINT1POINT2_BACK
            | AV_CH_TOP_BACK_LEFT | AV_CH_TOP_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_7POINT1POINT2 = (AV_CH_LAYOUT_7POINT1
            | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_7POINT1POINT4_BACK = (AV_CH_LAYOUT_7POINT1POINT2
            | AV_CH_TOP_BACK_LEFT | AV_CH_TOP_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_HEXADECAGONAL = (AV_CH_LAYOUT_OCTAGONAL
            | AV_CH_WIDE_LEFT | AV_CH_WIDE_RIGHT
            | AV_CH_TOP_BACK_LEFT | AV_CH_TOP_BACK_RIGHT | AV_CH_TOP_BACK_CENTER
            | AV_CH_TOP_FRONT_CENTER | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_STEREO_DOWNMIX = (AV_CH_STEREO_LEFT | AV_CH_STEREO_RIGHT);
    public static final long AV_CH_LAYOUT_9POINT0 = (AV_CH_LAYOUT_OCTAGONAL | AV_CH_TOP_CENTER);
    public static final long AV_CH_LAYOUT_10POINT2 = (AV_CH_LAYOUT_7POINT1
            | AV_CH_TOP_FRONT_LEFT | AV_CH_TOP_FRONT_RIGHT
            | AV_CH_TOP_BACK_LEFT | AV_CH_TOP_BACK_RIGHT);
    public static final long AV_CH_LAYOUT_22POINT2 = (AV_CH_LAYOUT_7POINT1POINT4_BACK
            | AV_CH_FRONT_LEFT_OF_CENTER | AV_CH_FRONT_RIGHT_OF_CENTER
            | AV_CH_BACK_CENTER | AV_CH_LOW_FREQUENCY_2
            | AV_CH_TOP_FRONT_CENTER | AV_CH_TOP_CENTER
            | AV_CH_TOP_SIDE_LEFT | AV_CH_TOP_SIDE_RIGHT | AV_CH_TOP_BACK_CENTER
            | AV_CH_BOTTOM_FRONT_CENTER | AV_CH_BOTTOM_FRONT_LEFT
            | AV_CH_BOTTOM_FRONT_RIGHT);
    public static final long AV_CH_LAYOUT_7POINT1_TOP_BACK = AV_CH_LAYOUT_5POINT1POINT2_BACK;

    public static final int FF_PROFILE_H264_CONSTRAINED = (1<<9);  // 8+1; constraint_set1_flag
    public static final int FF_PROFILE_H264_INTRA = (1<<11);       // 8+3; constraint_set3_flag

    public static final int FF_PROFILE_H264_BASELINE = 66;
    public static final int FF_PROFILE_H264_CONSTRAINED_BASELINE = (66|FF_PROFILE_H264_CONSTRAINED);
    public static final int FF_PROFILE_H264_MAIN = 77;
    public static final int FF_PROFILE_H264_EXTENDED = 88;
    public static final int FF_PROFILE_H264_HIGH = 100;
    public static final int FF_PROFILE_H264_HIGH_10 = 110;
    public static final int FF_PROFILE_H264_HIGH_10_INTRA = (110|FF_PROFILE_H264_INTRA);
    public static final int FF_PROFILE_H264_HIGH_422 = 122;
    public static final int FF_PROFILE_H264_HIGH_422_INTRA = (122|FF_PROFILE_H264_INTRA);
    public static final int FF_PROFILE_H264_HIGH_444 = 144;
    public static final int FF_PROFILE_H264_HIGH_444_PREDICTIVE = 244;
    public static final int FF_PROFILE_H264_HIGH_444_INTRA = (244|FF_PROFILE_H264_INTRA);
    public static final int FF_PROFILE_H264_CAVLC_444 = 44;

    public static final int AV_FIELD_UNKNOWN = 0;
    public static final int AV_FIELD_PROGRESSIVE = 1;
    public static final int AV_FIELD_TT = 2;
    public static final int AV_FIELD_BB = 3;
    public static final int AV_FIELD_TB = 4;
    public static final int AV_FIELD_BT = 5;

    public Bundle mMediaMeta;

    public String mFormat;
    public long mDurationUS;
    public long mStartUS;
    public long mBitrate;
    public int mSchemaVersion;
    public long mNativeInstanceId;
    public long mSourceGeneration;
    public long mVideoComponentEpoch;
    public long mAudioComponentEpoch;
    public long mRevision;
    public String mSnapshotState;
    public String mVideoDecoderModule;
    public String mVideoDecoderImpl;
    public String mAudioDecoderModule;
    public String mAudioDecoderImpl;
    public String mAudioOutputBackend;
    public String mAudioOutputEncoding;
    public Boolean mAudioEncodedPassthrough;
    public Boolean mAudioPassthroughRequested;
    public String mAudioPassthroughSourceFormat;
    public Boolean mAudioDirectBitstreamSupported;
    public Boolean mAudioPassthroughConfigured;
    public String mAudioPassthroughRejectionReason;
    public Boolean mAudioOutputWriteObserved;
    public Boolean mMediaCodecSelected;
    public String mMediaCodecName;
    public Boolean mMediaCodecFormatSupported;
    public Boolean mMediaCodecConfigured;
    public Boolean mMediaCodecStarted;
    public String mMediaCodecInputMime;
    public Integer mMediaCodecInputProfile;
    public Integer mMediaCodecInputLevel;
    public Integer mMediaCodecInputColorStandard;
    public Integer mMediaCodecInputColorTransfer;
    public Integer mMediaCodecInputColorRange;
    public Boolean mMediaCodecInputHdrStaticInfo;
    public Boolean mMediaCodecOutputFormatObserved;
    public Integer mMediaCodecOutputWidth;
    public Integer mMediaCodecOutputHeight;
    public Integer mMediaCodecOutputColorFormat;
    public Integer mMediaCodecOutputColorStandard;
    public Integer mMediaCodecOutputColorTransfer;
    public Integer mMediaCodecOutputColorRange;
    public Boolean mMediaCodecOutputHdrStaticInfo;
    public Boolean mMediaCodecHdr10PlusProfileConfigured;
    public String mMediaCodecHdr10PlusTransport;
    public Boolean mMediaCodecHdr10PlusInBandPresent;
    public Boolean mMediaCodecHdr10PlusInBandInjected;
    public Boolean mMediaCodecHdr10PlusAuQueued;
    public Boolean mMediaCodecHdr10PlusOutputObserved;
    public Boolean mMediaCodecHdr10PlusSurfaceSubmitted;
    public Boolean mMediaCodecDoviDirectConfigured;
    public Boolean mMediaCodecDoviOutputObserved;
    public Boolean mMediaCodecDoviSurfaceSubmitted;
    public Boolean mSoftwareTonemapConfigured;
    public Boolean mSoftwareTonemapOutputSwapObserved;
    public String mSoftwareTonemapTransfer;
    public Boolean mSurfaceSubmitted;

    public final ArrayList<IjkStreamMeta> mStreams = new ArrayList<IjkStreamMeta>();
    public IjkStreamMeta mVideoStream;
    public IjkStreamMeta mAudioStream;

    public String getString(String key) {
        Object value = mMediaMeta.get(key);
        return value == null ? null : String.valueOf(value);
    }

    public int getInt(String key) {
        return getInt(key, 0);
    }

    public int getInt(String key, int defaultValue) {
        Object rawValue = mMediaMeta.get(key);
        if (rawValue instanceof Number)
            return ((Number) rawValue).intValue();
        String value = rawValue == null ? null : String.valueOf(rawValue);
        if (TextUtils.isEmpty(value))
            return defaultValue;

        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public long getLong(String key) {
        return getLong(key, 0);
    }

    public long getLong(String key, long defaultValue) {
        Object rawValue = mMediaMeta.get(key);
        if (rawValue instanceof Number)
            return ((Number) rawValue).longValue();
        String value = rawValue == null ? null : String.valueOf(rawValue);
        if (TextUtils.isEmpty(value))
            return defaultValue;

        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public ArrayList<Bundle> getParcelableArrayList(String key) {
        return mMediaMeta.getParcelableArrayList(key);
    }

    public String getDurationInline() {
        long duration = mDurationUS + 5000;
        long secs = duration / 1000000;
        long mins = secs / 60;
        secs %= 60;
        long hours = mins / 60;
        mins %= 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs);
    }

    public static IjkMediaMeta parse(Bundle mediaMeta) {
        if (mediaMeta == null)
            return null;

        IjkMediaMeta meta = new IjkMediaMeta();
        meta.mMediaMeta = mediaMeta;

        meta.mFormat = meta.getString(IJKM_KEY_FORMAT);
        meta.mSchemaVersion = meta.getInt(IJKM_KEY_SCHEMA_VERSION, 1);
        meta.mNativeInstanceId = meta.getLong(IJKM_KEY_NATIVE_INSTANCE_ID, 0);
        meta.mSourceGeneration = meta.getLong(IJKM_KEY_SOURCE_GENERATION, 0);
        meta.mVideoComponentEpoch = meta.getLong(IJKM_KEY_VIDEO_COMPONENT_EPOCH, 0);
        meta.mAudioComponentEpoch = meta.getLong(IJKM_KEY_AUDIO_COMPONENT_EPOCH, 0);
        meta.mRevision = meta.getLong(IJKM_KEY_REVISION, 0);
        meta.mSnapshotState = meta.getString(IJKM_KEY_SNAPSHOT_STATE);
        meta.mVideoDecoderModule = meta.getString(IJKM_KEY_VIDEO_DECODER_MODULE);
        meta.mVideoDecoderImpl = meta.getString(IJKM_KEY_VIDEO_DECODER_IMPL);
        meta.mAudioDecoderModule = meta.getString(IJKM_KEY_AUDIO_DECODER_MODULE);
        meta.mAudioDecoderImpl = meta.getString(IJKM_KEY_AUDIO_DECODER_IMPL);
        meta.mAudioOutputBackend = meta.getString(IJKM_KEY_AUDIO_OUTPUT_BACKEND);
        meta.mAudioOutputEncoding = meta.getString(IJKM_KEY_AUDIO_OUTPUT_ENCODING);
        if (mediaMeta.containsKey(IJKM_KEY_AUDIO_ENCODED_PASSTHROUGH))
            meta.mAudioEncodedPassthrough = meta.getInt(IJKM_KEY_AUDIO_ENCODED_PASSTHROUGH) != 0;
        meta.mAudioPassthroughRequested = meta.getOptionalBoolean(IJKM_KEY_AUDIO_PASSTHROUGH_REQUESTED);
        meta.mAudioPassthroughSourceFormat = meta.getString(IJKM_KEY_AUDIO_PASSTHROUGH_SOURCE_FORMAT);
        meta.mAudioDirectBitstreamSupported = meta.getOptionalBoolean(IJKM_KEY_AUDIO_DIRECT_BITSTREAM_SUPPORTED);
        meta.mAudioPassthroughConfigured = meta.getOptionalBoolean(IJKM_KEY_AUDIO_PASSTHROUGH_CONFIGURED);
        meta.mAudioPassthroughRejectionReason = meta.getString(IJKM_KEY_AUDIO_PASSTHROUGH_REJECTION_REASON);
        meta.mAudioOutputWriteObserved = meta.getOptionalBoolean(IJKM_KEY_AUDIO_OUTPUT_WRITE_OBSERVED);
        meta.mMediaCodecSelected = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_SELECTED);
        meta.mMediaCodecName = meta.getString(IJKM_KEY_MEDIACODEC_NAME);
        meta.mMediaCodecFormatSupported = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_FORMAT_SUPPORTED);
        meta.mMediaCodecConfigured = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_CONFIGURED);
        meta.mMediaCodecStarted = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_STARTED);
        meta.mMediaCodecInputMime = meta.getString(IJKM_KEY_MEDIACODEC_INPUT_MIME);
        meta.mMediaCodecInputProfile = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_INPUT_PROFILE);
        meta.mMediaCodecInputLevel = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_INPUT_LEVEL);
        meta.mMediaCodecInputColorStandard = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_INPUT_COLOR_STANDARD);
        meta.mMediaCodecInputColorTransfer = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_INPUT_COLOR_TRANSFER);
        meta.mMediaCodecInputColorRange = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_INPUT_COLOR_RANGE);
        meta.mMediaCodecInputHdrStaticInfo = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_INPUT_HDR_STATIC_INFO);
        meta.mMediaCodecOutputFormatObserved = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_OUTPUT_FORMAT_OBSERVED);
        meta.mMediaCodecOutputWidth = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_WIDTH);
        meta.mMediaCodecOutputHeight = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_HEIGHT);
        meta.mMediaCodecOutputColorFormat = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_FORMAT);
        meta.mMediaCodecOutputColorStandard = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_STANDARD);
        meta.mMediaCodecOutputColorTransfer = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_TRANSFER);
        meta.mMediaCodecOutputColorRange = meta.getOptionalInt(IJKM_KEY_MEDIACODEC_OUTPUT_COLOR_RANGE);
        meta.mMediaCodecOutputHdrStaticInfo = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_OUTPUT_HDR_STATIC_INFO);
        meta.mMediaCodecHdr10PlusProfileConfigured = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_PROFILE_CONFIGURED);
        meta.mMediaCodecHdr10PlusTransport = meta.getString(IJKM_KEY_MEDIACODEC_HDR10_PLUS_TRANSPORT);
        meta.mMediaCodecHdr10PlusInBandPresent = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_IN_BAND_PRESENT);
        meta.mMediaCodecHdr10PlusInBandInjected = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_IN_BAND_INJECTED);
        meta.mMediaCodecHdr10PlusAuQueued = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_AU_QUEUED);
        meta.mMediaCodecHdr10PlusOutputObserved = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_OUTPUT_OBSERVED);
        meta.mMediaCodecHdr10PlusSurfaceSubmitted = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_HDR10_PLUS_SURFACE_SUBMITTED);
        meta.mMediaCodecDoviDirectConfigured = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_DOVI_DIRECT_CONFIGURED);
        meta.mMediaCodecDoviOutputObserved = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_DOVI_OUTPUT_OBSERVED);
        meta.mMediaCodecDoviSurfaceSubmitted = meta.getOptionalBoolean(IJKM_KEY_MEDIACODEC_DOVI_SURFACE_SUBMITTED);
        meta.mSoftwareTonemapConfigured = meta.getOptionalBoolean(IJKM_KEY_SOFTWARE_TONEMAP_CONFIGURED);
        meta.mSoftwareTonemapOutputSwapObserved = meta.getOptionalBoolean(IJKM_KEY_SOFTWARE_TONEMAP_OUTPUT_SWAP_OBSERVED);
        meta.mSoftwareTonemapTransfer = meta.getString(IJKM_KEY_SOFTWARE_TONEMAP_TRANSFER);
        meta.mSurfaceSubmitted = meta.getOptionalBoolean(IJKM_KEY_SURFACE_SUBMITTED);
        meta.mDurationUS = meta.getLong(IJKM_KEY_DURATION_US);
        meta.mStartUS = meta.getLong(IJKM_KEY_START_US);
        meta.mBitrate = meta.getLong(IJKM_KEY_BITRATE);

        int videoStreamIndex = meta.getInt(IJKM_KEY_VIDEO_STREAM, -1);
        int audioStreamIndex = meta.getInt(IJKM_KEY_AUDIO_STREAM, -1);
        int subtitleStreamIndex = meta.getInt(IJKM_KEY_TIMEDTEXT_STREAM, -1);

        ArrayList<Bundle> streams = meta
                .getParcelableArrayList(IJKM_KEY_STREAMS);
        if (streams == null)
            return meta;

        int index = -1;
        for (Bundle streamBundle : streams) {
            index++;

            if (streamBundle == null) {
                continue;
            }

            int actualIndex = meta.mSchemaVersion >= IJKM_SCHEMA_VERSION
                    ? getBundleInt(streamBundle, IJKM_KEY_STREAM_INDEX, index) : index;
            IjkStreamMeta streamMeta = new IjkStreamMeta(actualIndex);
            streamMeta.mMeta = streamBundle;
            streamMeta.mType = streamMeta.getString(IJKM_KEY_TYPE);
            streamMeta.mLanguage = streamMeta.getString(IJKM_KEY_LANGUAGE);
            if (TextUtils.isEmpty(streamMeta.mLanguage)) {
                streamMeta.mLanguage = streamMeta.getString(IJKM_KEY_TITLE);
            }
            if (TextUtils.isEmpty(streamMeta.mType))
                continue;

            streamMeta.mCodecName = streamMeta.getString(IJKM_KEY_CODEC_NAME);
            streamMeta.mCodecProfile = streamMeta
                    .getString(IJKM_KEY_CODEC_PROFILE);
            if (streamBundle.containsKey(IJKM_KEY_CODEC_PROFILE_ID))
                streamMeta.mCodecProfileId = streamMeta.getInt(IJKM_KEY_CODEC_PROFILE_ID);
            if (streamBundle.containsKey(IJKM_KEY_CODEC_LEVEL))
                streamMeta.mCodecLevel = streamMeta.getInt(IJKM_KEY_CODEC_LEVEL);
            streamMeta.mCodecLongName = streamMeta
                    .getString(IJKM_KEY_CODEC_LONG_NAME);
            streamMeta.mBitrate = streamMeta.getLong(IJKM_KEY_BITRATE);

            if (streamMeta.mType.equalsIgnoreCase(IJKM_VAL_TYPE__VIDEO)) {
                streamMeta.mWidth = streamMeta.getInt(IJKM_KEY_WIDTH);
                streamMeta.mHeight = streamMeta.getInt(IJKM_KEY_HEIGHT);
                streamMeta.mFpsNum = streamMeta.getInt(IJKM_KEY_FPS_NUM);
                streamMeta.mFpsDen = streamMeta.getInt(IJKM_KEY_FPS_DEN);
                streamMeta.mTbrNum = streamMeta.getInt(IJKM_KEY_TBR_NUM);
                streamMeta.mTbrDen = streamMeta.getInt(IJKM_KEY_TBR_DEN);
                streamMeta.mSarNum = streamMeta.getInt(IJKM_KEY_SAR_NUM);
                streamMeta.mSarDen = streamMeta.getInt(IJKM_KEY_SAR_DEN);
                streamMeta.mFieldOrder = streamMeta.getInt(IJKM_KEY_FIELD_ORDER);
                streamMeta.mBitDepth = streamMeta.getInt(IJKM_KEY_BIT_DEPTH);
                if (streamBundle.containsKey(IJKM_KEY_COLOR_PRIMARIES))
                    streamMeta.mColorPrimaries = streamMeta.getInt(IJKM_KEY_COLOR_PRIMARIES);
                if (streamBundle.containsKey(IJKM_KEY_COLOR_TRANSFER))
                    streamMeta.mColorTransfer = streamMeta.getInt(IJKM_KEY_COLOR_TRANSFER);
                if (streamBundle.containsKey(IJKM_KEY_COLOR_MATRIX))
                    streamMeta.mColorMatrix = streamMeta.getInt(IJKM_KEY_COLOR_MATRIX);
                if (streamBundle.containsKey(IJKM_KEY_COLOR_RANGE))
                    streamMeta.mColorRange = streamMeta.getInt(IJKM_KEY_COLOR_RANGE);
                streamMeta.mHdrFormat = streamMeta.getString(IJKM_KEY_HDR_FORMAT);
                if (streamBundle.containsKey(IJKM_KEY_MASTERING_DISPLAY_PRESENT))
                    streamMeta.mMasteringDisplayPresent = streamMeta.getInt(IJKM_KEY_MASTERING_DISPLAY_PRESENT) != 0;
                streamMeta.mMasteringDisplayRedX = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_RED_X);
                streamMeta.mMasteringDisplayRedY = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_RED_Y);
                streamMeta.mMasteringDisplayGreenX = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_GREEN_X);
                streamMeta.mMasteringDisplayGreenY = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_GREEN_Y);
                streamMeta.mMasteringDisplayBlueX = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_BLUE_X);
                streamMeta.mMasteringDisplayBlueY = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_BLUE_Y);
                streamMeta.mMasteringDisplayWhiteX = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_WHITE_X);
                streamMeta.mMasteringDisplayWhiteY = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_WHITE_Y);
                streamMeta.mMasteringDisplayMinLuminance = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_MIN_LUMINANCE);
                streamMeta.mMasteringDisplayMaxLuminance = streamMeta.getString(IJKM_KEY_MASTERING_DISPLAY_MAX_LUMINANCE);
                if (streamBundle.containsKey(IJKM_KEY_CONTENT_LIGHT_PRESENT))
                    streamMeta.mContentLightPresent = streamMeta.getInt(IJKM_KEY_CONTENT_LIGHT_PRESENT) != 0;
                if (streamBundle.containsKey(IJKM_KEY_MAX_CLL))
                    streamMeta.mMaxCLL = streamMeta.getInt(IJKM_KEY_MAX_CLL);
                if (streamBundle.containsKey(IJKM_KEY_MAX_FALL))
                    streamMeta.mMaxFALL = streamMeta.getInt(IJKM_KEY_MAX_FALL);
                if (streamBundle.containsKey(IJKM_KEY_HDR10_PLUS_PRESENT))
                    streamMeta.mHdr10PlusPresent = streamMeta.getInt(IJKM_KEY_HDR10_PLUS_PRESENT) != 0;
                streamMeta.mHdr10PlusTransport = streamMeta.getString(IJKM_KEY_HDR10_PLUS_TRANSPORT);
                if (streamBundle.containsKey(IJKM_KEY_DOVI_PRESENT))
                    streamMeta.mDoviPresent = streamMeta.getInt(IJKM_KEY_DOVI_PRESENT) != 0;
                if (streamBundle.containsKey(IJKM_KEY_DOVI_PROFILE))
                    streamMeta.mDoviProfile = streamMeta.getInt(IJKM_KEY_DOVI_PROFILE);
                if (streamBundle.containsKey(IJKM_KEY_DOVI_LEVEL))
                    streamMeta.mDoviLevel = streamMeta.getInt(IJKM_KEY_DOVI_LEVEL);
                if (streamBundle.containsKey(IJKM_KEY_DOVI_RPU_PRESENT))
                    streamMeta.mDoviRpuPresent = streamMeta.getInt(IJKM_KEY_DOVI_RPU_PRESENT) != 0;
                if (streamBundle.containsKey(IJKM_KEY_DOVI_EL_PRESENT))
                    streamMeta.mDoviElPresent = streamMeta.getInt(IJKM_KEY_DOVI_EL_PRESENT) != 0;
                if (streamBundle.containsKey(IJKM_KEY_DOVI_BL_PRESENT))
                    streamMeta.mDoviBlPresent = streamMeta.getInt(IJKM_KEY_DOVI_BL_PRESENT) != 0;
                if (streamBundle.containsKey(IJKM_KEY_DOVI_BL_SIGNAL_COMPATIBILITY_ID))
                    streamMeta.mDoviBlSignalCompatibilityId = streamMeta.getInt(IJKM_KEY_DOVI_BL_SIGNAL_COMPATIBILITY_ID);

                if (videoStreamIndex == actualIndex) {
                    meta.mVideoStream = streamMeta;
                }
            } else if (streamMeta.mType.equalsIgnoreCase(IJKM_VAL_TYPE__AUDIO)) {
                streamMeta.mSampleRate = streamMeta
                        .getInt(IJKM_KEY_SAMPLE_RATE);
                streamMeta.mChannelCount = streamMeta.getInt(IJKM_KEY_CHANNEL_COUNT);
                streamMeta.mChannelLayout = streamMeta
                        .getLong(IJKM_KEY_CHANNEL_LAYOUT);
                if (streamBundle.containsKey(IJKM_KEY_ATMOS_PRESENT))
                    streamMeta.mAtmosPresent = streamMeta.getInt(IJKM_KEY_ATMOS_PRESENT) != 0;
                streamMeta.mAtmosEvidence = streamMeta.getString(IJKM_KEY_ATMOS_EVIDENCE);

                if (audioStreamIndex == actualIndex) {
                    meta.mAudioStream = streamMeta;
                }
            }
            meta.mStreams.add(streamMeta);
        }

        return meta;
    }

    private static int getBundleInt(Bundle bundle, String key, int defaultValue) {
        Object value = bundle.get(key);
        if (value instanceof Number)
            return ((Number) value).intValue();
        if (value != null) {
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private Integer getOptionalInt(String key) {
        return mMediaMeta.containsKey(key) ? getInt(key) : null;
    }

    private Boolean getOptionalBoolean(String key) {
        return mMediaMeta.containsKey(key) ? getInt(key) != 0 : null;
    }

    public static class IjkStreamMeta {
        public Bundle mMeta;

        public final int mIndex;
        public String mType;
        public String mLanguage;

        // common
        public String mCodecName;
        public String mCodecProfile;
        public Integer mCodecProfileId;
        public Integer mCodecLevel;
        public String mCodecLongName;
        public long mBitrate;

        // video
        public int mWidth;
        public int mHeight;
        public int mFpsNum;
        public int mFpsDen;
        public int mTbrNum;
        public int mTbrDen;
        public int mSarNum;
        public int mSarDen;
        public int mFieldOrder;

        // audio
        public int mSampleRate;
        public int mChannelCount;
        public long mChannelLayout;
        public int mBitDepth;
        public Integer mColorPrimaries;
        public Integer mColorTransfer;
        public Integer mColorMatrix;
        public Integer mColorRange;
        public String mHdrFormat;
        public Boolean mMasteringDisplayPresent;
        public String mMasteringDisplayRedX;
        public String mMasteringDisplayRedY;
        public String mMasteringDisplayGreenX;
        public String mMasteringDisplayGreenY;
        public String mMasteringDisplayBlueX;
        public String mMasteringDisplayBlueY;
        public String mMasteringDisplayWhiteX;
        public String mMasteringDisplayWhiteY;
        public String mMasteringDisplayMinLuminance;
        public String mMasteringDisplayMaxLuminance;
        public Boolean mContentLightPresent;
        public Integer mMaxCLL;
        public Integer mMaxFALL;
        public Boolean mHdr10PlusPresent;
        public String mHdr10PlusTransport;
        public Boolean mDoviPresent;
        public Integer mDoviProfile;
        public Integer mDoviLevel;
        public Boolean mDoviRpuPresent;
        public Boolean mDoviElPresent;
        public Boolean mDoviBlPresent;
        public Integer mDoviBlSignalCompatibilityId;
        public Boolean mAtmosPresent;
        public String mAtmosEvidence;

        public IjkStreamMeta(int index) {
            mIndex = index;
        }

        public String getString(String key) {
            Object value = mMeta.get(key);
            return value == null ? null : String.valueOf(value);
        }

        public int getInt(String key) {
            return getInt(key, 0);
        }

        public int getInt(String key, int defaultValue) {
            Object rawValue = mMeta.get(key);
            if (rawValue instanceof Number)
                return ((Number) rawValue).intValue();
            String value = rawValue == null ? null : String.valueOf(rawValue);
            if (TextUtils.isEmpty(value))
                return defaultValue;

            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        public long getLong(String key) {
            return getLong(key, 0);
        }

        public long getLong(String key, long defaultValue) {
            Object rawValue = mMeta.get(key);
            if (rawValue instanceof Number)
                return ((Number) rawValue).longValue();
            String value = rawValue == null ? null : String.valueOf(rawValue);
            if (TextUtils.isEmpty(value))
                return defaultValue;

            try {
                return Long.parseLong(value);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        public String getCodecLongNameInline() {
            if (!TextUtils.isEmpty(mCodecLongName)) {
                return mCodecLongName;
            } else if (!TextUtils.isEmpty(mCodecName)) {
                return mCodecName;
            } else {
                return "N/A";
            }
        }

        public String getCodecShortNameInline() {
            if (!TextUtils.isEmpty(mCodecName)) {
                return mCodecName;
            } else {
                return "N/A";
            }
        }

        public String getResolutionInline() {
            if (mWidth <= 0 || mHeight <= 0) {
                return "N/A";
            } else if (mSarNum <= 0 || mSarDen <= 0) {
                return String.format(Locale.US, "%d x %d", mWidth, mHeight);
            } else {
                return String.format(Locale.US, "%d x %d [SAR %d:%d]", mWidth,
                        mHeight, mSarNum, mSarDen);
            }
        }

        public String getFpsInline() {
            if (mFpsNum <= 0 || mFpsDen <= 0) {
                return "N/A";
            } else {
                return String.valueOf(((float) (mFpsNum)) / mFpsDen);
            }
        }

        public String getBitrateInline() {
            if (mBitrate <= 0) {
                return "N/A";
            } else if (mBitrate < 1000) {
                return String.format(Locale.US, "%d bit/s", mBitrate);
            } else {
                return String.format(Locale.US, "%d kb/s", mBitrate / 1000);
            }
        }

        public String getSampleRateInline() {
            if (mSampleRate <= 0) {
                return "N/A";
            } else {
                return String.format(Locale.US, "%d Hz", mSampleRate);
            }
        }

        public String getChannelLayoutInline() {
            if (mChannelLayout <= 0) {
                return "N/A";
            } else {
                if (mChannelLayout == AV_CH_LAYOUT_MONO) {
                    return "mono";
                } else if (mChannelLayout == AV_CH_LAYOUT_STEREO) {
                    return "stereo";
                } else {
                    return String.format(Locale.US, "%x", mChannelLayout);
                }
            }
        }
    }
}
