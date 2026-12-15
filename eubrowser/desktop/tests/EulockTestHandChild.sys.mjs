/* TEST ONLY (eulock_fill_test.py): the person's hand in a page. Laid onto the
 * test's COPY of the engine, never part of an install. Clicks into a field as
 * a pointer does, types as a keyboard does, reads what the fields hold. */

function deepActive(doc) {
  let a = doc.activeElement;
  while (a?.shadowRoot?.activeElement) a = a.shadowRoot.activeElement;
  return a;
}

export class EulockTestHandChild extends JSWindowActorChild {
  receiveMessage({ name, data }) {
    const doc = this.document, win = this.contentWindow;
    const e = data?.sel ? doc.querySelector(data.sel) : null;
    switch (name) {
      case "click": {
        // a real pointer press where the field is; if this build has no way to make one, the gesture is said and the field focused
        e.scrollIntoView({ block: "center" });
        const r = e.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2;
        let how = "none";
        if (deepActive(doc) === e) e.blur();
        try {
          const u = win.windowUtils;
          if (win.synthesizeMouseEvent) {
            win.synthesizeMouseEvent("mousedown", x, y, { button: 0, clickCount: 1 }, {});
            win.synthesizeMouseEvent("mouseup", x, y, { button: 0, clickCount: 1 }, {});
          } else {
            u.sendMouseEvent("mousedown", x, y, 0, 1, 0);
            u.sendMouseEvent("mouseup", x, y, 0, 1, 0);
          }
          how = "pointer";
        } catch (err) { how = "none: " + err; }
        if (deepActive(doc) !== e) { doc.notifyUserGestureActivation(); e.focus(); how = "gesture said, focus by script (" + how + ")"; }
        return { how, active: deepActive(doc) === e, gesture: doc.hasValidTransientUserGestureActivation };
      }
      case "focus":      // by script, with no gesture: what a page can do by itself
        doc.clearUserGestureActivation?.();
        if (deepActive(doc) === e) e.blur();
        e.focus();
        return { gesture: doc.hasValidTransientUserGestureActivation };
      case "type":
        e.focus();
        if (e.localName === "select") {
          e.value = data.text;
          // (a drop-down set by the person: trusted events cannot be made by a page, so the helper's own are used)
          win.windowUtils.dispatchDOMEventViaPresShellForTesting?.(e, new win.Event("change", { bubbles: true }));
        } else e.setUserInput(data.text);
        return { value: e.value };
      case "values": {
        const out = {};
        for (const x of doc.querySelectorAll("input, select, textarea")) out[x.id || x.name] = x.value;
        return out;
      }
      case "submit":
        e.requestSubmit();
        return {};
    }
    return null;
  }
}
