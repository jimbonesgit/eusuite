/* The window side of the page actor of eureferences' catch: hands what the page's side found to
   EureferencesCatch.sys.mjs, with the tab it came from as the browser knows it. */
import { onPage } from "resource://eubrowser-eureferences/EureferencesCatch.sys.mjs";

export class EureferencesCatchParent extends JSWindowActorParent {
  receiveMessage(m) {
    if (m.name === "EureferencesCatch:Page") onPage(this.browsingContext?.top?.embedderElement, m.data);
  }
}
