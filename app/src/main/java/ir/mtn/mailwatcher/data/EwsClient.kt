package ir.mtn.mailwatcher.data

/** Compatibility facade retained for the rest of the app. */
class EwsClient(private val settings: AccountSettings) {
    fun fetchSnapshot(): SyncSnapshot {
        require(settings.isConfigured) { "Username and password are required." }
        return OwaClient(settings).fetchSnapshot()
    }

    companion object {
        const val OWA_BASE = "https://mail.mtnirancell.ir/owa/"
    }
}

class EwsException(message: String, cause: Throwable? = null) : Exception(message, cause)
