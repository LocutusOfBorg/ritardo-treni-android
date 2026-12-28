package it.trenilive

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowInsetsController
import it.trenilive.data.withAppLanguage
import it.trenilive.domain.TrainRef
import it.trenilive.service.TrackingService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import it.trenilive.ui.TreniLiveApp

class MainActivity : ComponentActivity() {
    /** Set when a tracking notification asks to open a train's map. */
    private var openTrain by mutableStateOf<TrainRef?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.withAppLanguage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // This Activity library's edge-to-edge helper uses deprecated window setters on API 35.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            enableEdgeToEdge()
        }
        if (savedInstanceState == null) openTrain = trainFrom(intent)
        setContent {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val dark = isSystemInDarkTheme()
                SideEffect {
                    val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    checkNotNull(window.insetsController)
                        .setSystemBarsAppearance(if (dark) 0 else lightBars, lightBars)
                }
            }
            TreniLiveTheme {
                TreniLiveApp(openTrain = openTrain, onTrainOpened = { openTrain = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        trainFrom(intent)?.let { openTrain = it }
    }

    private fun trainFrom(intent: Intent): TrainRef? {
        val number = intent.getStringExtra(TrackingService.EXTRA_NUMBER) ?: return null
        val origin = intent.getStringExtra(TrackingService.EXTRA_ORIGIN) ?: return null
        return TrainRef(number, origin, intent.getLongExtra(TrackingService.EXTRA_DEPARTURE, 0L))
    }
}

private val GreenBackground = Color(0xFF1B5E20)
private val GreenSurface = Color(0xFF2E7D32)
private val GreenSurfaceVariant = Color(0xFF388E3C)

@Composable
private fun TreniLiveTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    // Dark mode uses a green background to match the app icon: the dynamic dark scheme is almost black.
    val colors = when {
        dark -> darkColorScheme(
            background = GreenBackground,
            surface = GreenSurface,
            surfaceVariant = GreenSurfaceVariant,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}
