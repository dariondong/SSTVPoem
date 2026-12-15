package dev.dariondong.sstvpoem

import android.app.Application
import dev.dariondong.sstvpoem.core.ArchiveStore
import dev.dariondong.sstvpoem.core.ReceiverService
import dev.dariondong.sstvpoem.core.RecordingStore
import dev.dariondong.sstvpoem.core.SettingsStore

/**
 * Initializes process-wide stores before any UI is composed: settings, the
 * archive index, and the listening notification channel.
 */
class SstvPoemApp : Application() {

    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        ArchiveStore.init(this)
        RecordingStore.init(this)
        runCatching { ReceiverService.ensureChannel(this) }
    }
}
