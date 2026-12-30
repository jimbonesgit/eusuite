package com.eumeter.euweather

import androidx.compose.ui.graphics.asImageBitmap
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Place
import com.eumeter.look.EuLabel
import java.io.File

/**
 * THE PHONE UNDER THE SHARED SCREENS (shared/Host.kt): location and its
 * permissions, the notification permission and the background refresh,
 * the widgets, the map's WebView, the share sheet and the system's save
 * dialog, Back. Everything here is what the phone app always did; it was
 * only lifted out of the screens so the desktop can draw the same ones.
 */
class PhoneHost(private val ctx: Context, private val store: Store? = null) : WeatherHost {
    private val app: Context = ctx.applicationContext ?: ctx

    override val device = "phone"
    override val pointer = false
    /** The phone's own clock setting, unless the person chose one in euweather (Settings › Units). */
    override val is24Hour: Boolean get() = android.text.format.DateFormat.is24HourFormat(ctx).let { store?.h24(it) ?: it }
    override val background = true
    override val canLocate = true
    override val hasMap = true
    override val canShare = true

    override fun locationAllowed(): Boolean = com.eumeter.euweather.locationAllowed(app)
    override fun locate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit) = com.eumeter.euweather.locate(app, onFound, onFail)
    @Composable override fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit =
        com.eumeter.euweather.rememberLocate(onFound, onFail)

    @Composable override fun rememberTelling(onAnswered: () -> Unit): () -> Unit {
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswered() }
        return {
            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Refresher.arm(ctx)
        }
    }

    override fun arm() = Refresher.arm(app)

    override fun notificationsBlocked(): Boolean =
        !ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()

    override fun forecastKept(store: Store, place: Place, f: Forecast) = WeatherWidget.updateAll(app)

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

    override fun carrierPresent(): Boolean = com.eumeter.seam.EuSeam.offers(ctx, com.eumeter.common.EuApps.EUSYNC, "carrier")

    override fun eumeterPresent(): Boolean = com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUMETER)

    @Composable override fun PlaceMenuItems(place: Place, close: () -> Unit) {
        // the family's ways onto a grid (eu-seam EuPin.ways): one item where eumeter is the home app (or absent),
        // "Add to eumeter" and "Add to home" where eumeter is installed but another launcher is the home
        val ways = com.eumeter.seam.EuPin.ways(ctx)
        for (way in ways) com.eumeter.look.EuMenuItem(text = { EuLabel(if (ways.size == 1) "Put on home" else way.label) }, onClick = {
            close()
            com.eumeter.seam.EuPin.ask(ctx, way, placeLink(place), place.name, R.mipmap.ic_launcher)
        })
        // "Open on computer" (docs/DEVICE_LINK.md L1): the place's family link opened by euweather there, carried by
        // eusync's Nearby; shown only while eusync has "Open on the other device" on
        val nearby by androidx.compose.runtime.produceState(false) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.eumeter.seam.EuNearby.offers(ctx, com.eumeter.common.LinkFrames.OPEN) }.getOrDefault(false)
            }
        }
        if (nearby) com.eumeter.look.EuMenuItem(text = { EuLabel("Open on computer") }, onClick = {
            close()
            val link = placeLink(place).format()
            Thread {
                val why = com.eumeter.seam.EuNearby.openOnComputer(ctx, link, place.name)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(ctx, why ?: "Opened on your computer", android.widget.Toast.LENGTH_SHORT).show()
                }
            }.start()
        })
        if (ways.isNotEmpty() || nearby) HorizontalDivider()
    }

    @Composable override fun HistoryFollow(store: Store) {
        // The one switch that reads the location with the app closed: asked for only when turned on, never before.
        var bgAsked by remember { mutableStateOf(0) }
        val bgAllowed = remember(bgAsked, store.historyFollows) { backgroundLocationAllowed(ctx) }
        val askBack = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bgAsked++ }
        // From Android 10 the background permission can only be asked for once the ordinary one is held.
        val askFore = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            bgAsked++
            if (ok && Build.VERSION.SDK_INT >= 29) askBack.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        val askForIt = {
            when {
                backgroundLocationAllowed(ctx) -> Unit
                !com.eumeter.euweather.locationAllowed(ctx) -> askFore.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                // on Android 11+ the system answers this by opening euweather's location page in settings
                Build.VERSION.SDK_INT >= 29 -> askBack.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                else -> Unit
            }
        }
        SwitchRow("Follow the phone in the background", store.historyFollows) { on ->
            store.useHistoryFollows(on)
            if (on) askForIt()
        }
        if (!store.historyFollows) Note("Off: history is kept where Here was last set, when euweather was last open.")
        else if (!bgAllowed) {
            Note("Location isn't allowed all the time, so history is kept where Here was last set, when euweather was last open. " +
                "To follow the phone, allow euweather's location “all the time” in the phone's settings.")
            TextButton(onClick = askForIt, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Allow") }
        } else Note("Before each recording, Here moves to where the phone last was, from the position the phone already has. " +
            "No new position is asked for, and it is rounded to about a kilometre as always.")
    }

    override val hasWidgets: Boolean get() = android.appwidget.AppWidgetManager.getInstance(ctx)?.isRequestPinAppWidgetSupported == true

    @Composable override fun WidgetsFold() {
        // The home-screen widget, offered from here: the launcher's own "add" sheet does the placing.
        val widgets = remember { android.appwidget.AppWidgetManager.getInstance(ctx) }
        if (widgets != null && widgets.isRequestPinAppWidgetSupported) Fold("Widgets", "Now, or the next day as a graph, on a home screen", key = "more-widget") {
            Note("“Weather now”: the sky, the temperature and the one sentence, down to a single cell. “Weather graph”: the same over the next 24 hours as a graph, with the coming days under it. Either can be resized and given its own colours. While one is placed, the forecast is renewed about hourly.")
            // A home screen that won't take the ask is SAID (the button did nothing, silently), with the other way in.
            var refused by remember { mutableStateOf(false) }
            fun pin(c: Class<*>) { refused = !runCatching { widgets.requestPinAppWidget(android.content.ComponentName(ctx, c), null, null) }.getOrDefault(false) }
            FilledTonalButton(onClick = { pin(WeatherWidget::class.java) }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Add “Weather now”") }
            FilledTonalButton(onClick = { pin(WeatherGraphWidget::class.java) }, modifier = Modifier.padding(start = 8.dp)) { EuLabel("Add “Weather graph”") }
            if (refused) Note("This home screen didn't take it from here. Hold an empty spot on the home screen, choose Widgets, and find euweather there.")
            Note("A widget shows your home place (Places chooses which).")
        }
    }

    @Composable override fun ExploreMap(store: Store, place: Place, shown: Forecast?, onOpen: (Place) -> Unit, onClimate: (Place) -> Unit) =
        com.eumeter.euweather.ExploreMap(store, place, shown, onOpen, onClimate)

    override fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
        runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

    /**
     * The CSV out through the system's share sheet, as a FILE (a long table
     * would break a share sent as text: Android carries both through one
     * ~1 MB channel). Written to the app's cache, handed out by its own
     * FileProvider for that one share; nothing else of the app is reachable.
     */
    override fun shareCsv(title: String, csv: String): String? = runCatching {
        val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, fileName(title) + ".csv")
        f.writeText(csv)
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    }.getOrElse { "Couldn't share: ${it.message}" }

    @Composable override fun rememberCsvSave(said: (String) -> Unit): (name: String, csv: () -> String) -> Unit {
        var pending by remember { mutableStateOf<(() -> String)?>(null) }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            val csv = pending; pending = null
            if (uri == null || csv == null) return@rememberLauncherForActivityResult
            said(runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(csv().toByteArray()) }; "Saved." }.getOrElse { "Couldn't save: ${it.message}" })
        }
        return { name, csv -> pending = csv; save.launch(name) }
    }
}

/** The phone's store: its SharedPreferences ("euweather"), files/, the carry folder (eu-seam EuCarry) and the background refresh. */
fun Store(ctx: Context): Store = Store(PhoneStoreEnv(ctx), simRegion(ctx))

/**
 * The country the phone is in by its SIM or network ("DE"), for the units
 * until they are chosen: a real region, unlike the language setting (often
 * English (United States) wherever the phone is). null without either — the
 * home place then decides (Store.autoUnits). No permission is needed.
 */
private fun simRegion(ctx: Context): java.util.Locale? = runCatching {
    val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager ?: return null
    val cc = tm.networkCountryIso?.takeIf { it.length == 2 } ?: tm.simCountryIso?.takeIf { it.length == 2 } ?: return null
    java.util.Locale("", cc.uppercase(java.util.Locale.ROOT))
}.getOrNull()

private class PhoneStoreEnv(private val ctx: Context) : StoreEnv {
    override val prefs: StorePrefs = PhonePrefs(ctx.getSharedPreferences("euweather", Context.MODE_PRIVATE))
    override val dir: File get() = ctx.filesDir
    override val carryRoot: File get() = com.eumeter.seam.EuCarry.root(ctx)
    override var carryEnabled: Boolean
        get() = com.eumeter.seam.EuCarry.enabled(ctx)
        set(v) = com.eumeter.seam.EuCarry.setEnabled(ctx, v)
    override fun arm() = Refresher.arm(ctx)
}

/** SharedPreferences as the store's [StorePrefs]: the same calls, passed straight through. */
private class PhonePrefs(private val p: SharedPreferences) : StorePrefs {
    override fun getString(key: String, def: String?): String? = p.getString(key, def)
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? = p.getStringSet(key, def)
    override fun getInt(key: String, def: Int): Int = p.getInt(key, def)
    override fun getBoolean(key: String, def: Boolean): Boolean = p.getBoolean(key, def)
    override fun edit(): StorePrefs.Editor = object : StorePrefs.Editor {
        val e = p.edit()
        override fun putString(key: String, value: String?): StorePrefs.Editor { e.putString(key, value); return this }
        override fun putStringSet(key: String, value: Set<String>?): StorePrefs.Editor { e.putStringSet(key, value); return this }
        override fun putInt(key: String, value: Int): StorePrefs.Editor { e.putInt(key, value); return this }
        override fun putBoolean(key: String, value: Boolean): StorePrefs.Editor { e.putBoolean(key, value); return this }
        override fun apply() = e.apply()
    }
}

/**
 * "Use my location": asks for COARSE location the moment it is tapped (never
 * before), then takes the freshest fix the phone already has, or asks for one.
 */
@Composable
internal fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Refused: said with the way on — the name search is right above, and the phone's settings can still allow it.
        if (ok) locate(ctx, onFound, onFail) else onFail("Location wasn't allowed. Type a town's name above instead, or allow location for euweather in the phone's settings.")
    }
    return {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate(ctx, onFound, onFail)
        else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

/** Has "Use my location" been allowed? (Only then is the position ever read.) */
internal fun locationAllowed(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
internal fun locate(ctx: Context, onFound: (Double, Double) -> Unit, onFail: (String) -> Unit) {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return onFail("This phone has no location service.")
    val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
    val last: Location? = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    // Weather doesn't move with a street, but a traveller does: a fix of the last quarter of an hour will do, an older one
    // is only what is left when nothing answers (it was two hours until 2026-12-30: a train's ride away).
    if (last != null && System.currentTimeMillis() - last.time < 15 * 60_000L) return onFound(last.latitude, last.longitude)
    // Each source in turn: one that is on but silent (the network one indoors with no Wi-Fi nearby, or on an emulator)
    // must not be the end of it while another could still answer.
    val order = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER).filter { it in providers }
    if (order.isEmpty()) return if (last != null) onFound(last.latitude, last.longitude) else onFail("Location is switched off on this phone. Switch it on, or type a town's name above.")
    val gaveUp = { if (last != null) onFound(last.latitude, last.longitude) else onFail("Couldn't find where you are just now. Try again outdoors or near Wi-Fi, or type a town's name above.") }
    fun tryFrom(i: Int) {
        if (i >= order.size) return gaveUp()
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(order[i], null, ctx.mainExecutor) { loc -> if (loc != null) onFound(loc.latitude, loc.longitude) else tryFrom(i + 1) }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(order[i], { loc -> onFound(loc.latitude, loc.longitude) }, Looper.getMainLooper())
            }
        }.onFailure { tryFrom(i + 1) }
    }
    tryFrom(0)
}
