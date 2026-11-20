package com.eumeter.app.ui.screens.home

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.toPanelMetric

/**
 * ORGANISE lives in :ui-core (com.eumeter.ui.organise — the model and the
 * sheet, compiled by the phone and the desktop alike, FAMILY_UI §13). This
 * is the phone's edge onto it: its Room-backed models in, ui-core's answers
 * out. The moves themselves are HomeViewModel.organise*.
 */
fun orgKeyOf(m: Metric): String = com.eumeter.ui.organise.orgKeyOf(m.toPanelMetric())

fun drawerNameOf(pwm: PanelWithMetrics): String =
    com.eumeter.ui.organise.drawerNameOf(pwm.panel.displayConfig, pwm.metrics.map { it.toPanelMetric() })

fun isDrawerLike(pwm: PanelWithMetrics): Boolean =
    com.eumeter.ui.organise.isDrawerLike(pwm.metrics.size, pwm.childPanels.isNotEmpty(), pwm.panel.displayConfig)
