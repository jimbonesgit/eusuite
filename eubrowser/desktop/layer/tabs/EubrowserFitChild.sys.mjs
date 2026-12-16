/* The page's side of EubrowserFit.sys.mjs: its pinch back to one. Reads nothing. */
export class EubrowserFitChild extends JSWindowActorChild {
  receiveMessage() {
    const win = this.contentWindow;
    try { if (win && win.visualViewport.scale !== 1) win.windowUtils.setResolutionAndScaleTo(1); } catch (e) {}
  }
}
