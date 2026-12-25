package com.eumeter.eusync

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.net.UnknownHostException

/**
 * The answer to "unable to resolve host www.googleapis.com": on Android that
 * DNS error is almost never a DNS problem. It is what EVERY blocked network
 * path looks like from inside the app — no connection, a connected network
 * with no internet behind it (captive portal, dead router), Data Saver
 * cutting a background app's data, or Android's per-app background
 * restriction. Retrying can't fix any of those; naming the actual condition
 * can. This object asks ConnectivityManager what is really going on, and
 * hands DriveRest a connection bound to a network the OS has VALIDATED as
 * reaching the internet, so a dead default network stops taking the sync
 * down with it.
 */
object Net {

    private fun manager(context: Context): ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    private fun reachesInternet(cm: ConnectivityManager, n: Network?): Boolean {
        val caps = n?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** A network the OS has validated as actually reaching the internet —
     *  the active one when it qualifies, else any other that does (Wi-Fi
     *  portal up front, working mobile data behind it). */
    fun viableNetwork(context: Context): Network? {
        val cm = manager(context) ?: return null
        cm.activeNetwork?.takeIf { reachesInternet(cm, it) }?.let { return it }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { reachesInternet(cm, it) }
    }

    /**
     * Why network access can't work right now, in words that name the fix —
     * null when everything looks healthy (a failure is then genuinely
     * transient and worth retrying). [background] = no UI in front (worker
     * runs): only then do Data Saver and background restrictions apply.
     */
    /**
     * Is Android holding this app back in the background?
     *
     * Separated from [problem] so a SCREEN can ask it too. [problem] answers
     * "why did this run fail", which is a question only a failing run asks —
     * and a restriction is precisely the condition where runs stop happening
     * at all, so nothing was ever left to notice it.
     */
    fun backgroundRestricted(context: Context): Boolean = runCatching {
        android.os.Build.VERSION.SDK_INT >= 28 &&
            context.getSystemService(android.app.ActivityManager::class.java)
                ?.isBackgroundRestricted == true
    }.getOrDefault(false)

    /**
     * The full check must wait: the person chose "Wi-Fi only for the full
     * check" and the active network is metered (mobile data, a hotspot).
     * Unknown network state never holds anything back.
     */
    fun holdFullCheck(context: Context): Boolean =
        EusyncStore.get(context).wifiOnlyFullCheck &&
            runCatching { manager(context)?.isActiveNetworkMetered == true }.getOrDefault(false)

    fun problem(context: Context, background: Boolean): String? {
        val cm = manager(context) ?: return null
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        if (active == null || caps == null ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        ) {
            return "the phone has no network connection"
        }
        if (!reachesInternet(cm, active) && viableNetwork(context) == null) {
            return "connected, but the network isn't reaching the internet " +
                "(a sign-in page? router offline?)"
        }
        if (background) {
            if (cm.isActiveNetworkMetered &&
                cm.restrictBackgroundStatus ==
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            ) {
                return "Data Saver is blocking eusync's background data: " +
                    "allow “unrestricted data” for eusync in Android settings"
            }
            if (Build.VERSION.SDK_INT >= 28 &&
                context.getSystemService(ActivityManager::class.java)
                    ?.isBackgroundRestricted == true
            ) {
                return "Android is restricting eusync in the background: " +
                    "remove the battery/background restriction for eusync in settings"
            }
        }
        return null
    }

    /** The user-facing failure text: the exception chain, and — when the
     *  failure smells like blocked network — what the phone says is wrong. */
    fun describeFailure(context: Context, e: Throwable, background: Boolean): String {
        // A revocation is not a fault: nothing broke, this device was
        // removed. Saying it plainly beats an error chain that reads like a
        // bug and sends someone hunting for a network problem.
        (e as? RevokedException)?.let { return it.message ?: "This device was removed." }
        // Nor is a vanished folder a network problem: say what it is.
        (e as? com.eumeter.eusync.core.RecordFolderMissingException)?.let { return it.message.orEmpty() }
        // Nor is a folder that holds another room: said in the words that name both and what to do.
        (e as? com.eumeter.eusync.core.OtherRoomException)?.let { return it.message.orEmpty() }
        val chain = errorChain(e)
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is UnknownHostException) {
                problem(context, background)?.let { return "$it ← $chain" }
                break
            }
            cur = cur.cause?.takeIf { it !== cur }
        }
        return chain
    }
}
