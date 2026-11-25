#!/usr/bin/env python3
"""The PPTX fidelity corpus (docs/EUOFFICE.md §17): one small deck per thing that
breaks most between PowerPoint and LibreOffice-based apps, written here as plain
OOXML (no python-pptx, nothing downloaded), each with what its XML says the slide
should look like (expect.json beside it), so that "opens right" can be judged
without PowerPoint: against the positions, sizes, fonts and colours the file states.

    python3 corpus.py OUTDIR

Writes OUTDIR/<name>.pptx and OUTDIR/expect.json. Deterministic: the same files
every run (no dates, no random ids).

A check is {"deck", "slide", "shape", "prop", "want", "tol", "row"}; `prop` names a
field of the engine's model dump (probe.py), `row` the report row it counts for.
Units in checks: 1/100 mm for lengths (the engine's own), points for font sizes,
degrees for rotation, "RRGGBB" for colours.
"""
import io, json, os, struct, sys, wave, zipfile, zlib

A = "http://schemas.openxmlformats.org/drawingml/2006/main"
P = "http://schemas.openxmlformats.org/presentationml/2006/main"
R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
NS = f'xmlns:a="{A}" xmlns:r="{R}" xmlns:p="{P}"'
RT = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/"
CT = "application/vnd.openxmlformats-officedocument."

EMU_CM = 360000
def cm(v): return int(round(v * EMU_CM))
def hmm(emu): return emu / 360.0          # EMU -> 1/100 mm

# ---------------------------------------------------------------- the default theme

OFFICE_2013 = dict(dk1="000000", lt1="FFFFFF", dk2="44546A", lt2="E7E6E6", accent1="4472C4", accent2="ED7D31",
                   accent3="A5A5A5", accent4="FFC000", accent5="5B9BD5", accent6="70AD47", hlink="0563C1", folHlink="954F72")
OFFICE_2023 = dict(dk1="000000", lt1="FFFFFF", dk2="0E2841", lt2="E8E8E8", accent1="156082", accent2="E97132",
                   accent3="196B24", accent4="0F9ED5", accent5="A02B93", accent6="4EA72E", hlink="467886", folHlink="96607D")

def theme_xml(colors, major, minor, name="Office Theme"):
    def c(k):
        if k == "dk1": return '<a:sysClr val="windowText" lastClr="000000"/>'
        if k == "lt1": return '<a:sysClr val="window" lastClr="FFFFFF"/>'
        return f'<a:srgbClr val="{colors[k]}"/>'
    order = ["dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"]
    clr = "".join(f"<a:{k}>{c(k)}</a:{k}>" for k in order)
    fill = ('<a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill>'
            '<a:gradFill rotWithShape="1"><a:gsLst><a:gs pos="0"><a:schemeClr val="phClr"><a:lumMod val="110000"/></a:schemeClr></a:gs>'
            '<a:gs pos="100000"><a:schemeClr val="phClr"><a:shade val="78000"/></a:schemeClr></a:gs></a:gsLst><a:lin ang="5400000" scaled="0"/></a:gradFill>'
            '<a:gradFill rotWithShape="1"><a:gsLst><a:gs pos="0"><a:schemeClr val="phClr"><a:tint val="94000"/></a:schemeClr></a:gs>'
            '<a:gs pos="100000"><a:schemeClr val="phClr"><a:shade val="80000"/></a:schemeClr></a:gs></a:gsLst><a:lin ang="5400000" scaled="0"/></a:gradFill></a:fillStyleLst>')
    ln = ('<a:lnStyleLst><a:ln w="6350" cap="flat" cmpd="sng" algn="ctr"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:prstDash val="solid"/><a:miter lim="800000"/></a:ln>'
          '<a:ln w="12700" cap="flat" cmpd="sng" algn="ctr"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:prstDash val="solid"/><a:miter lim="800000"/></a:ln>'
          '<a:ln w="19050" cap="flat" cmpd="sng" algn="ctr"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:prstDash val="solid"/><a:miter lim="800000"/></a:ln></a:lnStyleLst>')
    eff = ('<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle>'
           '<a:effectStyle><a:effectLst><a:outerShdw blurRad="57150" dist="19050" dir="5400000" algn="ctr" rotWithShape="0">'
           '<a:srgbClr val="000000"><a:alpha val="63000"/></a:srgbClr></a:outerShdw></a:effectLst></a:effectStyle></a:effectStyleLst>')
    bg = ('<a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"><a:tint val="95000"/>'
          '<a:satMod val="170000"/></a:schemeClr></a:solidFill><a:gradFill rotWithShape="1"><a:gsLst><a:gs pos="0"><a:schemeClr val="phClr">'
          '<a:tint val="93000"/></a:schemeClr></a:gs><a:gs pos="100000"><a:schemeClr val="phClr"><a:shade val="63000"/></a:schemeClr></a:gs>'
          '</a:gsLst><a:lin ang="5400000" scaled="0"/></a:gradFill></a:bgFillStyleLst>')
    return (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<a:theme xmlns:a="{A}" name="{name}"><a:themeElements>'
            f'<a:clrScheme name="Office">{clr}</a:clrScheme>'
            f'<a:fontScheme name="Office"><a:majorFont><a:latin typeface="{major}"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont>'
            f'<a:minorFont><a:latin typeface="{minor}"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont></a:fontScheme>'
            f'<a:fmtScheme name="Office">{fill}{ln}{eff}{bg}</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>')

# ---------------------------------------------------------------- shapes

def xfrm(x, y, w, h, rot=0, flipH=False, flipV=False, tag="a:xfrm"):
    at = (f' rot="{int(rot * 60000)}"' if rot else "") + (' flipH="1"' if flipH else "") + (' flipV="1"' if flipV else "")
    return f'<{tag}{at}><a:off x="{x}" y="{y}"/><a:ext cx="{w}" cy="{h}"/></{tag}>'

def run(t, rpr=""):
    """A run. rpr: extra rPr attributes, optionally followed by '>' and rPr children (fill, latin...)."""
    t = t.replace("&", "&amp;").replace("<", "&lt;")
    attrs, _, kids = rpr.partition(">")
    if kids or _:
        return f'<a:r><a:rPr lang="en-US"{attrs} dirty="0">{kids}</a:rPr><a:t>{t}</a:t></a:r>'
    return f'<a:r><a:rPr lang="en-US"{attrs} dirty="0"/><a:t>{t}</a:t></a:r>'

def para(content, ppr=""):
    if not content.startswith("<a:"): content = run(content) if content else ""
    return f"<a:p>{ppr}{content}</a:p>"

def body(paras, bodypr='<a:bodyPr/>'):
    return f"{bodypr}<a:lstStyle/>" + "".join(p if p.startswith("<a:p>") else para(p) for p in paras)

class Ids:
    def __init__(self): self.n = 1
    def __call__(self): self.n += 1; return self.n

def sp(ids, name, geo=None, ph=None, txbody=None, sppr_extra="", fill=None, line=None, txBox=False, style=False):
    """A p:sp. geo: (x,y,w,h[,rot,flipH,flipV]) or None (inherit). ph: '<p:ph .../>' text."""
    i = ids()
    nv = f'<p:nvSpPr><p:cNvPr id="{i}" name="{name}"/><p:cNvSpPr{" txBox=\"1\"" if txBox else ""}>' + \
         ('<a:spLocks noGrp="1"/>' if ph else "") + f'</p:cNvSpPr><p:nvPr>{ph or ""}</p:nvPr></p:nvSpPr>'
    g = xfrm(*geo) if geo else ""
    prst = "" if ("prstGeom" in sppr_extra or "custGeom" in sppr_extra or ph) else '<a:prstGeom prst="rect"><a:avLst/></a:prstGeom>'
    f = fill or ""
    l = line or ""
    st = ('<p:style><a:lnRef idx="2"><a:schemeClr val="accent1"><a:shade val="50000"/></a:schemeClr></a:lnRef><a:fillRef idx="1">'
          '<a:schemeClr val="accent1"/></a:fillRef><a:effectRef idx="0"><a:schemeClr val="accent1"/></a:effectRef><a:fontRef idx="minor">'
          '<a:schemeClr val="lt1"/></a:fontRef></p:style>') if style else ""
    tb = f"<p:txBody>{txbody}</p:txBody>" if txbody is not None else ""
    return f'<p:sp>{nv}<p:spPr>{g}{prst}{sppr_extra}{f}{l}</p:spPr>{st}{tb}</p:sp>', i

def solid(rgb): return f'<a:solidFill><a:srgbClr val="{rgb}"/></a:solidFill>'
def scheme(k, mods=""): return f'<a:solidFill><a:schemeClr val="{k}">{mods}</a:schemeClr></a:solidFill>'

def lummod(rgb, mod, off=0):
    """PowerPoint's lumMod/lumOff: in HSL, L = L*mod + off (mod, off as fractions)."""
    import colorsys
    r, g, b = (int(rgb[i:i + 2], 16) / 255 for i in (0, 2, 4))
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    l = min(1, max(0, l * mod + off))
    r, g, b = colorsys.hls_to_rgb(h, l, s)
    return "%02X%02X%02X" % tuple(int(round(v * 255)) for v in (r, g, b))

# ---------------------------------------------------------------- master and layouts

def txstyles(title_font="+mj-lt", body_font="+mn-lt", title_sz=44, sizes=(28, 24, 20, 18, 18, 18, 18, 18, 18), lnspc=90):
    lv = []
    for n, s in enumerate(sizes, 1):
        marl = 228600 + (n - 1) * 457200
        bef = 1000 if n == 1 else 500
        lv.append(f'<a:lvl{n}pPr marL="{marl}" indent="-228600" algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
                  f'<a:lnSpc><a:spcPct val="{lnspc * 1000}"/></a:lnSpc><a:spcBef><a:spcPts val="{bef}"/></a:spcBef>'
                  f'<a:buFont typeface="Arial" panose="020B0604020202020204"/><a:buChar char="&#8226;"/>'
                  f'<a:defRPr sz="{s * 100}" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
                  f'<a:latin typeface="{body_font}"/><a:ea typeface="+mn-ea"/><a:cs typeface="+mn-cs"/></a:defRPr></a:lvl{n}pPr>')
    other = "".join(f'<a:lvl{n}pPr marL="{(n - 1) * 457200}" algn="l" defTabSz="914400"><a:defRPr sz="1800" kern="1200">'
                    f'<a:solidFill><a:schemeClr val="tx1"/></a:solidFill><a:latin typeface="+mn-lt"/><a:ea typeface="+mn-ea"/>'
                    f'<a:cs typeface="+mn-cs"/></a:defRPr></a:lvl{n}pPr>' for n in range(1, 10))
    return (f'<p:txStyles><p:titleStyle><a:lvl1pPr algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
            f'<a:lnSpc><a:spcPct val="90000"/></a:lnSpc><a:spcBef><a:spcPct val="0"/></a:spcBef><a:buNone/>'
            f'<a:defRPr sz="{title_sz * 100}" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
            f'<a:latin typeface="{title_font}"/><a:ea typeface="+mj-ea"/><a:cs typeface="+mj-cs"/></a:defRPr></a:lvl1pPr></p:titleStyle>'
            f'<p:bodyStyle>{"".join(lv)}</p:bodyStyle><p:otherStyle>{other}</p:otherStyle></p:txStyles>')

def ph_sp(ids, name, phxml, geo, text=None, bodypr="<a:bodyPr/>"):
    tb = body([text] if text else [""], bodypr)
    return sp(ids, name, geo, ph=phxml, txbody=tb)[0]

# PowerPoint's own masters and layouts carry prompt text in their placeholders, one paragraph per
# level ("Click to edit Master text styles", "Second level" ...). The engine reads master text styles
# by two paths: from that prompt text when there is some (PowerPoint's decks), from the master's
# txStyles alone when the boxes are empty (generators; most decks here). Deck 03b has the prompts.
PROMPT_TITLE = "Click to edit Master title style"
PROMPT_BODY = ["Click to edit Master text styles", "Second level", "Third level", "Fourth level", "Fifth level"]

def with_prompts(xml, name, title):
    """xml with the empty paragraph of placeholder `name` replaced by PowerPoint's prompt text."""
    at = xml.find(f'name="{name}"')
    if at < 0: return xml
    end = xml.find("</p:sp>", at)
    seg = xml[at:end]
    paras = (para(run(PROMPT_TITLE)) if title else
             "".join(para(run(t), f'<a:pPr lvl="{n}"/>' if n else "") for n, t in enumerate(PROMPT_BODY)))
    for empty in ("<a:p></a:p>", '<a:p><a:endParaRPr lang="en-US"/></a:p>'):
        if empty in seg:
            return xml[:at] + seg.replace(empty, paras, 1) + xml[end:]
    return xml

def footer_phs(ids, W, H, fields=True):
    y, h = H - cm(1.9), cm(1.0)
    dt = ph_sp(ids, "Date Placeholder 3", '<p:ph type="dt" sz="half" idx="10"/>', (cm(1.3), y, cm(7.6), h),
               bodypr='<a:bodyPr vert="horz" lIns="91440" tIns="45720" rIns="91440" bIns="45720" rtlCol="0" anchor="ctr"/>')
    if fields:
        dt = dt.replace("<a:p></a:p>", '<a:p><a:fld id="{B5C8D3A1-0000-4000-8000-000000000001}" type="datetimeFigureOut">'
                        '<a:rPr lang="en-US"/><a:t>1/1/2026</a:t></a:fld><a:endParaRPr lang="en-US"/></a:p>')
    ftr = ph_sp(ids, "Footer Placeholder 4", '<p:ph type="ftr" sz="quarter" idx="11"/>', (W // 2 - cm(5.7), y, cm(11.4), h),
                bodypr='<a:bodyPr anchor="ctr"/>')
    num = ph_sp(ids, "Slide Number Placeholder 5", '<p:ph type="sldNum" sz="quarter" idx="12"/>', (W - cm(8.9), y, cm(7.6), h),
                bodypr='<a:bodyPr anchor="ctr"/>')
    if fields:
        num = num.replace("<a:p></a:p>", '<a:p><a:pPr algn="r"/><a:fld id="{B5C8D3A1-0000-4000-8000-000000000002}" type="slidenum">'
                          '<a:rPr lang="en-US"/><a:t>&#8249;#&#8250;</a:t></a:fld><a:endParaRPr lang="en-US"/></a:p>')
    return dt + ftr + num

def grp_wrap(children):
    return ('<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>'
            '<p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>'
            + children + '</p:spTree></p:cSld>')

class Geometry:
    """Where the master's and layouts' boxes are, for a slide of W x H EMU (PowerPoint's own proportions)."""
    def __init__(self, W, H):
        self.W, self.H = W, H
        mx = int(W * 0.0625)
        self.title = (mx, int(H * 0.0533), W - 2 * mx, int(H * 0.1933))
        self.body = (mx, int(H * 0.2667), W - 2 * mx, int(H * 0.6345))
        self.ctr_title = (int(W * 0.125), int(H * 0.1637), int(W * 0.75), int(H * 0.3481))
        self.sub_title = (int(W * 0.125), int(H * 0.5252), int(W * 0.75), int(H * 0.2414))
        half = (W - 2 * mx - cm(1)) // 2
        self.left = (mx, self.body[1], half, self.body[3])
        self.right = (mx + half + cm(1), self.body[1], half, self.body[3])

LAYOUTS = {   # name, type, which boxes
    "title": ("Title Slide", "title"),
    "obj": ("Title and Content", "obj"),
    "secHead": ("Section Header", "secHead"),
    "twoObj": ("Two Content", "twoObj"),
    "titleOnly": ("Title Only", "titleOnly"),
    "blank": ("Blank", "blank"),
    "picTx": ("Picture with Caption", "picTx"),
    "vertTx": ("Title and Vertical Text", "vertTx"),
}

def layout_xml(kind, g, ids, override=None):
    name, typ = LAYOUTS[kind]
    s = ""
    if kind == "title":
        s += ph_sp(ids, "Title 1", '<p:ph type="ctrTitle"/>', g.ctr_title, bodypr='<a:bodyPr anchor="b"/>')
        s += ph_sp(ids, "Subtitle 2", '<p:ph type="subTitle" idx="1"/>', g.sub_title)
        s = s.replace('<a:lstStyle/>', '<a:lstStyle><a:lvl1pPr algn="ctr"><a:defRPr sz="6000"/></a:lvl1pPr></a:lstStyle>', 1)
        s = s.replace('<a:bodyPr/><a:lstStyle/>', '<a:bodyPr/><a:lstStyle><a:lvl1pPr marL="0" indent="0" algn="ctr"><a:buNone/>'
                      '<a:defRPr sz="2400"/></a:lvl1pPr></a:lstStyle>', 1)
    elif kind == "obj":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', None)
        s += ph_sp(ids, "Content Placeholder 2", '<p:ph idx="1"/>', override or None)
    elif kind == "secHead":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', (g.title[0], int(g.H * 0.31), g.title[2], int(g.H * 0.38)),
                   bodypr='<a:bodyPr anchor="b"/>')
        s = s.replace('<a:lstStyle/>', '<a:lstStyle><a:lvl1pPr><a:defRPr sz="6000"/></a:lvl1pPr></a:lstStyle>', 1)
        s += ph_sp(ids, "Text Placeholder 2", '<p:ph type="body" idx="1"/>', (g.title[0], int(g.H * 0.70), g.title[2], int(g.H * 0.18)))
    elif kind == "twoObj":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', None)
        s += ph_sp(ids, "Content Placeholder 2", '<p:ph sz="half" idx="1"/>', g.left)
        s += ph_sp(ids, "Content Placeholder 3", '<p:ph sz="half" idx="2"/>', g.right)
    elif kind == "titleOnly":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', None)
    elif kind == "picTx":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', (g.title[0], int(g.H * 0.1), int(g.W * 0.35), int(g.H * 0.2)))
        s += ph_sp(ids, "Picture Placeholder 2", '<p:ph type="pic" idx="1"/>', (int(g.W * 0.45), int(g.H * 0.1), int(g.W * 0.48), int(g.H * 0.8)))
        s += ph_sp(ids, "Text Placeholder 3", '<p:ph type="body" sz="half" idx="2"/>', (g.title[0], int(g.H * 0.32), int(g.W * 0.35), int(g.H * 0.55)))
    elif kind == "vertTx":
        s += ph_sp(ids, "Title 1", '<p:ph type="title"/>', None)
        s += ph_sp(ids, "Vertical Text Placeholder 2", '<p:ph type="body" orient="vert" idx="1"/>', None, bodypr='<a:bodyPr vert="eaVert"/>')
    s += footer_phs(ids, g.W, g.H, fields=True).replace("<a:p></a:p>", "<a:p><a:endParaRPr lang=\"en-US\"/></a:p>")
    return (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:sldLayout {NS} type="{typ}" preserve="1">'
            + grp_wrap(s).replace("<p:cSld>", f'<p:cSld name="{name}">') +
            '<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>')

# ---------------------------------------------------------------- the deck

class Deck:
    def __init__(self, name, W=12192000, H=6858000, colors=OFFICE_2013, major="Calibri Light", minor="Calibri",
                 layouts=("title", "obj"), master_bg=None, txs=None, sldsz_type=None, master_override=None, layout_override=None):
        self.name, self.W, self.H, self.g = name, W, H, Geometry(W, H)
        self.colors, self.major, self.minor = colors, major, minor
        self.layouts = list(layouts)
        self.master_bg = master_bg
        self.txs = txs or txstyles()
        self.sldsz_type = sldsz_type
        self.slides = []       # dicts: layout, tree, rels, extra, notes, bg
        self.parts = {}        # path -> (bytes, content type)
        self.defaults = {}     # Default extension content types
        self.checks = []
        self.pres_extra = ""
        self.pres_rels = []
        self.master_override = master_override
        self.layout_override = layout_override or {}
        self.plain_default_style = False   # True: a generator's bare defaultTextStyle (no fonts named)
        self.prompts = False               # True: PowerPoint's prompt text in the master's and layouts' boxes
        self.master_rels = []              # (rId, type, target): pictures the master itself carries
        self.sidecars = {}                 # file name -> bytes, written beside the deck (linked pictures)

    def slide(self, layout="obj", tree="", extra="", notes=None, bg=None, rels=None):
        self.slides.append(dict(layout=layout, tree=tree, extra=extra, notes=notes, bg=bg, rels=list(rels or [])))
        return len(self.slides)

    def check(self, slide, shape, prop, want, row, tol=None, note=""):
        self.checks.append(dict(deck=self.name, slide=slide, shape=shape, prop=prop, want=want, tol=tol, row=row, note=note))

    def check_geo(self, slide, shape, geo, row, tol=50):
        x, y, w, h = geo[:4]
        self.check(slide, shape, "cx", hmm(x + w / 2), row, tol)
        self.check(slide, shape, "cy", hmm(y + h / 2), row, tol)
        self.check(slide, shape, "w", hmm(w), row, tol)
        self.check(slide, shape, "h", hmm(h), row, tol)

    def add_part(self, path, data, ctype):
        self.parts[path] = (data if isinstance(data, bytes) else data.encode(), ctype)

    def write(self, outdir):
        W, H, g = self.W, self.H, self.g
        for fname, data in self.sidecars.items():
            with open(os.path.join(outdir, fname), "wb") as f: f.write(data)
        z = zipfile.ZipFile(os.path.join(outdir, self.name + ".pptx"), "w", zipfile.ZIP_DEFLATED)
        def put(path, s):
            info = zipfile.ZipInfo(path, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, s if isinstance(s, bytes) else s.encode("utf-8"))
        overrides = {}
        # theme
        put("ppt/theme/theme1.xml", theme_xml(self.colors, self.major, self.minor)); overrides["/ppt/theme/theme1.xml"] = CT + "theme+xml"
        # master
        ids = Ids()
        mtree = (ph_sp(ids, "Title Placeholder 1", '<p:ph type="title"/>', g.title,
                       bodypr='<a:bodyPr vert="horz" lIns="91440" tIns="45720" rIns="91440" bIns="45720" rtlCol="0" anchor="ctr"><a:normAutofit/></a:bodyPr>')
                 + ph_sp(ids, "Text Placeholder 2", '<p:ph type="body" idx="1"/>', g.body,
                         bodypr='<a:bodyPr vert="horz" lIns="91440" tIns="45720" rIns="91440" bIns="45720" rtlCol="0"><a:normAutofit/></a:bodyPr>')
                 + footer_phs(ids, W, H, fields=True))
        if self.master_override: mtree = self.master_override(mtree)
        if self.prompts:
            mtree = with_prompts(with_prompts(mtree, "Title Placeholder 1", True), "Text Placeholder 2", False)
        mbg = self.master_bg or '<p:bg><p:bgRef idx="1001"><a:schemeClr val="bg1"/></p:bgRef></p:bg>'
        lay_ids = "".join(f'<p:sldLayoutId id="{2147483649 + i}" r:id="rId{i + 1}"/>' for i in range(len(self.layouts)))
        master = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:sldMaster {NS}>'
                  + grp_wrap(mtree).replace("<p:cSld>", f"<p:cSld>{mbg}") +
                  '<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" '
                  'accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>'
                  f'<p:sldLayoutIdLst>{lay_ids}</p:sldLayoutIdLst>{self.txs}</p:sldMaster>')
        put("ppt/slideMasters/slideMaster1.xml", master); overrides["/ppt/slideMasters/slideMaster1.xml"] = CT + "presentationml.slideMaster+xml"
        mr = "".join(f'<Relationship Id="rId{i + 1}" Type="{RT}slideLayout" Target="../slideLayouts/slideLayout{i + 1}.xml"/>' for i in range(len(self.layouts)))
        mr += f'<Relationship Id="rId{len(self.layouts) + 1}" Type="{RT}theme" Target="../theme/theme1.xml"/>'
        mr += "".join(f'<Relationship Id="{rid}" Type="{RT}{typ}" Target="{target}"/>' for rid, typ, target in self.master_rels)
        put("ppt/slideMasters/_rels/slideMaster1.xml.rels", rels_xml(mr))
        for i, k in enumerate(self.layouts):
            lx = layout_xml(k, g, Ids(), override=self.layout_override.get(k))
            if self.prompts:
                for nm in ("Title 1",): lx = with_prompts(lx, nm, True)
                for nm in ("Content Placeholder 2", "Content Placeholder 3", "Text Placeholder 2", "Text Placeholder 3"):
                    lx = with_prompts(lx, nm, False)
            put(f"ppt/slideLayouts/slideLayout{i + 1}.xml", lx)
            overrides[f"/ppt/slideLayouts/slideLayout{i + 1}.xml"] = CT + "presentationml.slideLayout+xml"
            put(f"ppt/slideLayouts/_rels/slideLayout{i + 1}.xml.rels",
                rels_xml(f'<Relationship Id="rId1" Type="{RT}slideMaster" Target="../slideMasters/slideMaster1.xml"/>'))
        # notes master (only when a slide has notes)
        has_notes = any(s["notes"] for s in self.slides)
        if has_notes:
            nids = Ids()
            nm = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:notesMaster {NS}>'
                  + grp_wrap(sp(nids, "Slide Image Placeholder 1", (cm(2), cm(1.5), cm(17), cm(9.6)), ph='<p:ph type="sldImg" idx="2"/>')[0]
                             + ph_sp(nids, "Notes Placeholder 2", '<p:ph type="body" sz="quarter" idx="3"/>', (cm(2), cm(12), cm(17), cm(11))))
                  + '<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" '
                  'accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>'
                  '<p:notesStyle><a:lvl1pPr marL="0" algn="l"><a:defRPr sz="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
                  '<a:latin typeface="+mn-lt"/></a:defRPr></a:lvl1pPr></p:notesStyle></p:notesMaster>')
            put("ppt/notesMasters/notesMaster1.xml", nm); overrides["/ppt/notesMasters/notesMaster1.xml"] = CT + "presentationml.notesMaster+xml"
            put("ppt/notesMasters/_rels/notesMaster1.xml.rels", rels_xml(f'<Relationship Id="rId1" Type="{RT}theme" Target="../theme/theme2.xml"/>'))
            put("ppt/theme/theme2.xml", theme_xml(self.colors, self.major, self.minor)); overrides["/ppt/theme/theme2.xml"] = CT + "theme+xml"
        # slides
        for n, s in enumerate(self.slides, 1):
            li = self.layouts.index(s["layout"]) + 1
            bg = s["bg"] or ""
            tree = grp_wrap(s["tree"])
            if bg: tree = tree.replace("<p:cSld>", f"<p:cSld>{bg}")
            put(f"ppt/slides/slide{n}.xml", f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:sld {NS} '
                'xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006" '
                'xmlns:p14="http://schemas.microsoft.com/office/powerpoint/2010/main">'
                + tree + '<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>' + s["extra"] + '</p:sld>')
            overrides[f"/ppt/slides/slide{n}.xml"] = CT + "presentationml.slide+xml"
            sr = f'<Relationship Id="rId1" Type="{RT}slideLayout" Target="../slideLayouts/slideLayout{li}.xml"/>'
            for rid, typ, target, ext in s["rels"]:
                t = typ if typ.startswith("http") else RT + typ
                sr += f'<Relationship Id="{rid}" Type="{t}" Target="{target}"' + (' TargetMode="External"' if ext else "") + "/>"
            if s["notes"]:
                sr += f'<Relationship Id="rIdN" Type="{RT}notesSlide" Target="../notesSlides/notesSlide{n}.xml"/>'
                nids = Ids()
                ns = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:notes {NS}>'
                      + grp_wrap(sp(nids, "Slide Image Placeholder 1", None, ph='<p:ph type="sldImg"/>')[0]
                                 + ph_sp(nids, "Notes Placeholder 2", '<p:ph type="body" idx="1"/>', None, text=s["notes"]))
                      + '<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>')
                put(f"ppt/notesSlides/notesSlide{n}.xml", ns); overrides[f"/ppt/notesSlides/notesSlide{n}.xml"] = CT + "presentationml.notesSlide+xml"
                put(f"ppt/notesSlides/_rels/notesSlide{n}.xml.rels", rels_xml(
                    f'<Relationship Id="rId1" Type="{RT}notesMaster" Target="../notesMasters/notesMaster1.xml"/>'
                    f'<Relationship Id="rId2" Type="{RT}slide" Target="../slides/slide{n}.xml"/>'))
            put(f"ppt/slides/_rels/slide{n}.xml.rels", rels_xml(sr))
        for path, (data, ctype) in sorted(self.parts.items()):
            put(path, data)
            if ctype: overrides["/" + path] = ctype
        # presentation
        sld_ids = "".join(f'<p:sldId id="{255 + n}" r:id="rIdS{n}"/>' for n in range(1, len(self.slides) + 1))
        nm_ids = '<p:notesMasterIdLst><p:notesMasterId r:id="rIdNM"/></p:notesMasterIdLst>' if has_notes else ""
        typ = f' type="{self.sldsz_type}"' if self.sldsz_type else ""
        emb = ' embedTrueTypeFonts="1"' if "embeddedFontLst" in self.pres_extra else ""
        pres = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:presentation {NS} saveSubsetFonts="1"{emb}>'
                f'<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdM"/></p:sldMasterIdLst>{nm_ids}'
                f'<p:sldIdLst>{sld_ids}</p:sldIdLst><p:sldSz cx="{W}" cy="{H}"{typ}/><p:notesSz cx="6858000" cy="9144000"/>'
                f'{self.pres_extra}{default_text_style(self.plain_default_style)}</p:presentation>')
        put("ppt/presentation.xml", pres); overrides["/ppt/presentation.xml"] = CT + "presentationml.presentation.main+xml"
        pr = f'<Relationship Id="rIdM" Type="{RT}slideMaster" Target="slideMasters/slideMaster1.xml"/>'
        pr += f'<Relationship Id="rIdT" Type="{RT}theme" Target="theme/theme1.xml"/>'
        pr += f'<Relationship Id="rIdP" Type="{RT}presProps" Target="presProps.xml"/>'
        if has_notes: pr += f'<Relationship Id="rIdNM" Type="{RT}notesMaster" Target="notesMasters/notesMaster1.xml"/>'
        for n in range(1, len(self.slides) + 1):
            pr += f'<Relationship Id="rIdS{n}" Type="{RT}slide" Target="slides/slide{n}.xml"/>'
        for rid, typ, target in self.pres_rels:
            pr += f'<Relationship Id="{rid}" Type="{typ if typ.startswith("http") else RT + typ}" Target="{target}"/>'
        put("ppt/_rels/presentation.xml.rels", rels_xml(pr))
        put("ppt/presProps.xml", f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<p:presentationPr {NS}/>')
        overrides["/ppt/presProps.xml"] = CT + "presentationml.presProps+xml"
        put("_rels/.rels", rels_xml(f'<Relationship Id="rId1" Type="{RT}officeDocument" Target="ppt/presentation.xml"/>'))
        defaults = {"rels": "application/vnd.openxmlformats-package.relationships+xml", "xml": "application/xml"}
        defaults.update(self.defaults)
        ctx = ('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
               + "".join(f'<Default Extension="{e}" ContentType="{t}"/>' for e, t in sorted(defaults.items()))
               + "".join(f'<Override PartName="{p}" ContentType="{t}"/>' for p, t in sorted(overrides.items())) + "</Types>")
        put("[Content_Types].xml", ctx)
        z.close()

def default_text_style(plain):
    if plain:
        return '<p:defaultTextStyle><a:defPPr><a:defRPr lang="en-US"/></a:defPPr></p:defaultTextStyle>'
    lv = "".join(f'<a:lvl{n}pPr marL="{(n - 1) * 457200}" algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
                 f'<a:defRPr sz="1800" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill><a:latin typeface="+mn-lt"/>'
                 f'<a:ea typeface="+mn-ea"/><a:cs typeface="+mn-cs"/></a:defRPr></a:lvl{n}pPr>' for n in range(1, 10))
    return f'<p:defaultTextStyle><a:defPPr><a:defRPr lang="en-US"/></a:defPPr>{lv}</p:defaultTextStyle>'

def rels_xml(inner):
    return ('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            + inner + "</Relationships>")

def png(w, h, kind="quad"):
    """A small picture whose quarters differ (so crops and flips show)."""
    rows = []
    for y in range(h):
        r = bytearray([0])
        for x in range(w):
            q = (x * 2 // w) + 2 * (y * 2 // h)
            r += bytes([(220, 40, 30), (30, 160, 60), (40, 70, 200), (240, 200, 30)][q])
        rows.append(bytes(r))
    raw = zlib.compress(b"".join(rows), 9)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", raw) + chunk(b"IEND", b"")

def png_framed(w, h, alpha=False, frame=(255, 255, 255), border=10):
    """The four-quarter picture inside an opaque frame (white by default), RGB or RGBA (every pixel
    opaque): what 'Set Transparent Color' keys out in deck 32."""
    rows = []
    for y in range(h):
        r = bytearray([0])
        for x in range(w):
            if x < border or y < border or x >= w - border or y >= h - border:
                c = frame
            else:
                c = [(220, 40, 30), (30, 160, 60), (40, 70, 200), (240, 200, 30)][(x * 2 // w) + 2 * (y * 2 // h)]
            r += bytes(c) + (b"\xff" if alpha else b"")
        rows.append(bytes(r))
    raw = zlib.compress(b"".join(rows), 9)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6 if alpha else 2, 0, 0, 0))
            + chunk(b"IDAT", raw) + chunk(b"IEND", b""))

def png_flat(w, h, rgb):
    raw = zlib.compress(b"".join(b"\0" + bytes(rgb) * w for _ in range(h)), 9)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", raw) + chunk(b"IEND", b"")

def svg_flat(rgb):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="80" height="60" viewBox="0 0 80 60">'
            f'<rect width="80" height="60" fill="#{rgb}"/><circle cx="40" cy="30" r="12" fill="#{rgb}"/></svg>').encode()

def wmf_rect(rgb):
    """A placeable Windows Metafile: one filled rectangle (what old Office clip art is made of)."""
    r, g, b = (int(rgb[i:i + 2], 16) for i in (0, 2, 4))
    recs = b""
    def rec(func, words): return struct.pack("<IH", 3 + len(words), func) + b"".join(struct.pack("<h", w) for w in words)
    recs += rec(0x020B, [0, 0])                       # SETWINDOWORG y, x
    recs += rec(0x020C, [600, 800])                   # SETWINDOWEXT y, x
    recs += struct.pack("<IHHBBBBH", 7, 0x02FC, 0, r, g, b, 0, 0)   # CREATEBRUSHINDIRECT: solid, colour, hatch
    recs += rec(0x012D, [0])                          # SELECTOBJECT 0
    recs += rec(0x041B, [600, 800, 0, 0])             # RECTANGLE bottom, right, top, left
    recs += rec(0x0000, [])                           # EOF
    size_words = (18 + len(recs)) // 2
    hdr = struct.pack("<HHHIHIH", 1, 9, 0x0300, size_words, 1, 7, 0)
    pl = struct.pack("<IHhhhhHI", 0x9AC6CDD7, 0, 0, 0, 800, 600, 1440, 0)
    ck = 0
    for i in range(10): ck ^= struct.unpack("<H", pl[2 * i:2 * i + 2])[0]
    return pl + struct.pack("<H", ck) + hdr + recs

def emf_rect(rgb):
    """An Enhanced Metafile: one filled rectangle."""
    r, g, b = (int(rgb[i:i + 2], 16) for i in (0, 2, 4))
    body = struct.pack("<IIIIII", 39, 24, 1, 0, r | g << 8 | b << 16, 0)            # CREATEBRUSHINDIRECT
    body += struct.pack("<III", 37, 12, 1)                                           # SELECTOBJECT
    body += struct.pack("<IIiiii", 43, 24, 0, 0, 800, 600)                           # RECTANGLE
    body += struct.pack("<IIIII", 14, 20, 0, 16, 20)                                 # EOF
    n = 108 + len(body)
    hdr = struct.pack("<II4i4iIIIIHHIIIii ii III ii".replace(" ", ""), 1, 108, 0, 0, 800, 600, 0, 0, 21167, 15875,
                      0x464D4520, 0x10000, n, 5, 2, 0, 0, 0, 0, 800, 600, 211, 159, 0, 0, 0, 211670, 158750)
    return hdr + body

def timing_clicks(effects):
    """p:timing with one click per effect: (spid, presetClass, presetID). Appear (1) sets visibility;
    Fade (10) adds the fade."""
    ctn = [3]
    def nid(): ctn[0] += 1; return ctn[0]
    pars = ""
    for spid, cls, pid in effects:
        vis = "hidden" if cls == "exit" else "visible"
        a, b, c = nid(), nid(), nid()
        if cls == "mediacall":   # a video's "play on click", as PowerPoint writes it
            inner = (f'<p:cmd type="call" cmd="playFrom(0.0)"><p:cBhvr><p:cTn id="{nid()}" dur="2000" fill="hold"/>'
                     f'<p:tgtEl><p:spTgt spid="{spid}"/></p:tgtEl></p:cBhvr></p:cmd>')
        else: inner = (f'<p:set><p:cBhvr><p:cTn id="{nid()}" dur="1" fill="hold"><p:stCondLst><p:cond delay="{499 if cls == "exit" and pid == 10 else 0}"/></p:stCondLst></p:cTn>'
                 f'<p:tgtEl><p:spTgt spid="{spid}"/></p:tgtEl><p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr>'
                 f'<p:to><p:strVal val="{vis}"/></p:to></p:set>')
        if pid == 10 and cls != "mediacall":
            inner += (f'<p:animEffect transition="{"out" if cls == "exit" else "in"}" filter="fade"><p:cBhvr><p:cTn id="{nid()}" dur="500"/>'
                      f'<p:tgtEl><p:spTgt spid="{spid}"/></p:tgtEl></p:cBhvr></p:animEffect>')
        pars += (f'<p:par><p:cTn id="{a}" fill="hold"><p:stCondLst><p:cond delay="indefinite"/></p:stCondLst><p:childTnLst><p:par>'
                 f'<p:cTn id="{b}" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst><p:par>'
                 f'<p:cTn id="{c}" presetID="{pid}" presetClass="{cls}" presetSubtype="0" fill="hold" nodeType="clickEffect">'
                 f'<p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst>{inner}</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par>'
                 f'</p:childTnLst></p:cTn></p:par>')
    return (f'<p:timing><p:tnLst><p:par><p:cTn id="1" dur="indefinite" restart="never" nodeType="tmRoot"><p:childTnLst><p:seq concurrent="1" nextAc="seek">'
            f'<p:cTn id="2" dur="indefinite" nodeType="mainSeq"><p:childTnLst>{pars}</p:childTnLst></p:cTn>'
            f'<p:prevCondLst><p:cond evt="onPrev" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst>'
            f'<p:nextCondLst><p:cond evt="onNext" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq></p:childTnLst></p:cTn></p:par></p:tnLst></p:timing>')

def wav():
    b = io.BytesIO()
    with wave.open(b, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
        w.writeframes(b"".join(struct.pack("<h", int(8000 * ((i // 20) % 2 * 2 - 1))) for i in range(8000)))
    return b.getvalue()

def eot_wrap(ttf, family, style="Regular"):
    """An uncompressed Embedded OpenType (version 0x00020001) around a TrueType file: what PowerPoint stores as .fntdata."""
    def name(t):
        d = t.encode("utf-16-le"); return struct.pack("<H", len(d)) + d
    hdr = bytearray()
    hdr += struct.pack("<IIII", 0, len(ttf), 0x00020001, 0)   # EOTSize (set below), FontDataSize, Version, Flags (no compression, no XOR)
    hdr += bytes(10)                                           # FontPANOSE
    hdr += struct.pack("<BBIHH", 1, 0, 400, 0, 0x504C)         # Charset, Italic, Weight, fsType (installable), MagicNumber
    hdr += bytes(16) + bytes(8)                                # UnicodeRange1-4, CodePageRange1-2
    hdr += struct.pack("<I", 0) + bytes(16)                    # CheckSumAdjustment, Reserved1-4
    for k, t in enumerate((family, style, "Version 1.0", family + " " + style)):
        hdr += struct.pack("<H", 0) + name(t)                  # PaddingN, then the name with its size
    hdr += struct.pack("<H", 0) + name("")                     # Padding5, RootString (none)
    hdr += ttf
    struct.pack_into("<I", hdr, 0, len(hdr))
    return bytes(hdr)

# ---------------------------------------------------------------- the decks

def decks(fontdir):
    out = []
    W, H = 12192000, 6858000

    # 01 theme fonts and colours -----------------------------------------------------------
    d = Deck("01_theme_fonts_colors"); out.append(d); ids = Ids()
    d.plain_default_style = True
    t = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Theme fonts and colours"]))[0]
    boxes = ""
    for k, (key, mods, want) in enumerate([("accent1", "", OFFICE_2013["accent1"]), ("accent2", "", OFFICE_2013["accent2"]),
                                           ("accent6", '<a:lumMod val="75000"/>', lummod(OFFICE_2013["accent6"], .75)),
                                           ("accent5", '<a:lumMod val="40000"/><a:lumOff val="60000"/>', lummod(OFFICE_2013["accent5"], .4, .6)),
                                           ("tx2", "", OFFICE_2013["dk2"])]):
        geo = (cm(1.5 + 6.2 * k), cm(5.5), cm(5.5), cm(3))
        boxes += sp(ids, f"Swatch {key}", geo, fill=scheme(key, mods), txbody=body([""]))[0]
        d.check(1, f"Swatch {key}", "fillcolor", want, "theme colours (schemeClr, lumMod/lumOff)")
    boxes += sp(ids, "Body font text", (cm(1.5), cm(10), cm(20), cm(2)), txBox=True,
                txbody=body([para(run("Minor theme font (+mn-lt)", ' sz="2400"'))], '<a:bodyPr wrap="square"/>'))[0]
    boxes += sp(ids, "Major font text", (cm(1.5), cm(12.5), cm(20), cm(2)), txBox=True,
                txbody=body([para(run("Major theme font (+mj-lt)", ' sz="2400"><a:latin typeface="+mj-lt"/>'))], '<a:bodyPr wrap="square"/>'))[0]
    boxes += sp(ids, "Text in tx2", (cm(1.5), cm(14.8), cm(20), cm(1.6)), txBox=True,
                txbody=body([para(run("Text coloured tx2", ' sz="2000"><a:solidFill><a:schemeClr val="tx2"/></a:solidFill>'))]))[0]
    d.slide("obj", t + boxes)
    d.check(1, "Title 1", "p0.font", "Calibri Light", "theme fonts (major/minor)")
    d.check(1, "Body font text", "p0.font", "Calibri", "theme fonts: text box when the file names no font", note="bare defaultTextStyle (generators)")
    d.check(1, "Major font text", "p0.font", "Calibri Light", "theme fonts (major/minor)")
    d.check(1, "Text in tx2", "p0.color", OFFICE_2013["dk2"], "theme colours (schemeClr, lumMod/lumOff)")
    d.check(1, "Title 1", "p0.size", 44, "master text styles (sizes by level)")

    # 02 placeholders and layout inheritance ------------------------------------------------
    custom = (cm(3), cm(5), cm(20), cm(10))
    d = Deck("02_placeholder_inheritance", layouts=("title", "obj", "twoObj", "secHead"), layout_override={"obj": custom}); out.append(d)
    g = d.g
    ids = Ids()
    s1 = (sp(ids, "Title 1", None, ph='<p:ph type="ctrTitle"/>', txbody=body(["A cover from the title layout"]))[0]
          + sp(ids, "Subtitle 2", None, ph='<p:ph type="subTitle" idx="1"/>', txbody=body(["Its subtitle"]))[0])
    d.slide("title", s1)
    d.check_geo(1, "Title 1", g.ctr_title, "placeholders: position from the layout")
    d.check_geo(1, "Subtitle 2", g.sub_title, "placeholders: position from the layout")
    d.check(1, "Title 1", "p0.size", 60, "placeholders: text style from the layout")
    d.check(1, "Subtitle 2", "p0.size", 24, "placeholders: text style from the layout")
    d.check(1, "Title 1", "valign", "BOTTOM", "placeholders: text style from the layout")
    ids = Ids()
    s2 = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Title from the master's box"]))[0]
          + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(["Box from the layout (moved there)", "Second point"]))[0])
    d.slide("obj", s2)
    d.check_geo(2, "Title 1", g.title, "placeholders: position from the master")
    d.check_geo(2, "Content Placeholder 2", custom, "placeholders: position from the layout")
    d.check(2, "Content Placeholder 2", "p0.size", 28, "master text styles (sizes by level)")
    ids = Ids()
    own = (cm(2), cm(4), cm(14), cm(6))
    s3 = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Two content"]))[0]
          + sp(ids, "Content Placeholder 2", None, ph='<p:ph sz="half" idx="1"/>', txbody=body(["Left box"]))[0]
          + sp(ids, "Content Placeholder 3", own, ph='<p:ph sz="half" idx="2"/>', txbody=body(["Right box moved on the slide"]))[0])
    d.slide("twoObj", s3)
    d.check_geo(3, "Content Placeholder 2", g.left, "placeholders: position from the layout")
    d.check_geo(3, "Content Placeholder 3", own, "placeholders: own position on the slide")
    ids = Ids()
    s4 = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Section"]))[0]
          + sp(ids, "Text Placeholder 2", None, ph='<p:ph type="body" idx="1"/>', txbody=body(["What it is about"]))[0])
    d.slide("secHead", s4)
    d.check(4, "Title 1", "p0.size", 60, "placeholders: text style from the layout")
    d.check(4, "Title 1", "valign", "BOTTOM", "placeholders: text style from the layout")
    d.check(1, None, "new.layout_name", "Title and Content", "new slide after a title slide")
    d.check(1, None, "new.body_type", "OutlinerShape", "new slide after a title slide")
    d.check(1, None, "new.body_box", [round(hmm(v)) for v in custom], "new slide after a title slide", tol=30)
    for n, lay in ((1, "Title Slide"), (2, "Title and Content"), (3, "Two Content"), (4, "Section Header")):
        d.check(n, None, "layout_name", lay, "layouts kept by name")

    # 03 master text styles -----------------------------------------------------------------
    d = Deck("03_master_text_styles"); out.append(d); ids = Ids()
    paras = [para(run(f"Level {n + 1}"), f'<a:pPr lvl="{n}"/>') for n in range(5)]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Body levels from the master"]))[0]
            + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(paras))[0]
            + sp(ids, "Plain text box", (cm(20), cm(14), cm(10), cm(2)), txBox=True, txbody=body(["otherStyle 18 pt"], '<a:bodyPr wrap="square"/>'))[0])
    d.slide("obj", tree)
    for n, s in enumerate((28, 24, 20, 18, 18)):
        d.check(1, "Content Placeholder 2", f"p{n}.size", s, "master text styles (sizes by level)")
        d.check(1, "Content Placeholder 2", f"p{n}.bullet", "•", "bullets/numbering levels")
        d.check(1, "Content Placeholder 2", f"p{n}.lvl", n, "bullets/numbering levels")
        d.check(1, "Content Placeholder 2", f"p{n}.indent_left", hmm(228600 + n * 457200), "bullets/numbering levels", tol=30)
    d.check(1, "Content Placeholder 2", "p0.space_before", round(10 * 2540 / 72, 1), "line spacing (spcPct/spcPts)", tol=5,
            note="10 pt before level 1")
    d.check(1, "Content Placeholder 2", "p0.linespacing", "PROP 90", "line spacing (spcPct/spcPts)")
    d.check(1, "Plain text box", "p0.size", 18, "master text styles (sizes by level)")
    for n, sz in enumerate((28, 24, 20, 18, 18)):   # what a NEW slide's body gets (the app's own "new slide", five levels typed)
        row = "new slide after a content slide: text styles"
        d.check(1, None, f"new.p{n}.size", sz, row)
        d.check(1, None, f"new.p{n}.bullet", "\u2022", row)
        d.check(1, None, f"new.p{n}.bulletrelsize", 100, row)
        d.check(1, None, f"new.p{n}.linespacing", "PROP 90", row)
        d.check(1, None, f"new.p{n}.space_before", round((10 if n == 0 else 5) * 2540 / 72, 1), row, tol=5)
    d.check(1, None, "new.body_box", [round(hmm(v)) for v in d.g.body], "new slide after a content slide: box", tol=30)
    d.check(1, None, "new.layout_name", "Title and Content", "new slide after a content slide: box")

    # 03b the same, with PowerPoint's prompt text in the master's and layouts' boxes ---------------
    d = Deck("03b_master_prompts"); d.prompts = True; out.append(d); ids = Ids()
    paras = [para(run(f"Level {n + 1}"), f'<a:pPr lvl="{n}"/>') for n in range(5)]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Body levels, master with prompt text"]))[0]
            + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(paras))[0])
    d.slide("obj", tree)
    for n, s in enumerate((28, 24, 20, 18, 18)):
        d.check(1, "Content Placeholder 2", f"p{n}.size", s, "master text styles (sizes by level)")
        d.check(1, "Content Placeholder 2", f"p{n}.bullet", "•", "bullets/numbering levels")
    for n, sz in enumerate((28, 24, 20, 18, 18)):
        row = "new slide, master with prompt text (PowerPoint's own): text styles"
        d.check(1, None, f"new.p{n}.size", sz, row)
        d.check(1, None, f"new.p{n}.bullet", "\u2022", row)
        d.check(1, None, f"new.p{n}.bulletrelsize", 100, row)
        d.check(1, None, f"new.p{n}.linespacing", "PROP 90", row)
        d.check(1, None, f"new.p{n}.space_before", round((10 if n == 0 else 5) * 2540 / 72, 1), row, tol=5)

    # 04 bullets and numbering ------------------------------------------------------------
    d = Deck("04_bullets_numbering"); out.append(d); ids = Ids()
    ps = [para(run("Arabic 1."), '<a:pPr marL="457200" indent="-457200"><a:buFont typeface="+mj-lt"/><a:buAutoNum type="arabicPeriod"/></a:pPr>'),
          para(run("Arabic 2."), '<a:pPr marL="457200" indent="-457200"><a:buFont typeface="+mj-lt"/><a:buAutoNum type="arabicPeriod"/></a:pPr>'),
          para(run("Letters from c)"), '<a:pPr marL="914400" lvl="1" indent="-457200"><a:buAutoNum type="alphaLcParenR" startAt="3"/></a:pPr>'),
          para(run("Roman IV."), '<a:pPr marL="457200" indent="-457200"><a:buAutoNum type="romanUcPeriod" startAt="4"/></a:pPr>'),
          para(run("Wingdings square, red, 80 %"), '<a:pPr><a:buClr><a:srgbClr val="C00000"/></a:buClr><a:buSzPct val="80000"/>'
               '<a:buFont typeface="Wingdings" pitchFamily="2" charset="2"/><a:buChar char="&#167;"/></a:pPr>'),
          para(run("Wingdings arrow"), '<a:pPr><a:buFont typeface="Wingdings" pitchFamily="2" charset="2"/><a:buChar char="&#216;"/></a:pPr>'),
          para(run("Wingdings check"), '<a:pPr><a:buFont typeface="Wingdings" pitchFamily="2" charset="2"/><a:buChar char="&#252;"/></a:pPr>'),
          para(run("No bullet"), '<a:pPr marL="0" indent="0"><a:buNone/></a:pPr>'),
          para(run("Dash bullet"), '<a:pPr><a:buFont typeface="Calibri"/><a:buChar char="&#8211;"/></a:pPr>')]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Bullets and numbering"]))[0]
            + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(ps, '<a:bodyPr><a:normAutofit/></a:bodyPr>'))[0])
    d.slide("obj", tree)
    for n, want in ((0, "ARABIC ."), (1, "ARABIC ."), (2, "CHARS_LOWER_LETTER )"), (3, "ROMAN_UPPER ."), (7, "NONE")):
        d.check(1, "Content Placeholder 2", f"p{n}.numbering", want, "bullets/numbering levels")
    d.check(1, "Content Placeholder 2", "p2.start", 3, "bullets/numbering levels")
    d.check(1, "Content Placeholder 2", "p3.start", 4, "bullets/numbering levels")
    d.check(1, "Content Placeholder 2", "p4.bulletcolor", "C00000", "bullets/numbering levels")
    d.check(1, "Content Placeholder 2", "p4.bulletrelsize", 80, "bullets/numbering levels")
    d.check(1, "Content Placeholder 2", "p4.bulletglyph", "square|square in Wingdings", "Wingdings/Symbol bullets drawn")
    d.check(1, "Content Placeholder 2", "p5.bulletglyph", "arrow|arrow in Wingdings", "Wingdings/Symbol bullets drawn")
    d.check(1, "Content Placeholder 2", "p6.bulletglyph", "check|check in Wingdings", "Wingdings/Symbol bullets drawn")
    d.check(1, "Content Placeholder 2", "p8.bullet", "–", "bullets/numbering levels")

    # 05 autofit ------------------------------------------------------------------------------
    d = Deck("05_autofit"); out.append(d); ids = Ids()
    many = [f"Point {n + 1}: a line long enough to need most of the width of this box" for n in range(12)]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Autofit as PowerPoint saved it"]))[0]
            + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>',
                 txbody=body(many, '<a:bodyPr><a:normAutofit fontScale="62500" lnSpcReduction="20000"/></a:bodyPr>'))[0])
    d.slide("obj", tree)
    d.check(1, "Content Placeholder 2", "fit", "AUTOFIT", "autofit: normAutofit fontScale/lnSpcReduction")
    d.check(1, "Content Placeholder 2", "fontscale", 62.5, "autofit: normAutofit fontScale/lnSpcReduction", tol=0.5)
    d.check(1, "Content Placeholder 2", "spacingscale", 80, "autofit: normAutofit fontScale/lnSpcReduction", tol=0.5)
    d.check(1, "Content Placeholder 2", "text_bottom_within", True, "autofit: normAutofit fontScale/lnSpcReduction",
            note="the shrunk text ends inside the box (rendered)")
    ids = Ids()
    grow = (cm(2), cm(4), cm(12), cm(1.5))
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Resize shape to fit text, and no autofit"]))[0]
            + sp(ids, "Grows to fit", grow, txBox=True, txbody=body(["One", "Two", "Three", "Four"], '<a:bodyPr wrap="square" rtlCol="0"><a:spAutoFit/></a:bodyPr>'))[0]
            + sp(ids, "Overflows", (cm(17), cm(4), cm(12), cm(1.5)), txBox=True, fill=solid("DDEBF7"),
                 txbody=body(["One", "Two", "Three", "Four"], '<a:bodyPr wrap="square" rtlCol="0"><a:noAutofit/></a:bodyPr>'))[0])
    d.slide("obj", tree)
    d.check(2, "Grows to fit", "fit_grow", True, "autofit: spAutoFit and noAutofit")
    d.check(2, "Overflows", "h", hmm(cm(1.5)), "autofit: spAutoFit and noAutofit", tol=20)
    d.check(2, "Overflows", "fit", "NONE", "autofit: spAutoFit and noAutofit")

    # 06 insets, anchoring, vertical text, columns ------------------------------------------
    d = Deck("06_insets_anchoring"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Insets and anchoring"]))[0]
    for k, (anc, ctr) in enumerate((("t", 0), ("ctr", 0), ("b", 0), ("ctr", 1))):
        nm = f"Anchor {anc}{' centred' if ctr else ''}"
        tree += sp(ids, nm, (cm(1.5 + 7.8 * k), cm(4.5), cm(7), cm(5)), fill=solid("FCE4D6"),
                   txbody=body(["Anchored"], f'<a:bodyPr wrap="square" lIns="360000" tIns="180000" rIns="72000" bIns="36000" anchor="{anc}"'
                               + (' anchorCtr="1"' if ctr else '') + '><a:noAutofit/></a:bodyPr>'))[0]
        d.check(1, nm, "valign", {"t": "TOP", "ctr": "CENTER", "b": "BOTTOM"}[anc], "text box insets and anchoring")
        d.check(1, nm, "ins_l", 1000, "text box insets and anchoring", tol=2)
        d.check(1, nm, "ins_t", 500, "text box insets and anchoring", tol=2)
        d.check(1, nm, "ins_r", 200, "text box insets and anchoring", tol=2)
        d.check(1, nm, "ins_b", 100, "text box insets and anchoring", tol=2)
        if ctr: d.check(1, nm, "halign", "CENTER", "text box insets and anchoring")
    tree += sp(ids, "Vertical 270", (cm(2), cm(10.5), cm(3), cm(7)), fill=solid("E2EFDA"),
               txbody=body(["Rotated text"], '<a:bodyPr vert="vert270" wrap="square" anchor="ctr"/>'))[0]
    tree += sp(ids, "Vertical 90", (cm(6), cm(10.5), cm(3), cm(7)), fill=solid("E2EFDA"),
               txbody=body(["Rotated text"], '<a:bodyPr vert="vert" wrap="square" anchor="ctr"/>'))[0]
    tree += sp(ids, "Two columns", (cm(11), cm(10.5), cm(18), cm(7)), fill=solid("EDEDED"),
               txbody=body([" ".join(["Columns of text flow from the first into the second."] * 6)],
                           '<a:bodyPr numCol="2" spcCol="360000" wrap="square"/>'))[0]
    tree += sp(ids, "No wrap", (cm(2), cm(17.6), cm(4), cm(1)), txBox=True,
               txbody=body(["This line does not wrap at the box edge"], '<a:bodyPr wrap="none"/>'))[0]
    d.slide("obj", tree)
    d.check(1, "Vertical 270", "writing", "BT_LR", "text box insets and anchoring")
    d.check(1, "Vertical 90", "writing", "TB_RL90", "text box insets and anchoring")
    d.check(1, "Two columns", "columns", 2, "text box insets and anchoring")
    d.check(1, "Two columns", "colspacing", 1000, "text box insets and anchoring", tol=2)
    d.check(1, "No wrap", "wordwrap", False, "text box insets and anchoring")

    # 07 line spacing -----------------------------------------------------------------------
    d = Deck("07_line_spacing"); out.append(d); ids = Ids()
    ps = [para(run("150 % line spacing, a long line that wraps onto a second line in this box"), '<a:pPr><a:lnSpc><a:spcPct val="150000"/></a:lnSpc></a:pPr>'),
          para(run("Exactly 36 pt line spacing, a long line that wraps onto a second line in this box"), '<a:pPr><a:lnSpc><a:spcPts val="3600"/></a:lnSpc></a:pPr>'),
          para(run("12 pt before, 24 pt after"), '<a:pPr><a:spcBef><a:spcPts val="1200"/></a:spcBef><a:spcAft><a:spcPts val="2400"/></a:spcAft></a:pPr>'),
          para(run("Before 50 % of a line"), '<a:pPr><a:spcBef><a:spcPct val="50000"/></a:spcBef></a:pPr>'),
          para(run("80 % (tight)"), '<a:pPr><a:lnSpc><a:spcPct val="80000"/></a:lnSpc></a:pPr>')]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Line spacing"]))[0]
            + sp(ids, "Spacing box", (cm(2), cm(4), cm(16), cm(13)), txBox=True,
                 txbody=body(ps, '<a:bodyPr wrap="square"><a:noAutofit/></a:bodyPr>').replace('dirty="0"', 'sz="2000" dirty="0"'))[0])
    d.slide("obj", tree)
    d.check(1, "Spacing box", "p0.linespacing", "PROP 150", "line spacing (spcPct/spcPts)")
    d.check(1, "Spacing box", "p1.linespacing", "FIX 1270", "line spacing (spcPct/spcPts)", note="36 pt = 12.7 mm")
    d.check(1, "Spacing box", "p2.space_before", round(12 * 2540 / 72, 1), "line spacing (spcPct/spcPts)", tol=3)
    d.check(1, "Spacing box", "p2.space_after", round(24 * 2540 / 72, 1), "line spacing (spcPct/spcPts)", tol=3)
    d.check(1, "Spacing box", "p4.linespacing", "PROP 80", "line spacing (spcPct/spcPts)")

    # 08 tables ---------------------------------------------------------------------------
    d = Deck("08_tables"); out.append(d); ids = Ids()
    STYLE = "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}"   # Medium Style 2 - Accent 1, PowerPoint's default
    d.add_part("ppt/tableStyles.xml", table_styles(STYLE), CT + "presentationml.tableStyles+xml")
    d.pres_rels.append(("rIdTS", "tableStyles", "tableStyles.xml"))
    def cell(t, extra="", tcpr="<a:tcPr/>"):
        return f'<a:tc{extra}><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="1800" dirty="0"/><a:t>{t}</a:t></a:r></a:p></a:txBody>{tcpr}</a:tc>'
    cols = [cm(6), cm(4), cm(4), cm(6)]
    rows = [["Region", "Q1", "Q2", "Note"], ["North", "12", "15", "up"], ["South", "9", "8", "down"], ["East", "14", "14", "flat"]]
    grid = "".join(f'<a:gridCol w="{c}"/>' for c in cols)
    trs = "".join(f'<a:tr h="{cm(1.2)}">' + "".join(cell(c) for c in r) + "</a:tr>" for r in rows)
    i = ids()
    tbl = (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{i}" name="Banded table"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/>'
           f'</p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x="{cm(2)}" y="{cm(4)}"/><a:ext cx="{sum(cols)}" cy="{cm(4.8)}"/></p:xfrm>'
           f'<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr firstRow="1" bandRow="1">'
           f'<a:tableStyleId>{STYLE}</a:tableStyleId></a:tblPr><a:tblGrid>{grid}</a:tblGrid>{trs}</a:tbl></a:graphicData></a:graphic></p:graphicFrame>')
    i2 = ids()
    m = [cell("Merged across two", ' gridSpan="2"'), cell("", ' hMerge="1"'), cell("Tall", ' rowSpan="2"',
         '<a:tcPr anchor="ctr"><a:solidFill><a:srgbClr val="FFC000"/></a:solidFill></a:tcPr>')]
    m2 = [cell("Red cell", "", '<a:tcPr marL="180000"><a:lnL w="38100"><a:solidFill><a:srgbClr val="000000"/></a:solidFill></a:lnL>'
               '<a:solidFill><a:srgbClr val="FF0000"/></a:solidFill></a:tcPr>'), cell("plain"), cell("", ' vMerge="1"')]
    tbl2 = (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{i2}" name="Merged table"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/>'
            f'</p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x="{cm(2)}" y="{cm(11)}"/><a:ext cx="{cm(15)}" cy="{cm(3)}"/></p:xfrm>'
            f'<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr/>'
            f'<a:tblGrid><a:gridCol w="{cm(5)}"/><a:gridCol w="{cm(5)}"/><a:gridCol w="{cm(5)}"/></a:tblGrid>'
            f'<a:tr h="{cm(1.5)}">{"".join(m)}</a:tr><a:tr h="{cm(1.5)}">{"".join(m2)}</a:tr></a:tbl></a:graphicData></a:graphic></p:graphicFrame>')
    d.slide("titleOnly" if "titleOnly" in d.layouts else "obj", sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Tables"]))[0] + tbl + tbl2)
    d.check(1, "Banded table", "table.cols", [hmm(c) for c in cols], "tables: banded style, sizes", tol=20)
    d.check(1, "Banded table", "table.rowh", [hmm(cm(1.2))] * 4, "tables: banded style, sizes", tol=20)
    d.check(1, "Banded table", "cell(0,0).fill", "4472C4", "tables: banded style, sizes", note="header row = accent1")
    d.check(1, "Banded table", "cell(0,0).color", "FFFFFF", "tables: banded style, sizes")
    d.check(1, "Banded table", "cell(1,0).fill", lummod_tint("4472C4", 40000), "tables: banded style, sizes", note="band1 = accent1 tint 40%")
    d.check(1, "Banded table", "cell(2,0).fill", lummod_tint("4472C4", 20000), "tables: banded style, sizes", note="band2 = accent1 tint 20%")
    d.check(1, "Merged table", "cell(0,0).span", [1, 2], "tables: merged cells, cell fills")
    d.check(1, "Merged table", "cell(0,2).span", [2, 1], "tables: merged cells, cell fills")
    d.check(1, "Merged table", "cell(0,2).fill", "FFC000", "tables: merged cells, cell fills")
    d.check(1, "Merged table", "cell(1,0).fill", "FF0000", "tables: merged cells, cell fills")
    d.check(1, "Merged table", "cell(1,0).ins_l", 500, "tables: merged cells, cell fills", tol=2)

    # 09 groups, rotation, flips ------------------------------------------------------------
    d = Deck("09_groups_rotation_flips"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Groups, rotation, flips"]))[0]
    for nm, geo, prst in (("Rotated 30", (cm(2), cm(5), cm(6), cm(3), 30), "rightArrow"),
                          ("Flipped H", (cm(10), cm(5), cm(6), cm(3), 0, True), "rightArrow"),
                          ("Flipped V", (cm(18), cm(5), cm(6), cm(3), 0, False, True), "triangle"),
                          ("Rot 120 flipH", (cm(26), cm(5), cm(5), cm(3), 120, True), "rtTriangle")):
        tree += sp(ids, nm, geo, sppr_extra=f'<a:prstGeom prst="{prst}"><a:avLst/></a:prstGeom>', fill=solid("5B9BD5"))[0]
        d.check_geo(1, nm, geo, "grouped/rotated/flipped shapes")
        d.check(1, nm, "rot", geo[4] if len(geo) > 4 else 0, "grouped/rotated/flipped shapes", tol=0.2)
        if len(geo) > 5: d.check(1, nm, "mirror_x", bool(geo[5]), "grouped/rotated/flipped shapes")
        if len(geo) > 6: d.check(1, nm, "mirror_y", bool(geo[6]), "grouped/rotated/flipped shapes")
    # a group scaled 2x: children laid out in chOff/chExt space
    gi = ids()
    c1, _ = sp(ids, "Group child A", (0, 0, cm(2), cm(2)), fill=solid("ED7D31"))
    c2, _ = sp(ids, "Group child B", (cm(3), cm(1), cm(2), cm(1), 45), fill=solid("70AD47"))
    grp = (f'<p:grpSp><p:nvGrpSpPr><p:cNvPr id="{gi}" name="Scaled group"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr>'
           f'<a:xfrm><a:off x="{cm(3)}" y="{cm(10)}"/><a:ext cx="{cm(10)}" cy="{cm(4)}"/><a:chOff x="0" y="0"/><a:chExt cx="{cm(5)}" cy="{cm(2)}"/></a:xfrm>'
           f'</p:grpSpPr>{c1}{c2}</p:grpSp>')
    gi2 = ids()
    c3, _ = sp(ids, "Rotated group child", (cm(17), cm(10), cm(4), cm(2)), fill=solid("A5A5A5"))
    c4, _ = sp(ids, "Rotated group child 2", (cm(22), cm(11), cm(3), cm(3)), sppr_extra='<a:prstGeom prst="ellipse"><a:avLst/></a:prstGeom>', fill=solid("FFC000"))
    grp2 = (f'<p:grpSp><p:nvGrpSpPr><p:cNvPr id="{gi2}" name="Rotated group"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr>'
            f'<a:xfrm rot="{20 * 60000}"><a:off x="{cm(17)}" y="{cm(10)}"/><a:ext cx="{cm(8)}" cy="{cm(4)}"/><a:chOff x="{cm(17)}" y="{cm(10)}"/>'
            f'<a:chExt cx="{cm(8)}" cy="{cm(4)}"/></a:xfrm></p:grpSpPr>{c3}{c4}</p:grpSp>')
    tree += grp + grp2
    d.slide("obj", tree)
    d.check_geo(1, "Group child A", (cm(3), cm(10), cm(4), cm(4)), "grouped/rotated/flipped shapes")
    d.check_geo(1, "Group child B", (cm(9), cm(12), cm(4), cm(2)), "grouped/rotated/flipped shapes")
    d.check(1, "Group child B", "rot", 45, "grouped/rotated/flipped shapes", tol=0.2)
    d.check(1, "Scaled group", "children", 2, "grouped/rotated/flipped shapes")
    # rotated group: child centre rotates about the group's centre (21, 12) by 20 degrees clockwise
    import math
    gcx, gcy = cm(21), cm(12)
    for nm, (x, y, w, h) in (("Rotated group child", (cm(17), cm(10), cm(4), cm(2))), ("Rotated group child 2", (cm(22), cm(11), cm(3), cm(3)))):
        cx, cy = x + w / 2 - gcx, y + h / 2 - gcy
        a = math.radians(20)
        rx, ry = gcx + cx * math.cos(a) - cy * math.sin(a), gcy + cx * math.sin(a) + cy * math.cos(a)
        d.check(1, nm, "cx", hmm(rx), "grouped/rotated/flipped shapes", tol=50)
        d.check(1, nm, "cy", hmm(ry), "grouped/rotated/flipped shapes", tol=50)
        d.check(1, nm, "rot", 20, "grouped/rotated/flipped shapes", tol=0.2)

    # 10 custom geometry, adjust values, connectors -----------------------------------------
    d = Deck("10_custom_geometry"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Custom geometry"]))[0]
    cust = ('<a:custGeom><a:avLst/><a:gdLst/><a:ahLst/><a:cxnLst/><a:rect l="0" t="0" r="r" b="b"/><a:pathLst><a:path w="100" h="100">'
            '<a:moveTo><a:pt x="0" y="100"/></a:moveTo><a:lnTo><a:pt x="50" y="0"/></a:lnTo><a:cubicBezTo><a:pt x="70" y="40"/><a:pt x="90" y="40"/>'
            '<a:pt x="100" y="100"/></a:cubicBezTo><a:close/></a:path></a:pathLst></a:custGeom>')
    tree += sp(ids, "Freeform", (cm(2), cm(5), cm(7), cm(6)), sppr_extra=cust, fill=solid("A9D18E"), line='<a:ln w="25400"><a:solidFill><a:srgbClr val="385723"/></a:solidFill></a:ln>')[0]
    tree += sp(ids, "Round rect adj", (cm(11), cm(5), cm(7), cm(4)), sppr_extra='<a:prstGeom prst="roundRect"><a:avLst><a:gd name="adj" fmla="val 40000"/></a:avLst></a:prstGeom>', fill=solid("F4B183"))[0]
    tree += sp(ids, "Arrow adj", (cm(20), cm(5), cm(9), cm(4)), sppr_extra='<a:prstGeom prst="rightArrow"><a:avLst><a:gd name="adj1" fmla="val 25000"/><a:gd name="adj2" fmla="val 75000"/></a:avLst></a:prstGeom>', fill=solid("9DC3E6"))[0]
    tree += sp(ids, "Callout", (cm(2), cm(13), cm(7), cm(3)), sppr_extra='<a:prstGeom prst="wedgeRoundRectCallout"><a:avLst><a:gd name="adj1" fmla="val -30000"/><a:gd name="adj2" fmla="val 90000"/><a:gd name="adj3" fmla="val 16667"/></a:avLst></a:prstGeom>', fill=solid("FFE699"), txbody=body(["Callout"]))[0]
    ci = ids()
    tree += (f'<p:cxnSp><p:nvCxnSpPr><p:cNvPr id="{ci}" name="Elbow connector"/><p:cNvCxnSpPr/><p:nvPr/></p:nvCxnSpPr><p:spPr>{xfrm(cm(12), cm(12), cm(10), cm(4))}'
             f'<a:prstGeom prst="bentConnector3"><a:avLst/></a:prstGeom><a:ln w="28575"><a:solidFill><a:srgbClr val="C00000"/></a:solidFill>'
             f'<a:tailEnd type="triangle"/></a:ln></p:spPr></p:cxnSp>')
    d.slide("obj", tree)
    d.check_geo(1, "Freeform", (cm(2), cm(5), cm(7), cm(6)), "custom geometry, adjust values, connectors")
    d.check(1, "Round rect adj", "adjust", [40000], "custom geometry, adjust values, connectors")
    d.check(1, "Arrow adj", "adjust", [25000, 75000], "custom geometry, adjust values, connectors")
    d.check_geo(1, "Elbow connector", (cm(12), cm(12), cm(10), cm(4)), "custom geometry, adjust values, connectors", tol=80)

    # 11 fills --------------------------------------------------------------------------
    d = Deck("11_fills"); out.append(d); ids = Ids()
    d.add_part("ppt/media/image1.png", png(64, 48), None); d.defaults["png"] = "image/png"
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Fills"]))[0]
    fills = [("Linear gradient", '<a:gradFill rotWithShape="1"><a:gsLst><a:gs pos="0"><a:srgbClr val="FF0000"/></a:gs><a:gs pos="100000"><a:srgbClr val="0000FF"/></a:gs></a:gsLst><a:lin ang="0" scaled="0"/></a:gradFill>', "GRADIENT"),
             ("Three-stop 45", '<a:gradFill><a:gsLst><a:gs pos="0"><a:srgbClr val="FFFF00"/></a:gs><a:gs pos="50000"><a:srgbClr val="00B050"/></a:gs><a:gs pos="100000"><a:srgbClr val="002060"/></a:gs></a:gsLst><a:lin ang="2700000" scaled="1"/></a:gradFill>', "GRADIENT"),
             ("Radial gradient", '<a:gradFill><a:gsLst><a:gs pos="0"><a:srgbClr val="FFFFFF"/></a:gs><a:gs pos="100000"><a:schemeClr val="accent2"/></a:gs></a:gsLst><a:path path="circle"><a:fillToRect l="50000" t="50000" r="50000" b="50000"/></a:path></a:gradFill>', "GRADIENT"),
             ("Pattern", '<a:pattFill prst="dkDnDiag"><a:fgClr><a:srgbClr val="7030A0"/></a:fgClr><a:bgClr><a:srgbClr val="FFFFFF"/></a:bgClr></a:pattFill>', "HATCH|BITMAP"),
             ("Picture stretched", '<a:blipFill><a:blip r:embed="rIdImg"/><a:stretch><a:fillRect/></a:stretch></a:blipFill>', "BITMAP"),
             ("Picture tiled", '<a:blipFill dpi="0" rotWithShape="1"><a:blip r:embed="rIdImg"/><a:srcRect/><a:tile tx="0" ty="0" sx="50000" sy="50000" flip="none" algn="tl"/></a:blipFill>', "BITMAP"),
             ("Half transparent", '<a:solidFill><a:srgbClr val="00B0F0"><a:alpha val="50000"/></a:srgbClr></a:solidFill>', "SOLID"),
             ("No fill, dashed line", '<a:noFill/>', "NONE")]
    for k, (nm, f, kind) in enumerate(fills):
        geo = (cm(1.5 + (k % 4) * 7.8), cm(4.5 + (k // 4) * 6.5), cm(7), cm(5.5))
        ln = '<a:ln w="38100"><a:solidFill><a:srgbClr val="000000"/></a:solidFill><a:prstDash val="dash"/></a:ln>' if "dashed" in nm else ""
        tree += sp(ids, nm, geo, fill=f, line=ln)[0]
        d.check(1, nm, "fillstyle", kind, "fills: gradient, pattern, picture, transparency")
    d.slide("obj", tree, rels=[("rIdImg", "image", "../media/image1.png", False)])
    d.check(1, "Linear gradient", "gradient", "FF0000>0000FF @90", "fills: gradient, pattern, picture, transparency",
            note="PowerPoint ang 0 = left to right = engine angle 90")
    d.check(1, "Half transparent", "transparence", 50, "fills: gradient, pattern, picture, transparency")
    d.check(1, "No fill, dashed line", "linestyle", "DASH", "fills: gradient, pattern, picture, transparency")
    d.check(1, "Picture tiled", "bitmapmode", "REPEAT", "fills: gradient, pattern, picture, transparency")
    d.check(1, "Picture stretched", "bitmapmode", "STRETCH", "fills: gradient, pattern, picture, transparency")

    # 12 effects ------------------------------------------------------------------------
    d = Deck("12_effects"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Shadows, glow, soft edges"]))[0]
    effs = [("Outer shadow", '<a:effectLst><a:outerShdw blurRad="127000" dist="152400" dir="2700000" algn="tl" rotWithShape="0"><a:srgbClr val="000000"><a:alpha val="60000"/></a:srgbClr></a:outerShdw></a:effectLst>'),
            ("Inner shadow", '<a:effectLst><a:innerShdw blurRad="63500" dist="50800" dir="13500000"><a:prstClr val="black"><a:alpha val="50000"/></a:prstClr></a:innerShdw></a:effectLst>'),
            ("Glow", '<a:effectLst><a:glow rad="228600"><a:schemeClr val="accent4"><a:satMod val="175000"/><a:alpha val="40000"/></a:schemeClr></a:glow></a:effectLst>'),
            ("Soft edges", '<a:effectLst><a:softEdge rad="254000"/></a:effectLst>'),
            ("Reflection", '<a:effectLst><a:reflection blurRad="6350" stA="50000" endA="300" endPos="55000" dir="5400000" sy="-100000" algn="bl" rotWithShape="0"/></a:effectLst>'),
            ("Theme effect (effectRef 2)", "")]
    for k, (nm, e) in enumerate(effs):
        geo = (cm(2 + (k % 3) * 10), cm(5 + (k // 3) * 6.5), cm(7), cm(4.5))
        xml, _ = sp(ids, nm, geo, sppr_extra='<a:prstGeom prst="rect"><a:avLst/></a:prstGeom>', fill=solid("4472C4"), line=e and "" or None, style=(k == 5))
        if e: xml = xml.replace("</p:spPr>", e + "</p:spPr>")
        if k == 5: xml = xml.replace('<a:effectRef idx="0">', '<a:effectRef idx="3">')
        tree += xml
    d.slide("obj", tree)
    d.check(1, "Outer shadow", "shadow", True, "effects: shadow, glow, soft edges")
    d.check(1, "Outer shadow", "shadow_dist", [hmm(152400 * 0.7071), hmm(152400 * 0.7071)], "effects: shadow, glow, soft edges", tol=10)
    d.check(1, "Outer shadow", "shadow_blur", hmm(127000), "effects: shadow, glow, soft edges", tol=10)
    d.check(1, "Outer shadow", "shadow_transp", 40, "effects: shadow, glow, soft edges", tol=1)
    d.check(1, "Glow", "glow_radius", hmm(228600), "effects: shadow, glow, soft edges", tol=10)
    d.check(1, "Soft edges", "softedge_radius", hmm(254000), "effects: shadow, glow, soft edges", tol=10)
    d.check(1, "Theme effect (effectRef 2)", "shadow", True, "effects: shadow, glow, soft edges", note="effectRef idx=3 -> theme's third effect (outer shadow)")
    d.check(1, "Inner shadow", "xml_kept:innerShdw", True, "effects: inner shadow, reflection (kept on save)")
    d.check(1, "Reflection", "xml_kept:reflection", True, "effects: inner shadow, reflection (kept on save)")

    # 13 charts -------------------------------------------------------------------------
    d = Deck("13_charts"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Charts"]))[0]
    rels = []
    for k, (nm, kind) in enumerate((("Bar chart", "bar"), ("Line chart", "line"), ("Pie chart", "pie"))):
        d.add_part(f"ppt/charts/chart{k + 1}.xml", chart_xml(kind), CT + "drawingml.chart+xml")
        i = ids()
        tree += (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{i}" name="{nm}"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>'
                 f'<p:xfrm><a:off x="{cm(1 + 10.8 * k)}" y="{cm(4.5)}"/><a:ext cx="{cm(10)}" cy="{cm(8)}"/></p:xfrm><a:graphic>'
                 f'<a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart"><c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" r:id="rIdC{k + 1}"/>'
                 f'</a:graphicData></a:graphic></p:graphicFrame>')
        rels.append((f"rIdC{k + 1}", "chart", f"../charts/chart{k + 1}.xml", False))
        d.check(1, nm, "chart", {"bar": "BarDiagram 2", "line": "LineDiagram 2", "pie": "PieDiagram 1"}[kind], "charts (type, series)")
        d.check_geo(1, nm, (cm(1 + 10.8 * k), cm(4.5), cm(10), cm(8)), "charts (type, series)", tol=20)
    d.slide("obj", tree, rels=rels)

    # 14 SmartArt (with the drawing PowerPoint saves beside it) ------------------------------
    d = Deck("14_smartart"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["SmartArt"]))[0]
    i = ids()
    tree += (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{i}" name="Diagram 3"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>'
             f'<p:xfrm><a:off x="{cm(3)}" y="{cm(5)}"/><a:ext cx="{cm(24)}" cy="{cm(8)}"/></p:xfrm><a:graphic>'
             f'<a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/diagram"><dgm:relIds xmlns:dgm="http://schemas.openxmlformats.org/drawingml/2006/diagram" '
             f'r:dm="rIdD1" r:lo="rIdD2" r:qs="rIdD3" r:cs="rIdD4"/></a:graphicData></a:graphic></p:graphicFrame>')
    for path, data, ct in smartart_parts():
        d.add_part(path, data, ct)
    d.slide("obj", tree, rels=[("rIdD1", "diagramData", "../diagrams/data1.xml", False), ("rIdD2", "diagramLayout", "../diagrams/layout1.xml", False),
                               ("rIdD3", "diagramQuickStyle", "../diagrams/quickStyle1.xml", False), ("rIdD4", "diagramColors", "../diagrams/colors1.xml", False),
                               ("rIdD5", "http://schemas.microsoft.com/office/2007/relationships/diagramDrawing", "../diagrams/drawing1.xml", False)])
    d.check(1, "Diagram 3", "texts", ["Plan", "Build", "Ship"], "SmartArt (drawn from its saved drawing)")
    d.check_geo(1, "Diagram 3", (cm(3), cm(5), cm(24), cm(8)), "SmartArt (drawn from its saved drawing)", tol=60)

    # 15 embedded fonts -------------------------------------------------------------------
    d = Deck("15_embedded_font"); out.append(d); ids = Ids()
    ttf_path = os.path.join(fontdir, "Karla-Regular.ttf")
    have = os.path.exists(ttf_path)
    if have:
        ttf = open(ttf_path, "rb").read()
        # PowerPoint names the embedded face; "Embedded Karla Test" exists nowhere else, so only the embedded copy can draw it
        d.add_part("ppt/fonts/font1.fntdata", eot_wrap(rename_font(ttf, "Eutest Embedded"), "Eutest Embedded"), "application/x-fontdata")
        d.pres_extra = '<p:embeddedFontLst><p:embeddedFont><p:font typeface="Eutest Embedded" pitchFamily="2" charset="0"/><p:regular r:id="rIdF1"/></p:embeddedFont></p:embeddedFontLst>'
        d.pres_rels.append(("rIdF1", "font", "fonts/font1.fntdata"))
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Embedded font"]))[0]
            + sp(ids, "Embedded text", (cm(2), cm(5), cm(28), cm(3)), txBox=True,
                 txbody=body([para(run("Drawn with the font carried in the file", ' sz="3600"><a:latin typeface="Eutest Embedded"/>'))]))[0])
    d.slide("obj", tree)
    d.check(1, "Embedded text", "pdf_font:Eutest", True, "embedded fonts", note="the PDF uses the embedded face")

    # 16 slide sizes ----------------------------------------------------------------------
    for nm, (w, h, typ) in (("16a_size_4x3", (9144000, 6858000, "screen4x3")), ("16b_size_google_16x9", (9144000, 5143500, None)),
                            ("16c_size_keynote_1920", (24384000, 13716000, None)), ("16d_size_a4", (10692000, 7560000, "A4"))):
        d = Deck(nm, W=w, H=h, sldsz_type=typ); out.append(d); ids = Ids()
        sz_scale = w / 12192000
        box = (int(w * 0.1), int(h * 0.4), int(w * 0.8), int(h * 0.2))
        tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Slide size"]))[0]
                + sp(ids, "Centre box", box, fill=solid("FFC000"), txbody=body([para(run("Middle", f' sz="{int(2800 * sz_scale)}"'))]))[0])
        d.slide("obj", tree)
        d.check(1, None, "page", [hmm(w), hmm(h)], "slide size (16:9, 4:3, custom)", tol=2)
        d.check_geo(1, "Centre box", box, "slide size (16:9, 4:3, custom)")
        d.check(1, "Centre box", "p0.size", round(28 * sz_scale, 2), "slide size (16:9, 4:3, custom)", tol=0.15)
        d.check_geo(1, "Title 1", d.g.title, "slide size (16:9, 4:3, custom)")

    # 17 footers and fields ---------------------------------------------------------------
    d = Deck("17_footers_fields"); out.append(d)
    for n in range(2):
        ids = Ids()
        tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body([f"Footer, date, slide number ({n + 1})"]))[0]
                + sp(ids, "Footer Placeholder 3", None, ph='<p:ph type="ftr" sz="quarter" idx="11"/>', txbody=body(["Company confidential"]))[0]
                + sp(ids, "Slide Number Placeholder 4", None, ph='<p:ph type="sldNum" sz="quarter" idx="12"/>',
                     txbody=body(['<a:p><a:fld id="{B5C8D3A1-0000-4000-8000-00000000000A}" type="slidenum"><a:rPr lang="en-US"/><a:t>' + str(n + 1) + '</a:t></a:fld></a:p>']))[0]
                + sp(ids, "Date Placeholder 5", None, ph='<p:ph type="dt" sz="half" idx="10"/>',
                     txbody=body(['<a:p><a:r><a:rPr lang="en-US"/><a:t>23 November 2026</a:t></a:r></a:p>']))[0]
                + sp(ids, "Number in text", (cm(2), cm(8), cm(12), cm(2)), txBox=True,
                     txbody=body(['<a:p><a:r><a:rPr lang="en-US" sz="2400"/><a:t>Slide </a:t></a:r><a:fld id="{B5C8D3A1-0000-4000-8000-00000000000B}" type="slidenum">'
                                  '<a:rPr lang="en-US" sz="2400"/><a:t>' + str(n + 1) + '</a:t></a:fld></a:p>']))[0])
        d.slide("obj", tree)
        d.check(n + 1, None, "footer_visible", True, "footers, slide numbers, date fields")
        d.check(n + 1, None, "footer_text", "Company confidential", "footers, slide numbers, date fields")
        d.check(n + 1, None, "number_visible", True, "footers, slide numbers, date fields")
        d.check(n + 1, None, "date_visible", True, "footers, slide numbers, date fields")
        d.check(n + 1, None, "pdf_text:Slide " + str(n + 1), True, "footers, slide numbers, date fields", note="slide-number field in a text box")
    d.check(1, None, "pdf_text:Company confidential", True, "footers, slide numbers, date fields")

    # 17b slide numbers whose field has no cached text (WPS writes them so): layer item 15 -----
    d = Deck("17b_slidenum_no_cache"); out.append(d)
    for n in range(2):
        ids = Ids()
        d.slide("obj", sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["A number without its text"]))[0]
                + sp(ids, "Slide Number Placeholder 4", (cm(24), cm(17), cm(7), cm(1)), ph='<p:ph type="sldNum" sz="quarter" idx="12"/>',
                     txbody=body(['<a:p><a:pPr algn="r"/><a:fld id="{B5C8D3A1-0000-4000-8000-00000000000C}" type="slidenum">'
                                  '<a:rPr lang="en-CA" sz="1200"><a:solidFill><a:srgbClr val="404040"/></a:solidFill></a:rPr></a:fld></a:p>']))[0])
        d.check(n + 1, None, "pdf_text:" + str(n + 1), True, "slide number field with no cached text")

    # 18 notes ---------------------------------------------------------------------------
    d = Deck("18_notes"); out.append(d); ids = Ids()
    d.slide("obj", sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["A slide with speaker notes"]))[0],
            notes="Say this out loud: the notes survive.")
    d.check(1, None, "notes", "Say this out loud: the notes survive.", "speaker notes")

    # 19 transitions and animations -------------------------------------------------------
    d = Deck("19_transitions_animations"); out.append(d)
    trans = [("fade", '<p:transition spd="med"><p:fade/></p:transition>', "fade"),
             ("push", '<mc:AlternateContent><mc:Choice Requires="p14"><p:transition spd="slow" p14:dur="1250"><p:push dir="u"/></p:transition></mc:Choice>'
                      '<mc:Fallback><p:transition spd="slow"><p:push dir="u"/></p:transition></mc:Fallback></mc:AlternateContent>', "push"),
             ("vortex", '<mc:AlternateContent><mc:Choice Requires="p14"><p:transition spd="slow" p14:dur="3000"><p14:vortex dir="r"/></p:transition></mc:Choice>'
                        '<mc:Fallback><p:transition spd="slow"><p:fade/></p:transition></mc:Fallback></mc:AlternateContent>', "vortex"),
             ("morph", '<mc:AlternateContent xmlns:p159="http://schemas.microsoft.com/office/powerpoint/2015/09/main"><mc:Choice Requires="p159">'
                       '<p:transition spd="slow" p14:dur="2000"><p159:morph option="byObject"/></p:transition></mc:Choice>'
                       '<mc:Fallback><p:transition spd="slow"><p:fade/></p:transition></mc:Fallback></mc:AlternateContent>', "morph")]
    for n, (nm, tx, key) in enumerate(trans, 1):
        ids = Ids()
        t1, _ = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body([f"Transition: {nm}"]))
        t2, sid = sp(ids, "Animated box", (cm(8), cm(7), cm(10), cm(5)), fill=solid("ED7D31"), txbody=body(["Fades in on click"]))
        d.slide("obj", t1 + t2, extra=tx + (timing_fade(sid) if n == 1 else ""))
        d.check(n, None, "xml_kept:transition:" + key, True, "transitions" if key in ("fade", "push") else "transitions (PowerPoint 2010+ / Morph)")
        if key in ("fade", "push"): d.check(n, None, "transition", key, "transitions")
    d.check(1, None, "animations", 1, "animations (entrance on click)")
    d.check(1, None, "xml_kept:animEffect", True, "animations (entrance on click)")

    # 20 hyperlinks -----------------------------------------------------------------------
    d = Deck("20_hyperlinks"); out.append(d); ids = Ids()
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Hyperlinks"]))[0]
            + sp(ids, "Link text", (cm(2), cm(5), cm(20), cm(2)), txBox=True,
                 txbody=body(['<a:p><a:r><a:rPr lang="en-US" sz="2400"/><a:t>Read </a:t></a:r><a:r><a:rPr lang="en-US" sz="2400">'
                              '<a:hlinkClick r:id="rIdL1"/></a:rPr><a:t>the example page</a:t></a:r></a:p>',
                              '<a:p><a:r><a:rPr lang="en-US" sz="2400"><a:hlinkClick r:id="rIdL2"/></a:rPr><a:t>mail us</a:t></a:r></a:p>']))[0])
    btn, _ = sp(ids, "Jump button", (cm(2), cm(10), cm(6), cm(2)), fill=solid("70AD47"), txbody=body(["Go to slide 2"]))
    btn = btn.replace('<p:cNvPr id="', '<p:cNvPr id="', 1).replace('name="Jump button"/>', 'name="Jump button"><a:hlinkClick r:id="rIdL3" action="ppaction://hlinksldjump"/></p:cNvPr>')
    d.slide("obj", tree + btn, rels=[("rIdL1", "hyperlink", "https://example.com/page", True), ("rIdL2", "hyperlink", "mailto:someone@example.com", True),
                                     ("rIdL3", "slide", "slide2.xml", False)])
    d.slide("obj", sp(Ids(), "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Slide 2"]))[0])
    d.check(1, "Link text", "urls", ["https://example.com/page", "mailto:someone@example.com"], "hyperlinks")
    d.check(1, "Jump button", "onclick", "slide2", "hyperlinks")
    d.check(1, "Link text", "p0.r1color", OFFICE_2013["hlink"], "hyperlinks", note="link text takes the theme's hlink colour")

    # 21 cropped images -------------------------------------------------------------------
    d = Deck("21_cropped_images"); out.append(d); ids = Ids()
    d.add_part("ppt/media/image1.png", png(200, 100), None); d.defaults["png"] = "image/png"
    def pic(name, geo, crop="", extra=""):
        i = ids()
        return (f'<p:pic><p:nvPicPr><p:cNvPr id="{i}" name="{name}" descr="Four colour quarters"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>'
                f'<p:blipFill><a:blip r:embed="rIdImg"/>{crop}<a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>{xfrm(*geo)}'
                f'<a:prstGeom prst="rect"><a:avLst/></a:prstGeom>{extra}</p:spPr></p:pic>')
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Pictures: crop, rotation, shape"]))[0]
    tree += pic("Uncropped", (cm(1), cm(5), cm(8), cm(4)))
    tree += pic("Cropped left quarter", (cm(10), cm(5), cm(6), cm(4)), '<a:srcRect l="25000"/>')
    tree += pic("Cropped all sides", (cm(17), cm(5), cm(4), cm(2)), '<a:srcRect l="25000" t="25000" r="25000" b="25000"/>')
    tree += pic("Rotated picture", (cm(23), cm(5), cm(8), cm(4), 15))
    tree += pic("Picture in ellipse", (cm(2), cm(11), cm(8), cm(5))).replace('prst="rect"', 'prst="ellipse"')
    tree += pic("Picture with border", (cm(12), cm(11), cm(8), cm(4)), extra='<a:ln w="76200"><a:solidFill><a:srgbClr val="7F7F7F"/></a:solidFill></a:ln>')
    d.slide("obj", tree, rels=[("rIdImg", "image", "../media/image1.png", False)])
    d.check(1, "Cropped left quarter", "crop_frac", [0.25, 0, 0, 0], "cropped images", tol=0.01)
    d.check(1, "Cropped all sides", "crop_frac", [0.25, 0.25, 0.25, 0.25], "cropped images", tol=0.01)
    d.check(1, "Rotated picture", "rot", 15, "cropped images", tol=0.2)
    d.check_geo(1, "Cropped all sides", (cm(17), cm(5), cm(4), cm(2)), "cropped images")
    d.check(1, "Picture in ellipse", "xml_kept:ellipse", True, "cropped images", note="picture in a shape keeps the shape on save")

    # 22 media ----------------------------------------------------------------------------
    d = Deck("22_media"); out.append(d); ids = Ids()
    d.add_part("ppt/media/media1.wav", wav(), None); d.defaults["wav"] = "audio/wav"
    d.add_part("ppt/media/image1.png", png(32, 32), None); d.defaults["png"] = "image/png"
    i = ids()
    media = (f'<p:pic><p:nvPicPr><p:cNvPr id="{i}" name="Sound clip"><a:hlinkClick r:id="" action="ppaction://media"/></p:cNvPr>'
             f'<p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr><a:audioFile r:link="rIdA1"/><p:extLst><p:ext uri="{{DAA4B4D4-6D71-4841-9C94-3DE7FCFB9230}}">'
             f'<p14:media r:embed="rIdA2"/></p:ext></p:extLst></p:nvPr></p:nvPicPr><p:blipFill><a:blip r:embed="rIdImg"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>'
             f'<p:spPr>{xfrm(cm(10), cm(7), cm(3), cm(3))}<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>')
    d.slide("obj", sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Media: an embedded sound"]))[0] + media,
            rels=[("rIdA1", "audio", "../media/media1.wav", False), ("rIdA2", "http://schemas.microsoft.com/office/2007/relationships/media", "../media/media1.wav", False),
                  ("rIdImg", "image", "../media/image1.png", False)])
    d.check(1, "Sound clip", "media", True, "media (embedded sound)")
    d.check(1, None, "xml_kept:media_part", True, "media (embedded sound)")

    # 23 text formatting ------------------------------------------------------------------
    d = Deck("23_text_formatting"); out.append(d); ids = Ids()
    runs = [("Bold", ' b="1"', "bold", True), ("Italic", ' i="1"', "italic", True), ("Underline", ' u="sng"', "underline", True),
            ("Strike", ' strike="sngStrike"', "strike", True), ("Superscript", ' baseline="30000"', "escapement", 30),
            ("Spaced 5pt", ' spc="500"', "kerning", round(5 * 2540 / 72)), ("ALL CAPS", ' cap="all"', "caps", True),
            ("Small caps", ' cap="small"', "caps_small", True), ("Red Georgia 32", ' sz="3200"><a:solidFill><a:srgbClr val="C00000"/></a:solidFill><a:latin typeface="Georgia"/>', "color", "C00000"),
            ("Highlighted", '><a:highlight><a:srgbClr val="FFFF00"/></a:highlight>', "highlight", "FFFF00")]
    ps = [para(run(t, r)) for t, r, _, _ in runs]
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Character formatting"]))[0]
            + sp(ids, "Formatted", (cm(2), cm(4), cm(28), cm(14)), txBox=True, txbody=body(ps, '<a:bodyPr wrap="square"/>'))[0])
    d.slide("obj", tree)
    for n, (t, r, prop, want) in enumerate(runs):
        d.check(1, "Formatted", f"p{n}.{prop}", want, "character formatting", tol=(3 if prop == "kerning" else None))
    d.check(1, "Formatted", "p8.font", "Georgia", "character formatting")
    d.check(1, "Formatted", "p8.size", 32, "character formatting")

    # 24 Google Slides style ------------------------------------------------------------
    d = Deck("24_google_slides_style", W=9144000, H=5143500, major="Arial", minor="Arial"); out.append(d); ids = Ids()
    gtitle = (311700, 445025, 8520600, 572700)
    gbody = (311700, 1152475, 8520600, 3416400)
    ps = [para(run(t, ' sz="1800"'), f'<a:pPr marL="457200" lvl="0" indent="-342900" algn="l" rtl="0"><a:spcBef><a:spcPts val="0"/></a:spcBef>'
                                      f'<a:spcAft><a:spcPts val="0"/></a:spcAft><a:buSzPts val="1800"/><a:buChar char="&#9679;"/></a:pPr>') for t in ("First point", "Second point")]
    ps.append(para(run("Nested", ' sz="1800"'), '<a:pPr marL="914400" lvl="1" indent="-342900"><a:buSzPts val="1800"/><a:buChar char="&#9675;"/></a:pPr>'))
    tree = (sp(ids, "Google Shape;55;p13", gtitle, ph='<p:ph type="title"/>', txbody=body([para(run("Exported from Google Slides", ' sz="2800"'))],
                '<a:bodyPr spcFirstLastPara="1" wrap="square" lIns="91425" tIns="91425" rIns="91425" bIns="91425" anchor="t" anchorCtr="0"><a:noAutofit/></a:bodyPr>'))[0]
            + sp(ids, "Google Shape;56;p13", gbody, ph='<p:ph type="body" idx="1"/>', txbody=body(ps,
                '<a:bodyPr spcFirstLastPara="1" wrap="square" lIns="91425" tIns="91425" rIns="91425" bIns="91425" anchor="t" anchorCtr="0"><a:noAutofit/></a:bodyPr>'))[0])
    d.slide("obj", tree)
    d.check_geo(1, "Google Shape;55;p13", gtitle, "Google Slides export")
    d.check_geo(1, "Google Shape;56;p13", gbody, "Google Slides export")
    d.check(1, "Google Shape;56;p13", "p0.size", 18, "Google Slides export")
    d.check(1, "Google Shape;56;p13", "p0.bullet", "●", "Google Slides export")
    d.check(1, "Google Shape;56;p13", "p2.bullet", "○", "Google Slides export")
    d.check(1, "Google Shape;56;p13", "p0.indent_left", hmm(457200), "Google Slides export", tol=30)
    d.check(1, "Google Shape;56;p13", "ins_t", hmm(91425), "Google Slides export", tol=3)

    # 25 Keynote style ------------------------------------------------------------------
    d = Deck("25_keynote_style", W=24384000, H=13716000, major="Helvetica Neue", minor="Helvetica Neue"); out.append(d); ids = Ids()
    kt = (1270000, 762000, 21844000, 3302000)
    tree = (sp(ids, "Title 1", kt, ph='<p:ph type="title"/>', txbody=body([para(run("Exported from Keynote", ' sz="8000"><a:latin typeface="Helvetica Neue"/>'))],
                '<a:bodyPr lIns="50800" tIns="50800" rIns="50800" bIns="50800" anchor="ctr"><a:normAutofit/></a:bodyPr>'))[0]
            + sp(ids, "Keynote shape", (3048000, 5080000, 6096000, 6096000), sppr_extra='<a:custGeom><a:avLst/><a:gdLst/><a:ahLst/><a:cxnLst/>'
                 '<a:rect l="0" t="0" r="r" b="b"/><a:pathLst><a:path w="21600" h="21600"><a:moveTo><a:pt x="10800" y="0"/></a:moveTo><a:lnTo><a:pt x="21600" y="21600"/></a:lnTo>'
                 '<a:lnTo><a:pt x="0" y="21600"/></a:lnTo><a:close/></a:path></a:pathLst></a:custGeom>', fill=solid("3366FF"))[0]
            + sp(ids, "Keynote text", (11176000, 5080000, 11176000, 6096000), txBox=True,
                 txbody=body([para(run("Body in Helvetica Neue, 48 pt", ' sz="4800"><a:latin typeface="Helvetica Neue"/>'))],
                             '<a:bodyPr wrap="square" lIns="50800" tIns="50800" rIns="50800" bIns="50800"><a:spAutoFit/></a:bodyPr>'))[0])
    d.slide("obj", tree)
    d.check(1, None, "page", [hmm(24384000), hmm(13716000)], "Keynote export", tol=2)
    d.check_geo(1, "Title 1", kt, "Keynote export")
    d.check(1, "Title 1", "p0.size", 80, "Keynote export")
    d.check_geo(1, "Keynote shape", (3048000, 5080000, 6096000, 6096000), "Keynote export")
    d.check(1, "Keynote text", "p0.size", 48, "Keynote export")

    # 26 Office 2023 theme (Aptos) --------------------------------------------------------
    d = Deck("26_office2023_aptos", colors=OFFICE_2023, major="Aptos Display", minor="Aptos"); out.append(d); ids = Ids()
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Office 2023 theme: Aptos"]))[0]
            + sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(["Aptos body text, as new decks in Office have it since 2023",
                                                                                         "A second point, long enough to wrap onto another line in this box"]))[0]
            + sp(ids, "Accent box", (cm(24), cm(13), cm(6), cm(3)), fill=scheme("accent1"))[0]
            + sp(ids, "Plain text box", (cm(2), cm(14), cm(18), cm(2)), txBox=True, txbody=body(["A text box with no font named"], '<a:bodyPr wrap="square"/>'))[0])
    d.slide("obj", tree)
    d.check(1, "Plain text box", "p0.font", "Aptos", "theme fonts (major/minor)", note="defaultTextStyle +mn-lt")
    d.check(1, "Title 1", "p0.font", "Aptos Display", "theme fonts (major/minor)")
    d.check(1, "Content Placeholder 2", "p0.font", "Aptos", "theme fonts (major/minor)")
    d.check(1, "Accent box", "fillcolor", OFFICE_2023["accent1"], "theme colours (schemeClr, lumMod/lumOff)")
    d.check(1, None, "pdf_font_for:Aptos", "Selawik|Aptos", "fonts: Office fonts drawn by a metric twin")

    # 27 Office fonts ---------------------------------------------------------------------
    d = Deck("27_office_fonts"); out.append(d); ids = Ids()
    fonts = OFFICE_FONTS
    tree = ""
    for k, (fname, _twin, _) in enumerate(fonts):
        nm = "Font " + fname
        geo = (cm(0.6 + (k % 3) * 11.2), cm(0.6 + (k // 3) * 2.05), cm(10.8), cm(1.9))
        tree += sp(ids, nm, geo, txBox=True, txbody=body([para(run(f"{fname}: The quick brown fox jumps over the lazy dog", f' sz="1400"><a:latin typeface="{fname}"/>'))],
                                                         '<a:bodyPr wrap="square" lIns="0" tIns="0" rIns="0" bIns="0"><a:noAutofit/></a:bodyPr>'))[0]
        d.check(1, nm, "p0.font", fname, "fonts: the name is kept")
    d.slide("blank", tree) if "blank" in d.layouts else None
    if not d.slides:
        d.layouts.append("blank"); d.slide("blank", tree)
    for fname, twin, kind in fonts:
        d.check(1, None, "pdf_font_for:" + fname, twin, "fonts: Office fonts drawn by a metric twin" if kind == "metric" else "fonts: Office fonts without a metric twin")

    # 28 Wingdings and Symbol text ---------------------------------------------------------
    d = Deck("28_symbol_fonts"); out.append(d); ids = Ids()
    tree = (sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Symbol fonts"]))[0]
            + sp(ids, "Wingdings text", (cm(2), cm(5), cm(20), cm(2.5)), txBox=True,
                 txbody=body([para(run("üûØ§J", ' sz="4000"><a:sym typeface="Wingdings" pitchFamily="2" charset="2"/><a:latin typeface="Wingdings" pitchFamily="2" charset="2"/>'))]))[0]
            + sp(ids, "Symbol text", (cm(2), cm(9), cm(20), cm(2.5)), txBox=True,
                 txbody=body([para(run("abgdp³¥", ' sz="4000"><a:latin typeface="Symbol" pitchFamily="18" charset="2"/><a:sym typeface="Symbol" pitchFamily="18" charset="2"/>'))]))[0])
    d.slide("obj", tree)
    d.check(1, None, "pdf_font_of:abgdp", "OpenSymbol|Symbol", "Wingdings/Symbol text drawn", note="Symbol letters drawn as Greek through OpenSymbol (seen)")
    d.check(1, None, "pdf_font_of:\u00fc\u00fb\u00d8", "OpenSymbol|Wingdings", "Wingdings/Symbol text drawn", note="Wingdings codes drawn as symbols, not as the letters u-umlaut, u-circumflex, O-slash")

    # 29 layout types round trip ---------------------------------------------------------
    d = Deck("29_layout_types", layouts=("title", "obj", "secHead", "twoObj", "titleOnly", "blank", "picTx", "vertTx")); out.append(d)
    for n, lay in enumerate(d.layouts, 1):
        ids = Ids()
        tree = ""
        if lay != "blank":
            tree += sp(ids, "Title 1", None, ph='<p:ph type="ctrTitle"/>' if lay == "title" else '<p:ph type="title"/>', txbody=body([LAYOUTS[lay][0]]))[0]
        if lay in ("obj", "twoObj"):
            tree += sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>' if lay == "obj" else '<p:ph sz="half" idx="1"/>', txbody=body(["Content"]))[0]
        if lay == "picTx":
            tree += sp(ids, "Text Placeholder 3", None, ph='<p:ph type="body" sz="half" idx="2"/>', txbody=body(["Caption"]))[0]
        d.slide(lay, tree)
        d.check(n, None, "layout_name", LAYOUTS[lay][0], "layouts kept by name")
    d.check(1, None, "xml:layout_count", 8, "layouts kept by name", note="every layout of the master survives a save")

    # 30 backgrounds ------------------------------------------------------------------------
    d = Deck("30_backgrounds", master_bg='<p:bg><p:bgPr><a:gradFill><a:gsLst><a:gs pos="0"><a:srgbClr val="DEEBF7"/></a:gs><a:gs pos="100000"><a:srgbClr val="9DC3E6"/></a:gs>'
                                       '</a:gsLst><a:lin ang="5400000"/></a:gradFill><a:effectLst/></p:bgPr></p:bg>'); out.append(d)
    d.add_part("ppt/media/image1.png", png(64, 36), None); d.defaults["png"] = "image/png"
    d.slide("obj", sp(Ids(), "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Master gradient background"]))[0])
    d.slide("obj", sp(Ids(), "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Slide solid background"]))[0],
            bg='<p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFF2CC"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>')
    d.slide("obj", sp(Ids(), "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Slide picture background"]))[0],
            bg='<p:bg><p:bgPr><a:blipFill><a:blip r:embed="rIdImg"/><a:stretch><a:fillRect/></a:stretch></a:blipFill><a:effectLst/></p:bgPr></p:bg>',
            rels=[("rIdImg", "image", "../media/image1.png", False)])
    d.slide("obj", sp(Ids(), "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Theme background (bgRef 1002, accent2)"]))[0],
            bg='<p:bg><p:bgRef idx="1002"><a:schemeClr val="accent2"/></p:bgRef></p:bg>')
    d.check(1, None, "pixel:10,50", "DEEBF7~9DC3E6", "backgrounds (master, slide, picture, theme)", note="top of the master gradient")
    d.check(2, None, "pixel:50,50", "FFF2CC", "backgrounds (master, slide, picture, theme)")
    d.check(3, None, "pixel:10,10", "DC281E", "backgrounds (master, slide, picture, theme)", note="picture's red quarter top left")
    d.check(4, None, "pixel:50,50", lummod_tint(OFFICE_2013["accent2"], 95000), "backgrounds (master, slide, picture, theme)", tol=40,
            note="bgFillStyle 2: accent2 tint 95% satMod 170% (approx.)")

    # 31 lines and arrows -------------------------------------------------------------------
    d = Deck("31_lines_arrows"); out.append(d); ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Lines and arrows"]))[0]
    lines = [("Line 6pt round dot", '<a:ln w="76200" cap="rnd"><a:solidFill><a:srgbClr val="2F5597"/></a:solidFill><a:prstDash val="sysDot"/></a:ln>', "DASH"),
             ("Line arrows both", '<a:ln w="38100"><a:solidFill><a:srgbClr val="C00000"/></a:solidFill><a:headEnd type="oval"/><a:tailEnd type="triangle" w="lg" len="lg"/></a:ln>', "SOLID"),
             ("Line double", '<a:ln w="57150" cmpd="dbl"><a:solidFill><a:srgbClr val="000000"/></a:solidFill></a:ln>', "SOLID"),
             ("Line long dash dot", '<a:ln w="28575"><a:solidFill><a:srgbClr val="548235"/></a:solidFill><a:prstDash val="lgDashDot"/></a:ln>', "DASH")]
    for k, (nm, ln, style) in enumerate(lines):
        i = ids()
        tree += (f'<p:cxnSp><p:nvCxnSpPr><p:cNvPr id="{i}" name="{nm}"/><p:cNvCxnSpPr/><p:nvPr/></p:nvCxnSpPr><p:spPr>{xfrm(cm(3), cm(5 + 3 * k), cm(20), 0)}'
                 f'<a:prstGeom prst="line"><a:avLst/></a:prstGeom>{ln}</p:spPr></p:cxnSp>')
        d.check(1, nm, "linestyle", style, "lines: dashes, arrows, widths")
    d.slide("obj", tree)
    d.check(1, "Line 6pt round dot", "linewidth", hmm(76200), "lines: dashes, arrows, widths", tol=2)
    d.check(1, "Line arrows both", "arrows", [True, True], "lines: dashes, arrows, widths")
    d.check(1, "Line double", "xml_kept:cmpd=dbl", True, "lines: dashes, arrows, widths")

    # 32 pictures and media as a slideshow plays them -----------------------------------------
    # Jim 2026-11-23: "videos didnt work when i went slideshow and some images werent shown in
    # animations and on screen". What his deck had: animated pictures with 'Set Transparent Color'
    # on RGBA PNGs, pictures in groups, cropped, placeholder pictures, and videos PowerPoint embedded
    # with an a:videoFile link to "NULL". slideshow.py measures this deck's slideshow layers too.
    d = Deck("32_pictures_media"); out.append(d)
    WC, HC = 33.867, 19.05
    def at(x, y): return f"pixel:{100 * x / WC:.2f},{100 * y / HC:.2f}"
    MED = "http://schemas.microsoft.com/office/2007/relationships/media"
    for nm, data in (("rgb", png_framed(80, 60)), ("rgba", png_framed(80, 60, alpha=True)),
                     ("rgba_black", png_framed(80, 60, alpha=True, frame=(0, 0, 0))), ("half", png(40, 60)),
                     ("svg_fallback", png_flat(80, 60, (128, 128, 128))), ("poster", png(64, 36))):
        d.add_part(f"ppt/media/{nm}.png", data, None)
    d.add_part("ppt/media/green.svg", svg_flat("33A02C"), None)
    d.add_part("ppt/media/red.wmf", wmf_rect("C00000"), None)
    d.add_part("ppt/media/blue.emf", emf_rect("1F4E79"), None)
    d.add_part("ppt/media/clip1.mp4", b"\0\0\0\x18ftypmp42\0\0\0\0mp42isom" + bytes(64), None)
    d.add_part("ppt/media/clip2.mp4", b"\0\0\0\x18ftypmp42\0\0\0\0mp42isom" + bytes(96), None)
    d.add_part("ppt/media/logo.png", png(48, 24), None)
    d.defaults.update({"png": "image/png", "svg": "image/svg+xml", "wmf": "image/x-wmf", "emf": "image/x-emf", "mp4": "video/mp4"})
    d.sidecars["32_linked_picture.png"] = png(80, 60)
    d.master_rels.append(("rIdLogo", "image", "../media/logo.png"))
    d.master_override = lambda mt: mt + (
        f'<p:pic><p:nvPicPr><p:cNvPr id="90" name="Master logo"/><p:cNvPicPr/><p:nvPr userDrawn="1"/></p:nvPicPr>'
        f'<p:blipFill><a:blip r:embed="rIdLogo"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>'
        f'<p:spPr>{xfrm(cm(30), cm(17.3), cm(3), cm(1.5))}<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>')
    RED, GREEN, BLUE, YELLOW, BACK = "DC281E", "1EA03C", "2846C8", "F0C81E", "203864"
    def pic(ids, name, geo, rid, blip_extra="", crop="", ph="", link=False):
        i = ids()
        ref = f'r:link="{rid}"' if link else f'r:embed="{rid}"'
        return (f'<p:pic><p:nvPicPr><p:cNvPr id="{i}" name="{name}"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr>{ph}</p:nvPr></p:nvPicPr>'
                f'<p:blipFill><a:blip {ref}>{blip_extra}</a:blip>{crop}<a:stretch><a:fillRect/></a:stretch></p:blipFill>'
                f'<p:spPr>{xfrm(*geo)}<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>'), i
    def key(rgb): return (f'<a:clrChange><a:clrFrom><a:srgbClr val="{rgb}"/></a:clrFrom>'
                          f'<a:clrTo><a:srgbClr val="{rgb}"><a:alpha val="0"/></a:srgbClr></a:clrTo></a:clrChange>')
    # slide 1: animated pictures on a dark backdrop (a keyed frame shows the backdrop)
    ids = Ids(); fx = []
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Pictures that animate"]))[0]
    tree += sp(ids, "Backdrop", (cm(0.5), cm(4.5), cm(32.8), cm(14)), fill=solid(BACK))[0]
    rows = [("Pic RGB appear", "rIdRgb", "", "entr", 1, 1, 5), ("Pic RGBA appear", "rIdRgba", "", "entr", 1, 9, 5),
            ("Pic RGBA white keyed", "rIdRgba", key("FFFFFF"), "entr", 1, 17, 5), ("Pic RGB white keyed", "rIdRgb", key("FFFFFF"), "entr", 1, 25, 5),
            ("Pic RGBA black keyed", "rIdRgbaB", key("000000"), "entr", 1, 1, 12), ("Pic exit", "rIdRgb", "", "exit", 1, 25, 12)]
    for nm, rid, extra, cls, pid, x, y in rows:
        xml, i = pic(ids, nm, (cm(x), cm(y), cm(7), cm(5)), rid, extra); tree += xml; fx.append((i, cls, pid))
        d.check(1, None, at(x + 7 * 0.3, y + 5 * 0.3), RED, "pictures: animated, keyed, grouped, cropped (drawn)", tol=16, note=nm)
        keyed = "keyed" in nm
        d.check(1, None, at(x + 7 * 0.05, y + 5 * 0.5), BACK if keyed else ("000000" if "black" in nm else "FFFFFF"),
                "pictures: 'Set Transparent Color' (clrChange)", tol=16, note=nm + (": frame keyed out" if keyed else ": frame kept"))
    g1, _ = pic(ids, "Group pic A", (cm(9), cm(12), cm(3.4), cm(5)), "rIdHalf")
    g2, _ = pic(ids, "Group pic B", (cm(12.6), cm(12), cm(3.4), cm(5)), "rIdHalf")
    gi = ids()
    tree += (f'<p:grpSp><p:nvGrpSpPr><p:cNvPr id="{gi}" name="Group of pictures"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr>'
             f'{xfrm(cm(9), cm(12), cm(7), cm(5))[:-len("</a:xfrm>")]}<a:chOff x="{cm(9)}" y="{cm(12)}"/><a:chExt cx="{cm(7)}" cy="{cm(5)}"/></a:xfrm>'
             f'</p:grpSpPr>{g1}{g2}</p:grpSp>')
    fx.append((gi, "entr", 1))
    d.check(1, None, at(9 + 3.4 * 0.25, 12 + 5 * 0.25), RED, "pictures: animated, keyed, grouped, cropped (drawn)", tol=16, note="group of pictures")
    xml, i = pic(ids, "Pic cropped fade", (cm(17), cm(12), cm(7), cm(5)), "rIdRgb", crop='<a:srcRect l="50000"/>'); tree += xml; fx.append((i, "entr", 10))
    d.check(1, None, at(17 + 7 * 0.5, 12 + 5 * 0.3), GREEN, "pictures: animated, keyed, grouped, cropped (drawn)", tol=16, note="cropped to its right half")
    d.slide("obj", tree, extra=timing_clicks(fx),
            rels=[("rIdRgb", "image", "../media/rgb.png", False), ("rIdRgba", "image", "../media/rgba.png", False),
                  ("rIdRgbaB", "image", "../media/rgba_black.png", False), ("rIdHalf", "image", "../media/half.png", False)])
    d.check(1, None, "animations", len(fx), "pictures: animated, keyed, grouped, cropped (drawn)")
    # slide 2: pictures by kind, in a placeholder, linked, and the master's own picture
    ids = Ids()
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Pictures by kind"]))[0]
    svgext = ('<a:extLst><a:ext uri="{96DAC541-7B7A-43D3-8B79-37D633B846F1}"><asvg:svgBlip '
              'xmlns:asvg="http://schemas.microsoft.com/office/drawing/2016/SVG/main" r:embed="rIdSvg"/></a:ext></a:extLst>')
    kinds = [("SVG picture", "rIdSvgPng", svgext, False, 1, 5, "33A02C", "SVG drawn (not its PNG stand-in)"),
             ("WMF picture", "rIdWmf", "", False, 9, 5, "C00000", "WMF"), ("EMF picture", "rIdEmf", "", False, 17, 5, "1F4E79", "EMF"),
             ("Linked picture", "rIdLinked", "", True, 25, 5, RED, "linked picture beside the deck")]
    for nm, rid, extra, link, x, y, want, note in kinds:
        tree += pic(ids, nm, (cm(x), cm(y), cm(7), cm(5)), rid, extra, link=link)[0]
        d.check(2, None, at(x + 7 * 0.3, y + 5 * 0.3), want, "pictures: SVG, WMF, EMF, linked, placeholder, master", tol=16, note=note)
    tree += pic(ids, "Picture placeholder", (cm(1), cm(11.5), cm(7), cm(5)), "rIdRgb", ph='<p:ph idx="1"/>')[0]
    d.check(2, None, at(1 + 7 * 0.3, 11.5 + 5 * 0.3), RED, "pictures: SVG, WMF, EMF, linked, placeholder, master", tol=16, note="picture as placeholder content")
    d.check(2, None, at(30 + 3 * 0.25, 17.3 + 1.5 * 0.25), RED, "pictures: SVG, WMF, EMF, linked, placeholder, master", tol=16, note="the master's picture")
    d.slide("obj", tree, rels=[("rIdSvgPng", "image", "../media/svg_fallback.png", False), ("rIdSvg", "image", "../media/green.svg", False),
                               ("rIdWmf", "image", "../media/red.wmf", False), ("rIdEmf", "image", "../media/blue.emf", False),
                               ("rIdLinked", "image", "32_linked_picture.png", True), ("rIdRgb", "image", "../media/rgb.png", False)])
    # slide 3: videos with posters, as PowerPoint writes them (both embedded)
    ids = Ids(); fx = []
    tree = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Videos"]))[0]
    for nm, vlink, mrid, x in (("Video embedded", "rIdV1", "rIdM1", 2), ("Video with a NULL link", "rIdVnull", "rIdM2", 18)):
        i = ids(); fx.append((i, "mediacall", 1))
        tree += (f'<p:pic><p:nvPicPr><p:cNvPr id="{i}" name="{nm}"><a:hlinkClick r:id="" action="ppaction://media"/></p:cNvPr>'
                 f'<p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr><a:videoFile r:link="{vlink}"/><p:extLst>'
                 f'<p:ext uri="{{DAA4B4D4-6D71-4841-9C94-3DE7FCFB9230}}"><p14:media r:embed="{mrid}"/></p:ext></p:extLst></p:nvPr></p:nvPicPr>'
                 f'<p:blipFill><a:blip r:embed="rIdPoster"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>'
                 f'<p:spPr>{xfrm(cm(x), cm(5), cm(14), cm(7.875))}<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>')
        d.check(3, nm, "media_kind", "embedded", "media: videos embedded as PowerPoint writes them")
        d.check(3, None, at(x + 14 * 0.25, 5 + 7.875 * 0.25), RED, "media: the video's poster frame drawn", tol=16, note=nm)
    d.check(3, None, "xml_kept:media_part:mp4", True, "media: videos embedded as PowerPoint writes them", note="the videos survive a save")
    d.check(3, None, "xml_kept:playFrom", True, "media: a video's 'play on click' kept", note="slideshow.py: does the slideshow see it")
    d.slide("obj", tree, extra=timing_clicks(fx), rels=[("rIdV1", "video", "../media/clip1.mp4", False), ("rIdM1", MED, "../media/clip1.mp4", False),
                               ("rIdVnull", "video", "NULL", True), ("rIdM2", MED, "../media/clip2.mp4", False),
                               ("rIdPoster", "image", "../media/poster.png", False)])
    return out

OFFICE_FONTS = [  # Office font, what should draw it when it is missing ("a|b" = any of), metric twin or not
    ("Calibri", "Carlito", "metric"), ("Calibri Light", "Carlito", "metric"), ("Cambria", "Caladea", "metric"),
    ("Arial", "Liberation Sans", "metric"), ("Times New Roman", "Liberation Serif", "metric"), ("Courier New", "Liberation Mono", "metric"),
    ("Arial Narrow", "Liberation Sans Narrow", "metric"), ("Georgia", "Gelasio", "metric"), ("Segoe UI", "Selawik", "metric"),
    ("Helvetica", "Liberation Sans", "metric"), ("Century Gothic", "TeX Gyre Adventor|URW Gothic", "metric"),
    ("Book Antiqua", "TeX Gyre Pagella|P052", "metric"), ("Palatino Linotype", "TeX Gyre Pagella|P052", "metric"),
    ("Bookman Old Style", "TeX Gyre Bonum|URW Bookman", "metric"), ("Century Schoolbook", "TeX Gyre Schola|C059", "metric"),
    ("Aptos", "Selawik", "near"), ("Aptos Narrow", "Liberation Sans Narrow", "near"), ("Verdana", "DejaVu Sans", "near"),
    ("Tahoma", "DejaVu Sans", "near"), ("Consolas", "Liberation Mono", "near"), ("Trebuchet MS", "Selawik|Liberation Sans", "near"),
    ("Garamond", "Gelasio|Liberation Serif", "near"), ("Franklin Gothic Book", "Liberation Sans", "near"), ("Helvetica Neue", "Liberation Sans", "near"),
]

def lummod_tint(rgb, tint):
    """drawingml tint (val in 1/1000 %): towards white in linear RGB, as the engine and Office do."""
    def lin(c): c /= 255; return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
    def gam(c): c = c * 12.92 if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055; return max(0, min(255, int(round(c * 255))))
    t = tint / 100000
    return "".join("%02X" % gam(lin(int(rgb[i:i + 2], 16)) * t + (1 - t)) for i in (0, 2, 4))

def table_styles(sid):
    def tc(color_xml, txt="dk1", bold=False):
        return (f'<a:tcTxStyle{" b=\"on\"" if bold else ""}><a:fontRef idx="minor"><a:prstClr val="black"/></a:fontRef><a:schemeClr val="{txt}"/></a:tcTxStyle>'
                f'<a:tcStyle><a:tcBdr/><a:fill>{color_xml}</a:fill></a:tcStyle>')
    border = ('<a:tcBdr><a:left><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:left>'
              '<a:right><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:right>'
              '<a:top><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:top>'
              '<a:bottom><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:bottom>'
              '<a:insideH><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:insideH>'
              '<a:insideV><a:ln w="12700" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:insideV></a:tcBdr>')
    whole = (f'<a:wholeTbl><a:tcTxStyle><a:fontRef idx="minor"><a:prstClr val="black"/></a:fontRef><a:schemeClr val="dk1"/></a:tcTxStyle>'
             f'<a:tcStyle>{border}<a:fill><a:solidFill><a:schemeClr val="accent1"><a:tint val="20000"/></a:schemeClr></a:solidFill></a:fill></a:tcStyle></a:wholeTbl>')
    band = '<a:band1H><a:tcStyle><a:tcBdr/><a:fill><a:solidFill><a:schemeClr val="accent1"><a:tint val="40000"/></a:schemeClr></a:solidFill></a:fill></a:tcStyle></a:band1H>'
    first = ('<a:firstRow><a:tcTxStyle b="on"><a:fontRef idx="minor"><a:prstClr val="black"/></a:fontRef><a:schemeClr val="lt1"/></a:tcTxStyle>'
             '<a:tcStyle><a:tcBdr><a:bottom><a:ln w="38100" cmpd="sng"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></a:bottom></a:tcBdr>'
             '<a:fill><a:solidFill><a:schemeClr val="accent1"/></a:solidFill></a:fill></a:tcStyle></a:firstRow>')
    return (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<a:tblStyleLst xmlns:a="{A}" def="{sid}">'
            f'<a:tblStyle styleId="{sid}" styleName="Medium Style 2 - Accent 1">{whole}{band}{first}</a:tblStyle></a:tblStyleLst>')

def chart_xml(kind):
    C = "http://schemas.openxmlformats.org/drawingml/2006/chart"
    cats = ["North", "South", "East"]
    def ser(i, name, vals, color):
        cat = "".join(f'<c:pt idx="{k}"><c:v>{c}</c:v></c:pt>' for k, c in enumerate(cats))
        val = "".join(f'<c:pt idx="{k}"><c:v>{v}</c:v></c:pt>' for k, v in enumerate(vals))
        sppr = f'<c:spPr><a:solidFill><a:srgbClr val="{color}"/></a:solidFill></c:spPr>' if kind != "line" else \
               f'<c:spPr><a:ln w="28575"><a:solidFill><a:srgbClr val="{color}"/></a:solidFill></a:ln></c:spPr><c:marker><c:symbol val="none"/></c:marker>'
        return (f'<c:ser><c:idx val="{i}"/><c:order val="{i}"/><c:tx><c:strRef><c:f>Sheet1!${chr(66 + i)}$1</c:f><c:strCache><c:ptCount val="1"/><c:pt idx="0"><c:v>{name}</c:v></c:pt></c:strCache></c:strRef></c:tx>'
                f'{sppr}<c:cat><c:strRef><c:f>Sheet1!$A$2:$A$4</c:f><c:strCache><c:ptCount val="3"/>{cat}</c:strCache></c:strRef></c:cat>'
                f'<c:val><c:numRef><c:f>Sheet1!${chr(66 + i)}$2:${chr(66 + i)}$4</c:f><c:numCache><c:formatCode>General</c:formatCode><c:ptCount val="3"/>{val}</c:numCache></c:numRef></c:val>'
                + ('<c:smooth val="0"/>' if kind == "line" else "") + '</c:ser>')
    series = ser(0, "2025", [4.3, 2.5, 3.5], "4472C4") + ("" if kind == "pie" else ser(1, "2026", [2.4, 4.4, 1.8], "ED7D31"))
    axes = ('<c:catAx><c:axId val="111"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="b"/><c:numFmt formatCode="General" sourceLinked="1"/>'
            '<c:majorTickMark val="none"/><c:minorTickMark val="none"/><c:tickLblPos val="nextTo"/><c:crossAx val="222"/><c:crosses val="autoZero"/><c:auto val="1"/>'
            '<c:lblAlgn val="ctr"/><c:lblOffset val="100"/><c:noMultiLvlLbl val="0"/></c:catAx>'
            '<c:valAx><c:axId val="222"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:delete val="0"/><c:axPos val="l"/><c:majorGridlines/>'
            '<c:numFmt formatCode="General" sourceLinked="1"/><c:majorTickMark val="none"/><c:minorTickMark val="none"/><c:tickLblPos val="nextTo"/>'
            '<c:crossAx val="111"/><c:crosses val="autoZero"/><c:crossBetween val="between"/></c:valAx>')
    if kind == "bar":
        plot = f'<c:barChart><c:barDir val="col"/><c:grouping val="clustered"/><c:varyColors val="0"/>{series}<c:gapWidth val="219"/><c:overlap val="-27"/><c:axId val="111"/><c:axId val="222"/></c:barChart>' + axes
    elif kind == "line":
        plot = f'<c:lineChart><c:grouping val="standard"/><c:varyColors val="0"/>{series}<c:marker val="1"/><c:axId val="111"/><c:axId val="222"/></c:lineChart>' + axes
    else:
        plot = f'<c:pieChart><c:varyColors val="1"/>{series}<c:firstSliceAng val="0"/></c:pieChart>'
    return (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<c:chartSpace xmlns:c="{C}" xmlns:a="{A}" xmlns:r="{R}"><c:roundedCorners val="0"/>'
            f'<c:chart><c:autoTitleDeleted val="1"/><c:plotArea><c:layout/>{plot}</c:plotArea><c:legend><c:legendPos val="b"/><c:overlay val="0"/></c:legend>'
            f'<c:plotVisOnly val="1"/><c:dispBlanksAs val="gap"/></c:chart><c:txPr><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr sz="1200"/></a:pPr><a:endParaRPr lang="en-US"/></a:p></c:txPr></c:chartSpace>')

def smartart_parts():
    D = "http://schemas.openxmlformats.org/drawingml/2006/diagram"
    DSP = "http://schemas.microsoft.com/office/drawing/2008/diagram"
    names = ["Plan", "Build", "Ship"]
    pts = '<dgm:pt modelId="{00000000-0000-4000-8000-000000000000}" type="doc"><dgm:prSet loTypeId="urn:microsoft.com/office/officeart/2005/8/layout/default" ' \
          'loCatId="list" qsTypeId="urn:microsoft.com/office/officeart/2005/8/quickstyle/simple1" qsCatId="simple" csTypeId="urn:microsoft.com/office/officeart/2005/8/colors/accent1_2" csCatId="accent1"/>' \
          '<dgm:spPr/><dgm:t><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang="en-US"/></a:p></dgm:t></dgm:pt>'
    cxns = ""
    for k, n in enumerate(names):
        mid = "{00000000-0000-4000-8000-00000000000%d}" % (k + 1)
        pts += f'<dgm:pt modelId="{mid}"><dgm:prSet phldrT="[Text]"/><dgm:spPr/><dgm:t><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US"/><a:t>{n}</a:t></a:r></a:p></dgm:t></dgm:pt>'
        cxns += f'<dgm:cxn modelId="{{10000000-0000-4000-8000-00000000000{k + 1}}}" srcId="{{00000000-0000-4000-8000-000000000000}}" destId="{mid}" srcOrd="{k}" destOrd="0"/>'
    data = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<dgm:dataModel xmlns:dgm="{D}" xmlns:a="{A}" xmlns:r="{R}"><dgm:ptLst>{pts}</dgm:ptLst>'
            f'<dgm:cxnLst>{cxns}</dgm:cxnLst><dgm:bg/><dgm:whole/><dgm:extLst><a:ext uri="http://schemas.microsoft.com/office/drawing/2008/diagram">'
            f'<dsp:dataModelExt xmlns:dsp="{DSP}" relId="rIdD5" minVer="http://schemas.openxmlformats.org/drawingml/2006/diagram"/></a:ext></dgm:extLst></dgm:dataModel>')
    layout = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<dgm:layoutDef xmlns:dgm="{D}" xmlns:a="{A}" uniqueId="urn:microsoft.com/office/officeart/2005/8/layout/default">'
              '<dgm:title val=""/><dgm:desc val=""/><dgm:catLst><dgm:cat type="list" pri="400"/></dgm:catLst>'
              '<dgm:layoutNode name="diagram"><dgm:alg type="snake"><dgm:param type="grDir" val="tL"/><dgm:param type="flowDir" val="row"/></dgm:alg><dgm:shape><a:avLst/></dgm:shape>'
              '<dgm:presOf/><dgm:forEach name="Name0" axis="ch" ptType="node"><dgm:layoutNode name="node"><dgm:alg type="tx"/><dgm:shape type="rect"><a:avLst/></dgm:shape>'
              '<dgm:presOf axis="desOrSelf" ptType="node"/></dgm:layoutNode></dgm:forEach></dgm:layoutNode></dgm:layoutDef>')
    qs = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<dgm:styleDef xmlns:dgm="{D}" xmlns:a="{A}" uniqueId="urn:microsoft.com/office/officeart/2005/8/quickstyle/simple1">'
          '<dgm:title val=""/><dgm:desc val=""/><dgm:catLst><dgm:cat type="simple" pri="10100"/></dgm:catLst><dgm:scene3d><a:camera prst="orthographicFront"/><a:lightRig rig="threePt" dir="t"/></dgm:scene3d>'
          '<dgm:styleLbl name="node1"><dgm:scene3d><a:camera prst="orthographicFront"/><a:lightRig rig="threePt" dir="t"/></dgm:scene3d><dgm:sp3d/><dgm:txPr/>'
          '<dgm:style><a:lnRef idx="2"><a:scrgbClr r="0" g="0" b="0"/></a:lnRef><a:fillRef idx="1"><a:scrgbClr r="0" g="0" b="0"/></a:fillRef><a:effectRef idx="0"><a:scrgbClr r="0" g="0" b="0"/></a:effectRef>'
          '<a:fontRef idx="minor"><a:schemeClr val="lt1"/></a:fontRef></dgm:style></dgm:styleLbl></dgm:styleDef>')
    cs = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<dgm:colorsDef xmlns:dgm="{D}" xmlns:a="{A}" uniqueId="urn:microsoft.com/office/officeart/2005/8/colors/accent1_2">'
          '<dgm:title val=""/><dgm:desc val=""/><dgm:catLst><dgm:cat type="accent1" pri="11200"/></dgm:catLst><dgm:styleLbl name="node1"><dgm:fillClrLst meth="repeat"><a:schemeClr val="accent1"/></dgm:fillClrLst>'
          '<dgm:linClrLst meth="repeat"><a:schemeClr val="lt1"/></dgm:linClrLst><dgm:effectClrLst/><dgm:txLinClrLst/><dgm:txFillClrLst meth="repeat"><a:schemeClr val="lt1"/></dgm:txFillClrLst>'
          '<dgm:txEffectClrLst/></dgm:styleLbl></dgm:colorsDef>')
    shapes = ""
    for k, n in enumerate(names):
        x = cm(0.5 + k * 8)
        shapes += (f'<dsp:sp modelId="{{20000000-0000-4000-8000-00000000000{k + 1}}}"><dsp:nvSpPr><dsp:cNvPr id="0" name=""/><dsp:cNvSpPr/></dsp:nvSpPr>'
                   f'<dsp:spPr><a:xfrm><a:off x="{x}" y="{cm(1.5)}"/><a:ext cx="{cm(7)}" cy="{cm(5)}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom>'
                   f'<a:solidFill><a:schemeClr val="accent1"/></a:solidFill><a:ln w="12700"><a:solidFill><a:schemeClr val="lt1"/></a:solidFill></a:ln></dsp:spPr>'
                   f'<dsp:style><a:lnRef idx="2"><a:scrgbClr r="0" g="0" b="0"/></a:lnRef><a:fillRef idx="1"><a:scrgbClr r="0" g="0" b="0"/></a:fillRef>'
                   f'<a:effectRef idx="0"><a:scrgbClr r="0" g="0" b="0"/></a:effectRef><a:fontRef idx="minor"><a:schemeClr val="lt1"/></a:fontRef></dsp:style>'
                   f'<dsp:txBody><a:bodyPr spcFirstLastPara="0" vert="horz" wrap="square" lIns="85344" tIns="85344" rIns="85344" bIns="85344" numCol="1" spcCol="1270" anchor="ctr" anchorCtr="0"><a:noAutofit/></a:bodyPr>'
                   f'<a:lstStyle/><a:p><a:pPr algn="ctr"/><a:r><a:rPr lang="en-US" sz="3200" kern="1200"/><a:t>{n}</a:t></a:r></a:p></dsp:txBody>'
                   f'<dsp:txXfrm><a:off x="{x}" y="{cm(1.5)}"/><a:ext cx="{cm(7)}" cy="{cm(5)}"/></dsp:txXfrm></dsp:sp>')
    drawing = (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<dsp:drawing xmlns:dgm="{D}" xmlns:dsp="{DSP}" xmlns:a="{A}"><dsp:spTree><dsp:nvGrpSpPr><dsp:cNvPr id="0" name=""/>'
               f'<dsp:cNvGrpSpPr/></dsp:nvGrpSpPr><dsp:grpSpPr/>{shapes}</dsp:spTree></dsp:drawing>')
    return [("ppt/diagrams/data1.xml", data, CT + "drawingml.diagramData+xml"),
            ("ppt/diagrams/layout1.xml", layout, CT + "drawingml.diagramLayout+xml"),
            ("ppt/diagrams/quickStyle1.xml", qs, CT + "drawingml.diagramStyle+xml"),
            ("ppt/diagrams/colors1.xml", cs, CT + "drawingml.diagramColors+xml"),
            ("ppt/diagrams/drawing1.xml", drawing, "application/vnd.ms-office.drawingml.diagramDrawing+xml")]

def timing_fade(spid):
    return (f'<p:timing><p:tnLst><p:par><p:cTn id="1" dur="indefinite" restart="never" nodeType="tmRoot"><p:childTnLst><p:seq concurrent="1" nextAc="seek">'
            f'<p:cTn id="2" dur="indefinite" nodeType="mainSeq"><p:childTnLst><p:par><p:cTn id="3" fill="hold"><p:stCondLst><p:cond delay="indefinite"/></p:stCondLst>'
            f'<p:childTnLst><p:par><p:cTn id="4" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst><p:par>'
            f'<p:cTn id="5" presetID="10" presetClass="entr" presetSubtype="0" fill="hold" grpId="0" nodeType="clickEffect"><p:stCondLst><p:cond delay="0"/></p:stCondLst>'
            f'<p:childTnLst><p:set><p:cBhvr><p:cTn id="6" dur="1" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst></p:cTn><p:tgtEl><p:spTgt spid="{spid}"/></p:tgtEl>'
            f'<p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val="visible"/></p:to></p:set>'
            f'<p:animEffect transition="in" filter="fade"><p:cBhvr><p:cTn id="7" dur="500"/><p:tgtEl><p:spTgt spid="{spid}"/></p:tgtEl></p:cBhvr></p:animEffect>'
            f'</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn>'
            f'<p:prevCondLst><p:cond evt="onPrev" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst>'
            f'<p:nextCondLst><p:cond evt="onNext" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq></p:childTnLst></p:cTn></p:par></p:tnLst>'
            f'<p:bldLst><p:bldP spid="{spid}" grpId="0" animBg="1"/></p:bldLst></p:timing>')

def rename_font(ttf, family):
    """The same TrueType font under another family name (name table ids 1, 4, 6 rewritten, Windows Unicode only)."""
    num, = struct.unpack(">H", ttf[4:6])
    tables = {}
    for k in range(num):
        tag, cs, off, ln = struct.unpack(">4sIII", ttf[12 + 16 * k: 28 + 16 * k])
        tables[tag] = ttf[off:off + ln]
    recs = []
    for nid, val in ((1, family), (2, "Regular"), (4, family + " Regular"), (6, family.replace(" ", "") + "-Regular"), (16, family), (17, "Regular")):
        recs.append((3, 1, 0x409, nid, val.encode("utf-16-be")))
        recs.append((1, 0, 0, nid, val.encode("latin-1")))
    recs.sort()
    strings, hdr, off = b"", b"", 0
    for pid, eid, lid, nid, data in recs:
        hdr += struct.pack(">HHHHHH", pid, eid, lid, nid, len(data), off); strings += data; off += len(data)
    tables[b"name"] = struct.pack(">HHH", 0, len(recs), 6 + 12 * len(recs)) + hdr + strings
    tags = sorted(tables)
    out = bytearray(struct.pack(">IHHHH", 0x00010000, len(tags), 0, 0, 0))
    pos = 12 + 16 * len(tags)
    body_ = b""
    dirs = b""
    for t in tags:
        data = tables[t]
        cs = sum(struct.unpack(">%dI" % ((len(data) + 3) // 4), data + b"\0" * ((4 - len(data) % 4) % 4))) & 0xFFFFFFFF
        dirs += struct.pack(">4sIII", t, cs, pos + len(body_), len(data))
        body_ += data + b"\0" * ((4 - len(data) % 4) % 4)
    return bytes(out) + dirs + body_

def main():
    outdir = sys.argv[1]
    fontdir = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                                 "../../../../euoffice-collabora/src/engine/instdir/share/fonts/truetype")
    os.makedirs(outdir, exist_ok=True)
    ds = decks(fontdir)
    checks = []
    for d in ds:
        d.write(outdir)
        checks += d.checks
    with open(os.path.join(outdir, "expect.json"), "w") as f:
        json.dump(dict(decks=[d.name for d in ds], checks=checks), f, indent=1, ensure_ascii=False)
    print(f"{len(ds)} decks, {len(checks)} checks -> {outdir}")

if __name__ == "__main__":
    main()
