package com.eumeter.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.eumeter.app.data.time.ExactAlarmAsk
import com.eumeter.app.data.time.TimerEngine
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.ui.time.LocalTimerHost
import com.eumeter.ui.time.TimerHost
import com.eumeter.ui.time.TimerLinkTarget
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface TimerHostEntryPoint {
    fun timerEngine(): TimerEngine
    fun metricRepository(): MetricRepository
    fun exactAlarmAsk(): ExactAlarmAsk
}

/**
 * Gives every timer panel under [content] its runs and controls
 * (LocalTimerHost). Provided once at the root, straight from the engine, so
 * a timer works the same on the home, in a drawer, in a room or in edit
 * mode without each of those screens threading it through.
 */
@Composable
fun ProvideTimerHost(content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext
    val entry = remember(app) { EntryPointAccessors.fromApplication(app, TimerHostEntryPoint::class.java) }
    val engine = remember(entry) { entry.timerEngine() }
    val metrics = remember(entry) { entry.metricRepository() }
    val ask = remember(entry) { entry.exactAlarmAsk() }
    val scope = rememberCoroutineScope()
    val runs by engine.runs.collectAsState()
    // The duration metrics a run can be logged into, keyed by record uid —
    // the one identity that means the same metric on every device.
    val targets by produceState(emptyList<TimerLinkTarget>(), metrics) {
        metrics.observeActive()
            .map { all ->
                all.filter { it.inputType == Metric.InputType.DURATION }.mapNotNull { m ->
                    metrics.getMetricUid(m.id)?.let { uid -> TimerLinkTarget(uid, m.name) }
                }
            }
            .collect { value = it }
    }
    val host = remember(runs, targets) {
        fun go(block: suspend () -> Unit) { scope.launch(Dispatchers.IO) { block() } }
        TimerHost(
            runs = runs,
            linkTargets = targets,
            start = { id, targetMs, link ->
                go { engine.start(id, targetMs, link) }
                // A countdown rings on time: the access that makes that so
                // is asked for the moment it first matters, as for an alarm.
                if (targetMs != null) ask.requestForAlarm()
            },
            pause = { id -> go { engine.pause(id) } },
            resume = { id -> go { engine.resume(id) } },
            stop = { id -> go { engine.stop(id) } },
            discard = { id -> go { engine.discard(id) } },
            extend = { id, by -> go { engine.extend(id, by) } },
            setRunLink = { id, link -> go { engine.setRunLink(id, link) } },
            saveConfig = { id, config ->
                go { metrics.getMetricById(id)?.let { m -> metrics.updateMetric(m.copy(config = config)) } }
            },
        )
    }
    CompositionLocalProvider(LocalTimerHost provides host, content = content)
}
