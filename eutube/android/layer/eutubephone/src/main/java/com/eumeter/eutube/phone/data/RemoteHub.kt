package com.eumeter.eutube.phone.data

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.CarrierTransport
import com.eumeter.eutube.phone.core.DialLink
import com.eumeter.eutube.phone.core.Link
import com.eumeter.eutube.phone.core.RemoteModel
import com.eumeter.eutube.phone.core.RemoteTransport
import com.eumeter.eutube.phone.core.RemoteUi
import com.eumeter.eutube.phone.core.Transports

/**
 * The one remote of the app. A link to a TV outlives any one screen of ours (it is made from the
 * player, used from the remote screen, and still there back on home), so its model lives here and
 * the screens listen while they are up. While a TV is linked the link also outlives the app's
 * screens: [LinkService] holds it in the foreground with a notification, until the person
 * disconnects or the TV goes.
 *
 * Two carriers behind the one model (core/Transports): eutube's own, on the local network, for
 * the eutubes linked over it; YouTube's lounge for every other TV.
 */
object RemoteHub {
    private var held: RemoteModel? = null
    private var carrier: CarrierTransport? = null
    private val listeners = LinkedHashSet<(RemoteUi) -> Unit>()
    private var was = Link.OFF

    /** A fake can be put here by a test or a preview; null = the two real carriers. */
    @JvmStatic var transportOverride: RemoteTransport? = null

    fun model(context: Context): RemoteModel = held ?: run {
        val app = context.applicationContext
        val store = PhoneStore(app)
        val name = listOfNotNull(Build.MODEL?.takeIf { it.isNotBlank() }, "eutube").joinToString(" · ")
        val main = Handler(Looper.getMainLooper())
        val transport = transportOverride ?: Transports(
            LoungeRemote(store, name, LocalHttp(app)) { failed ->
                app.getString(when (failed.why) {
                    DialLink.Why.NO_ANSWER -> R.string.eutubephone_found_no_answer
                    DialLink.Why.NOT_YOUTUBE -> R.string.eutubephone_found_not_youtube
                    DialLink.Why.NOT_STARTED -> R.string.eutubephone_found_not_started
                    DialLink.Why.NOT_LINKED -> R.string.eutubephone_found_not_linked
                    DialLink.Why.NO_YOUTUBE -> R.string.eutubephone_found_no_youtube
                }) + if (failed.said.isEmpty()) "" else " (" + failed.said + ")"
            },
            CarrierTransport(store, { name }, { block -> main.post(block) },
                CarrierTransport.Words(app.getString(R.string.eutubephone_carrier_no_answer), app.getString(R.string.eutubephone_carrier_ended), app.getString(R.string.eutubephone_carrier_unknown), app.getString(R.string.eutubephone_carrier_refused), app.getString(R.string.eutubephone_carrier_not_same), app.getString(R.string.eutubephone_carrier_no_answer_away)),
                CarrierLog.of(app, "phone"), { LocalNetwork.socket(app) }).also { carrier = it })
        RemoteModel(transport, store, SystemClock::elapsedRealtime) { ui ->
            // The link in the background: there from the moment a TV is being reached to the moment the link is over.
            val live = ui.link == Link.ON || ui.link == Link.CONNECTING
            val before = was == Link.ON || was == Link.CONNECTING
            if (live && !before) LinkService.start(app)
            if (was == Link.ON && ui.link == Link.FAILED) LinkService.ended(app, ui)
            was = ui.link
            listeners.toList().forEach { it(ui) }
        }.also { held = it }
    }

    /** The carrier's own transport, for what only it can be told (a TV found again at another address). */
    fun carrier(): CarrierTransport? = carrier

    fun listen(listener: (RemoteUi) -> Unit) { listeners += listener }
    fun unlisten(listener: (RemoteUi) -> Unit) { listeners -= listener }
}
