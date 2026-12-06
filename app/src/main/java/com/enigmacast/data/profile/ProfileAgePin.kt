package com.enigmacast.data.profile

import com.enigmacast.domain.hotel.HotelRuntime
import com.enigmacast.domain.profile.AgeGate
import com.enigmacast.domain.profile.ProfileState
import com.enigmacast.domain.security.PinCheck
import com.enigmacast.domain.security.PinHash
import com.enigmacast.data.security.ProfilePinLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The age-limit check against the active profile and its existing PIN.
 * Hotel mode is ignored here so the hotel PIN flow stays as it is.
 */
@Singleton
class ProfileAgePin @Inject constructor(
    private val profiles: ProfileStore,
    private val pins: ProfilePinLock,
) {
    fun asks(certification: String): Boolean {
        val profile = profiles.state.value.active
        val uuid = profile.uuid.ifBlank { ProfileState.LEGACY_UUID }
        return AgeGate.asksPin(certification, profile.ageLimit, HotelRuntime.active, pins.hasPin(uuid))
    }

    fun check(pin: String): PinCheck {
        if (!PinHash.valid(pin)) return PinCheck.Wrong(0)
        val profile = profiles.state.value.active
        val uuid = profile.uuid.ifBlank { ProfileState.LEGACY_UUID }
        return pins.check(uuid, pin)
    }
}
