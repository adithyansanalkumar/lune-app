package lune.app.ui.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lune.app.trip.TripService
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.NightSkyTheme
import lune.app.ui.theme.StarfieldBackground

/** Full-screen wake-up screen, shown over the lock screen. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val place = intent.getStringExtra(EXTRA_PLACE) ?: "Lune"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "You're nearly there"
        setContent {
            NightSkyTheme {
                StarfieldBackground {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
                    ) {
                        Text(place.uppercase(), style = LuneType.Label)
                        Text(message, style = LuneType.Headline, textAlign = TextAlign.Center)
                        Box(
                            Modifier
                                .size(220.dp)
                                .shadow(60.dp, CircleShape, ambientColor = Night.Lavender, spotColor = Night.Lavender)
                                .clip(CircleShape)
                                .background(Brush.radialGradient(listOf(Color(0xFFE7DCFF), Night.Lavender, Color(0xFF5A3FB8))))
                                .border(2.dp, Night.Lilac, CircleShape)
                                .clickable { dismiss() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("I'm awake", style = LuneType.Title.copy(color = Color(0xFF1A1033), fontSize = 26.sp))
                        }
                    }
                }
            }
        }
    }

    private fun dismiss() {
        startService(Intent(this, TripService::class.java).setAction(TripService.ACTION_DISMISS))
        finish()
    }

    companion object {
        const val EXTRA_PLACE = "place"
        const val EXTRA_MESSAGE = "message"
    }
}
