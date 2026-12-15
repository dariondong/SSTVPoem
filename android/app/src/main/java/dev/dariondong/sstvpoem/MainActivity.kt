package dev.dariondong.sstvpoem

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.dariondong.sstvpoem.ui.SstvPoemRoot

/**
 * Single-activity host. The app is entirely Jetpack Compose; the Activity only
 * installs edge-to-edge white system bars and the Compose root. The foreground
 * listening service is separate and survives this Activity being recreated.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
        )
        setContent { SstvPoemRoot() }
    }
}
