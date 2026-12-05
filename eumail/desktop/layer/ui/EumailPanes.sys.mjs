/* THE THREE PANES FIT THE WINDOW (Jim, 2026-12-04: "in eumail the default width for inbox vs message area was so wide
 * if i didnt have such a big screen i wouldnt have been able to even adjust it").
 *
 * CAUSE. Thunderbird's mail tab (about:3pane) is a grid: folders | splitter | mail list | splitter | mail. Its first
 * widths are fixed lengths (folders 18em, the mail 54em, the list what is left), and once the person has a width for
 * the mail (a drag, or one kept in xulstore and laid again at the next start) Thunderbird PINS the folders and the
 * list at the pixels they had then (`width: …px !important`, pane-splitter.mjs `resize-with-window` /
 * `resize-lock-ids`), so that only the mail changes as the window does. Made narrower than those pinned pixels —
 * a smaller window, another screen, eumail lent into a tab of eubrowser — the mail is squeezed to its 300 px least
 * and then the grid runs past the window's right edge: the splitter between list and mail is off-screen and nothing
 * can be dragged back (measured on 161.0: list widened on a 1920 window, then 1280 → the splitter at x = 1151 of
 * 1280 and the mail to 1456; at 900 the splitter is beyond the window altogether).
 *
 * WHAT IS DONE (the pane-splitter's own pins and Thunderbird's saved widths are never written):
 *   - with no width of the person's: proportions of the window, not fixed lengths (panes.css: folders 17 % between
 *     180 and 260 px, the mail half the window between 380 and 1000 px, the list the rest);
 *   - on load, on every change of the tab's size, and whenever Thunderbird pins or a splitter moves: a pinned pane
 *     that no longer fits is held to what does fit by `max-width` (the folders first leave the list its least, then
 *     the list leaves the mail its least), so every splitter stays inside the window and every pane usable. The
 *     pinned width itself stays as it was: once there is room again (the window wider, the tab given back) the pane
 *     is exactly its kept width again. A kept width that fits is never touched;
 *   - Thunderbird's own least widths (folders 100, list 300, mail 300 px) become smaller in a very narrow tab
 *     (panes.css: never more than 14 / 30 / 30 % of it), so the three always fit side by side.
 * Only what is shown is held; xulstore (what the next start lays) is written only by Thunderbird, when the person
 * drags a splitter, as before. `eumail.panes.fit` false: Thunderbird's own behaviour.
 */

const PREF = "eumail.panes.fit";
const SHEET = "resource://eumail-ui/panes.css";

let H = null;   // { report }

export function setup(helpers) {
  H = helpers;
  Services.prefs.getDefaultBranch("").setBoolPref(PREF, true);
  Services.prefs.addObserver(PREF, () => {
    for (const a of about3Panes()) try { on() ? attach(a) : detach(a); } catch (e) { H.report("panes", e); }
  });
}

const on = () => Services.prefs.getBoolPref(PREF, true);

function about3Panes() {
  const out = [];
  for (const w of Services.wm.getEnumerator("mail:3pane")) {
    for (const t of w.document.getElementById("tabmail")?.tabInfo || []) {
      const a = t.chromeBrowser?.contentWindow;
      if (a?.document?.getElementById("paneLayout")) out.push(a);
    }
  }
  return out;
}

/** An about:3pane document (each mail tab has its own). */
export function attach(about) {
  if (!on() || about.eumailPanes) return;
  const doc = about.document, body = doc.getElementById("paneLayout");
  if (!body) return;
  try { about.windowUtils.loadSheetUsingURIString(SHEET, about.windowUtils.AUTHOR_SHEET); } catch (e) { H.report("panes sheet", e); }
  let frame = 0;
  const soon = () => { if (!frame) frame = about.requestAnimationFrame(() => { frame = 0; try { fit(about); } catch (e) { H.report("panes", e); } }); };
  const ro = new about.ResizeObserver(soon);
  ro.observe(body);
  // Thunderbird pins and unpins with inline styles (the panes' width, the grid's variables on the body)
  const mo = new about.MutationObserver(soon);
  for (const id of ["folderPane", "threadPane", "messagePane"]) {
    const n = doc.getElementById(id);
    if (n) mo.observe(n, { attributes: true, attributeFilter: ["style", "class"] });
  }
  mo.observe(body, { attributes: true, attributeFilter: ["style", "class"] });
  about.eumailPanes = { ro, mo, soon };
  soon();
}

function detach(about) {
  const p = about.eumailPanes;
  if (!p) return;
  p.ro.disconnect(); p.mo.disconnect();
  delete about.eumailPanes;
  try { about.windowUtils.removeSheetUsingURIString(SHEET, about.windowUtils.AUTHOR_SHEET); } catch (e) {}
  for (const id of ["folderPane", "threadPane"]) about.document.getElementById(id)?.style.removeProperty("max-width");
}

/** Holds pinned panes to what fits in the tab now; lets them go back to their own width when there is room. */
export function fit(about) {
  const doc = about.document, body = doc.getElementById("paneLayout");
  const W = body?.clientWidth;
  if (!W) return;   // a tab not shown has no size; it is fitted when it is
  const $ = id => doc.getElementById(id);
  const folder = $("folderPane"), thread = $("threadPane"), message = $("messagePane");
  const shown = n => !!n && about.getComputedStyle(n).display != "none" && !n.classList.contains("collapsed-by-splitter");
  const least = n => (shown(n) ? parseFloat(about.getComputedStyle(n).minInlineSize) || 0 : 0);
  const wide = n => (n ? n.getBoundingClientRect().width : 0);
  // the width Thunderbird pinned a pane at (pane-splitter.mjs locks: `width: …px !important`), else none
  const pinned = n => (n?.style.getPropertyPriority("width") == "important" ? parseFloat(n.style.getPropertyValue("width")) : NaN);
  const hold = (n, most) => {
    if (!n) return;
    const want = Number.isFinite(most) ? Math.max(0, Math.floor(most)) + "px" : "";
    if (n.style.maxWidth != want) n.style.maxWidth = want;
  };
  const cl = body.classList;
  const splitters = wide($("folderPaneSplitter")) + (cl.contains("layout-vertical") && !cl.contains("account-central") ? wide($("messagePaneSplitter")) : 0);
  // what sits beside the folders in the same row, at its least
  let beside;
  if (cl.contains("account-central")) beside = shown($("accountCentralBrowser")) ? least($("accountCentralBrowser")) : 0;
  else if (cl.contains("layout-vertical")) beside = least(thread) + least(message);
  else beside = least(thread);   // classic, wide: the mail is below the list, not beside it
  // the folders: leave the rest its least
  const fp = pinned(folder);
  const fMost = Math.max(least(folder), W - splitters - beside);
  hold(folder, shown(folder) && fp > fMost ? fMost : NaN);
  // the list (three columns only): leave the mail its least
  if (cl.contains("layout-vertical") && !cl.contains("account-central")) {
    const f = shown(folder) ? Math.min(Number.isFinite(fp) ? fp : wide(folder), fMost) : 0;
    const tMost = Math.max(least(thread), W - splitters - f - least(message));
    hold(thread, pinned(thread) > tMost ? tMost : NaN);
  } else hold(thread, NaN);
}
