/* eubrowser's new tab — the window side of the page actor: hands the page's
 * requests to EubrowserNewtab.sys.mjs, which checks each before acting. */

import * as N from "resource://eubrowser-newtab/EubrowserNewtab.sys.mjs";

export class EubrowserNewtabParent extends JSWindowActorParent {
  actorCreated() { N.opened(this); }
  didDestroy() { N.closed(this); }

  receiveMessage(msg) {
    switch (msg.name) {
      case "EubrowserNewtab:Load": return N.onLoad(this, msg.data);
      case "EubrowserNewtab:Save": return N.onSave(this, msg.data);
      case "EubrowserNewtab:Search": N.onSearch(this); return true;
      case "EubrowserNewtab:Pin": return N.onPin(this, msg.data);
      case "EubrowserNewtab:Unpin": return N.onUnpin(this, msg.data);
      case "EubrowserNewtab:Edit": return N.onEdit(this, msg.data);
      case "EubrowserNewtab:Dismiss": return N.onDismiss(this, msg.data);
      case "EubrowserNewtab:Undismiss": return N.onUndismiss(this, msg.data);
      case "EubrowserNewtab:Open": return N.onOpen(this, msg.data);
      case "EubrowserNewtab:Fill": return N.onFill(this, msg.data);
      case "EubrowserNewtab:Folder": return N.onFolder(this, msg.data);
      case "EubrowserNewtab:Windows": return N.onWindows(this, msg.data);
    }
    return null;
  }
}
