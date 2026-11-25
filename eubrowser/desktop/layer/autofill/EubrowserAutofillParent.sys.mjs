/* eubrowser — gentler form filling, the browser side: the rows of ours in Firefox's list that
 * are not a fill ("Only this field", "Undo last fill"). Firefox calls onAutoCompleteEntrySelected
 * of its own FormAutofill actor when the person picks one (hookParent, EubrowserAutofill.sys.mjs,
 * hands ours here); the page side can ask for nothing. */
import { PREF_SCOPE } from "resource://eubrowser-autofill/EubrowserAutofill.sys.mjs";

export class EubrowserAutofillParent extends JSWindowActorParent {
  picked(message, data) {
    if (message == "FormAutofill:EubrowserScope") {
      const scope = data && data.scope;
      if (scope === 0 || scope === 1 || scope === 2) Services.prefs.setIntPref(PREF_SCOPE, scope);
      this.sendAsyncMessage("EubrowserAutofill:Reopen");
    } else if (message == "FormAutofill:EubrowserUndo") {
      // a form in several frames is one fill with one number: undone everywhere it was made
      const id = String((data && data.id) || "");
      for (const bc of this.browsingContext.top.getAllBrowsingContextsInSubtree()) {
        try { bc.currentWindowGlobal?.getActor("EubrowserAutofill").sendAsyncMessage("EubrowserAutofill:Undo", { id }); } catch (e) {}
      }
    }
  }
}
