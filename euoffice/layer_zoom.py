"""euoffice: the page stays on the screen (Jim, 2026-12-17: "zoom is glitchy and jumpy … dont like when document flahses
away with cartoony shadow lines , it happens so so much and its really unnecesary most of those times").

Upstream draws a page only from tiles of the exact zoom it is at. Every change of zoom (also the one to the zoom last
used, as a document opens) therefore emptied the page and drew grey bars, "a loading skeleton", until new tiles came.

  no skeleton    a page with nothing to show yet is a plain page.
  stand-ins      where a tile is still to come, the same place is drawn from the tiles of the nearest zoom that has it,
                 stretched, and the sharp one takes its place (TilesSection.euStandIn).
  one geometry   a zoom's moving frames and the view it ends in are worked out by the same rule (ViewLayoutBase.euFrame
                 and what applyZoom does): nothing jumps when it ends. What was under the pointer or between the
                 fingers stays there (upstream: put in the middle of the screen).
  the wheel      glides to the next level instead of jumping (text and slides; sheets keep upstream's).
  the fingers    phone and touch screens: the page follows them, also sideways, and glides to the nearest level when
                 they lift. Slides too: since the area round the slide (layer_board.py, 2026-12-16) they had only jumped.
  looking away   the tiles in view are kept when the window merely loses the focus (a menu, another window beside it).
  a chosen zoom  stays when the keyboard opens or the phone is turned (upstream fitted the page to the width again).
  Edit           on the phone keeps the zoom and the place (upstream went to 100%).
  opening        the first view of a document is shown when it is whole (at most a second and a half), not tile by tile.

Text documents and slides. Sheets keep upstream's frames (their rows and columns do not grow evenly). Desktop and phone.
Checked by tests/zoom/ (the built page, made-up tiles)."""

EDITS = {}

EDITS["browser/src/canvas/sections/TilesSection.ts"] = [
    ("no grey bars on a page whose tiles are still to come",
     "\t\tthis.drawWriterLoadingSkeleton(\n\t\t\trectangle.v1X, rectangle.v1Y, rectangle.pWidth, rectangle.pHeight);\n",
     "\t\t// euoffice: a plain page (upstream: drawWriterLoadingSkeleton, grey bars for text)\n"),
    ("… nor what drew them",
     "\t// Paint a skeleton of a heading + a few paragraph lines on a Writer page\n"
     "\t// before tiles arrive and over-paint that; FIXME: eventually writer tiles\n"
     "\t// should be transparent, and we'll need to clip this.\n"
     "\tprivate drawWriterLoadingSkeleton(",
     "\t// (upstream's, kept unused so that the next release lays cleanly)\n"
     "\tpublic drawWriterLoadingSkeleton("),
    ("stand-ins, the first view, and a zoom's frames",
     "\tprivate drawPageBackgroundWriter (ctx: any) {\n",
     r"""	// ---- euoffice: the page stays on the screen (layer_zoom.py) ----

	// The zoom levels that have pictures of this part, the nearest to [zoom] first (of two as near, the sharper).
	private euLevels(zoom: number, part: PartNumber, mode: number): number[] {
		const levels = new Set<number>();
		for (const tile of RenderManager.getTiles().values())
			if (tile.image && tile.coords.z !== zoom && tile.coords.part === part && tile.coords.mode === mode)
				levels.add(tile.coords.z);
		return Array.from(levels).sort((a, b) => Math.abs(a - zoom) - Math.abs(b - zoom) || b - a);
	}

	// Draws the place of the tile [coords] from the tiles of another zoom level: the nearest that has all of it,
	// else the one that has the most. dx, dy, size: where it goes on the canvas.
	private euStandIn(coords: TileCoordData, levels: number[], dx: number, dy: number, size: number): void {
		const T = RenderManager.tileSize;
		let best: any[] = [];
		let bestArea = 0;
		for (const z of levels) {
			const r = app.activeDocument.getZoomScale(z, coords.z); // pixels there for one here
			const x0 = coords.x * r, y0 = coords.y * r, side = T * r;
			const i0 = Math.floor(x0 / T + 0.001), i1 = Math.ceil((x0 + side) / T - 0.001);
			const j0 = Math.floor(y0 / T + 0.001), j1 = Math.ceil((y0 + side) / T - 0.001);
			if ((i1 - i0) * (j1 - j0) > 64) continue;
			const found: any[] = [];
			let area = 0, whole = true;
			for (let j = j0; j < j1; j++)
				for (let i = i0; i < i1; i++) {
					const tile = RenderManager.get(new TileCoordData(i * T, j * T, z, coords.part, coords.mode));
					if (!tile || !tile.image) { whole = false; continue; }
					const ax = Math.max(x0, i * T), ay = Math.max(y0, j * T);
					const bx = Math.min(x0 + side, (i + 1) * T), by = Math.min(y0 + side, (j + 1) * T);
					if (bx <= ax || by <= ay) continue;
					area += (bx - ax) * (by - ay) / (side * side);
					found.push([tile, ax - i * T, ay - j * T, bx - ax, by - ay, (ax - x0) / r, (ay - y0) / r, (bx - ax) / r, (by - ay) / r]);
				}
			if (area > bestArea + 0.001) { best = found; bestArea = area; }
			if (whole) break;
		}
		const k = size / T;
		for (const [tile, sx, sy, sw, sh, x, y, w, h] of best) {
			// whole pixels on the canvas: no hairlines between the pieces
			const left = Math.round(dx + x * k), top = Math.round(dy + y * k);
			this.context.drawImage(tile.image, sx, sy, sw, sh, left, top,
				Math.round(dx + (x + w) * k) - left, Math.round(dy + (y + h) * k) - top);
		}
	}

	// The document's first view is shown when all of it is here, at most a second and a half after it began to come.
	private euFirstSince: number = 0;
	private euFirstShown: boolean = false;
	private euStillComing(coords: TileCoordData[]): boolean {
		if (this.euFirstShown || this.isJSDOM) return false;
		const missing = coords.filter((c) => { const t = RenderManager.get(c); return !t || !t.image; }).length;
		if (!coords.length || missing === coords.length) return false; // (a plain page as it is)
		if (!this.euFirstSince) {
			this.euFirstSince = performance.now();
			setTimeout(() => app.sectionContainer.requestReDraw(), 1550);
		}
		if (missing && performance.now() - this.euFirstSince < 1500) return true;
		this.euFirstShown = true;
		return false;
	}

	// A frame of a zoom, drawn where the view would stand if the zoom ended there. False: upstream draws it.
	private euZoomFrame(): boolean {
		const tsManager = this.sectionProperties.tsManager;
		const layout: any = app.activeDocument.activeLayout;
		const view = layout.euFrameOf ? layout.euFrameOf() : null;
		if (!tsManager._inZoomAnim || !view) return false;

		const T = RenderManager.tileSize;
		const zoom = Math.round(this.map.getZoom());
		const part = this.sectionProperties.docLayer.getSelectedPart();
		const mode = app.activeDocument.activeModes[0];
		const k = view.scale / tsManager._zoomBaseTwipsToPixels; // this frame's pixels for one of the tiles'
		const side = T * k;
		const [left, top] = view.at;
		const [w, h] = view.frame;

		app.twipsToPixels = view.scale;
		app.pixelsToTwips = 1 / view.scale;
		layout.setZoomFrameViewedRectangle(new cool.SimpleRectangle(
			Math.round(left / view.scale), Math.round(top / view.scale), Math.round(w / view.scale), Math.round(h / view.scale)));

		this.containerObject.setPenPosition(this);
		this.context.fillStyle = this.containerObject.getClearColor();
		this.context.fillRect(0, 0, w, h);
		if (this.map._docLayer._docType === 'text') {
			this.context.fillStyle = this.containerObject.getDocumentBackgroundColor();
			for (const page of app.file.writer.pageRectangleList as any[]) {
				const x = Math.round(page[0] * view.scale - left), y = Math.round(page[1] * view.scale - top);
				const pw = Math.round(page[2] * view.scale), ph = Math.round(page[3] * view.scale);
				if (x < w && y < h && x + pw > 0 && y + ph > 0) this.context.fillRect(x, y, pw, ph);
			}
		}

		const levels = this.euLevels(zoom, part, mode);
		this.beforeDraw(this.context);
		for (let j = Math.floor(top / side); j * side < top + h; j++)
			for (let i = Math.floor(left / side); i * side < left + w; i++) {
				const coords = new TileCoordData(i * T, j * T, zoom, part, mode);
				const tile = RenderManager.get(coords);
				if (tile && tile.image) {
					const x = Math.round(i * side - left), y = Math.round(j * side - top);
					this.context.drawImage(tile.image, 0, 0, T, T, x, y,
						Math.round((i + 1) * side - left) - x, Math.round((j + 1) * side - top) - y);
				} else this.euStandIn(coords, levels, i * side - left, j * side - top, side);
			}
		this.afterDraw(this.context);
		return true;
	}

	private drawPageBackgroundWriter (ctx: any) {
"""),
    ("where a tile is still to come, what there is of another zoom",
     "\t\tvar doneTiles = new Set();\n\t\tthis.forEachTileInView(",
     "\t\t// euoffice: text and slides (a sheet's rows and columns do not grow evenly)\n"
     "\t\tif (!app.file.fileBasedView && !this.map._docLayer.isCalc() && !RenderManager.isVectorRendering() && !this.isJSDOM) {\n"
     "\t\t\tconst inView: TileCoordData[] = [];\n"
     "\t\t\tthis.forEachTileInView(zoom, part, mode, ctx, function (tile: any, coords: TileCoordData): boolean {\n"
     "\t\t\t\tif (RenderManager.isValidTile(coords)) inView.push(coords);\n\t\t\t\treturn true;\n\t\t\t});\n"
     "\t\t\tif (this.euStillComing(inView)) return;\n"
     "\t\t\tlet levels: number[] = null;\n"
     "\t\t\tfor (const coords of inView) {\n"
     "\t\t\t\tconst tile = RenderManager.get(coords);\n"
     "\t\t\t\tif (tile && tile.isReadyToDraw()) continue;\n"
     "\t\t\t\tif (!levels) levels = this.euLevels(zoom, part, mode);\n"
     "\t\t\t\tif (!levels.length) break;\n"
     "\t\t\t\tconst at = coords.getPosSimplePoint();\n"
     "\t\t\t\tthis.euStandIn(coords, levels, at.vX - this.myTopLeft[0], at.vY - this.myTopLeft[1], RenderManager.tileSize);\n"
     "\t\t\t}\n\t\t}\n\n"
     "\t\tvar doneTiles = new Set();\n\t\tthis.forEachTileInView("),
    ("a zoom's frames for text and slides are ours",
     "\t\tvar scale = tsManager.zoomFrameScale();\n\t\tif (!scale || !tsManager._newCenter)\n\t\t\treturn;\n",
     "\t\tif (this.euZoomFrame()) return; // euoffice\n\n"
     "\t\tvar scale = tsManager.zoomFrameScale();\n\t\tif (!scale || !tsManager._newCenter)\n\t\t\treturn;\n"),
]

EDITS["browser/src/app/ViewLayout.ts"] = [
    ("a zoom under way: the place kept, where it is kept, and the scale now",
     "\t// Start a zoom-frame animation pivoted on anchorTwips. Snapshots the start\n",
     r"""	// euoffice (layer_zoom.py): the zoom under way. The document's point [anchor] (twips) stays at [on] (canvas
	// pixels; null: the middle of the frame). Its frames and its end use the same rule, so nothing jumps between.
	private euZooming: { anchor: cool.SimplePoint; on: number[] | null; scale: number } | null = null;

	// [on] is plain canvas pixels: a SimplePoint's pixels grow with the scale.
	public euHold(anchor: cool.SimplePoint, on: number[] | null): void {
		if (this.euZooming) {
			this.euZooming.anchor = anchor;
			this.euZooming.on = on;
		}
	}

	// The same place for a view that puts its point in the middle of the frame.
	protected euCentred(anchor: cool.SimplePoint, on: number[] | null, scale: number): cool.SimplePoint {
		if (!on) return anchor;
		const frame = this.frameSize;
		return new cool.SimplePoint(
			anchor.x + (frame.pX / 2 - (on[0] - this._documentAnchorPosition[0])) / scale,
			anchor.y + (frame.pY / 2 - (on[1] - this._documentAnchorPosition[1])) / scale,
		);
	}

	// The view's top left (pixels at [scale]) around that middle: what applyZoom comes to at that scale.
	protected euTopLeft(middle: cool.SimplePoint, scale: number): number[] {
		const frame = this.frameSize;
		const size = this.getBaseViewSize();
		const centring = this.getCenteringOffset();
		const along = (at: number, length: number, view: number): number =>
			Math.min(Math.max(0, length * scale - view), Math.max(0, at * scale - view / 2));
		return [
			Math.round(along(middle.x, size.x, frame.pX) - centring[0]),
			Math.round(along(middle.y, size.y, frame.pY) - centring[1]),
		];
	}

	protected euFrames(): boolean {
		return this.usesSingleWindowView();
	}

	// The frame to draw now, or null where upstream draws it (sheets, many pages side by side, PDF).
	public euFrameOf(): { scale: number; at: number[]; frame: number[] } | null {
		if (!this.euZooming || !this.euFrames() || app.map._docLayer.isCalc() || app.file.fileBasedView) return null;
		const { anchor, on, scale } = this.euZooming;
		// the layouts' sizes in pixels are worked out from the scale there is
		app.twipsToPixels = scale;
		app.pixelsToTwips = 1 / scale;
		const frame = this.frameSize;
		return { scale, at: this.euTopLeft(this.euCentred(anchor, on, scale), scale), frame: [frame.pX, frame.pY] };
	}

	// Start a zoom-frame animation pivoted on anchorTwips. Snapshots the start
"""),
    ("… it begins", "\t\tpainter._zoomBaseTwipsToPixels = app.twipsToPixels;\n",
     "\t\tpainter._zoomBaseTwipsToPixels = app.twipsToPixels;\n"
     "\t\tthis.euZooming = { anchor: anchorTwips, on: null, scale: app.twipsToPixels }; // euoffice\n"),
    ("… goes on", "\tpublic stepZoom(scale: number): void {\n",
     "\tpublic stepZoom(scale: number): void {\n"
     "\t\tif (this.euZooming) // euoffice\n"
     "\t\t\tthis.euZooming.scale = (app.map._docLayer as any)._painter._zoomBaseTwipsToPixels * scale;\n"),
    ("… and ends where its last frame stood",
     "\tpublic endZoom(targetZoom: number, anchorTwips: cool.SimplePoint): void {\n",
     "\tpublic endZoom(\n\t\ttargetZoom: number,\n\t\tanchorTwips: cool.SimplePoint,\n\t\tanchorOnCanvas?: cool.SimplePoint,\n\t): void {\n"
     "\t\tthis.euZooming = null; // euoffice\n"),
    ("… with the place it kept", "\t\tthis.applyZoom(targetZoom, anchorTwips);\n\n\t\t// Restore the cursor",
     "\t\tthis.applyZoom(targetZoom, anchorTwips, anchorOnCanvas); // euoffice\n\n\t\t// Restore the cursor"),
    ("… (its pixels, before the scale under them changes)",
     "\t\tconst zoomChanged = map._zoom !== zoom;\n",
     "\t\tconst zoomChanged = map._zoom !== zoom;\n"
     "\t\tconst euOnCanvas = anchorOnCanvas ? [anchorOnCanvas.pX, anchorOnCanvas.pY] : null; // euoffice\n"),
    ("what is under the pointer stays there (upstream: goes to the middle of the screen)",
     "\t\t\tthis.setViewRectangleFromPointAndScale(anchorTwips, app.twipsToPixels);\n"
     "\t\t\t// The rectangle above is a plain scroll position.",
     "\t\t\tthis.setViewRectangleFromPointAndScale(\n"
     "\t\t\t\tthis.euPlacesAnchor() || !anchorOnCanvas // euoffice\n"
     "\t\t\t\t\t? anchorTwips\n"
     "\t\t\t\t\t: this.euCentred(anchorTwips, euOnCanvas, app.twipsToPixels),\n"
     "\t\t\t\tapp.twipsToPixels,\n\t\t\t);\n"
     "\t\t\t// The rectangle above is a plain scroll position."),
    ("… save where the layout sees to that itself",
     "\tprotected calculateTheScrollSizes() {\n",
     "\t// euoffice: whether the layout itself keeps a zoom's point where it was (the area round a slide)\n"
     "\tprotected euPlacesAnchor(): boolean {\n\t\treturn false;\n\t}\n\n"
     "\tprotected calculateTheScrollSizes() {\n"),
]

EDITS["browser/src/app/ViewLayoutWriter.ts"] = [
    ("the room for comments at each step of a zoom",
     "\tprivate getCommentAndDocumentSpacingInfo(): DocumentSpacingInfo {\n",
     "\t// euoffice (layer_zoom.py): the comments' room changes with the scale\n"
     "\tprotected override euTopLeft(middle: cool.SimplePoint, scale: number): number[] {\n"
     "\t\tthis.commentMarginDirty = true;\n"
     "\t\tconst at = super.euTopLeft(middle, scale);\n"
     "\t\tthis.commentMarginDirty = true;\n"
     "\t\treturn at;\n\t}\n\n"
     "\tprivate getCommentAndDocumentSpacingInfo(): DocumentSpacingInfo {\n"),
]

EDITS["browser/src/app/ViewLayoutMultiPage.ts"] = [
    ("pages side by side: no pivot under the pointer to work out (upstream's way kept)",
     "\tpublic override applyZoom(\n",
     "\tprotected override euPlacesAnchor(): boolean {\n\t\treturn true; // euoffice\n\t}\n\n\tpublic override applyZoom(\n"),
]

EDITS["browser/src/app/ViewLayoutVector.ts"] = [
    ("a zoom's frames on the area round a slide, by the rule its views are built by",
     "\tpublic override applyZoom(\n",
     r"""	// euoffice (layer_zoom.py)
	protected override euPlacesAnchor(): boolean {
		return true;
	}

	protected override euFrames(): boolean {
		return true;
	}

	protected override euTopLeft(middle: cool.SimplePoint, scale: number): number[] {
		const lawn = this.lawn();
		const frame = this.frameSize;
		const along = (at: number, size: number, from: number, length: number): number =>
			size >= length ? from - (size - length) / 2 : Math.min(Math.max(at - size / 2, from), from + length - size);
		return [
			Math.round(along(middle.x, frame.pX / scale, lawn.minX, lawn.width) * scale),
			Math.round(along(middle.y, frame.pY / scale, lawn.minY, lawn.height) * scale),
		];
	}

	public override applyZoom(
"""),
]

EDITS["browser/src/canvas/sections/ZoomControl.ts"] = [
    ("a glide: from any scale, about any point, and on from where one is",
     "\t// Animate a centre-pivoted zoom through the section container's own\n",
     r"""	// ---- euoffice (layer_zoom.py): gliding ----
	private euFrom: number = 1; // the frame's scale the glide begins at
	private euPinchOn: number[] | null = null;
	private euOn: number[] | null = null; // where on the canvas the anchor is held
	private euNow: number = 1;
	private euStart: number | null = null; // the glide's own clock: it can be sent on to another level on its way

	private euPoint(on: number[] | null): cool.SimplePoint | undefined {
		return on ? cool.SimplePoint.fromCorePixels(on) : undefined; // at the scale there is now
	}

	private euGlides(): boolean {
		return (
			!window.L.Browser.cypressTest &&
			!app.map._docLayer.isCalc() &&
			!app.file.fileBasedView &&
			['ViewLayoutWriter', 'ViewLayoutVector', 'ViewLayoutImpress'].includes(this.layout?.type)
		);
	}

	// Glide to [target] with [anchor] held at [on]; from the frame there is, if one is up. False: not possible here.
	private euGlide(target: number, anchor: cool.SimplePoint, on: number[] | null, ms: number): boolean {
		const going = this.zoomTarget !== null;
		if (!going && app.sectionContainer.getAnimatingSectionName()) return false;
		const framed = app.sectionContainer.isInZoomAnimation();
		if (!framed) {
			this.layout.beginZoom(anchor);
			this.euNow = 1;
		}
		(app.map._docLayer as any).euZoomed = true; // the person's own zoom: _fitWidthZoom leaves it
		this.zoomTarget = target;
		this.zoomAnchor = anchor;
		this.euOn = on;
		this.layout.euHold(anchor, on);
		this.zoomEndScale = app.activeDocument.getZoomScale(target, app.map.getZoom());
		this.euFrom = this.euNow;
		this.euStart = null;
		this.zoomDurationMs = ms;
		// The clock of the container runs on; the glide's end is its own (euStep).
		if (!going) this.startAnimating({ duration: null });
		else (this.containerObject as any).continueAnimating = true; // it may have come to its end this very frame
		return true;
	}

	// One frame of a glide. Quick at first, then easing in.
	private euStep(elapsedTime: number): void {
		if (this.euStart === null) this.euStart = elapsedTime;
		const p = Math.min(1, (elapsedTime - this.euStart) / this.zoomDurationMs);
		this.euNow = this.euFrom + (this.zoomEndScale - this.euFrom) * (1 - (1 - p) * (1 - p));
		this.layout.stepZoom(this.euNow);
		if (p >= 1) this.containerObject.stopAnimating();
	}

	// ---- euoffice: a pinch. The page follows the fingers, what was between them stays between them.
	private euPinching: boolean = false;
	private euPinchWatched: boolean = false;

	private euPinchFrame(point: cool.SimplePoint, distance: number): boolean {
		if (!this.euPinching) {
			if (!this.euGlides() || app.sectionContainer.getAnimatingSectionName()) return false;
			// A pinch the system takes away (touchcancel) is told to nobody upstream: it is settled here.
			if (!this.euPinchWatched) {
				this.euPinchWatched = true;
				document.getElementById('document-canvas')?.addEventListener('touchcancel', () => {
					this.euPinchEnd();
					this.pinchStartDistance = this.pinchTargetZoom = this.pinchAnchor = this.pinchAnchorOnCanvas = null;
				});
			}
			this.euPinching = true;
			this.euNow = 1;
			// from here and now, whatever was measured while the last one settled
			this.pinchStartZoom = app.map.getZoom();
			this.pinchStartDistance = distance;
			this.pinchAnchor = this.layout.canvasToDocumentPoint(point);
			this.layout.beginZoom(this.pinchAnchor);
		}
		this.euPinchOn = [point.pX, point.pY];
		this.pinchTargetZoom = app.activeDocument.getScaleZoom(distance / this.pinchStartDistance, this.pinchStartZoom);
		// a little past the ends of the zoom range, and back when the fingers lift
		const held = app.map._limitZoom(this.pinchTargetZoom);
		const give = Math.max(-1, Math.min(1, (this.pinchTargetZoom - held) * 0.25));
		this.euNow = app.activeDocument.getZoomScale(held + give, this.pinchStartZoom);
		this.layout.euHold(this.pinchAnchor, this.euPinchOn);
		this.layout.stepZoom(this.euNow);
		app.sectionContainer.requestReDraw();
		return true;
	}

	// Glides to the nearest level (a clear move never falls back to the level it began at).
	private euPinchEnd(): boolean {
		if (!this.euPinching) return false;
		this.euPinching = false;
		const start = this.pinchStartZoom === null ? app.map.getZoom() : this.pinchStartZoom;
		const want = this.pinchTargetZoom === null ? start : this.pinchTargetZoom;
		let zoom = Math.round(want);
		if (zoom === start && Math.abs(want - start) >= 0.3) zoom = start + Math.sign(want - start);
		zoom = OverviewFade.handleZoomBeyondLimit(zoom) ? start : app.map._limitZoom(zoom);
		if (!this.euGlide(zoom, this.pinchAnchor, this.euPinchOn, 130))
			this.layout.endZoom(zoom, this.pinchAnchor, this.euPoint(this.euPinchOn));
		return true;
	}

	// Animate a centre-pivoted zoom through the section container's own
"""),
    ("a zoom from the menu, the keys or the status bar glides by the same frames",
     "\t\tconst layout = this.layout;\n\t\tconst anchor = layout.zoomAnchorPoint();\n\n\t\t// Fall back to a direct commit",
     "\t\tconst layout = this.layout;\n\t\tconst anchor =\n\t\t\tthis.zoomTarget !== null && this.zoomAnchor ? this.zoomAnchor : layout.zoomAnchorPoint(); // euoffice\n"
     "\t\tif (this.euGlides() && this.euGlide(target, anchor, this.zoomTarget !== null ? this.euOn : null, 180)) return; // euoffice\n\n"
     "\t\t// Fall back to a direct commit"),
    ("the frames of a glide",
     "\tpublic onAnimate(frameCount: number, elapsedTime: number): void {\n",
     "\tpublic onAnimate(frameCount: number, elapsedTime: number): void {\n"
     "\t\tif (this.euGlides()) {\n\t\t\tthis.euStep(elapsedTime); // euoffice\n\t\t\treturn;\n\t\t}\n"),
    ("… and its end",
     "\t\tif (this.zoomTarget !== null && this.zoomAnchor) {\n\t\t\tthis.layout.endZoom(this.zoomTarget, this.zoomAnchor);\n\t\t}\n"
     "\t\tthis.zoomTarget = null;\n\t\tthis.zoomAnchor = null;\n",
     "\t\tconst on = this.euOn; // euoffice\n\t\tthis.euOn = null;\n\t\tthis.zoomDurationMs = 250;\n"
     "\t\tif (this.zoomTarget !== null && this.zoomAnchor) {\n\t\t\tthis.layout.endZoom(this.zoomTarget, this.zoomAnchor, this.euPoint(on));\n\t\t}\n"
     "\t\tthis.zoomTarget = null;\n\t\tthis.zoomAnchor = null;\n"),
    ("the wheel glides, and a second notch on the way goes on from there",
     "\t\tconst anchor = this.layout.canvasToDocumentPoint(point);\n"
     "\t\tthis.zoomTo(app.map.getZoom() + step, anchor, false, point);\n",
     "\t\tif (this.euGlides()) {\n"
     "\t\t\t// euoffice\n"
     "\t\t\tconst going = this.zoomTarget !== null;\n"
     "\t\t\tconst want = (going ? this.zoomTarget : app.map.getZoom()) + step;\n"
     "\t\t\tif (OverviewFade.handleZoomBeyondLimit(want)) return;\n"
     "\t\t\tconst to = app.map._limitZoom(want);\n"
     "\t\t\tif (to === (going ? this.zoomTarget : app.map.getZoom())) return;\n"
     "\t\t\tif (this.euGlide(to, this.layout.canvasToDocumentPoint(point), [point.pX, point.pY], 130)) return;\n"
     "\t\t}\n"
     "\t\tconst anchor = this.layout.canvasToDocumentPoint(point);\n"
     "\t\tthis.zoomTo(app.map.getZoom() + step, anchor, false, point);\n"),
    ("a pinch that was cut short is settled before the next",
     "\tpublic onMultiTouchStart(e: TouchEvent): void {\n",
     "\tpublic onMultiTouchStart(e: TouchEvent): void {\n\t\tthis.euPinchEnd(); // euoffice\n"),
    ("the page follows the fingers",
     "\t\tif (!distance || !this.pinchStartDistance) return;\n",
     "\t\tif (!distance || !this.pinchStartDistance) return;\n"
     "\t\tif (this.euPinchFrame(point, distance)) return; // euoffice\n"),
    ("… and glides to a level when they lift",
     "\t\tif (this.pinchTargetZoom !== null && this.pinchAnchor) {\n\t\t\tconst delta",
     "\t\tif (this.euPinchEnd()) {\n\t\t\t// euoffice\n"
     "\t\t} else if (this.pinchTargetZoom !== null && this.pinchAnchor) {\n\t\t\tconst delta"),
]

BITMAPS = [
    ("the tiles in view are kept while the window merely lost the focus (a menu, a window beside it)",
     "\t\tfor (const [key, tile] of this.tiles.entries()) {\n\t\t\tif (tile.distanceFromView === 0) this.dehydratedCurrentTiles.push(key);\n",
     "\t\tfor (const [key, tile] of this.tiles.entries()) {\n"
     "\t\t\tif (tile.distanceFromView === 0 && !document.hidden) continue; // euoffice\n"
     "\t\t\tif (tile.distanceFromView === 0) this.dehydratedCurrentTiles.push(key);\n"),
]
EDITS["browser/src/app/BitmapTileManager.ts"] = BITMAPS

EDITS["browser/src/layer/tile/CanvasTileLayer.js"] = [
    ("a zoom the person chose stays when the keyboard opens, the phone is turned or a panel takes room",
     "\t\tconst frame = app.activeDocument.activeLayout.frameSize;\n\t\tvar oldSize = e && e.oldSize",
     "\t\tif (this.euZoomed && !recalcFirstFit && this.isWriter()) { // euoffice (layer_zoom.py)\n"
     "\t\t\tthis._firstFitDone = true;\n\t\t\treturn;\n\t\t}\n\n"
     "\t\tconst frame = app.activeDocument.activeLayout.frameSize;\n\t\tvar oldSize = e && e.oldSize"),
]

EDITS["browser/src/control/Permission.js"] = [
    ("starting to edit keeps the zoom and the place (upstream: a text document jumped to 100%)",
     "\t\t\tapp.activeDocument.activeLayout.applyZoom(10);\n",
     "\t\t\t// euoffice (layer_zoom.py): the zoom there is stays (upstream: applyZoom(10))\n"),
]
