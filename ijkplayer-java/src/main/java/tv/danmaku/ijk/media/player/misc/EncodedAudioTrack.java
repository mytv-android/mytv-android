package tv.danmaku.ijk.media.player.misc;

import android.annotation.TargetApi;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Build;
import android.util.Log;

/** Internal access-unit preserving AudioTrack sink for exact bitstream output. */
public final class EncodedAudioTrack {
    private static final String TAG = "EncodedAudioTrack";
    private AudioTrack track;
    private final AudioTimestamp timestamp = new AudioTimestamp();

    @TargetApi(33)
    public static EncodedAudioTrack open(int encoding, int sampleRate, int channelMask) {
        if (Build.VERSION.SDK_INT < 33 || sampleRate <= 0 || channelMask == 0)
            return null;
        try {
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build();
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            int support = AudioManager.getDirectPlaybackSupport(format, attributes);
            if ((support & AudioManager.DIRECT_PLAYBACK_BITSTREAM_SUPPORTED) == 0)
                return null;

            EncodedAudioTrack sink = new EncodedAudioTrack();
            sink.track = new AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (sink.track.getState() != AudioTrack.STATE_INITIALIZED) {
                sink.release();
                return null;
            }
            return sink;
        } catch (IllegalArgumentException | UnsupportedOperationException |
                 SecurityException | IllegalStateException e) {
            Log.w(TAG, "open exact bitstream AudioTrack failed", e);
            return null;
        }
    }

    public boolean play() {
        if (track == null) return false;
        try {
            track.play();
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "play failed", e);
            return false;
        }
    }

    public boolean pause() {
        if (track == null) return false;
        try {
            track.pause();
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "pause failed", e);
            return false;
        }
    }

    public boolean flush() {
        if (track == null) return false;
        try {
            track.flush();
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "flush failed", e);
            return false;
        }
    }

    /**
     * Non-blocking write. Native retains the current compressed access unit and
     * retries short/zero writes, which lets pause, seek, route failure and stop
     * interrupt the writer without waiting indefinitely inside AudioTrack.
     */
    @TargetApi(23)
    public int write(byte[] data, int offset, int size) {
        if (track == null) return AudioTrack.ERROR_INVALID_OPERATION;
        return track.write(data, offset, size, AudioTrack.WRITE_NON_BLOCKING);
    }

    /**
     * Returns the framework playout position. Values are decoded sample frames,
     * not compressed bytes, and do not prove physical receiver/speaker render.
     * out[0] is the unsigned playback-head position, out[1] is the timestamp
     * frame position (or -1), and out[2] is its System.nanoTime value (or 0).
     * Native uses only the playback head for its clock and EOS drain. The
     * timestamp is mapped separately and retained only as diagnostic evidence.
     */
    public boolean getPlayoutPosition(long[] out, boolean queryTimestamp) {
        if (track == null || out == null || out.length < 3) return false;
        try {
            out[0] = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            if (queryTimestamp && track.getTimestamp(timestamp)) {
                // AudioTimestamp.framePosition is normalized to its low 32
                // bits, then mapped near (but never merged into) the canonical
                // playback-head epoch by native diagnostic code.
                out[1] = timestamp.framePosition & 0xFFFFFFFFL;
                out[2] = timestamp.nanoTime;
            } else {
                out[1] = -1L;
                out[2] = 0L;
            }
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "playout position failed", e);
            return false;
        }
    }

    public void release() {
        if (track != null) {
            try { track.stop(); } catch (IllegalStateException ignored) {}
            track.release();
            track = null;
        }
    }
}
