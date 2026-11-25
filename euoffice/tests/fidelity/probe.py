"""Runs under the ENGINE's own python (instdir/program/python, which has uno):
opens every deck of the corpus in euoffice's engine, headless, one at a time, and
for each writes:

  <out>/<deck>.a.json   the engine's model of the deck as it opened (shapes, text, pages)
  <out>/<deck>.a.pdf    how it draws
  <out>/<deck>.rt.pptx  the deck saved again as PPTX by the engine (the round trip)
  <out>/<deck>.b.json   the model of the round-tripped file, opened again
  <out>/<deck>.b.pdf    how that draws

    instdir/program/python probe.py INSTDIR_PROGRAM PROFILE_DIR CORPUS_DIR OUT_DIR [deck ...]

One soffice process, one document at a time (light; never beside an engine build).
"""
import json, os, re, subprocess, sys, time, traceback, zipfile
import uno
from com.sun.star.beans import PropertyValue

def pv(n, v):
    x = PropertyValue(); x.Name = n; x.Value = v; return x

def hexc(c):
    if c is None or c == -1 or c == 0xFFFFFFFF: return None
    return "%06X" % (c & 0xFFFFFF)

def g(o, name, default=None):
    try: return o.getPropertyValue(name)
    except Exception: return default

def enumv(v):
    try: return v.value
    except Exception: return v

NUMTYPES = {0: "CHARS_UPPER_LETTER", 1: "CHARS_LOWER_LETTER", 2: "ROMAN_UPPER", 3: "ROMAN_LOWER", 4: "ARABIC", 5: "NONE", 6: "CHAR_SPECIAL", 8: "BITMAP"}
WRITING = {0: "LR_TB", 1: "RL_TB", 2: "TB_RL", 3: "TB_LR", 4: "PAGE", 5: "BT_LR", 6: "TB_RL90"}
LSMODE = {0: "PROP", 1: "MIN", 2: "LEADING", 3: "FIX"}

GLYPHS = {"square": "▪■◾◼\U0001F78D□", "arrow": "➢➤►→⮚➣", "check": "✓✔✅"}
def glyph(ch, font):
    for k, s in GLYPHS.items():
        if ch and ch in s: return k
    code = ord(ch) if ch else 0
    wd = {0xA7: "square", 0xD8: "arrow", 0xFC: "check"}
    if code in wd or (code - 0xF000) in wd:
        return wd.get(code, wd.get(code - 0xF000)) + " in " + (font or "?")
    return repr(ch) + " in " + (font or "?")

def numbering(para):
    out = {}
    lvl = g(para, "NumberingLevel", 0) or 0
    out["lvl"] = lvl
    isnum = g(para, "NumberingIsNumber", None)
    rules = g(para, "NumberingRules")
    out["indent_left"] = g(para, "ParaLeftMargin")
    out["first_indent"] = g(para, "ParaFirstLineIndent")
    if rules is None or isnum is False:
        out["numbering"] = "NONE"; out["bullet"] = None
        return out
    try:
        props = {p.Name: p.Value for p in rules.getByIndex(lvl)}
    except Exception:
        out["numbering"] = "?"; return out
    nt = props.get("NumberingType")
    name = NUMTYPES.get(nt, str(nt))
    font = props.get("BulletFont").Name if props.get("BulletFont") is not None else None
    ch = props.get("BulletChar")
    if name == "CHAR_SPECIAL":
        out["numbering"] = "BULLET"
        out["bullet"] = ch
        out["bulletfont"] = font
        out["bulletglyph"] = glyph(ch, font)
    elif name == "NONE":
        out["numbering"] = "NONE"; out["bullet"] = None
    else:
        out["numbering"] = (name + " " + (props.get("Suffix") or "")).strip()
        out["start"] = props.get("StartWith")
        out["bullet"] = None
    out["bulletcolor"] = hexc(props.get("BulletColor"))
    out["bulletrelsize"] = props.get("BulletRelSize")
    if out.get("indent_left") in (None, 0) and props.get("LeftMargin") is not None:
        out["indent_left"] = props.get("LeftMargin")
    return out

def runinfo(portion):
    r = {"t": portion.getString()}
    for k, n in (("size", "CharHeight"), ("font", "CharFontName"), ("escapement", "CharEscapement"), ("kerning", "CharKerning")):
        r[k] = g(portion, n)
    r["color"] = hexc(g(portion, "CharColor"))
    r["bold"] = (g(portion, "CharWeight", 100) or 100) >= 150
    r["italic"] = enumv(g(portion, "CharPosture")) not in (None, "NONE")
    r["underline"] = (g(portion, "CharUnderline", 0) or 0) != 0
    r["strike"] = (g(portion, "CharStrikeout", 0) or 0) not in (0, 3)   # 3 = DONTKNOW
    cm = g(portion, "CharCaseMap", 0)
    r["caps"] = cm == 1; r["caps_small"] = cm == 4
    hl = g(portion, "CharBackColor", -1)
    r["highlight"] = hexc(hl) if hl not in (None, -1) and not g(portion, "CharBackTransparent", True) else None
    if r["highlight"] is None:
        hl = g(portion, "CharHighlight", -1)
        r["highlight"] = hexc(hl) if hl not in (None, -1) else None
    if g(portion, "TextPortionType") == "TextField":
        f = g(portion, "TextField")
        if f is not None:
            r["field"] = f.getImplementationName() if hasattr(f, "getImplementationName") else "field"
            try:
                sn = f.getSupportedServiceNames()
                r["field"] = ",".join(s.split(".")[-1] for s in sn)
            except Exception: pass
            u = g(f, "URL")
            if u: r["url"] = u
    return r

def textinfo(shape):
    paras = []
    try:
        en = shape.createEnumeration()
    except Exception:
        return paras
    while en.hasMoreElements():
        p = en.nextElement()
        d = {"t": p.getString()}
        d.update(numbering(p))
        ls = g(p, "ParaLineSpacing")
        if ls is not None:
            d["linespacing"] = "%s %d" % (LSMODE.get(ls.Mode, ls.Mode), ls.Height)
        d["space_before"] = g(p, "ParaTopMargin"); d["space_after"] = g(p, "ParaBottomMargin")
        d["adjust"] = g(p, "ParaAdjust")
        runs = []
        try:
            pe = p.createEnumeration()
            while pe.hasMoreElements():
                runs.append(runinfo(pe.nextElement()))
        except Exception: pass
        d["runs"] = runs
        first = next((r for r in runs if r["t"].strip()), runs[0] if runs else None)
        if first:
            for k in ("size", "font", "color", "bold", "italic", "underline", "strike", "escapement", "kerning", "caps", "caps_small", "highlight"):
                d[k] = first.get(k)
        if len(runs) > 1: d["r1color"] = runs[1].get("color")
        paras.append(d)
    return paras

def geom(shape):
    try:
        m = shape.getPropertyValue("Transformation")
        a, b, tx = m.Line1.Column1, m.Line1.Column2, m.Line1.Column3
        c, d, ty = m.Line2.Column1, m.Line2.Column2, m.Line2.Column3
        import math
        return dict(cx=tx + a / 2 + b / 2, cy=ty + c / 2 + d / 2, w=math.hypot(a, c), h=math.hypot(b, d))
    except Exception:
        p, s = shape.getPosition(), shape.getSize()
        return dict(cx=p.X + s.Width / 2, cy=p.Y + s.Height / 2, w=s.Width, h=s.Height)

def all_strings(shape):
    out = []
    try:
        if shape.ShapeType == "com.sun.star.drawing.GroupShape":
            for i in range(shape.getCount()): out += all_strings(shape.getByIndex(i))
            return out
    except Exception: pass
    try:
        s = shape.getString()
        if s: out.append(s)
    except Exception: pass
    return out

def shapeinfo(shape, pages):
    d = {"name": shape.Name if hasattr(shape, "Name") else g(shape, "Name"), "type": shape.ShapeType.split(".")[-1]}
    d.update(geom(shape))
    ra = g(shape, "RotateAngle")
    if ra is not None: d["rot"] = round(((36000 - ra) % 36000) / 100.0, 2)
    fs = g(shape, "FillStyle")
    if fs is not None:
        d["fillstyle"] = enumv(fs)
        d["fillcolor"] = hexc(g(shape, "FillColor")) if d["fillstyle"] == "SOLID" else None
        d["transparence"] = g(shape, "FillTransparence")
        if d["fillstyle"] == "GRADIENT":
            gr = g(shape, "FillGradient")
            if gr is not None: d["gradient"] = "%s>%s @%d" % (hexc(gr.StartColor), hexc(gr.EndColor), gr.Angle // 10)
        if d["fillstyle"] == "BITMAP":
            d["bitmapmode"] = enumv(g(shape, "FillBitmapMode"))
    ls = g(shape, "LineStyle")
    if ls is not None:
        d["linestyle"] = enumv(ls); d["linewidth"] = g(shape, "LineWidth")
        d["arrows"] = [bool(g(shape, "LineStartName")), bool(g(shape, "LineEndName"))]
    if g(shape, "Shadow") is not None:
        d["shadow"] = bool(g(shape, "Shadow"))
        if d["shadow"]:
            d["shadow_dist"] = [g(shape, "ShadowXDistance"), g(shape, "ShadowYDistance")]
            d["shadow_blur"] = g(shape, "ShadowBlur"); d["shadow_transp"] = g(shape, "ShadowTransparence")
    for k, n in (("glow_radius", "GlowEffectRadius"), ("softedge_radius", "SoftEdgeRadius")):
        v = g(shape, n)
        if v is not None: d[k] = v
    for k, n in (("ins_l", "TextLeftDistance"), ("ins_t", "TextUpperDistance"), ("ins_r", "TextRightDistance"), ("ins_b", "TextLowerDistance")):
        v = g(shape, n)
        if v is not None: d[k] = v
    for k, n in (("valign", "TextVerticalAdjust"), ("halign", "TextHorizontalAdjust"), ("fit", "TextFitToSize")):
        v = g(shape, n)
        if v is not None: d[k] = enumv(v)
    d["fontscale"] = g(shape, "TextFitToSizeFontScale"); d["spacingscale"] = g(shape, "TextFitToSizeSpacingScale")
    d["fit_grow"] = g(shape, "TextAutoGrowHeight"); d["wordwrap"] = g(shape, "TextWordWrap")
    tc = g(shape, "TextColumns")
    if tc is not None:
        try: d["columns"] = tc.getColumnCount(); d["colspacing"] = g(tc, "AutomaticDistance")
        except Exception: pass
    wm = g(shape, "WritingMode")
    csg = g(shape, "CustomShapeGeometry")
    pre = 0
    if csg:
        cg = {p.Name: p.Value for p in csg}
        d["mirror_x"] = bool(cg.get("MirroredX", False)); d["mirror_y"] = bool(cg.get("MirroredY", False))
        d["csg_type"] = cg.get("Type")
        av = cg.get("AdjustmentValues")
        if av: d["adjust"] = [x.Value for x in av]
        pre = cg.get("TextPreRotateAngle", 0) or 0
    if d.get("mirror_x") != d.get("mirror_y") and "rot" in d:
        d["rot"] = round((360 - d["rot"]) % 360, 2)   # a mirrored shape turns the other way in the engine's terms; this is PowerPoint's angle
    w = WRITING.get(wm, wm) if wm is not None else None
    if w in (None, "LR_TB", "PAGE"):
        w = {-270: "BT_LR", 90: "BT_LR", -90: "TB_RL90", 270: "TB_RL90"}.get(int(pre), w)
    d["writing"] = w
    d["onclick"] = None
    oc = g(shape, "OnClick")
    if oc is not None and enumv(oc) != "NONE":
        bm = g(shape, "Bookmark") or ""
        d["onclick"] = "%s:%s" % (enumv(oc), bm)
        for n in range(pages.getCount()):
            if pages.getByIndex(n).Name == bm: d["onclick"] = "slide%d" % (n + 1)
        m = re.search(r"(\d+)$", bm)
        if d["onclick"].startswith(enumv(oc)) and m: d["onclick"] = "slide" + m.group(1)
    t = d["type"]
    if t in ("GraphicObjectShape", "CustomShape", "Shape") or g(shape, "GraphicCrop") is not None:
        cr = g(shape, "GraphicCrop")
        if cr is not None:
            gr = g(shape, "Graphic")
            try:
                sz = g(gr, "Size100thMM")
                if not sz or sz.Width == 0:
                    px = g(gr, "SizePixel"); sz = type("S", (), {"Width": px.Width * 2540 / 96, "Height": px.Height * 2540 / 96})
                d["crop_frac"] = [round(cr.Left / sz.Width, 3), round(cr.Top / sz.Height, 3), round(cr.Right / sz.Width, 3), round(cr.Bottom / sz.Height, 3)]
            except Exception:
                d["crop_frac"] = [cr.Left, cr.Top, cr.Right, cr.Bottom]
    if t == "MediaShape" or g(shape, "MediaURL"):
        d["media"] = bool(g(shape, "MediaURL") or g(shape, "MediaMimeType"))
        u = g(shape, "MediaURL") or ""
        # where the engine thinks the video or sound is (docs/EUOFFICE.md §17.8 item 11)
        d["media_kind"] = ("embedded" if u.startswith("vnd.sun.star.Package:") else "linked to NULL" if u.endswith("/NULL")
                           else "linked" if u else "none")
    if t == "TableShape":
        try:
            tbl = g(shape, "Model")
            cols, rows = tbl.getColumns(), tbl.getRows()
            d["table.cols"] = [cols.getByIndex(i).Width for i in range(cols.getCount())]
            d["table.rowh"] = [rows.getByIndex(i).Height for i in range(rows.getCount())]
            for r in range(rows.getCount()):
                for c in range(cols.getCount()):
                    cell = tbl.getCellByPosition(c, r)
                    key = "cell(%d,%d)" % (r, c)
                    fsv = enumv(g(cell, "FillStyle"))
                    d[key + ".fill"] = hexc(g(cell, "FillColor")) if fsv == "SOLID" else fsv
                    try: d[key + ".span"] = [cell.getRowSpan(), cell.getColumnSpan()]
                    except Exception: d[key + ".span"] = None
                    d[key + ".ins_l"] = g(cell, "TextLeftDistance", g(cell, "TextLeftBorderDistance"))
                    try:
                        tp = textinfo(cell)
                        if tp: d[key + ".color"] = tp[0].get("color"); d[key + ".text"] = tp[0]["t"]
                    except Exception: pass
        except Exception as e:
            d["table.error"] = str(e)
    if t == "OLE2Shape":
        try:
            m = g(shape, "Model")
            dia = m.getDiagram().getDiagramType().split(".")[-1]
            ser = 0
            for cs in m.getFirstDiagram().getCoordinateSystems():
                for ct in cs.getChartTypes(): ser += len(ct.getDataSeries())
            d["chart"] = "%s %d" % (dia, ser)
        except Exception as e:
            d["chart"] = "not a chart (%s)" % e.__class__.__name__
    if t == "GroupShape":
        d["children"] = shape.getCount()
        d["texts"] = all_strings(shape)
    else:
        try:
            if shape.getString() is not None and hasattr(shape, "createEnumeration"):
                ps = textinfo(shape)
                if ps and any(p["t"] for p in ps):
                    d["paras"] = ps
                    for i, p in enumerate(ps):
                        for k, v in p.items():
                            if k != "runs": d["p%d.%s" % (i, k)] = v
                    d["urls"] = [r["url"] for p in ps for r in p["runs"] if r.get("url")]
        except Exception: pass
    return d

def walk(shapes, pages, out, depth=0):
    for i in range(shapes.getCount()):
        s = shapes.getByIndex(i)
        info = shapeinfo(s, pages)
        info["depth"] = depth
        out.append(info)
        if info["type"] == "GroupShape":
            walk(s, pages, out, depth + 1)

def anim_count(page):
    n = 0
    def visit(node):
        nonlocal n
        try:
            for ud in node.UserData:
                if ud.Name == "preset-class": n += 1
        except Exception: pass
        try:
            en = node.createEnumeration()
            while en.hasMoreElements(): visit(en.nextElement())
        except Exception: pass
    try: visit(page.getAnimationNode())
    except Exception: pass
    return n

TRANS = None
def trans_name(t):
    global TRANS
    if TRANS is None:
        TRANS = {}
        for nm in ("BARWIPE BOXWIPE FOURBOXWIPE BARNDOORWIPE DIAGONALWIPE BOWTIEWIPE MISCDIAGONALWIPE VEEWIPE BARNVEEWIPE ZIGZAGWIPE BARNZIGZAGWIPE IRISWIPE "
                   "TRIANGLEWIPE ARROWHEADWIPE PENTAGONWIPE HEXAGONWIPE ELLIPSEWIPE EYEWIPE ROUNDRECTWIPE STARWIPE MISCSHAPEWIPE CLOCKWIPE PINWHEELWIPE "
                   "SINGLESWEEPWIPE FANWIPE DOUBLEFANWIPE DOUBLESWEEPWIPE SALOONDOORWIPE WINDSHIELDWIPE SNAKEWIPE SPIRALWIPE PARALLELSNAKESWIPE "
                   "BOXSNAKESWIPE WATERFALLWIPE PUSHWIPE SLIDEWIPE FADE RANDOMBARWIPE CHECKERBOARDWIPE DISSOLVE BLINDSWIPE RANDOM ZOOM").split():
            try: TRANS[uno.getConstantByName("com.sun.star.animations.TransitionType." + nm)] = nm
            except Exception: pass
    return TRANS.get(t, str(t))

def pageinfo(doc, page, pages):
    d = {"layout_name": page.MasterPage.Name, "layout": g(page, "Layout"), "page": [page.Width, page.Height]}
    for k, n in (("footer_visible", "IsFooterVisible"), ("footer_text", "FooterText"), ("number_visible", "IsPageNumberVisible"),
                 ("date_visible", "IsDateTimeVisible")):
        d[k] = g(page, n)
    tt = g(page, "TransitionType", 0)
    d["transition"] = {"FADE": "fade", "PUSHWIPE": "push"}.get(trans_name(tt), trans_name(tt)) if tt else None
    d["transition_raw"] = [tt, g(page, "TransitionSubtype"), g(page, "TransitionDuration")]
    d["animations"] = anim_count(page)
    try:
        np_ = page.getNotesPage()
        notes = []
        for i in range(np_.getCount()):
            s = np_.getByIndex(i)
            if s.ShapeType == "com.sun.star.presentation.NotesShape" and s.getString(): notes.append(s.getString())
        d["notes"] = "\n".join(notes) or None
    except Exception: d["notes"] = None
    try:   # the master's body box: what a new slide's text takes (master text styles)
        m = page.MasterPage
        for i in range(m.getCount()):
            s = m.getByIndex(i)
            if s.ShapeType == "com.sun.star.presentation.OutlinerShape":
                for n, p in enumerate(textinfo(s)):
                    for k, v in p.items():
                        if k != "runs": d["master.p%d.%s" % (n, k)] = v
                break
    except Exception: pass
    shapes = []
    walk(page, pages, shapes)
    d["shapes"] = shapes
    return d

def dump(doc):
    pages = doc.getDrawPages()
    return {"masters": [doc.getMasterPages().getByIndex(i).Name for i in range(doc.getMasterPages().getCount())],
            "slides": [pageinfo(doc, pages.getByIndex(i), pages) for i in range(pages.getCount())]}

NEW_SLIDE_DECKS = ("03_master_text_styles", "03b_master_prompts", "26_office2023_aptos", "02_placeholder_inheritance")

def emulate_master_styles(doc, master, deck):
    """EUFID_EMULATE=master_styles: what lay_pptx_fidelity items 2 and 3 do at import (docs/EUOFFICE.md
    §17.5), done through the API on the master the new slide uses: the deck's master body levels (size,
    space before and after, bullet character and size) put into the outline styles, level N into
    outline N+1, the bullets into outline1's numbering rules. Read from the deck's own XML."""
    xml = zipfile.ZipFile(deck).read("ppt/slideMasters/slideMaster1.xml").decode("utf-8")
    body = re.search(r"<p:bodyStyle>(.*?)</p:bodyStyle>", xml, re.S)
    if not body: return
    styles = doc.StyleFamilies.getByName(master.Name)
    o1 = styles.getByName("outline1")
    rules = o1.NumberingRules
    for n in range(9):
        m = re.search(r"<a:lvl%dpPr[^>]*>(.*?)</a:lvl%dpPr>" % (n + 1, n + 1), body.group(1), re.S)
        if not m: continue
        lv, st = m.group(1), styles.getByName("outline%d" % (n + 1))
        sz = re.search(r'<a:defRPr[^>]* sz="(\d+)"', lv)
        if sz: st.CharHeight = int(sz.group(1)) / 100
        for tag, prop in (("spcBef", "ParaTopMargin"), ("spcAft", "ParaBottomMargin")):
            sp = re.search(r"<a:%s><a:spcPts val=\"(\d+)\"/>" % tag, lv)
            if sp: setattr(st, prop, round(int(sp.group(1)) / 100 * 2540 / 72))
        ch = re.search(r'<a:buChar char="([^"]+)"', lv)
        if ch:
            c = ch.group(1)
            c = chr(int(c[2:-1])) if c.startswith("&#") else c
            pct = re.search(r'<a:buSzPct val="(\d+)"', lv)
            props = {p.Name: p.Value for p in rules.getByIndex(n)}
            props.update(BulletChar=c, BulletRelSize=int(pct.group(1)) // 1000 if pct else 100, NumberingType=6)
            rules.replaceByIndex(n, uno.Any("[]com.sun.star.beans.PropertyValue", tuple(pv(k, v) for k, v in props.items())))
    o1.NumberingRules = rules

def new_slide(ctx, doc, after, deck=None):
    """Adds a slide after slide `after` (1-based) with the app's own command, as a person would, types five
    levels into its body box and returns what they look like: what "new slide" gives in this deck."""
    pages = doc.getDrawPages()
    ctrl = doc.getCurrentController()
    ctrl.setCurrentPage(pages.getByIndex(after - 1))
    helper = ctx.ServiceManager.createInstanceWithContext("com.sun.star.frame.DispatchHelper", ctx)
    helper.executeDispatch(ctrl.getFrame(), ".uno:InsertPage", "", 0, ())
    pg = pages.getByIndex(after)
    # EUFID_EMULATE: what the engine patches laid for "new slide" (docs/EUOFFICE.md §17) would do, done here
    # through the API on the slide just made, so their effect is measured before an engine build.
    emu = os.environ.get("EUFID_EMULATE", "").split(",")
    prev = pages.getByIndex(after - 1)
    if "next_master" in emu and prev.Layout == 0 and prev.MasterPage.SlideLayout == 0:
        # after a PowerPoint title slide (its master is the deck's "title" layout, viewshe3.cxx item 4):
        # the first "Title and Content" master (layout obj 11 or tx 1) after it, before the next title layout
        ms = doc.getMasterPages()
        names = [ms.getByIndex(i).Name for i in range(ms.getCount())]
        for i in range(names.index(prev.MasterPage.Name) + 1, ms.getCount()):
            lay = ms.getByIndex(i).SlideLayout
            if lay == 0: break
            if lay in (11, 1):
                pg.MasterPage = ms.getByIndex(i); pg.Layout = 1; break
    if "obj_as_content" in emu and pg.Layout == 11:  # AUTOLAYOUT_OBJ -> AUTOLAYOUT_TITLE_CONTENT (viewshe3.cxx)
        pg.Layout = 1
    if "master_styles" in emu and deck:              # items 2 and 3 (slidepersist.cxx, textliststyle.cxx)
        emulate_master_styles(doc, pg.MasterPage, deck)
    d = {"new.layout_name": pg.MasterPage.Name, "new.shapes": [pg.getByIndex(i).ShapeType.split(".")[-1] for i in range(pg.getCount())]}
    body = None
    for i in range(pg.getCount()):
        s = pg.getByIndex(i)
        if s.ShapeType in ("com.sun.star.presentation.OutlinerShape", "com.sun.star.presentation.SubtitleShape") and body is None: body = s
    if body is None:
        d["new.body"] = None; return d
    gm = geom(body)
    d["new.body_box"] = [round(gm["cx"] - gm["w"] / 2), round(gm["cy"] - gm["h"] / 2), round(gm["w"]), round(gm["h"])]
    d["new.body_type"] = body.ShapeType.split(".")[-1]
    body.setString("Level 1\nLevel 2\nLevel 3\nLevel 4\nLevel 5")
    en = body.createEnumeration(); n = 0
    while en.hasMoreElements():
        par = en.nextElement(); par.NumberingLevel = n; n += 1
    for n, para in enumerate(textinfo(body)):
        for k, v in para.items():
            if k != "runs": d["new.p%d.%s" % (n, k)] = v
    return d

def main():
    inst, prof, corpus, out = sys.argv[1:5]
    only = set(sys.argv[5:])
    os.makedirs(out, exist_ok=True)
    pipe = "eufid%d" % os.getpid()
    env = dict(os.environ)
    p = subprocess.Popen([inst + "/soffice", "--headless", "--norestore", "--nologo", "--nodefault", "-env:UserInstallation=file://" + prof,
                          "--accept=pipe,name=%s;urp;" % pipe], stdout=subprocess.DEVNULL, stderr=open(os.path.join(out, "soffice.log"), "w"), env=env)
    try:
        local = uno.getComponentContext()
        resolver = local.ServiceManager.createInstanceWithContext("com.sun.star.bridge.UnoUrlResolver", local)
        ctx = None
        for _ in range(240):
            try:
                ctx = resolver.resolve("uno:pipe,name=%s;urp;StarOffice.ComponentContext" % pipe); break
            except Exception: time.sleep(0.5)
        desktop = ctx.ServiceManager.createInstanceWithContext("com.sun.star.frame.Desktop", ctx)
        decks = sorted(f[:-5] for f in os.listdir(corpus) if f.endswith(".pptx"))
        for name in decks:
            if only and name not in only: continue
            src = os.path.join(corpus, name + ".pptx")
            for phase, path in (("a", src), ("b", os.path.join(out, name + ".rt.pptx"))):
                try:
                    doc = desktop.loadComponentFromURL(uno.systemPathToFileUrl(path), "_blank", 0, (pv("Hidden", True), pv("ReadOnly", False)))
                    model = dump(doc)
                    doc.storeToURL(uno.systemPathToFileUrl(os.path.join(out, "%s.%s.pdf" % (name, phase))), (pv("FilterName", "impress_pdf_Export"),))
                    if phase == "a":
                        doc.storeToURL(uno.systemPathToFileUrl(os.path.join(out, name + ".rt.pptx")), (pv("FilterName", "Impress MS PowerPoint 2007 XML"),))
                    if name in NEW_SLIDE_DECKS:   # after the drawing and the save: it changes the deck
                        # the import emulation reads the deck's own master: the opened deck only
                        try: model["new_slide"] = new_slide(ctx, doc, 1, src if phase == "a" else None)
                        except Exception as e: model["new_slide"] = {"error": repr(e)}
                    with open(os.path.join(out, "%s.%s.json" % (name, phase)), "w") as f:
                        json.dump(model, f, indent=1, ensure_ascii=False, default=str)
                    doc.close(True)
                    print(name, phase, "ok", flush=True)
                except Exception:
                    print(name, phase, "FAILED", flush=True)
                    with open(os.path.join(out, "%s.%s.error" % (name, phase)), "w") as f: traceback.print_exc(file=f)
                    break
        try: desktop.terminate()
        except Exception: pass
    finally:
        time.sleep(1)
        p.terminate()
        try: p.wait(10)
        except Exception: p.kill()

if __name__ == "__main__":
    main()
