export class EuFullscreenTestChild extends JSWindowActorChild {
  async receiveMessage(m) {
    const w = this.contentWindow, d = w.document;
    if (m.name === "full") { w.windowUtils.setHandlingUserInput?.(true); d.notifyUserGestureActivation(); try { await d.documentElement.requestFullscreen(); } catch (e) { return String(e); } return "ok"; }
    if (m.name === "pinch") { w.windowUtils.setResolutionAndScaleTo(1.3); return w.visualViewport.scale; }
    const v = w.visualViewport;
    return { innerWidth: w.innerWidth, scrollWidth: d.documentElement.scrollWidth, clientWidth: d.documentElement.clientWidth, ratio: w.devicePixelRatio, pinch: v.scale, seen: v.width, full: !!d.fullscreenElement };
  }
}
