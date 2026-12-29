package com.enigmacast.domain.model

import androidx.annotation.StringRes
import com.enigmacast.R
import com.enigmacast.domain.cinema.CinemaSettings
import com.enigmacast.domain.network.AccessMode
import com.enigmacast.domain.network.StreamProfile
import com.enigmacast.domain.network.TranscodePreset
import com.enigmacast.domain.player.PictureMode
import com.enigmacast.domain.setup.SetupMode
import com.enigmacast.util.UiText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ReceiverConfig(
    val id: String = "",
    val name: String = "",
    val host: String = "",
    val httpPort: Int = 80,
    val useHttps: Boolean = false,
    val username: String = "",
    val password: String = "",
    val streamingPort: Int = 8001,
    val timeoutSeconds: Int = 8,
    val allowInsecureCertificates: Boolean = false,
    /** Remote access from outside the home network: DynDNS name or public address; blank when not used. */
    val remoteHost: String = "",
    /** Forwarded web interface port; 0 keeps [httpPort]. */
    val remoteHttpPort: Int = 0,
    val remoteUseHttps: Boolean = false,
    /** Forwarded stream port; 0 keeps [streamingPort]. */
    val remoteStreamingPort: Int = 0,
    /** Forwarded transcoding port; 0 keeps [transcodingPort]. */
    val remoteTranscodingPort: Int = 0,
    val accessMode: AccessMode = AccessMode.AUTO,
    /** Port of the receiver's transcoder (Broadcom boxes with TranscodingSetup: usually 8002, others 8001). */
    val transcodingPort: Int = 8002,
    val streamProfile: StreamProfile = StreamProfile.AUTO,
    val transcodePreset: TranscodePreset = TranscodePreset.MEDIUM,
    /** Experimental: reach the receiver through the app's own WireGuard tunnel when away. */
    val wireGuard: Boolean = false,
    /** The wg-quick text of the tunnel; kept in the Keystore-backed secret store, never in the settings file. */
    val wireGuardConfig: String = "",
    /** Oscam web interface port on this receiver. The web interface is separate from OpenWebif. */
    val oscamPort: Int = 8888,
    val oscamUsername: String = "",
    /** Kept in the Keystore-backed secret store, never in the settings file. */
    val oscamPassword: String = "",
    /** FTP login for Settings import (channel lists and IPTV bouquets). Enigma2 images default to root without a password. */
    val ftpPort: Int = 21,
    val ftpUsername: String = "root",
    /** Kept in the Keystore-backed secret store, never in the settings file. */
    val ftpPassword: String = "",
) {
    /** Never prints passwords or tunnel keys, so a config that ends up in a log or crash report stays safe. */
    override fun toString(): String =
        "ReceiverConfig(id=$id, name=$name, host=$host, httpPort=$httpPort, useHttps=$useHttps, " +
            "user=${if (username.isEmpty()) "-" else "set"}, password=${if (password.isEmpty()) "-" else "***"}, " +
            "streamingPort=$streamingPort, remote=${if (remoteHost.isBlank()) "-" else "set"}, accessMode=$accessMode, " +
            "wireGuard=$wireGuard, wireGuardConfig=${if (wireGuardConfig.isEmpty()) "-" else "***"}, " +
            "oscamPort=$oscamPort, oscamUser=${if (oscamUsername.isEmpty()) "-" else "set"}, " +
            "oscamPassword=${if (oscamPassword.isEmpty()) "-" else "***"}, ftpPort=$ftpPort, " +
            "ftpPassword=${if (ftpPassword.isEmpty()) "-" else "***"})"
}

@Serializable
data class PlaybackSettings(
    val lowLatency: Boolean = false,
    val minBufferMs: Int = 1_500,
    val maxBufferMs: Int = 5_000,
    val bufferForPlaybackMs: Int = 500,
    val bufferForRebufferMs: Int = 1_000,
    /**
     * "Snel starten": Enigma2 streams start playing after a short buffer (about 0.35 s instead
     * of 2 s) and the MPEG-TS reader may start on the first I-frame instead of waiting for an
     * IDR frame. Only used with the stable buffer (the fast buffer starts even sooner). Off
     * unless the user turns it on.
     *
     * Stored as "quickStart": beta.113/114 kept it under "fastStart" with default on, so a
     * profile copy, backup or cloud file written with defaults could hold `"fastStart":true`
     * the user never chose. That key is no longer read, so every existing install starts off.
     */
    @SerialName("quickStart")
    val fastStart: Boolean = false,
    val hardwareDecoder: Boolean = true,
    val autoReconnect: Boolean = true,
    /**
     * The old on/off HDMI passthrough value. On was only stored when the user chose HDMI; off was
     * the default. Kept for reading old settings; see [audioOutput].
     */
    @SerialName("hdmiPassthrough")
    val hdmiPassthroughLegacy: Boolean? = null,
    /** Audio output as the user chose it (Automatic / HDMI / decode here). Null: never chosen. */
    val audioOutputChoice: com.enigmacast.domain.player.AudioOutputMode? = null,
    /** Tunneled playback for films and series (torrent and IPTV). Off by default. */
    val tunneledPlayback: Boolean = false,
    /**
     * Show text (DVB / teletext / subtitle) tracks when the stream has them.
     * Off by default: ExoPlayer must not auto-enable teletext or DVB subs until the user turns them on.
     * Existing profiles that already stored true keep that choice.
     */
    val subtitlesEnabled: Boolean = false,
    /** Audio delay correction for decoded (stereo/PCM) sound, -500..500 ms. */
    val audioDelayPcmMs: Int = 0,
    /** Audio delay correction for AC3/E-AC3 sent undecoded over HDMI, -500..500 ms. */
    val audioDelayPassthroughMs: Int = 0,
    /**
     * Subtitle delay in milliseconds, -5000..5000. Positive starts them later, negative earlier.
     * Missing in older settings, so those stay in sync with the picture.
     */
    val subtitleDelayMs: Int = 0,
    /** Where Record stores the programme. Missing in older settings, so the TV is the default. */
    val recordingTarget: RecordingTarget = RecordingTarget.TV,
    /**
     * Size of a recording stored on this TV. Null is the original stream.
     * Missing in older settings, so those stay original. Receiver timers ignore this.
     */
    val recordingPreset: TranscodePreset? = null,
    /** Which video decoder to use. Missing in older settings, so Automatic applies. */
    val videoDecoder: VideoDecoderMode = VideoDecoderMode.AUTO,
    /** Safe video output for devices that garble the picture. Automatic turns it on for known devices. */
    val videoCompatibility: VideoCompatibility = VideoCompatibility.AUTO,
    /**
     * Automatic frame rate as the user chose it: the TV's refresh rate follows the video (50 Hz for
     * 25/50 fps, 24 Hz for films, 60 Hz for 30/60 fps) while a player fills the screen. Null (missing
     * in older settings, never chosen) follows [FrameRateDefaults]: Start on a TV, off elsewhere.
     * Stored under the old key, so a choice saved before keeps applying.
     */
    @SerialName("autoFrameRate")
    val autoFrameRateChoice: AutoFrameRateMode? = null,
    /** Torrent playback info panel (download, buffer, dropped frames, decoders). Off by default. */
    val torrentDiagnostics: Boolean = false,
    /** Blank follows the app language. Otherwise a two-letter trailer language (en, nl, it, de, fr, es). */
    val trailerLanguage: String = "",
    val trailerEnglishFallback: Boolean = true,
    val trailerPreferOfficial: Boolean = true,
    val trailerAllowTeasers: Boolean = true,
    val trailerAutoPlay: Boolean = true,
    val trailerFullscreen: Boolean = true,
) {
    /** Audio output in effect: the explicit choice, else HDMI if that was chosen before, else Automatic. */
    val audioOutput: com.enigmacast.domain.player.AudioOutputMode
        get() = com.enigmacast.domain.player.AudioOutputMode.effective(audioOutputChoice, hdmiPassthroughLegacy)

    /** Whether encoded sound may go out over HDMI (Automatic or HDMI). */
    val hdmiPassthrough: Boolean
        get() = audioOutput != com.enigmacast.domain.player.AudioOutputMode.OFF

    /** The automatic frame rate in effect: the user's choice, else this device's default. */
    val autoFrameRate: AutoFrameRateMode
        get() = com.enigmacast.domain.player.FrameRateDefaults.effective(
            autoFrameRateChoice,
            com.enigmacast.domain.player.FrameRateDefaults.television,
        )
}

/** Off; switch once when fullscreen playback starts; or follow every change (zaps, next episode). */
@Serializable
enum class AutoFrameRateMode { OFF, START, ALWAYS }

@Serializable
enum class VideoDecoderMode { AUTO, HARDWARE, SOFTWARE }

@Serializable
enum class VideoCompatibility { AUTO, ON, OFF }

@Serializable
data class OsdSettings(
    val format: String = "png",
    val fastPolling: Boolean = true,
    val idlePollMs: Long = 2_000,
    val hideTimeoutMs: Long = 4_000,
    val unchangedToSlowMs: Long = 750,
    val slowPollMs: Long = 400,
    val debugBorders: Boolean = false,
    /**
     * How see-through the channel banner, channel list and receiver OSD are.
     * 0 is solid, 100 is fully clear. Missing in older settings, so 10 applies (close to the old scrim).
     */
    val transparencyPercent: Int = 10,
)

@Serializable
data class RemoteSettings(
    val keyRepeatIntervalMs: Long = 120,
    val longPressMs: Long = 500,
    /** Own remote key choices, "<MODE>.<ACTION>" to encoded keys; missing actions use the defaults. */
    val keyBindings: Map<String, List<String>> = emptyMap(),
)

@Serializable
data class DebugSettings(
    val overlay: Boolean = false,
    val verboseLogging: Boolean = false,
)

/**
 * Stored id of the OSD skin (the look of the OSD the app draws itself). The skins themselves
 * are in `ui.theme.Skins`, keyed by this id. Saved by name,
 * so renaming the class does not touch existing settings.
 */
@Serializable
enum class OsdSkinId(@StringRes val label: Int) {
    STANDARD(R.string.skin_enigmacast),
    OPENPLI(R.string.skin_openpli),
    MIDNIGHT(R.string.skin_midnight),
    METRIX(R.string.skin_metrix),
    AURORA(R.string.skin_aurora),

    /** Frosted glass over a full-screen photo; added last so stored values keep their meaning. */
    GLASS_EARTH(R.string.skin_glass_earth),
    GLASS_WAVE(R.string.skin_glass_wave),
    SLATE_CALM(R.string.skin_slate_calm),

    /** Original skins in the style of TV platforms, a sport and a sci-fi bridge; added last (stored by name). */
    LUMEN(R.string.skin_lumen),
    CINEMA_BLACK(R.string.skin_cinema_black),
    ARENA(R.string.skin_arena),
    STARBRIDGE(R.string.skin_starbridge),
    ;

    companion object {
        /** Fresh installs and new profiles. */
        val DEFAULT = GLASS_EARTH

        /** The default before Glass Earth; moved to [DEFAULT] once ([SkinDefaults]). */
        val LEGACY_DEFAULT = STANDARD
    }
}

/** Which extra information the channel banner shows (Settings › OSD). */
@Serializable
data class OsdInfoFields(
    val signal: Boolean = true,
    val satellite: Boolean = true,
    val tuner: Boolean = true,
    val encryption: Boolean = true,
    /** Frequency, polarisation, symbol rate, FEC and modulation on a second line. */
    val technical: Boolean = false,
)

/**
 * How the app gets its picture. [OWN_TUNER] is the default, also for installs that saved
 * settings before this option existed (the field is missing there, so the default applies).
 */
@Serializable
enum class StreamMode {
    /** Each device streams its own channel from the stream port, and the receiver is put in standby. */
    OWN_TUNER,

    /** Zap the receiver and stream what it shows, with its OSD (the behaviour before 1.0.0-beta.4). */
    FOLLOW_RECEIVER,
}

/** Where a recording from the guide is stored. [TV] is the default. */
@Serializable
enum class RecordingTarget {
    TV,
    RECEIVER,
}

/** Visual motion of the TV interface. [PREMIUM] is the default for settings saved before this existed. */
@Serializable
enum class MotionQuality {
    PREMIUM,
    PERFORMANCE,
}

/** Settings › General › Fast mode: no animations. [AUTO] turns it on for low-end devices. */
@Serializable
enum class FastMode {
    AUTO,
    ON,
    OFF,
}

/** The channel this device last watched in [StreamMode.OWN_TUNER]. */
@Serializable
data class LastChannel(
    val reference: String = "",
    val name: String = "",
    val bouquetReference: String = "",
    /** IPTV artwork URL; satellite channels load their picon from the receiver instead. */
    val logo: String = "",
)

/** Which live picture was on last: the Enigma2 tuner, or an IPTV live channel. */
@Serializable
enum class LastLiveSource { ENIGMA2, IPTV }

/**
 * What opens when the app starts. [OFF] keeps the dashboard.
 * Missing in older settings, so the dashboard stays the start screen.
 */
@Serializable
enum class StartupLive { OFF, SATELLITE, IPTV }

/** Settings › Playback: when the large live picture stays down, try the same channel on the other source. */
@Serializable
enum class TvFallback { OFF, SAT_TO_IPTV, IPTV_TO_SAT, BOTH }

/**
 * Settings › Appearance: poster grid, or a carousel whose hero is the open title.
 * Missing in older settings, so the grid stays.
 */
@Serializable
enum class BrowseLayout { GRID, CAROUSEL }

/** The last live IPTV channel of one playlist (source = the account key). */
@Serializable
data class LastIptvChannel(
    val source: String = "",
    val categoryId: String = "",
    val streamId: String = "",
    val name: String = "",
    val url: String = "",
    /** The IPTV provider the channel came from (playlist mode); blank for single Xtream accounts and old saves. */
    val providerId: String = "",
)

@Serializable
data class AppSettings(
    val receivers: List<ReceiverConfig> = emptyList(),
    /** The setup wizard was finished once (Done); a later start without receivers opens the connection screen. */
    val setupCompleted: Boolean = false,
    /** Wizard choice: pair a receiver, or IPTV only. Null in older settings. */
    val setupMode: SetupMode? = null,
    val activeReceiverId: String? = null,
    val playback: PlaybackSettings = PlaybackSettings(),
    val osd: OsdSettings = OsdSettings(),
    val remote: RemoteSettings = RemoteSettings(),
    val debug: DebugSettings = DebugSettings(),
    val streamMode: StreamMode = StreamMode.OWN_TUNER,
    /**
     * Last channel of the active receiver, from before channels were remembered per box.
     * [ChannelMemory] copies this onto [lastChannels] and then clears it.
     */
    val lastChannel: LastChannel = LastChannel(),
    /** Last channel per receiver id. */
    val lastChannels: Map<String, LastChannel> = emptyMap(),
    /** Always written, so EnigmaCast picked after the move to Glass Earth is kept ([SkinDefaults]). */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.ALWAYS)
    val osdSkin: OsdSkinId = OsdSkinId.DEFAULT,
    /** [SkinDefaults.MARKER]: missing in settings from before the one-time move to Glass Earth. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.ALWAYS)
    val skinDefaults: Int = SkinDefaults.CURRENT,
    /** Extra info in the channel banner; missing in older settings, so the defaults apply. */
    val osdInfo: OsdInfoFields = OsdInfoFields(),
    /** Picture mode per channel (key: `NowEvents.key` of the service); channels without one use AUTO. */
    val pictureModes: Map<String, PictureMode> = emptyMap(),
    /** Channels last watched with an own tuner, newest first. Legacy single list; see [recentByReceiver]. */
    val recentChannels: List<LastChannel> = emptyList(),
    /** Recent channels per receiver id, newest first. */
    val recentByReceiver: Map<String, List<LastChannel>> = emptyMap(),
    /** Live picture that was on last. Own tuner starts this one when the app opens. */
    val lastLiveSource: LastLiveSource = LastLiveSource.ENIGMA2,
    /** Settings › Playback: open fullscreen live TV on this source when the app starts. */
    val startupLive: StartupLive = StartupLive.OFF,
    /** Back on the live picture (satellite and IPTV) opens the left menu over the video instead of the TV guide. */
    val backOpensMenu: Boolean = false,
    /** Android TV home screen: "EnigmaCast – Favorieten" and "– Opnames" rows (never in hotel mode). */
    val tvHomeChannels: Boolean = true,
    /** Per row under [tvHomeChannels]: "Favorieten" (recent channels). */
    val tvHomeFavorites: Boolean = true,
    /** "IPTV-favorieten": starred IPTV films and series. */
    val tvHomeIptvFavorites: Boolean = true,
    /** "Verder kijken": IPTV films/episodes and box recordings with a resume point. */
    val tvHomeContinue: Boolean = true,
    /** "Opnames": the receiver's recordings. */
    val tvHomeRecordings: Boolean = true,
    /** Last live IPTV channel per playlist source key. */
    val lastIptvChannels: Map<String, LastIptvChannel> = emptyMap(),
    /** Click sound when moving with the D-pad (Settings › General). On, as before, unless switched off. */
    val navigationSounds: Boolean = true,
    /**
     * How much motion the TV interface uses. Missing in older settings, so Premium applies.
     * A first install uses Performance instead ([firstInstall]). Performance keeps the same
     * layout with shorter motion and no glow.
     */
    val motionQuality: MotionQuality = MotionQuality.PREMIUM,
    /**
     * Fast mode: the menu, focus and scrolling jump instead of animating. Auto: on for low-end
     * devices. Missing in older settings, so Auto applies. A first install uses On ([firstInstall]).
     * This is not playback "Snel starten" ([PlaybackSettings.fastStart] / FLAG_DETECT_ACCESS_UNITS).
     */
    val fastMode: FastMode = FastMode.AUTO,
    /** Settings › IPTV: where the IPTV page gets its lists. Logins of a playlist are in the SecretStore. */
    val iptvSource: IptvSourceMode = IptvSourceMode.XSTREAMITY,
    val iptvPlaylistKind: IptvPlaylistKind = IptvPlaylistKind.M3U,
    /** Settings › IPTV: how often a playlist is refreshed in the background. */
    val iptvRefreshInterval: IptvRefreshInterval = IptvRefreshInterval.EVERY_24H,
    /** Settings > IPTV: show a notice a few days before an Xtream account expires. */
    val iptvExpiryWarning: Boolean = true,
    /** Minutes to start an IPTV capture before the programme (Settings > IPTV). */
    val iptvRecordMarginBeforeMin: Int = 1,
    /** Minutes to keep an IPTV capture after the programme (Settings > IPTV). */
    val iptvRecordMarginAfterMin: Int = 2,
    /** Index into getExternalFilesDirs(DIRECTORY_MOVIES); 0 is internal app storage. */
    val iptvRecordVolume: Int = 0,
    /**
     * SubSource language slugs offered for IPTV films and series.
     * Null means the choice was never saved, so the app language is used.
     */
    val iptvSubtitleLanguages: List<String>? = null,
    /** Missing in older settings, so a dropped channel stays dropped. */
    val tvFallback: TvFallback = TvFallback.OFF,
    /** Live TV subtitles (off, or a language/kind), for satellite and IPTV; per profile and synced. */
    val liveSubtitles: com.enigmacast.domain.player.LiveSubtitles = com.enigmacast.domain.player.LiveSubtitles(),
    /** Subtitle choice per series (IPTV/torrent episodes), see [com.enigmacast.domain.player.SeriesSubtitles]; per profile and synced. */
    val seriesSubtitles: Map<String, com.enigmacast.domain.player.LiveSubtitles> = emptyMap(),
    /**
     * Audio language per series, on this device only. Not copied into a profile and not synced.
     * Empty leaves playback as it was. See [com.enigmacast.domain.player.SeriesAudio].
     */
    val seriesAudio: Map<String, String> = emptyMap(),
    /**
     * When a channel has no guide of its own, fill it from iptv-epg.org. On by default;
     * a real receiver or provider guide is never replaced.
     */
    val fallbackEpgEnabled: Boolean = true,
    /** Extra iptv-epg.org country codes (lowercase), on top of the ones chosen automatically. */
    val fallbackEpgCountries: List<String> = emptyList(),
    /** Settings › Torrent: automatic stream selection; missing in older settings, so it stays off. */
    val torrentSelection: com.enigmacast.domain.torrent.smart.TorrentSelectionSettings = com.enigmacast.domain.torrent.smart.TorrentSelectionSettings(),
    /** Settings › Cinema Mode. Missing in older settings, so it stays off. */
    val cinema: CinemaSettings = CinemaSettings(),
    /** Settings › Appearance. Missing in older settings, so IPTV and Torrents keep the poster grid. */
    val browseLayout: BrowseLayout = BrowseLayout.GRID,
    /**
     * Settings › Guide & Home: clock time by which a film should end to appear on the wind-down row.
     * 0 is off (older settings and the default). See [com.enigmacast.domain.films.EveningFit].
     */
    val windDownMinutes: Int = 0,
    /**
     * Settings › Playback: minutes of playback without a key before asking if anyone is still
     * watching. 0 is off. See [com.enigmacast.domain.player.PresencePolicy].
     */
    val presenceMinutes: Int = 0,
    /** Settings › My Items: count local viewing time; off by default. */
    val watchDiaryEnabled: Boolean = false,
    /** Settings › Guide & Home: AutoSwitch does not zap during this window; 0 means off. */
    val autoSwitchQuietStartMinutes: Int = 0,
    val autoSwitchQuietEndMinutes: Int = 0,
    /** Last search queries on this device (newest first, capped in [com.enigmacast.domain.search.SearchHistory]). */
    val searchHistory: List<String> = emptyList(),
    /**
     * Settings › Appearance: size of text on the channel banner and player OSD.
     * 0 is the size the app already uses. It does not change Settings text.
     * See [com.enigmacast.domain.osd.OsdTextSize].
     */
    val osdTextStep: Int = 0,
    /**
     * Settings › Playback: swipe the right side of the picture to change volume.
     * Off by default. Ignored on a television, so the remote is unchanged.
     */
    val touchVolumeEnabled: Boolean = false,
) {
    fun activeReceiver(): ReceiverConfig? {
        return receivers.firstOrNull { it.id == activeReceiverId } ?: receivers.firstOrNull()
    }

    companion object {
        /**
         * Defaults written when this TV has never stored settings. Existing files keep the
         * field defaults (Beweging = Premium, Snelle modus = Automatisch) even when those
         * keys are missing from the JSON.
         */
        fun firstInstall(): AppSettings = AppSettings(
            motionQuality = MotionQuality.PERFORMANCE,
            fastMode = FastMode.ON,
        )
    }
}

data class ReceiverCapabilities(
    val model: String = "",
    val brand: String = "",
    val imageDistro: String = "",
    val imageVersion: String = "",
    val enigmaVersion: String = "",
    val webifVersion: String = "",
    val grabPng: Boolean = false,
    val grabJpg: Boolean = false,
    val grabOsd: Boolean = false,
    val grabAll: Boolean = false,
    val authenticationRequired: Boolean = false,
    val https: Boolean = false,
    val streamingAvailable: Boolean = false,
    /** OpenWebif `transcoding`: the receiver has an encoder and the TranscodingSetup plugin. */
    val transcoding: Boolean = false,
)

data class EnigmaService(
    val name: String = "",
    val reference: String = "",
    val provider: String = "",
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
)

data class EpgEvent(
    val title: String,
    val shortDescription: String,
    val plot: String,
    val beginLabel: String,
    val endLabel: String,
    val beginEpochSec: Long,
    val durationSec: Long,
    val current: Boolean,
    /** OpenWebif event id, for a receiver timer. -1 when the guide answer had none. */
    val eventId: Int = -1,
)

data class ChannelGuide(
    val channelName: String,
    val serviceReference: String,
    val events: List<EpgEvent>,
) {
    val currentEvent: EpgEvent? get() = events.firstOrNull { it.current } ?: events.firstOrNull()
}

data class BouquetEntry(
    val name: String,
    val reference: String,
    /** Enigma2 channel number (bouquet start + position), or 0 when OpenWebif did not say. */
    val number: Int = 0,
    /** Picon path on the receiver, e.g. `/picon/1_0_1_….png`, or empty. */
    val picon: String = "",
)

data class BouquetChannelList(
    val bouquetName: String,
    val bouquetReference: String = "",
    val channels: List<BouquetEntry>,
)

data class VolumeStatus(
    val level: Int,
    val muted: Boolean,
)

data class PowerStatus(
    val inStandby: Boolean,
)

/**
 * OpenWebif `/api/powerstate?newstate=N` values (oe-alliance and E2OpenPlugins `control.py`).
 * The reply carries `instandby` as it was *before* the command, so callers poll the state afterwards.
 */
enum class PowerAction(val newState: Int) {
    TOGGLE_STANDBY(0),
    DEEP_STANDBY(1),
    REBOOT(2),
    RESTART_GUI(3),
    WAKE_UP(4),
    STANDBY(5),
    ;

    /** Reboot, GUI restart and deep standby take the receiver off the network for a while. */
    val dropsConnection: Boolean get() = this == DEEP_STANDBY || this == REBOOT || this == RESTART_GUI
}

enum class SleepTimerAction(val wire: String) {
    STANDBY("standby"),
    SHUTDOWN("shutdown"),
}

data class SleepTimerStatus(
    val enabled: Boolean,
    val minutes: Int,
    val action: SleepTimerAction,
    val message: String = "",
)

data class ReceiverDetails(
    val model: String = "",
    val brand: String = "",
    val imageDistro: String = "",
    val imageVersion: String = "",
    val enigmaVersion: String = "",
    val webifVersion: String = "",
    val kernelVersion: String = "",
    val chipset: String = "",
    val uptime: String = "",
    val tuners: List<String> = emptyList(),
)

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Connecting : ConnectionState

    /** No receiver saved yet. */
    data object NotConfigured : ConnectionState
    data class Connected(val capabilities: ReceiverCapabilities) : ConnectionState
    data class Reconnecting(val reason: String) : ConnectionState
    data class Failed(val reason: String) : ConnectionState
}

data class PlayerState(
    val playbackState: String = "IDLE",
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoCodec: String = "",
    val audioCodec: String = "",
    /** Channels of the audio that plays (2, 6 …); 0 when not known. */
    val audioChannels: Int = 0,
    val bufferMs: Long = 0,
    val liveOffsetMs: Long = -1,
    val error: String? = null,
    /** "Nederlands · AC3 5.1"; empty before the first audio track. */
    val audioLabel: UiText = UiText.Empty,
    val audioTrackCount: Int = 0,
    /** Language of the subtitles being shown, or empty when none are on. */
    val subtitleLabel: UiText = UiText.Empty,
    val subtitleTrackCount: Int = 0,
    /** Width of one video pixel relative to its height (anamorphic SD is about 1.42). */
    val pixelRatio: Float = 1f,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** How far playback can continue without waiting (VOD/recordings/torrents), for the seek bar. */
    val bufferedPositionMs: Long = 0,
    val playing: Boolean = false,
    val filePlayback: Boolean = false,
    /** Song title from the stream (ICY / HLS), empty when the stream does not send one. */
    val streamTitle: String = "",
    /** Artist from the stream, empty when the stream does not send one. */
    val streamArtist: String = "",
    /** Live TV is paused; the stream keeps buffering so resume continues from this moment. */
    val timeshiftPaused: Boolean = false,
)

data class DebugInfo(
    val host: String = "",
    val serviceName: String = "",
    val serviceReference: String = "",
    val video: String = "",
    val audio: String = "",
    val media3State: String = "",
    val latency: String = "",
    val osdState: String = "",
    val osdRequestLatencyMs: Long = 0,
    val osdFps: Float = 0f,
    val lastKey: String = "",
    val network: String = "",
)

data class ConnectionTestResult(
    val success: Boolean,
    val message: UiText,
    val capabilities: ReceiverCapabilities? = null,
    val service: EnigmaService? = null,
    /** The receiver answered 401: wrong or missing username and password. */
    val authFailed: Boolean = false,
)

/** IPTV page source: the receiver's XStreamity playlists, or a playlist entered in the app. */
@Serializable
enum class IptvSourceMode { XSTREAMITY, PLAYLIST }

@Serializable
enum class IptvPlaylistKind { M3U, XTREAM }

/**
 * How often the IPTV playlist is fetched again in the background.
 * [MANUAL] only reloads when the viewer asks; the default is once a day, as before.
 */
enum class IptvRefreshInterval(val hours: Int?) {
    EVERY_6H(6),
    EVERY_12H(12),
    EVERY_24H(24),
    EVERY_48H(48),
    MANUAL(null),
    ;

    val maxAgeMs: Long? get() = hours?.let { it * 60L * 60_000L }
}

