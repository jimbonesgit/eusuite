/* eubrowser's new tab — the page side (runs in the page's process).
 *
 * A messenger and nothing more: the page (newtab.js) says what it wants with
 * an "EubrowserNewtab:send" event carrying a JSON string { id, name, data };
 * this passes it to eubrowser's window (EubrowserNewtabParent) and gives the
 * answer back as an "EubrowserNewtab:recv" event. Only the names below
 * travel; what they may do is decided on the window side.
 */

const NAMES = ["Load", "Save", "Search", "Pin", "Unpin", "Edit", "Dismiss", "Undismiss", "Open", "Fill", "Folder", "Windows"];

export class EubrowserNewtabChild extends JSWindowActorChild {
  handleEvent(e) {
    if (e.type !== "EubrowserNewtab:send") return;
    let m;
    try { m = JSON.parse(String(e.detail)); } catch (err) { return; }
    if (!m || !NAMES.includes(m.name)) return;
    const id = m.id;
    this.sendQuery("EubrowserNewtab:" + m.name, m.data ?? null).then(
      answer => this.#give({ id, answer }),
      () => this.#give({ id, answer: null }));
  }

  receiveMessage(msg) {
    this.#give({ name: msg.name.replace("EubrowserNewtab:", ""), data: msg.data });
  }

  #give(what) {
    const win = this.contentWindow;
    if (!win) return;
    try {
      win.dispatchEvent(new win.CustomEvent("EubrowserNewtab:recv", { detail: JSON.stringify(what) }));
    } catch (e) {}
  }
}
