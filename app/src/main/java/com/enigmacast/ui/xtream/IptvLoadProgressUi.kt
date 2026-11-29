package com.enigmacast.ui.xtream

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.enigmacast.R
import com.enigmacast.data.xtream.IptvLoadProgress
import com.enigmacast.data.xtream.IptvLoadResult
import java.text.NumberFormat
import java.util.Locale

/** Plain-language labels for an IPTV playlist load, shared by Settings and the setup wizard. */
object IptvLoadProgressUi {
    fun titleRes(step: IptvLoadProgress.Step?): Int = when (step) {
        null, IptvLoadProgress.Step.CONNECT -> R.string.setup_iptv_progress_connect
        IptvLoadProgress.Step.ACCOUNT -> R.string.setup_iptv_progress_account
        IptvLoadProgress.Step.LIVE -> R.string.setup_iptv_progress_live
        IptvLoadProgress.Step.MOVIES -> R.string.setup_iptv_progress_movies
        IptvLoadProgress.Step.SERIES -> R.string.setup_iptv_progress_series
        IptvLoadProgress.Step.M3U -> R.string.setup_iptv_progress_entries
        IptvLoadProgress.Step.SAVE -> R.string.setup_iptv_progress_save
    }

    fun showsCount(step: IptvLoadProgress.Step?, count: Int): Boolean =
        count > 0 && step != null &&
            step != IptvLoadProgress.Step.CONNECT &&
            step != IptvLoadProgress.Step.ACCOUNT

    fun formatCount(count: Int, locale: Locale): String =
        NumberFormat.getIntegerInstance(locale).format(count.toLong())

    fun failureRes(failure: IptvLoadResult.Failure): Int = when (failure) {
        IptvLoadResult.Failure.NOT_CONFIGURED -> R.string.iptv_err_config
        IptvLoadResult.Failure.LOGIN -> R.string.iptv_err_login
        IptvLoadResult.Failure.HTTP -> R.string.iptv_err_http
        IptvLoadResult.Failure.UNREACHABLE -> R.string.iptv_err_unreachable
        IptvLoadResult.Failure.EMPTY -> R.string.iptv_err_empty
    }
}

@Composable
fun iptvLoadProgressLabel(progress: IptvLoadProgress?): String {
    val text = stringResource(IptvLoadProgressUi.titleRes(progress?.step))
    val count = progress?.count ?: 0
    return if (IptvLoadProgressUi.showsCount(progress?.step, count)) {
        stringResource(
            R.string.setup_iptv_progress_with_count,
            text,
            IptvLoadProgressUi.formatCount(count, Locale.getDefault()),
        )
    } else {
        text
    }
}
