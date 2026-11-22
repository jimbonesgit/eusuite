/* eubrowser's new tab — the window side of the page actor: hands the page's
 * three requests to EubrowserNewtab.sys.mjs. */

import { opened, closed, onLoad, onSave, onSearch } from "resource://eubrowser-newtab/EubrowserNewtab.sys.mjs";

export class EubrowserNewtabParent extends JSWindowActorParent {
  actorCreated() { opened(this); }
  didDestroy() { closed(this); }

  receiveMessage(msg) {
    switch (msg.name) {
      case "EubrowserNewtab:Load": return onLoad(this, msg.data);
      case "EubrowserNewtab:Save": return onSave(this, msg.data);
      case "EubrowserNewtab:Search": onSearch(this); return true;
    }
    return null;
  }
}
