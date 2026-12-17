/* The page's side of EubrowserTv.sys.mjs, on YouTube only: where its video stands, and a pause when the TV takes it
   over. Answers two numbers and nothing else of the page. */
export class EubrowserTvChild extends JSWindowActorChild {
  receiveMessage(m) {
    const v = [...(this.document?.querySelectorAll("video") || [])].sort((a, b) => b.clientWidth - a.clientWidth)[0];
    if (!v) return { at: 0 };
    if (m.name === "pause") v.pause();
    return { at: Number(v.currentTime) || 0 };
  }
}
