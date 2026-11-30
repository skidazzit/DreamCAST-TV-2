package tv.dreamcast.android

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackDiagnostics(
    player: Player,
    lastVideoFrame: AtomicLong,
    modifier: Modifier = Modifier,
    vlc: VlcPlayback? = null
) {
    val sampledDiagnostics by produceState(readDiagnostics(player, lastVideoFrame, vlc), player, vlc) {
        while (true) {
            delay(500)
            value = readDiagnostics(player, lastVideoFrame, vlc)
        }
    }
    val sample = sampledDiagnostics
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.background(Color.Black.copy(alpha = .85f), shape)
            .border(1.dp, Color.White.copy(alpha = .30f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(stringResource(R.string.player_diagnostics), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.player_diagnostics_state, stringResource(sample.state)), color = Color.White, fontSize = 12.sp)
        val buffer = when {
            sample.bufferMs != null -> stringResource(R.string.player_diagnostics_buffer, sample.bufferMs / 1000.0)
            sample.bufferPercent != null -> stringResource(R.string.player_diagnostics_buffer_percent, sample.bufferPercent)
            else -> stringResource(R.string.player_diagnostics_unavailable)
        }
        Text(buffer, color = Color.White, fontSize = 12.sp)
        Text(stringResource(R.string.player_diagnostics_position, sample.positionMs / 1000.0), color = Color.White, fontSize = 12.sp)
        val frameAge = sample.frameAgeMs?.let { stringResource(R.string.player_diagnostics_seconds, it / 1000.0) }
            ?: stringResource(if (vlc == null) R.string.player_diagnostics_frame_unknown else R.string.player_diagnostics_unavailable)
        Text(stringResource(R.string.player_diagnostics_frame, frameAge), color = Color.White, fontSize = 12.sp)
        Text(stringResource(R.string.player_diagnostics_close), color = Color.White.copy(alpha = .7f), fontSize = 10.sp)
    }
}

private data class DiagnosticsSample(
    val state: Int,
    val bufferMs: Long?,
    val positionMs: Long,
    val frameAgeMs: Long?,
    val bufferPercent: Float? = null
)

private fun readDiagnostics(player: Player, lastVideoFrame: AtomicLong, vlc: VlcPlayback?): DiagnosticsSample {
    if (vlc != null) return DiagnosticsSample(vlc.state, null, vlc.position, null, vlc.bufferingPercent)
    val state = when {
        player.playerError != null -> R.string.player_diagnostics_error
        player.playbackState == Player.STATE_BUFFERING -> R.string.player_diagnostics_buffering
        player.playbackState == Player.STATE_ENDED -> R.string.player_diagnostics_ended
        player.isPlaying -> R.string.player_diagnostics_playing
        player.playbackState == Player.STATE_READY -> R.string.player_diagnostics_ready
        else -> R.string.player_diagnostics_idle
    }
    val age = lastVideoFrame.get().takeIf { it > 0 }?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
    return DiagnosticsSample(state, player.totalBufferedDuration.coerceAtLeast(0L), player.currentPosition.coerceAtLeast(0L), age)
}
