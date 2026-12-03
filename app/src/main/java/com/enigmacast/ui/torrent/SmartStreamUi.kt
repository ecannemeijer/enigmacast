package com.enigmacast.ui.torrent

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.enigmacast.R
import com.enigmacast.domain.torrent.smart.AutoStatus
import com.enigmacast.domain.torrent.smart.FailureReason
import com.enigmacast.domain.torrent.smart.HdrFormat
import com.enigmacast.domain.torrent.smart.LanguageSource
import com.enigmacast.domain.torrent.smart.MaxFileSize
import com.enigmacast.domain.torrent.smart.MinSeeders
import com.enigmacast.domain.torrent.smart.PreferredCodec
import com.enigmacast.domain.torrent.smart.PreferredResolution
import com.enigmacast.domain.torrent.smart.RejectReason
import com.enigmacast.domain.torrent.smart.SelectionPriority
import com.enigmacast.domain.torrent.smart.StreamLanguage
import com.enigmacast.domain.torrent.smart.StreamMetadata
import com.enigmacast.domain.torrent.smart.VideoCodec
import java.util.Locale

/** Short technical labels (the same in every language). */
object SmartStreamLabels {
    fun codec(c: VideoCodec): String = when (c) {
        VideoCodec.H264 -> "H.264"
        VideoCodec.HEVC -> "HEVC"
        VideoCodec.AV1 -> "AV1"
        VideoCodec.VP9 -> "VP9"
        VideoCodec.MPEG4 -> "MPEG-4"
        VideoCodec.MPEG2 -> "MPEG-2"
    }

    fun hdr(h: HdrFormat): String = when (h) {
        HdrFormat.HDR10 -> "HDR10"
        HdrFormat.HDR10_PLUS -> "HDR10+"
        HdrFormat.HLG -> "HLG"
        HdrFormat.DOLBY_VISION -> "Dolby Vision"
    }

    fun resolution(height: Int): String = if (height >= 2160) "4K" else "${height}p"

    /** "Dutch" for "nl" in the app language; the code itself when the system does not know it. */
    fun languageName(code: String, locale: Locale = Locale.getDefault()): String =
        Locale.forLanguageTag(code).getDisplayLanguage(locale).takeIf { it.isNotBlank() && it != code }
            ?.replaceFirstChar { it.titlecase(locale) } ?: code.uppercase(Locale.ROOT)
}

@Composable
fun languageLabel(l: StreamLanguage): String = stringResource(
    when (l) {
        StreamLanguage.ORIGINAL -> R.string.smart_lang_original
        StreamLanguage.ENGLISH -> R.string.smart_lang_en
        StreamLanguage.DUTCH -> R.string.smart_lang_nl
        StreamLanguage.ITALIAN -> R.string.smart_lang_it
        StreamLanguage.GERMAN -> R.string.smart_lang_de
        StreamLanguage.FRENCH -> R.string.smart_lang_fr
        StreamLanguage.SPANISH -> R.string.smart_lang_es
        StreamLanguage.PORTUGUESE -> R.string.smart_lang_pt
        StreamLanguage.POLISH -> R.string.smart_lang_pl
        StreamLanguage.TURKISH -> R.string.smart_lang_tr
        StreamLanguage.ANY -> R.string.smart_lang_any
    },
)

@Composable
fun resolutionLabel(r: PreferredResolution): String = stringResource(
    when (r) {
        PreferredResolution.AUTO -> R.string.smart_res_auto
        PreferredResolution.UHD_2160 -> R.string.smart_res_2160
        PreferredResolution.FHD_1080 -> R.string.smart_res_1080
        PreferredResolution.HD_720 -> R.string.smart_res_720
        PreferredResolution.SD_480 -> R.string.smart_res_480
    },
)

@Composable
fun sizeLabel(m: MaxFileSize): String =
    if (m == MaxFileSize.UNLIMITED) stringResource(R.string.smart_size_unlimited) else stringResource(R.string.smart_size_gb, m.gigabytes)

@Composable
fun codecChoiceLabel(c: PreferredCodec): String = when (c) {
    PreferredCodec.AUTO -> stringResource(R.string.smart_codec_auto)
    PreferredCodec.H264 -> "H.264 (AVC)"
    PreferredCodec.HEVC -> "H.265 (HEVC)"
    PreferredCodec.AV1 -> "AV1"
}

@Composable
fun seedersLabel(m: MinSeeders): String =
    if (m == MinSeeders.AUTO) stringResource(R.string.smart_seeders_auto) else stringResource(R.string.smart_seeders_n, m.count)

@Composable
fun priorityLabel(p: SelectionPriority): String = stringResource(
    when (p) {
        SelectionPriority.FASTEST -> R.string.smart_priority_fastest
        SelectionPriority.BEST_QUALITY -> R.string.smart_priority_quality
        SelectionPriority.BALANCED -> R.string.smart_priority_balanced
    },
)

@Composable
fun priorityDescription(p: SelectionPriority): String = stringResource(
    when (p) {
        SelectionPriority.FASTEST -> R.string.smart_priority_fastest_desc
        SelectionPriority.BEST_QUALITY -> R.string.smart_priority_quality_desc
        SelectionPriority.BALANCED -> R.string.smart_priority_balanced_desc
    },
)

/** The loading-page line for an automatic-selection step. */
@Composable
fun autoStatusText(p: AutoProgress): String = when (p.status) {
    AutoStatus.SEARCHING -> stringResource(R.string.smart_status_searching)
    AutoStatus.ANALYZING -> stringResource(R.string.smart_status_analyzing)
    AutoStatus.SELECTING -> stringResource(R.string.smart_status_selecting)
    AutoStatus.PREPARING -> p.resolution?.let { stringResource(R.string.smart_status_preparing, SmartStreamLabels.resolution(it)) }
        ?: stringResource(R.string.smart_status_preparing_plain)
    AutoStatus.CHECKING_AUDIO -> stringResource(R.string.smart_status_checking_audio)
    AutoStatus.BUFFERING -> stringResource(R.string.smart_status_buffering)
    AutoStatus.UNAVAILABLE -> stringResource(R.string.smart_status_unavailable)
    AutoStatus.TRYING_ALTERNATIVE -> stringResource(R.string.smart_status_trying)
    AutoStatus.NO_SUITABLE -> stringResource(R.string.smart_status_none)
}

/** Why the last automatic attempt failed, for the Retry / Select manually / Cancel dialog. */
@Composable
fun failureText(reason: FailureReason?, noStreams: Boolean): String = when {
    noStreams || reason == null -> stringResource(R.string.smart_failed_none)
    else -> stringResource(
        when (reason) {
            FailureReason.STARTUP_TIMEOUT -> R.string.smart_fail_timeout
            FailureReason.ENGINE_ERROR, FailureReason.ENGINE_MISSING -> R.string.smart_fail_engine
            FailureReason.FILE_UNAVAILABLE -> R.string.smart_fail_file
            FailureReason.CODEC_UNSUPPORTED -> R.string.smart_fail_codec
            FailureReason.LANGUAGE_UNAVAILABLE -> R.string.smart_fail_language
            FailureReason.PERSISTENT_BUFFERING -> R.string.smart_fail_buffering
            FailureReason.PLAYER_ERROR -> R.string.smart_fail_player
        },
    )
}

@Composable
fun rejectText(r: RejectReason): String? = when (r) {
    RejectReason.DUPLICATE -> null
    RejectReason.FAILED_RECENTLY -> stringResource(R.string.smart_reject_failed)
    RejectReason.LOW_QUALITY_SOURCE -> stringResource(R.string.smart_reject_quality)
    RejectReason.SAMPLE -> stringResource(R.string.smart_reject_sample)
    RejectReason.WRONG_EPISODE -> stringResource(R.string.smart_reject_episode)
    RejectReason.CODEC_UNSUPPORTED -> stringResource(R.string.smart_reject_codec)
    RejectReason.RESOLUTION_UNSUPPORTED -> stringResource(R.string.smart_reject_resolution)
    RejectReason.DOLBY_VISION_UNSUPPORTED -> stringResource(R.string.smart_reject_dv)
    RejectReason.TOO_LARGE -> stringResource(R.string.smart_reject_size)
    RejectReason.RESOLUTION_NOT_ALLOWED -> stringResource(R.string.smart_reject_resolution_pref)
    RejectReason.LANGUAGE -> stringResource(R.string.smart_reject_language)
    RejectReason.BELOW_MIN_SEEDERS -> stringResource(R.string.smart_reject_seeders)
    RejectReason.WIFI_ONLY -> stringResource(R.string.smart_reject_wifi)
}

/**
 * The picker's detail line: only what is known. Languages from a release name or flag are
 * marked "?" (not confirmed until the player reads the tracks).
 */
@Composable
fun streamDetails(m: StreamMetadata): String {
    val multi = stringResource(R.string.smart_audio_multi)
    val subs = m.subtitleLanguages.map { it.code.uppercase(Locale.ROOT) }.distinct()
    val subsLabel = if (subs.isEmpty()) null else stringResource(R.string.smart_subs_short, subs.joinToString("/"))
    return buildList {
        m.resolution?.let { add(SmartStreamLabels.resolution(it)) }
        m.videoCodec?.let { add(SmartStreamLabels.codec(it) + if (m.tenBit) " 10-bit" else "") }
        if (m.hdr.isNotEmpty()) add(m.hdr.joinToString("/") { SmartStreamLabels.hdr(it) })
        val langs = m.audioLanguages.distinctBy { it.code }
        if (langs.isNotEmpty()) add("🔊 " + langs.joinToString("/") { it.code.uppercase(Locale.ROOT) + if (it.source != LanguageSource.STRUCTURED) "?" else "" })
        if (m.multiAudio) add(multi)
        subsLabel?.let(::add)
        m.sizeBytes?.let { add(TorrentFormat.size(it)) }
        m.seeders?.let { add("👤 $it") }
    }.joinToString("  ·  ")
}
