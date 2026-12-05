(() => {
  const GS = () => app.definitions.graphicSelection;
  const c = () => document.getElementById('document-canvas');
  if (!window.__euL) {
    window.__euL = { log: [] };
    for (const k of ['mousemove', 'mousedown', 'mouseup', 'click', 'dblclick', 'contextmenu'])
      document.addEventListener(k, e => {
        window.__euL.last = { k, x: e.clientX, y: e.clientY };
        if (k !== 'mousemove') window.__euL.log.push(k + ' ' + e.clientX + ',' + e.clientY + ' b' + e.button + ' ' + (e.target.id || e.target.className));
      }, true);
  }
  window.__euState = () => {
    const sc = app.sectionContainer, d = app.map._docLayer, g = GS(), x = g.extraInfo || {};
    return JSON.stringify({ cursor: c().style.cursor.slice(0, 40), under: sc.sectionUnderMouse, target: sc.targetSection,
      core: d._coreMousePointer, caret: app.file.textCursor.visible, sel: g.hasActiveSelection(), type: x.typeString,
      ids: x.uniqueIds, ctx: app.map.context && app.map.context.context, frames: x.euFrames && x.euFrames.length,
      inner: x.innerTextRect, part: d._selectedPart, rect: g.rectangle ? [g.rectangle.x1, g.rectangle.y1, g.rectangle.width, g.rectangle.height].map(v => Math.round(v / 5.67) / 100) : null,
      tab: (document.querySelector('[id$="-tab-label"].selected') || {}).id, last: window.__euL.last, log: window.__euL.log.slice(-5) });
  };
  window.__euAt = (cmX, cmY) => {
    const L = app.activeDocument.activeLayout, a = app.sectionContainer.getDocumentAnchor();
    const r = c().getBoundingClientRect();
    return [(cmX * 567 * app.twipsToPixels - L.viewedRectangle.pX1 + a[0]) / app.dpiScale + r.left,
            (cmY * 567 * app.twipsToPixels - L.viewedRectangle.pY1 + a[1]) / app.dpiScale + r.top].map(v => Math.round(v * 10) / 10);
  };
  return 'ok';
})()
