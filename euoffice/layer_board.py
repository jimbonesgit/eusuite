"""euoffice: the area round the slide (Jim, asked on three points from 2026-11-30, docs/EUOFFICE_MOUSE.md §L).

What lies past a slide's edge is drawn, can be scrolled to, chosen and dragged, as on PowerPoint's pasteboard.

Collabora has the layout for it (ViewLayoutVector: the slide in the middle of an area three pages wide and two
high, the document's origin still at the slide's corner, so the area begins at negative places) and uses it only
where the client draws from the objects. The engine paints any place it is asked for. Between the two, tiles are
refused before the origin and past the slide; these edits let them through:

  the client  uses that layout with tiles too, and asks for the tiles of the whole area;
  the server  takes tiles at negative places, and asks again for those a change touches;
  the engine  tells of changes before the origin instead of cutting them off there.

Text documents and spreadsheets keep their own layouts and never ask for such a place. Desktop for now."""

EDITS = {}
FAR = "-1000000000"  # before anything a document can hold, and no overflow with INT_MAX added

EDITS["engine/desktop/source/lib/init.cxx"] = [
    ("a change before the document's origin is told (the area round a slide)",
     "    // The top-left corner starts at (0, 0).\n    // Anything negative is invalid.\n"
     "    if (nLeft < 0)\n    {\n        nWidth += nLeft;\n        nLeft = 0;\n    }\n\n"
     "    if (nTop < 0)\n    {\n        nHeight += nTop;\n        nTop = 0;\n    }\n",
     "    // euoffice: what lies left of a slide or above it is drawn too (upstream: cut off at 0).\n"
     "    // Far past any page it is cut, so that nothing overflows.\n"
     "    constexpr tools::Long nEuEdge = -100000000;\n"
     "    if (nLeft < nEuEdge)\n    {\n        nWidth += nLeft - nEuEdge;\n        nLeft = nEuEdge;\n    }\n\n"
     "    if (nTop < nEuEdge)\n    {\n        nHeight += nTop - nEuEdge;\n        nTop = nEuEdge;\n    }\n"),
]
# A double click makes a text box by starting it at the click and stretching it by 12 units; under 6 it counts as no
# movement and the box is thrown away. The start was snapped to the grid and the stretch was not, so a click a few
# units before a grid point (every inch has one) made nothing, on the slide or off it. Found by the board's test.
EDITS["engine/sd/source/ui/func/futext.cxx"] = [
    ("a text box starts where it was clicked, so it is never thrown away",
     "            mpView->BegCreateObj(aMDPos, nullptr, nDrgLog);\n\n"
     "            bool bSnapEnabled = mpView->IsSnapEnabled();\n\n"
     "            if (bSnapEnabled)\n                mpView->SetSnapEnabled(false);\n\n"
     "            aPnt.AdjustX(nDrgLog + nDrgLog );\n",
     "            bool bSnapEnabled = mpView->IsSnapEnabled();\n\n"
     "            if (bSnapEnabled)\n                mpView->SetSnapEnabled(false); // euoffice: before the start too\n\n"
     "            mpView->BegCreateObj(aMDPos, nullptr, nDrgLog);\n\n"
     "            aPnt.AdjustX(nDrgLog + nDrgLog );\n"),
]
EDITS["browser/src/layer/tile/CanvasTileLayer.js"] = [
    ("'everything changed' includes what lies before the origin (the area round a slide)",
     "\t\t\tmsg += 'x=0 y=0 ';\n",
     f"\t\t\tmsg += 'x={FAR} y={FAR} '; // euoffice\n"),
    # Jim 2026-11-30: "load wheel for a minute" after closing a simple show. The engine says "wait" while it is
    # busy and says nothing when it is done: its next word comes only when the mouse crosses something else. Kept as
    # the pointer that stands (MouseControl.ts, pass 12), the wheel stayed that long over an editor long ready.
    ("the engine's busy wheel ends by itself",
     "\t\tthis._coreMousePointer = textMsg;\n",
     "\t\tclearTimeout(this._euBusyPointer); // euoffice\n"
     "\t\tif (textMsg === 'wait' || textMsg === 'progress') {\n"
     "\t\t\t// shown while it lasts, never the pointer that stands\n"
     "\t\t\tconst euCanvas = document.getElementById('document-canvas');\n"
     "\t\t\tif (!euCanvas) return;\n"
     "\t\t\teuCanvas.style.cursor = textMsg;\n"
     "\t\t\tthis._euBusyPointer = setTimeout(() => {\n"
     "\t\t\t\tif (euCanvas.style.cursor === textMsg)\n"
     "\t\t\t\t\teuCanvas.style.cursor = this._coreMousePointer && this._coreMousePointer !== 'default' ? this._coreMousePointer : '';\n"
     "\t\t\t}, 1500);\n"
     "\t\t\treturn;\n\t\t}\n"
     "\t\tthis._coreMousePointer = textMsg;\n"),
]

# A place before the origin is written with a minus sign; these read the digits only, so the caret, the mark round a
# chosen text and a colleague's frame, left of a slide or above it, came out mirrored onto the slide.
EDITS["browser/src/layer/tile/CanvasTileLayer.js"] += [
    ("a rectangle before the origin keeps its sign",
     "\t\tvar strTwips = strRectangle.match(/\\d+/g);\n", "\t\tvar strTwips = strRectangle.match(/-?\\d+/g); // euoffice\n"),
    ("… a colleague's choice too",
     "\t\tvar strTwips = obj.selection.match(/\\d+/g);\n", "\t\tvar strTwips = obj.selection.match(/-?\\d+/g); // euoffice\n"),
]
EDITS["browser/src/app/LOUtil.ts"] = [
    ("the caret before the origin keeps its sign", "bounds.match(/\\d+/g)", "bounds.match(/-?\\d+/g)"),
    ("… and chosen text", "strRect.match(/\\d+/g)", "strRect.match(/-?\\d+/g)"),
]


def lay(t):
    t.patch("browser/src/geometry/Bounds.ts", [
        ("a rectangle before the origin keeps its sign", "rectString.match(/\\d+/g)", "rectString.match(/-?\\d+/g)"),
        ("… and a list of them", "rectListString.match(/\\d+/g)", "rectListString.match(/-?\\d+/g)"),
    ])
    t.patch("browser/src/canvas/sections/CommentListSection.ts", [
        ("a comment's place before the origin keeps its sign", "strString.match(/\\d+/g)", "strString.match(/-?\\d+/g)"),
    ])
    t.patch("browser/src/app/ViewLayoutVector.ts", [
        ("the area round the slide with tiles too",
         "\t\treturn (\n\t\t\tRenderManager.isVectorRendering() &&\n\t\t\t!app.file.fileBasedView &&\n",
         "\t\treturn (\n\t\t\t// euoffice: also where the engine draws (upstream: only where the client does)\n"
         "\t\t\t!app.file.fileBasedView &&\n"),
        ("its bounds, for the tiles", "\tprivate lawn(): cool.Range2D {\n", "\tpublic lawn(): cool.Range2D {\n"),
    ])
    t.patch("browser/src/app/BitmapTileManager.ts", [
        ("tiles are asked for over the whole area round the slide",
         "\tpublic isValidTile(coords: TileCoordData) {\n",
         "\tpublic isValidTile(coords: TileCoordData) {\n"
         "\t\t// euoffice: the slide stands on a wider area, which begins before its origin\n"
         "\t\tconst layout = app.activeDocument.activeLayout;\n"
         "\t\tif (layout instanceof ViewLayoutVector) {\n"
         "\t\t\tconst area = layout.lawn();\n"
         "\t\t\tconst x = coords.x * app.pixelsToTwips;\n"
         "\t\t\tconst y = coords.y * app.pixelsToTwips;\n"
         "\t\t\treturn (\n"
         "\t\t\t\tx < area.maxX &&\n\t\t\t\ty < area.maxY &&\n"
         "\t\t\t\tx + app.tile.size.x > area.minX &&\n\t\t\t\ty + app.tile.size.y > area.minY\n"
         "\t\t\t);\n\t\t}\n"),
        ("… ahead of the view too",
         "\t\tvar validTileRange = new cool.Bounds(\n",
         "\t\tconst euLayout = app.activeDocument.activeLayout; // euoffice\n"
         "\t\tconst euArea =\n\t\t\teuLayout instanceof ViewLayoutVector ? euLayout.lawn() : null;\n"
         "\t\tvar validTileRange = new cool.Bounds(\n"),
        ("… from where it begins to where it ends",
         "\t\t\tnew cool.Point(0, 0),\n\t\t\tnew cool.Point(\n"
         "\t\t\t\tMath.floor((app.activeDocument.fileSize.x - 1) / app.tile.size.x),\n"
         "\t\t\t\tMath.floor((app.activeDocument.fileSize.y - 1) / app.tile.size.y),\n",
         "\t\t\tnew cool.Point(\n"
         "\t\t\t\teuArea ? Math.floor(euArea.minX / app.tile.size.x) : 0,\n"
         "\t\t\t\teuArea ? Math.floor(euArea.minY / app.tile.size.y) : 0,\n\t\t\t),\n"
         "\t\t\tnew cool.Point(\n"
         "\t\t\t\tMath.floor(\n\t\t\t\t\t((euArea ? euArea.maxX : app.activeDocument.fileSize.x) - 1) /\n\t\t\t\t\t\tapp.tile.size.x,\n\t\t\t\t),\n"
         "\t\t\t\tMath.floor(\n\t\t\t\t\t((euArea ? euArea.maxY : app.activeDocument.fileSize.y) - 1) /\n\t\t\t\t\t\tapp.tile.size.y,\n\t\t\t\t),\n"),
        ("a tile before the origin has a worker too (a negative remainder is no worker's number, and the whole batch was lost)",
         "\t\t\t\t\tMath.round(\n\t\t\t\t\t\tdelta.key.x / this.tileSize + delta.key.y / this.tileSize,\n\t\t\t\t\t) % workers.length;\n",
         "\t\t\t\t\tMath.abs(\n\t\t\t\t\t\tMath.round(delta.key.x / this.tileSize + delta.key.y / this.tileSize),\n\t\t\t\t\t) % workers.length; // euoffice\n"),
    ])
    t.patch("wsd/TileDesc.hpp", [
        ("a tile may stand before the origin (the area round a slide)",
         "            _height <= 0 ||\n            _tilePosX < 0 ||\n            _tilePosY < 0 ||\n",
         "            _height <= 0 ||\n            // euoffice: a place before the origin is one (left of a slide, above it)\n"),
    ])
    t.patch("wsd/TileCache.cpp", [
        ("a change may begin before the origin", 'getNonNegTokenInteger(tokens[2], "x", x)', 'getTokenInteger(tokens[2], "x", x) /* euoffice */'),
        ("… down", 'getNonNegTokenInteger(tokens[3], "y", y)', 'getTokenInteger(tokens[3], "y", y)'),
        ("… with a mode", 'getNonNegTokenInteger(tokens[3], "x", x)', 'getTokenInteger(tokens[3], "x", x)'),
        ("… down", 'getNonNegTokenInteger(tokens[4], "y", y)', 'getTokenInteger(tokens[4], "y", y)'),
        ("'everything changed' includes it", "Util::Rectangle(0, 0, INT_MAX, INT_MAX)",
         f"Util::Rectangle({FAR}, {FAR}, INT_MAX, INT_MAX)", 4),
    ])
    t.patch("wsd/ClientSession.cpp", [
        ("what is in view may begin before the origin",
         "    Util::Rectangle normalizedVisArea;\n    normalizedVisArea.setLeft(std::max(_clientVisibleArea.getLeft(), 0));\n",
         "    if (!_isTextDocument) // euoffice: the area round a slide is in view too\n        return _clientVisibleArea;\n\n"
         "    Util::Rectangle normalizedVisArea;\n    normalizedVisArea.setLeft(std::max(_clientVisibleArea.getLeft(), 0));\n"),
        ("the first row of tiles in view, also before the origin",
         "for(int i = normalizedVisArea.getTop() / _tileHeightTwips; i <= lastVertTile; ++i)",
         "for(int i = std::floor(normalizedVisArea.getTop() / static_cast<double>(_tileHeightTwips)); i <= lastVertTile; ++i) // euoffice"),
        ("… and column",
         "for(int j = normalizedVisArea.getLeft() / _tileWidthTwips; j <= lastHoriTile; ++j)",
         "for(int j = std::floor(normalizedVisArea.getLeft() / static_cast<double>(_tileWidthTwips)); j <= lastHoriTile; ++j)"),
    ])
