package com.enigmacast.domain.xtream

import android.view.KeyEvent
import com.enigmacast.domain.remote.Bindings
import com.enigmacast.domain.remote.KeyBindings
import com.enigmacast.domain.remote.PlayerAction

/** What a key does in the IPTV full player. */
sealed interface IptvKeyAction {
    data class Zap(val step: Int) : IptvKeyAction
    data object Banner : IptvKeyAction
    /** OK on the banner a zap brought up: the info banner (Down then opens the options), no pause or list. */
    data object OptionsBanner : IptvKeyAction
    /** Back to the live channel watched before this one (Right by default). */
    data object PreviousChannel : IptvKeyAction
    data object Details : IptvKeyAction
    data object Options : IptvKeyAction
    data object ChannelList : IptvKeyAction
    data object Pause : IptvKeyAction
    /** A digit 0-9 typed on the remote, to zap by channel number in the current category. */
    data class Digit(val digit: Int) : IptvKeyAction
    data object None : IptvKeyAction
}

/**
 * The key state machine of the Enigma2 own-tuner player (RemoteDisplayViewModel.handleOwnKey),
 * for IPTV: the same Settings › Remote control keys (Up = next channel, Down = previous),
 * OK without a banner shows it, OK on the banner pauses (films) or opens the list (live),
 * and Down opens the options only on a banner that OK or Info brought up; after a
 * zap Down keeps zapping.
 */
object IptvPlayerKeys {
    fun action(keyCode: Int, bindings: Bindings, banner: Boolean, bannerFromZap: Boolean, vod: Boolean): IptvKeyAction {
        if (com.enigmacast.domain.tuner.OwnTunerKeys.action(keyCode) == com.enigmacast.domain.tuner.OwnKeyAction.DIGIT) {
            val digit = com.enigmacast.domain.tuner.OwnTunerKeys.digit(keyCode)
            if (digit in 0..9) return IptvKeyAction.Digit(digit)
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && banner && !bannerFromZap) return IptvKeyAction.Options
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            // The same decision as the own tuner (BannerOk): a zap banner turns into the info banner first.
            return when (com.enigmacast.domain.tuner.BannerOk.decide(tunerTrouble = false, radio = vod, banner = banner, fromZap = bannerFromZap)) {
                com.enigmacast.domain.tuner.BannerOk.Action.SHOW_BANNER -> IptvKeyAction.Banner
                com.enigmacast.domain.tuner.BannerOk.Action.OPTIONS_BANNER -> IptvKeyAction.OptionsBanner
                else -> if (vod) IptvKeyAction.Pause else IptvKeyAction.ChannelList
            }
        }
        return when (KeyBindings.lookup(bindings, keyCode, long = false)) {
            PlayerAction.CHANNEL_UP -> IptvKeyAction.Zap(1)
            PlayerAction.CHANNEL_DOWN -> IptvKeyAction.Zap(-1)
            PlayerAction.CHANNEL_LIST -> IptvKeyAction.ChannelList
            PlayerAction.INFO -> IptvKeyAction.Details
            PlayerAction.BANNER -> IptvKeyAction.Banner
            PlayerAction.OPTIONS, PlayerAction.AUDIO_TRACK, PlayerAction.SUBTITLES, PlayerAction.PICTURE_MODE -> IptvKeyAction.Options
            // Live too: the provider stream pauses in the player's buffer (as on satellite).
            PlayerAction.PAUSE -> IptvKeyAction.Pause
            PlayerAction.PREVIOUS_CHANNEL -> if (vod) IptvKeyAction.None else IptvKeyAction.PreviousChannel
            else -> IptvKeyAction.None
        }
    }
}

/** Channel names of a playlist and of the receiver, made comparable: "NL - NPO 1 HD" → "npo1". */
object IptvNames {
    private val PREFIX = Regex("^\\s*[A-Za-z]{2,3}\\s*[:|\\-\\u2013\\u2014]\\s+")
    private val SUFFIX = Regex("\\b(fhd|uhd|hd|sd|4k|hevc|h265|backup|\\+1)\\b")
    private val NON = Regex("[^a-z0-9]")

    fun normalize(name: String): String {
        var s = name.lowercase().replace(PREFIX, "").replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        s = s.replace(SUFFIX, " ")
        return s.replace(NON, "")
    }
}
