package com.enigmacast.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import com.enigmacast.R
import com.enigmacast.data.profile.ProfileAgePin
import com.enigmacast.domain.security.PinCheck
import com.enigmacast.domain.security.PinHash
import com.enigmacast.ui.security.PinPad
import androidx.compose.ui.res.stringResource

/**
 * One explicit PIN step before a title above the profile's age limit plays.
 * The pending play runs only after the existing profile PIN is accepted.
 */
class AgePinSession(private val gate: ProfileAgePin) {
    var title by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var run: (() -> Unit)? = null

    /** True when playback must wait for the PIN. [run] is the play that was asked for. */
    fun hold(certification: String, title: String, run: () -> Unit): Boolean {
        if (!gate.asks(certification)) return false
        error = null
        this.title = title.ifBlank { certification }
        this.run = run
        return true
    }

    fun submit(pin: String, wrong: (Int) -> String, cooling: (Int) -> String) {
        if (!PinHash.valid(pin)) return
        when (val result = gate.check(pin)) {
            PinCheck.Ok -> {
                val next = run
                clear()
                next?.invoke()
            }
            is PinCheck.Wrong -> error = wrong(result.attemptsLeft)
            is PinCheck.CoolingDown -> error = cooling(result.seconds)
        }
    }

    fun cancel() = clear()

    private fun clear() {
        title = null
        error = null
        run = null
    }
}

/** The profile PIN pad, titled with the film so the step is visible. */
@Composable
fun AgePinDialog(session: AgePinSession) {
    val film = session.title ?: return
    val wrong = stringResource(R.string.pin_wrong)
    val cool = stringResource(R.string.pin_cooldown)
    Dialog(onDismissRequest = session::cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PinPad(
            title = stringResource(R.string.profile_age_pin, film),
            error = session.error,
            busy = false,
            onSubmit = { session.submit(it, { n -> wrong.format(n) }, { n -> cool.format(n) }) },
            onCancel = session::cancel,
        )
    }
}
