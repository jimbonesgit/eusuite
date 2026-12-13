package com.eumeter.ui.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.ui.model.ExcludeFilter
import com.eumeter.ui.model.GoalPeriod
import com.eumeter.ui.model.NumericValueFilter
import com.eumeter.ui.model.StringValueFilter
import com.eumeter.ui.model.SubPeriodUnit

/*
 * THE SMALL CONTROLS A CONDITION'S CARD IS MADE OF. Each sits in a line of
 * words ("Total at least [8000] steps [this period]"), so each is a pill
 * the height of a word, never a form field with a label over it.
 */

private val PillShape = RoundedCornerShape(50)
private val FieldShape = RoundedCornerShape(8.dp)
// Pills and fields are a wash of the text colour, not a fixed surface tone: a fixed tone vanished into a card of the same tone.

/** A word that is a choice: lit when chosen. */
@Composable
internal fun GoalPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = PillShape,
        color = if (selected) c.secondaryContainer else c.onSurface.copy(alpha = 0.09f),
        contentColor = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
        modifier = modifier.pointerHoverIcon(PointerIcon.Hand).clip(PillShape).clickable(onClick = onClick),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** Two words, one of them meant ("Yes | No", "at least | at most"): one pill, the chosen half lit. */
@Composable
internal fun GoalEither(first: String, second: String, isFirst: Boolean, onPick: (first: Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(PillShape).background(c.onSurface.copy(alpha = 0.09f))) {
        for ((word, mine) in listOf(first to true, second to false)) {
            val on = mine == isFirst
            Text(
                word, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                color = if (on) c.onSecondaryContainer else c.onSurfaceVariant,
                modifier = Modifier.clip(PillShape)
                    .then(if (on) Modifier.background(c.secondaryContainer) else Modifier)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { if (!on) onPick(mine) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** A word that opens the others it could be. */
@Composable
internal fun GoalMenuChip(label: String, options: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier, accent: Boolean = false) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(PillShape).background(c.onSurface.copy(alpha = 0.09f))
                .pointerHoverIcon(PointerIcon.Hand).clickable { open = true }
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (accent) c.primary else c.onSurface)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, tint = c.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, pick) ->
                EuMenuItem(text = { EuLabel(text) }, onClick = { open = false; pick() })
            }
        }
    }
}

/** A plain word in the line. */
@Composable
internal fun GoalWord(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(vertical = 6.dp))
}

/**
 * A number in the line. What is typed is kept as typed; the goal changes
 * whenever it reads as a number that is allowed, and otherwise waits.
 */
@Composable
internal fun GoalNumberField(
    value: Double,
    onChange: (Double) -> Unit,
    name: String,
    modifier: Modifier = Modifier,
    integer: Boolean = false,
    min: Double = Double.NEGATIVE_INFINITY,
) {
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(GoalEnglish.trim(value)) }
    // Changed from outside (undo, the stepper): show it. While it is being typed it is left alone.
    LaunchedEffect(value) { if (text.toDoubleOrNull() != value) text = GoalEnglish.trim(value) }
    BasicTextField(
        value = text,
        onValueChange = { t ->
            val clean = t.filter { it.isDigit() || (!integer && it == '.') || (min < 0 && it == '-') }.take(12)
            text = clean
            clean.toDoubleOrNull()?.let { v -> if (v >= min && v != value) onChange(v) }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.labelLarge.copy(color = c.onSurface, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
        modifier = modifier.width((30 + 9 * text.length.coerceIn(1, 10)).dp).semantics { contentDescription = name },
        decorationBox = { inner ->
            Box(Modifier.clip(FieldShape).background(c.onSurface.copy(alpha = 0.09f)).padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { inner() }
        },
    )
}

/** A count: the number, with one less and one more either side of it. */
@Composable
internal fun GoalCount(value: Int, onChange: (Int) -> Unit, name: String, min: Int = 1) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(FieldShape).background(c.onSurface.copy(alpha = 0.09f)), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun step(sign: String, what: String, by: Int) {
            val can = value + by >= min
            Text(
                sign, style = MaterialTheme.typography.labelLarge,
                color = if (can) c.onSurfaceVariant else c.onSurfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)
                    .clickable(enabled = can, onClickLabel = what) { onChange(value + by) }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
        }
        step("−", "One less", -1)
        GoalNumberField(value.toDouble(), { onChange(it.toInt()) }, name, integer = true, min = min.toDouble())
        step("+", "One more", 1)
    }
}

/** A short piece of text in the line (a time, an answer). [accept] says when what is typed is taken. */
@Composable
internal fun GoalTextField(
    value: String,
    onChange: (String) -> Unit,
    name: String,
    width: Dp,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    accept: (String) -> Boolean = { true },
    onEnter: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(value) }
    // Changed from outside: show it, unless something half-typed is standing there.
    LaunchedEffect(value) { if (text != value && accept(text)) text = value }
    BasicTextField(
        value = text,
        onValueChange = { t -> text = t.take(40); if (accept(text)) onChange(text) },
        singleLine = true,
        textStyle = MaterialTheme.typography.labelLarge.copy(color = c.onSurface),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(imeAction = if (onEnter != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onEnter?.invoke() }),
        modifier = modifier.width(width).semantics { contentDescription = name },
        decorationBox = { inner ->
            Box(Modifier.clip(FieldShape).background(c.onSurface.copy(alpha = 0.09f)).padding(horizontal = 8.dp, vertical = 6.dp)) {
                if (text.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 1)
                inner()
            }
        },
    )
}

// ── Periods ─────────────────────────────────────────────────────────────────

/**
 * The period a condition looks at, as a word that opens the others. The
 * "goal window" (no period of its own) is offered only where a goal already
 * has it: a new condition always says its period outright.
 */
@Composable
internal fun GoalPeriodChip(period: GoalPeriod?, onChange: (GoalPeriod?) -> Unit, owner: GoalOwner, inSub: SubPeriodUnit?) {
    val options = buildList<Pair<String, () -> Unit>> {
        if (inSub != null) add(GoalEnglish.periodWords(GoalPeriod.SubPeriod, owner, inSub).cap() to { onChange(GoalPeriod.SubPeriod) })
        val reset = GoalEnglish.periodWords(GoalPeriod.Reset, owner).cap()
        add((owner.resetWords?.takeIf { !owner.compound }?.let { "$reset ($it)" } ?: reset) to { onChange(GoalPeriod.Reset) })
        if (period == null) add(GoalEnglish.periodWords(null, owner).cap() to { onChange(null) })
        add("In the last…" to { if (period !is GoalPeriod.Rolling) onChange(GoalPeriod.Rolling(24.0)) })
        add("Since a set time…" to { if (period !is GoalPeriod.Fixed) onChange(GoalPeriod.Fixed(com.eumeter.ui.time.DayStart.anchor)) })
    }
    val label = when (period) {
        is GoalPeriod.Rolling -> "in the last"
        is GoalPeriod.Fixed -> "since"
        else -> GoalEnglish.periodWords(period, owner, inSub)
    }
    GoalMenuChip(label, options)
}

/** What a rolling or a set-time period still needs said: how long, or from when. Nothing for the others. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoalPeriodDetail(period: GoalPeriod?, onChange: (GoalPeriod?) -> Unit) {
    when (period) {
        is GoalPeriod.Rolling -> {
            val (n, unit) = spanOf(period.hours)
            GoalNumberField(n, { onChange(GoalPeriod.Rolling(it * unit.hours)) }, "How long", min = 0.01)
            GoalMenuChip(
                if (n == 1.0) unit.one else unit.many,
                GoalSpanUnit.entries.map { u -> u.many to { onChange(GoalPeriod.Rolling(n * u.hours)) } },
            )
        }
        is GoalPeriod.Fixed -> {
            val a = GoalAnchor.parse(period.anchor)
            if (a == null) {
                // Written in a way the pickers do not know: shown as written, and editable as text.
                GoalTextField(period.anchor, { onChange(GoalPeriod.Fixed(it)) }, "From when", 140.dp)
                return
            }
            fun set(next: GoalAnchor) = onChange(GoalPeriod.Fixed(next.text()))
            GoalMenuChip(a.every.label.lowercase(), GoalAnchor.Every.entries.map { e -> e.label to { set(a.copy(every = e)) } })
            when (a.every) {
                GoalAnchor.Every.WEEK -> GoalAnchor.WEEKDAYS.forEach { d ->
                    val on = d in a.weekdays
                    GoalPill(GoalEnglish.dayName(d).take(3), on) {
                        // A week with no day in it starts nowhere: the last one stays.
                        val next = if (on) a.weekdays - d else a.weekdays + d
                        if (next.isNotEmpty()) set(a.copy(weekdays = next))
                    }
                }
                GoalAnchor.Every.MONTH -> {
                    GoalWord("on the")
                    GoalTextField(
                        a.monthDays.joinToString(","), { t -> set(a.copy(monthDays = t.split(",").map { it.trim().toInt() })) },
                        "Days of the month", 70.dp, placeholder = "1,15",
                        accept = { t -> t.split(",").all { p -> p.trim().toIntOrNull()?.let { it in 1..31 } == true } },
                    )
                }
                GoalAnchor.Every.DAY -> {}
            }
            GoalWord("at")
            GoalTextField(a.time, { set(a.copy(time = it)) }, "Time", 62.dp, placeholder = "04:00", accept = GoalAnchor.Companion::validTime)
        }
        else -> {}
    }
}

private fun String.cap() = replaceFirstChar { it.uppercase() }

// ── Slices: "on enough days" ────────────────────────────────────────────────

/** Days, weeks, months, or blocks of hours. */
@Composable
internal fun GoalSliceChip(unit: SubPeriodUnit, count: Int, onChange: (SubPeriodUnit) -> Unit) {
    if (unit is SubPeriodUnit.Hours) {
        GoalWord(if (count == 1) "block of" else "blocks of")
        GoalNumberField(unit.n, { onChange(SubPeriodUnit.Hours(it)) }, "Hours in a block", min = 0.25)
    }
    GoalMenuChip(
        if (unit is SubPeriodUnit.Hours) "hours" else GoalEnglish.sliceWord(unit, count != 1),
        listOf(
            "days" to { onChange(SubPeriodUnit.Day) },
            "weeks" to { onChange(SubPeriodUnit.Week) },
            "months" to { onChange(SubPeriodUnit.Month) },
            "blocks of hours" to { if (unit !is SubPeriodUnit.Hours) onChange(SubPeriodUnit.Hours(6.0)) },
        ),
    )
}

/** The weekdays left out of the count, Monday first. Slices skipped by position have no control here and are kept as they are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoalSkipDays(ex: ExcludeFilter?, onChange: (ExcludeFilter?) -> Unit) {
    val days = ex?.daysOfWeek.orEmpty()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GoalWord("Not counting")
        // The engine numbers the week from Sunday (0); it is shown from Monday.
        for (d in listOf(1, 2, 3, 4, 5, 6, 0)) {
            val on = d in days
            GoalPill(GoalEnglish.dayName(SUNDAY_FIRST[d]).take(3), on) {
                val next = if (on) days - d else days + d
                val kept = (ex ?: ExcludeFilter()).copy(daysOfWeek = next.sorted())
                onChange(kept.takeIf { it.daysOfWeek.isNotEmpty() || it.nthOccurrence.isNotEmpty() })
            }
        }
    }
    GoalEnglish.nthWords(ex)?.let {
        Text("Also not counting $it.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val SUNDAY_FIRST = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

// ── Counting only some entries ──────────────────────────────────────────────

/** Which values an entry count takes: any, or those over / under / exactly / between. [scale] is the shown unit in stored units. */
@Composable
internal fun GoalNumberFilter(f: NumericValueFilter?, onChange: (NumericValueFilter?) -> Unit, scale: Double, unit: String?) {
    val seed = when (f) {
        is NumericValueFilter.Over -> f.value
        is NumericValueFilter.Under -> f.value
        is NumericValueFilter.Equals -> f.value
        is NumericValueFilter.Between -> f.lo
        null -> scale
    }
    GoalWord("Counting")
    GoalMenuChip(
        when (f) {
            null -> "every value"
            is NumericValueFilter.Over -> "values over"
            is NumericValueFilter.Under -> "values under"
            is NumericValueFilter.Equals -> "values of exactly"
            is NumericValueFilter.Between -> "values from"
        },
        listOf(
            "Every value" to { onChange(null) },
            "Values over…" to { onChange(NumericValueFilter.Over(seed)) },
            "Values under…" to { onChange(NumericValueFilter.Under(seed)) },
            "Values of exactly…" to { onChange(NumericValueFilter.Equals(seed)) },
            "Values from… to…" to { onChange(NumericValueFilter.Between(seed, ((f as? NumericValueFilter.Between)?.hi ?: (seed + scale)))) },
        ),
    )
    when (f) {
        is NumericValueFilter.Over -> GoalNumberField(f.value / scale, { onChange(NumericValueFilter.Over(it * scale)) }, "Value")
        is NumericValueFilter.Under -> GoalNumberField(f.value / scale, { onChange(NumericValueFilter.Under(it * scale)) }, "Value")
        is NumericValueFilter.Equals -> GoalNumberField(f.value / scale, { onChange(NumericValueFilter.Equals(it * scale)) }, "Value")
        is NumericValueFilter.Between -> {
            GoalNumberField(f.lo / scale, { onChange(f.copy(lo = it * scale)) }, "From")
            GoalWord("to")
            GoalNumberField(f.hi / scale, { onChange(f.copy(hi = it * scale)) }, "To")
        }
        null -> {}
    }
    if (f != null && unit != null) GoalWord(unit)
}

private enum class AnswerMode { ANY, ONLY, BUT }

/** Which answers an entry count takes: any, only some, or all but some. */
@Composable
internal fun GoalAnswerFilter(f: StringValueFilter?, onChange: (StringValueFilter?) -> Unit, options: List<String>) {
    val stored = when (f) {
        null -> AnswerMode.ANY
        is StringValueFilter.Is, is StringValueFilter.In -> AnswerMode.ONLY
        is StringValueFilter.Not, is StringValueFilter.NotIn -> AnswerMode.BUT
    }
    // "Only…" with no answer chosen yet is not a filter the record can hold; it waits here until one is.
    var mode by remember { mutableStateOf(stored) }
    LaunchedEffect(stored) { if (stored != AnswerMode.ANY) mode = stored }
    val values = when (f) {
        is StringValueFilter.Is -> listOf(f.value)
        is StringValueFilter.In -> f.values
        is StringValueFilter.Not -> listOf(f.value)
        is StringValueFilter.NotIn -> f.values
        null -> emptyList()
    }
    fun build(m: AnswerMode, v: List<String>): StringValueFilter? = when {
        m == AnswerMode.ANY || v.isEmpty() -> null
        m == AnswerMode.ONLY -> if (v.size == 1) StringValueFilter.Is(v[0]) else StringValueFilter.In(v)
        else -> if (v.size == 1) StringValueFilter.Not(v[0]) else StringValueFilter.NotIn(v)
    }
    fun pick(m: AnswerMode) { mode = m; onChange(build(m, values.ifEmpty { options.take(1) })) }
    GoalWord("Counting")
    GoalMenuChip(
        when (mode) { AnswerMode.ANY -> "every answer"; AnswerMode.ONLY -> "only"; AnswerMode.BUT -> "everything but" },
        listOf("Every answer" to { pick(AnswerMode.ANY) }, "Only…" to { pick(AnswerMode.ONLY) }, "Everything but…" to { pick(AnswerMode.BUT) }),
    )
    if (mode != AnswerMode.ANY) GoalAnswers(values, { onChange(build(mode, it)) }, options)
}

/**
 * Answers, chosen: a choice metric's options as pills in the metric's own
 * order, any other answer typed and added. Emits into the line it is in.
 */
@Composable
internal fun GoalAnswers(values: List<String>, onChange: (List<String>) -> Unit, options: List<String>) {
    for (o in options) {
        val on = o in values
        GoalPill(o, on) { onChange(if (on) values - o else values + o) }
    }
    // Answers that are not (or no longer) among the options stay, and can be taken off.
    for (v in values.filter { it !in options }) GoalPill("$v  ×", true) { onChange(values - v) }
    var typed by remember { mutableStateOf("") }
    var round by remember { mutableStateOf(0) }
    androidx.compose.runtime.key(round) {
        GoalTextField(
            "", { typed = it }, "Another answer", 110.dp, placeholder = if (options.isEmpty()) "An answer" else "Another",
            onEnter = {
                val t = typed.trim()
                if (t.isNotEmpty() && t !in values) onChange(values + t)
                typed = ""; round++
            },
        )
    }
    if (typed.isNotBlank()) GoalPill("Add", false) {
        val t = typed.trim()
        if (t !in values) onChange(values + t)
        typed = ""; round++
    }
}

/** Which of the tile's metrics a leaf looks at, in the tile's own order. */
@Composable
internal fun GoalMemberChip(owner: GoalOwner, id: Long, onPick: (GoalMetricInfo) -> Unit) {
    val name = owner.member(id)?.name ?: "A metric no longer here"
    GoalMenuChip(name, owner.members.map { m -> m.name to { onPick(m) } }, accent = true)
}
