/* The page's side of eureferences' catch (EureferencesCatch.sys.mjs): it reads the page that is loaded
   (EureferencesPage.mjs) and hands over what it found. It makes no request, changes nothing in the page, and decides
   nothing. What it says is taken as the page's word and no more: the browser side takes the address from the browser. */
import { collect, hint } from "resource://eubrowser-eureferences/EureferencesPage.mjs";

export class EureferencesCatchChild extends JSWindowActorChild {
  handleEvent(e) {
    if (e.target !== this.document) return;
    this.#tell();
  }
  #light() {
    const facts = collect(this.document), named = hint(facts);
    return { hint: named, pdf: /^application\/pdf/i.test(facts.contentType), facts: named ? facts : null };
  }
  #tell() { try { this.sendAsyncMessage("EureferencesCatch:Page", this.#light()); } catch (e) {} }
  receiveMessage(m) {
    if (m.name === "EureferencesCatch:Look") return this.#light();
    if (m.name === "EureferencesCatch:Collect") return collect(this.document, { deep: true });
    return null;
  }
}
