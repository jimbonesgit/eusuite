package org.mozilla.fenix.home.eubrowser

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): A NEW TAB IS A REAL TAB (Jim, 2026-12-28), as a rule
 * on plain values (tests/new_tab_test.sh runs it on the computer).
 *
 * Firefox's new tab page is its home screen, which is no tab. When Android had ended the app in the background,
 * Firefox opened again on the last page read (its "homepage after four hours" setting), so the new tab page a
 * person had left in front was gone and an older page stood there. Firefox already writes down when the home
 * screen and when a page was last in front; whichever was later is what the person left, and what comes back.
 */
object EubrowserNewTabRule {
    /** Whether the app opens on the new tab page: where that was in front last, or where Firefox's own setting says so. */
    fun onNewTabPage(lastHome: Long, lastPage: Long, firefoxSays: Boolean): Boolean = lastHome > lastPage || firefoxSays
}
