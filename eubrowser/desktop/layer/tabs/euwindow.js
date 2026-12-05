// about:euwindow's page (privileged, eubrowser's own): another program's window held in this tab, or what it held.
const W = ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs");
const q = new URLSearchParams(location.search);
const says = document.getElementById("says");
const name = q.get("title") || q.get("program") || "A window";
document.title = name;
window.eubrowserWindow = s => {
  says.textContent = s.waiting ? `Opening ${s.program || name} here…`
    : s.closing ? `${s.program || "Its program"} is closing its window (it may ask you something first).`
    : s.held ? `${s.program || "Its program"}'s window is shown here.`
    : `${name}${q.get("program") && q.get("program") !== name ? " (" + q.get("program") + ")" : ""} was in this tab; it is in its own window now. Bring a window in (a new tab's button, or Tools) to bring a window into a tab, or drag it here by its title bar.`;
};
window.eubrowserWindow({ held: W.pageLoaded(window), program: q.get("program") });
