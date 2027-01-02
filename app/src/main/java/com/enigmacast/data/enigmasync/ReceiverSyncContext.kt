package com.enigmacast.data.enigmasync

import com.enigmacast.data.gdrive.GoogleDriveAuthStore
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ThreadContextElement

/** Marks regular receiver synchronization; migration and switching back use their own transfer path. */
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
class ReceiverSyncContext(
    val store: GoogleDriveAuthStore,
    val lease: GoogleDriveAuthStore.ReceiverLease,
) : ThreadContextElement<ReceiverSyncContext?> {
    override val key: CoroutineContext.Key<*> get() = Key

    override fun updateThreadContext(context: CoroutineContext): ReceiverSyncContext? {
        val old = local.get()
        local.set(this)
        return old
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: ReceiverSyncContext?) {
        if (oldState == null) local.remove() else local.set(oldState)
    }

    fun check() {
        if (!store.receiverLeaseValid(lease)) throw java.io.IOException("Receiver synchronization is not active")
    }

    companion object Key : CoroutineContext.Key<ReceiverSyncContext> {
        private val local = ThreadLocal<ReceiverSyncContext?>()
        fun current(): ReceiverSyncContext? = local.get()
    }
}
