package tv.dreamcast.android

import androidx.media3.common.C
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

internal enum class PlayerBufferSize(
    val label: Int,
    val forwardBufferUs: Long,
    val startupBufferUs: Long,
    val rebufferUs: Long
) {
    None(R.string.player_buffer_none, 1_000_000, 0, 500_000),
    Small(R.string.player_buffer_small, 8_000_000, 750_000, 1_500_000),
    Medium(R.string.player_buffer_medium, 25_000_000, 1_500_000, 3_000_000),
    Large(R.string.player_buffer_large, 45_000_000, 2_500_000, 5_000_000),
    VeryLarge(R.string.player_buffer_very_large, 60_000_000, 3_500_000, 8_000_000);

    companion object {
        fun fromName(name: String?): PlayerBufferSize =
            entries.firstOrNull { it.name == name } ?: Medium
    }
}

private const val targetBufferBytes = 64 * 1024 * 1024

internal class PlaybackBufferControl(@Volatile var bufferSize: PlayerBufferSize) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    DEFAULT_MIN_BUFFER_MS,
    DEFAULT_MAX_BUFFER_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    targetBufferBytes,
    false,
    DEFAULT_BACK_BUFFER_DURATION_MS,
    DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME
) {
    // Media3 invokes these callbacks on its playback thread while Settings updates on the UI thread.
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        parameters.bufferedDurationUs < bufferSize.forwardBufferUs && !targetSizeReached()

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val size = bufferSize
        val threshold = if (parameters.rebuffering) size.rebufferUs else size.startupBufferUs
        val required = if (parameters.targetLiveOffsetUs == C.TIME_UNSET) {
            threshold
        } else {
            minOf(threshold, parameters.targetLiveOffsetUs / 2)
        }
        return required <= 0 || targetSizeReached() ||
            Util.getPlayoutDurationForMediaDuration(parameters.bufferedDurationUs, parameters.playbackSpeed) >= required
    }

    private fun targetSizeReached(): Boolean =
        (allocator as DefaultAllocator).totalBytesAllocated >= targetBufferBytes
}
