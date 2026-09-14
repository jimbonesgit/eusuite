package com.eumeter.eusync

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task

/**
 * THE DRIVE GRANT, and why this exists at all.
 *
 * eusync asks Google for `drive.file` — "only the files this app created".
 * That is the whole reason the consent screen stays gentle and the scope
 * stays non-restricted (see [com.eumeter.eusync.core.DriveRest]). It also
 * means a room folder somebody ELSE's device created is invisible to us:
 * `files.get` answers 404 "not found" (Drive won't even admit it exists),
 * and — worse, because it is silent — `files.list` returns an EMPTY list
 * rather than an error. A joiner who got past the 404 would have landed in
 * a room that syncs nothing, forever, with no complaint.
 *
 * A Drive ACL grant does not fix this: being allowed to read a folder and
 * having AUTHORISED THIS APP for it are two different gates, and an invite
 * can only ever satisfy the first.
 *
 * The second gate has exactly one key that does not mean asking for "see
 * and edit ALL your Drive files": the user picking the folder themselves in
 * GOOGLE'S OWN picker. Picking is the grant — Google adds that folder and
 * everything inside it to this app's `drive.file` set, permanently. Every
 * sync after this runs on the plain REST client with no picker in sight.
 *
 * WHY THIS IS NOT A WEBVIEW — it was one, and it could not have worked.
 *
 * The Picker is a JavaScript API, so the obvious move is to run it in a
 * WebView and bridge the result back over a JavascriptInterface. Google
 * does not support that integration on mobile, and the failure is not
 * subtle once you know what you are looking at: the picker cannot establish
 * its own session, concludes the user is not signed in, and sends them to
 * the system browser — which has no way back into the WebView, so nothing
 * the user does out there has any effect at all.
 *
 * Chasing that with WebView settings only moves the symptom. Third-party
 * cookies being off is a real misconfiguration but not the cause; and
 * pointing the page's base URL at a Google domain to borrow its cookies
 * makes it worse, because the page then CLAIMS an origin nothing was served
 * from and the picker's own origin check fails instead.
 *
 * Google's documented mobile integration is the one below: the picker is
 * part of the AUTHORISATION request, drawn by Play Services in eusync's own
 * task, and the ids the user picked come back in the result. No browser
 * hand-off, no bridge, no cookies of ours — and the pick and the grant
 * become the same act, which is what this step always needed them to be.
 *
 * Needs play-services-auth 21.5.0+ — see the floor note in
 * eusync/build.gradle.kts for why an older one cannot do this.
 */
object DrivePicker {

    /** What came back from the picker: the folder the user chose. */
    data class Picked(val folderId: String, val name: String)

    /**
     * The key Google returns the chosen ids under — documented as
     * `picked_file_ids` on the OAuth redirect, and carried through to the
     * Android result under that same name.
     */
    private const val PICKED_FILE_IDS = "picked_file_ids"

    /**
     * The request that shows Google's picker.
     *
     * SCOPE NOTE: `drive.file` is not a limitation being worked around here
     * — it is the ONLY scope Google permits for a mobile picker, and it
     * cannot be combined with any other. It is also already eusync's scope,
     * so this asks the user for nothing new in kind: the room folder simply
     * joins the set of things this app was allowed to touch, the moment it
     * is picked.
     */
    fun request(multiple: Boolean = false): AuthorizationRequest =
        AuthorizationRequest.builder()
            // Several files in one screen — the fixed-file room design
            // needs a joiner to pick every file the host created, once.
            .also { b ->
                if (multiple) b.addResourceParameter(
                    AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE, "true",
                )
            }
            .setRequestedScopes(listOf(Scope(com.eumeter.eusync.core.DriveRest.DRIVE_SCOPE)))
            // WITHOUT THIS THERE IS NO SCREEN AT ALL, and that is the whole
            // trap. eusync already holds `drive.file` — it is the scope it
            // syncs on — so an authorisation asking for nothing new is
            // ALREADY SATISFIED: Play Services answers instantly with
            // hasResolution() == false, no UI, no picker, and the joiner is
            // told the chooser was never offered.
            //
            // The prompt is what says "ask the user anyway". Google's own
            // integration lists prompt=consent as REQUIRED alongside the
            // picker trigger, and this is why: the pick is the point, so the
            // request must never be allowed to resolve silently.
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            // The trigger is what makes that prompt BE a folder chooser
            // rather than an ordinary consent screen.
            .addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,
                "true",
            )
            // A room IS a folder. Without this the picker offers files, and
            // the one thing the user came here to choose is unselectable.
            .addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_ALLOW_FOLDER_SELECTION,
                "true",
            )
            .build()

    /**
     * Ask Play Services to authorise and pick in one step.
     *
     * The caller launches [AuthorizationResult.getPendingIntent] whenever
     * [AuthorizationResult.hasResolution] is true — which, for a picker, is
     * every time: there is always a folder for the user to choose, even on
     * an account that granted the scope long ago.
     */
    fun authorize(context: Context, multiple: Boolean = false): Task<AuthorizationResult> =
        Identity.getAuthorizationClient(context).authorize(request(multiple))

    /** EVERY id the user picked, in order — the multi-select shape. */
    fun pickedIdsFrom(context: Context, data: Intent?): List<String> {
        val result = runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        }.getOrNull() ?: return emptyList()
        return result.tokenResponseParams?.getString(PICKED_FILE_IDS)
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }

    /**
     * WHAT THE USER PICKED, out of the result Play Services hands back.
     *
     * The ids arrive as a comma-separated string among the token response
     * parameters rather than as a typed field, so this is the single place
     * that shape is understood. Only the first id can matter: a room is one
     * folder, and multiple selection was never turned on.
     *
     * Null means the user backed out without choosing — a cancel, not a
     * failure, and the caller says nothing alarming about it.
     */
    fun pickedFrom(result: AuthorizationResult): Picked? {
        val id = result.tokenResponseParams
            ?.getString(PICKED_FILE_IDS)
            ?.split(',')
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?: return null
        // The picker returns ids, not names. A name is only ever used to
        // fill a blank room name and the invite almost always carries one,
        // so an empty name here is expected rather than a gap.
        return Picked(folderId = id, name = "")
    }

    /** The same thing, read straight off the intent an activity result carries. */
    fun pickedFrom(context: Context, data: Intent?): Picked? {
        val result = runCatching {
            Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
        }.getOrNull() ?: return null
        return pickedFrom(result)
    }

    /**
     * Did the folder the user picked match the invite?
     *
     * The invite names a folder id; the pick grants access to one. When they
     * differ the join would "succeed" against the wrong folder — so this is
     * checked, not assumed. A bare-link invite with no id (the lowest-common-
     * denominator join) has nothing to check against, so anything picked is
     * taken at its word.
     */
    fun matches(invited: String?, picked: String): Boolean =
        invited.isNullOrBlank() || invited == picked
}
