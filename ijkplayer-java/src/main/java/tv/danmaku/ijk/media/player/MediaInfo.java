/*
 * Copyright (C) 2013-2014 Bilibili
 * Copyright (C) 2013-2014 Zhang Rui <bbcallen@gmail.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package tv.danmaku.ijk.media.player;

public class MediaInfo {
    public String mMediaPlayerName;

    public String mVideoDecoder;
    public String mVideoDecoderImpl;

    public String mAudioDecoder;
    public String mAudioDecoderImpl;

    public IjkMediaMeta mMeta;
    public int mSchemaVersion;
    public long mNativeInstanceId;
    public long mSourceGeneration;
    public long mVideoComponentEpoch;
    public long mAudioComponentEpoch;
    public long mRevision;
    public String mSnapshotState;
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
}
