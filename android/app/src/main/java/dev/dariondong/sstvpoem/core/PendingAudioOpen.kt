package dev.dariondong.sstvpoem.core

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One-shot bridge from Android's intent system (ACTION_VIEW / ACTION_SEND of
 * an MP3) to Compose. MainActivity sets the URI; KotlinRoot switches to the
 * Receive tab; ReceiveScreen imports it, starts fast decode with auto-save, and
 * consumes the URI.
 */
object PendingAudioOpen {
    private val _uri = MutableStateFlow<Uri?>(null)
    val uri: StateFlow<Uri?> = _uri.asStateFlow()

    fun set(uri: Uri) {
        _uri.value = uri
    }

    /** Clears only if [uri] is still the pending one (avoids racing a newer intent). */
    fun consume(uri: Uri) {
        if (_uri.value == uri) _uri.value = null
    }
}
