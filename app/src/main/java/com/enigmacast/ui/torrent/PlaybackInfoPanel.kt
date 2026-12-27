package com.enigmacast.ui.torrent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.domain.player.PlaybackDiagnostics

/** Playback info over the torrent player: display only, never takes focus (the remote keeps driving the player). */
@Composable
fun PlaybackInfoPanel(d: PlaybackDiagnostics, modifier: Modifier = Modifier) {
    val refresh = LocalView.current.display?.refreshRate ?: 0f
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(stringResource(R.string.playback_info), color = Color.White, fontSize = 15.sp)
        Line(R.string.diag_download, PlaybackDiagnostics.speed(d.downloadBps))
        Line(R.string.diag_peers, "${d.peers} (${d.seeds})")
        Line(R.string.diag_buffer, PlaybackDiagnostics.seconds(d.playerBufferMs))
        Line(R.string.diag_dropped, d.droppedFrames.toString())
        Line(R.string.diag_video, PlaybackDiagnostics.video(d))
        d.videoDecoder?.let { Line(0, it) }
        Line(R.string.diag_audio, PlaybackDiagnostics.audio(d))
        d.audioDecoder?.let { Line(0, it) }
        Line(R.string.diag_output, d.audioOutput + (if (d.tunneled) " · tunnel" else ""))
        Line(R.string.diag_underruns, d.audioUnderruns.toString())
        Line(R.string.diag_display, PlaybackDiagnostics.hz(refresh))
        Line(R.string.diag_engine, d.engine)
    }
}

@Composable
private fun Line(label: Int, value: String) {
    Row {
        Text(if (label != 0) stringResource(label) else "", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.width(170.dp))
        Text(value, color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}