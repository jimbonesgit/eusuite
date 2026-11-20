package com.eumeter.euclock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * THE RING SCREEN of euclock's own engine (only where euclock rings alone):
 * over the lock screen, the screen turned on. The clock, what is ringing, a
 * big Off (filled, in the error colour: it ends the ring) and the snoozes
 * (tonal). Shown, it checks the ring is actually sounding and starts it
 * again if not (OwnEngine.guard). It closes when nothing is left ringing.
 */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val engine = OwnEngine.get(this)
        setContent {
            EuFamily(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val book by engine.book.collectAsState()
                    val ringing = book.rings.filter { it.snoozedUntil == null }
                    LaunchedEffect(ringing.isEmpty()) { if (ringing.isEmpty()) finish() }
                    LaunchedEffect(ringing.map { it.id }) { withContext(Dispatchers.IO) { ringing.forEach { engine.guard(it.id) } } }
                    val r = ringing.firstOrNull() ?: return@Surface
                    val alarm = book.alarm(r.id)
                    val title = if (r.timer) book.timer(r.id)?.name?.ifBlank { null } ?: "Timer"
                        else alarm?.name?.ifBlank { null } ?: ("Alarm " + (alarm?.times?.firstOrNull()?.hhmm ?: ""))
                    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()), fontSize = 72.sp, fontWeight = FontWeight.Light)
                        Spacer(Modifier.height(8.dp))
                        Text(title.trim(), style = MaterialTheme.typography.headlineSmall)
                        if (!r.timer && !alarm?.message.isNullOrBlank()) Text(alarm!!.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (r.timer) Text("Time is up", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(40.dp))
                        Button(
                            onClick = { RingService.stop(this@RingActivity); Thread { engine.off(r.id) }.start() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                            modifier = Modifier.fillMaxWidth().height(72.dp),
                        ) { EuLabel("Off", style = MaterialTheme.typography.headlineSmall) }
                        if (!r.timer) {
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (m in alarm?.snooze.orEmpty().take(3)) FilledTonalButton(onClick = {
                                    RingService.stop(this@RingActivity); Thread { engine.snooze(r.id, m) }.start()
                                }) { EuLabel("Snooze $m min") }
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { RingService.stop(this@RingActivity); Thread { engine.missed(r.id) }.start() }) {
                                EuLabel("Log as no response", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        fun show(ctx: Context) {
            runCatching { ctx.startActivity(Intent(ctx, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        }
    }
}
