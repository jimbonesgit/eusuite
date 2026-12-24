/* eubrowser × eusafe — passkeys, the window side of the page actor: hands the
 * page's asking to EulockPasskey.sys.mjs, which decides everything. */

import { onAsk, onAbort, onGone, onCan } from "resource://eubrowser-eulock/EulockPasskey.sys.mjs";

export class EulockPasskeyParent extends JSWindowActorParent {
  receiveMessage(msg) {
    switch (msg.name) {
      case "EulockPasskey:Ask": return onAsk(this, msg.data);
      case "EulockPasskey:Can": return onCan();
      case "EulockPasskey:Abort": onAbort(this, msg.data); break;
    }
    return undefined;
  }
  didDestroy() { onGone(this); }
}
