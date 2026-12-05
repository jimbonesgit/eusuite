// about:eutab's page (privileged, eubrowser's own): which app's tab this is, and waking it.
const F = ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs");
const q = new URLSearchParams(location.search);
// eumail's guest page brought back by a restart (no lease, no marks): eumail's own tab page, which asks eumail for
// the tab again (EubrowserTabs.sys.mjs, ONE WAY IN AFTER A RESTART). Replaced, so the session keeps about:eumail.
const former = q.get("owner") === "eumail" && !F.liveGuest(window);
if (former) location.replace("about:eumail");
const says = document.getElementById("says");
const open = document.getElementById("open");
document.title = q.get("title") || "eu tab";
// the owner's own icon, as its install laid it, as a site's tab shows the site's (Jim, 2026-12-01)
const icon = F.iconOf(q.get("owner"));
if (icon) document.getElementById("icon").href = icon;
window.eubrowserGuest = s => {
  if (s.title) document.title = s.title;
  says.textContent = s.elsewhere ? `${s.owner} no longer has this tab; it is open in its own window.`
    : s.asleep ? `${s.title || "This tab"} is ${s.owner}'s, not shown here now.` : `${s.title || "This tab"} is shown here from ${s.owner}.`;
  open.textContent = `Open ${s.owner} here`;
  open.hidden = !s.asleep;
};
window.eubrowserGuest({ owner: q.get("owner"), title: q.get("title"), asleep: !F.liveGuest(window) });
open.addEventListener("click", () => F.wakeFrom(window));
if (!former) F.pageLoaded(window);
