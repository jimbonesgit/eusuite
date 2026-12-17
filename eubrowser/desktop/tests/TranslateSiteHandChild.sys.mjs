/* Clicks a link in the page as a person does, for translate_site_test.py. Never part of an install. */
export class EuTestHandChild extends JSWindowActorChild {
  receiveMessage({ data: id }) {
    const win = this.contentWindow, doc = this.document;
    win.windowUtils.setHandlingUserInput?.(true);
    doc.notifyUserGestureActivation?.();
    doc.getElementById(id).click();
  }
}
