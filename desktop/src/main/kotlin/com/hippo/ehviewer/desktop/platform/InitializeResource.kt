package com.hippo.ehviewer.desktop.platform

/** Transfer ownership to the caller only after initialization succeeds. */
internal inline fun <T : AutoCloseable> T.initializeResource(initialize: (T) -> Unit): T {
    try {
        initialize(this)
        return this
    } catch (failure: Throwable) {
        try {
            close()
        } catch (cleanup: Throwable) {
            if (cleanup !== failure) failure.addSuppressed(cleanup)
        }
        throw failure
    }
}
