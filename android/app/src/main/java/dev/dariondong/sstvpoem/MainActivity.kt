package dev.dariondong.sstvpoem

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.dariondong.sstvpoem.core.PendingAudioOpen
import dev.dariondong.sstvpoem.ui.SstvPoemRoot

/**
 * Single-activity host. The app is entirely Jetpack Compose; the Activity only
 * installs edge-to-edge white system bars and the Compose root. The foreground
 * listening service is separate and survives this Activity being recreated.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleAudioIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
        )
        setContent { SstvPoemRoot() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAudioIntent(intent)
    }

    /**
     * Registered in AndroidManifest as an MP3 viewer/share target. The URI is
     * handed to Compose through PendingAudioOpen; ReceiveScreen imports it and
     * runs fast decode with forced archive. MP3 is also accepted from other
     * audio filters the OS routes here (WAV continues to work).
     */
    private fun handleAudioIntent(intent: Intent?) {
        if (intent == null) return
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: streamExtra(intent)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: streamListExtra(intent)
            }
            else -> null
        } ?: return
        Log.i("SSTVpoemImport", "handleAudioIntent action=${intent.action} uri=$uri type=${intent.type}")
        PendingAudioOpen.set(uri)
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(intent: Intent): Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamListExtra(intent: Intent): Uri? =
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.firstOrNull()
}
