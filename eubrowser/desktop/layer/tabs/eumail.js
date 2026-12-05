// about:eumail's page (privileged, eubrowser's own): says how eumail is, and opens it again.
const T = ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserTabs.sys.mjs");
const says = document.getElementById("says");
const open = document.getElementById("open");
// eumail's own icon, as eumail's install put it on this computer
const icon = T.iconUrl();
if (icon) document.getElementById("icon").href = icon;
window.eubrowserEumail = s => { says.textContent = s.says || (s.shown ? "eumail is shown here." : "eumail is shown here when this tab is open."); open.hidden = !s.says; };
window.eubrowserEumail(T.pageState());
open.addEventListener("click", () => T.openAgain(window));
// which of eumail's own tabs this one stands for (its label here: EubrowserTabs, ONE ROW OF TABS)
window.eubrowserEumailTitle = t => { document.title = t || "eumail"; };
window.eubrowserEumailTitle(T.pageTitle(window));
T.pageLoaded(window);
// reloaded (the reload button, F5): eumail refreshes what it shows (EubrowserTabs reloadApp)
try { if (performance.getEntriesByType("navigation")[0]?.type === "reload") T.reloadApp(window); } catch (e) {}
