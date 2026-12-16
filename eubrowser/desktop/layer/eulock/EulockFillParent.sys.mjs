/* eubrowser × eusafe — the window side of the page actor: hands the page's
 * messages to EulockFill.sys.mjs. */

import { onFocused, onLeft, onTyping, onSubmitted, onFormSubmitted } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

export class EulockFillParent extends JSWindowActorParent {
  receiveMessage(msg) {
    switch (msg.name) {
      case "EulockFill:Focused": onFocused(this, msg.data); break;
      case "EulockFill:Left": onLeft(this); break;
      case "EulockFill:Typing": onTyping(this); break;
      case "EulockFill:Submitted": onSubmitted(this, msg.data); break;
      case "EulockFill:FormSubmitted": onFormSubmitted(this, msg.data); break;
    }
  }
}
