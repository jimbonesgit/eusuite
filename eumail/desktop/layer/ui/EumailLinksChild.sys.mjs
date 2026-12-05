/* LINKS IN A MAIL, the page's half (EumailLinks.sys.mjs has the rest; docs/SHARED_TABS.md §23).
   Thunderbird's own link actor (StrictLinkClickHandlerChild) takes a plain click on a link and sends only its address
   and text: nothing of how it was clicked, and a middle click it never sees. This says that much more, nothing else:
     a left click on an http(s) link: {bg} = Ctrl (or ⌘) held, sent BEFORE Thunderbird's own word for the same click
       (this listens in the capture phase; theirs in the bubble phase), so the parent knows how to open the link they
       ask it to open. The click itself is left to Thunderbird (its phishing question, its "open externally").
     a middle click on an http(s) link: {href, linkText}, the click stopped (Thunderbird does nothing with it); the parent
       puts it through the same phishing question and opens it in the background, as a browser does. */

function linkOf(event) {
  let n = event.composedTarget || event.target;
  while (n && !(n.nodeType === 1 && (n.localName === "a" || n.localName === "area") && n.href)) n = n.parentNode || n.host || null;
  if (!n) return null;
  let href = "";
  try { href = String(n.href?.baseVal ?? n.href); } catch (e) { return null; }
  return /^https?:/i.test(href) ? { node: n, href } : null;
}

/** As Thunderbird's own actor gathers a link's text for the phishing check (whitespace squeezed). */
function textOf(node) {
  let t = "";
  const walk = el => {
    for (const c of el.childNodes) {
      if (c.nodeType === 3) t += " " + c.data;
      else if (c.nodeType === 1) { if (c.localName === "img" && c.getAttribute("alt")) t += " " + c.getAttribute("alt"); walk(c); }
    }
  };
  walk(node);
  return t.trim().replace(/\s+/g, " ");
}

export class EumailLinksChild extends JSWindowActorChild {
  handleEvent(event) {
    if (!event.isTrusted || event.defaultPrevented) return;
    const l = linkOf(event);
    if (!l) return;
    if (event.type === "click" && event.button === 0) {
      this.sendAsyncMessage("how", { href: l.href, bg: !!(event.ctrlKey || event.metaKey) });
    } else if (event.type === "auxclick" && event.button === 1) {
      event.preventDefault();
      event.stopPropagation();
      this.sendAsyncMessage("middle", { href: l.href, linkText: textOf(l.node) });
    }
  }
}
