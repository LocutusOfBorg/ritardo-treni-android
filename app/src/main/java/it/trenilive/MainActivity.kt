package it.trenilive

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import it.trenilive.data.AppPrefs
import it.trenilive.domain.TrainRef
import it.trenilive.service.TrackingService
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
        val locale = Locale.forLanguageTag(AppPrefs(base).language())
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openTrain = trainFrom(intent)
        setContent {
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
