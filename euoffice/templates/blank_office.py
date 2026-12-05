"""The blank documents a new euoffice document starts from (Jim 2026-11-23).

"euoffice presentation defaults are wack, like body slides dont have large textbox and bullet
points by default"; "the slide themes and styles are all way way wacky compared to most apps".
A new document is a copy of a blank file the app carries, so the defaults ARE that file:

  presentation()        a plain 16:9 deck made here, whole: white ground, dark text, Office's
                        fonts by name (FONT below: Calibri), the usual six layouts under their usual names, a first slide
                        that is a title slide, and after it every new slide is "Title and
                        Content": a title and a large box with bullets (see _cover for how).
                        Sizes, bullets and box places are PowerPoint's (title 44, text 28/24/20/18/18,
                        "•", lines at 90 %; the Title Slide's centred title and subtitle), and Office's
                        colours (pass 13b, docs/EUOFFICE_PPT_DEFAULTS.md).
                        Upstream's blank had one layout called "Default", DejaVu Sans, and a master
                        with no text styles at all: no bullets, the body text at whatever size.
  document(upstream)    upstream's blank .docx as Word 2013–2022 starts one (2026-11-23: Calibri,
                        so lines break the same in Word; DOC_FONT below): Calibri 11, lines 1.08
                        with 8 pt after, 1 inch margins, no automatic hyphenation, no fixed
                        language, Calibri Light headings 16/13/12/11 italic in the theme's blue,
                        Office's theme colours. A4; letter=True gives the US Letter twin.
                        Word's numbers as remembered, NOT checked against a file made by Word.
  spreadsheet(upstream) upstream's blank .xlsx as Excel 2013–2022: Calibri 11, 15 pt rows, columns
                        8.43 characters wide, Office's theme colours; A4 or (letter=True) Letter.

The last two are named edits of upstream's own files (they stop when a release moves the text),
the same rule as every patch (euoffice/CLAUDE.md); layer.lay_blank_office lays all three.

    python3 euoffice/templates/blank_office.py <Collabora tree> <folder>     writes the three, to look at
"""
import io, os, subprocess, sys, zipfile

# The deck's fonts: Calibri Light titles over Calibri, PowerPoint 2013–2022's (decided by the lead, for
# fidelity, 2026-11-23, docs/EUOFFICE.md §17.6 question 1; as the document and the sheet below). Calibri
# is in every Office and euoffice draws it everywhere with Carlito, Calibri's widths exactly (measured:
# 16/16 in the fidelity harness), so a deck's lines break the same in PowerPoint. Aptos, Office's font
# since 2023, has no free twin: drawn with Selawik it is 2.9 % wider and lines move.
FONT = "Calibri"
FONT_TITLES = "Calibri Light"
# The document and the sheet (2026-11-23, Jim's question §15.5.1 decided by "fidelity first": a
# document made in euoffice must look the same when it is opened in Microsoft Office). Calibri is in
# every Office, and euoffice draws it everywhere with Carlito, which has Calibri's widths exactly:
# lines and pages break the same in both. Aptos would only be exact where Aptos is installed (never
# on a phone); drawn with Selawik, a document's lines move when Word opens it. So the blanks are
# Word's and Excel's of 2013–2022, as a whole: Calibri 11, Calibri Light headings, that theme's
# colours (docs/EUOFFICE.md §16). The deck (FONT, FONT_TITLES above) is the fidelity helper's.
DOC_FONT = "Calibri"
DOC_FONT_TITLES = "Calibri Light"
FONT_CELLS = "Calibri"
# Office's theme of 2013–2022 (dk1, lt1, dk2, lt2, accent1–6, hlink, folHlink): the colours its
# colour picker shows; new charts take the same accents (engine/euoffice.xcd, Chart/DefaultColor).
OFFICE_COLOURS = (("dk1", "000000"), ("lt1", "FFFFFF"), ("dk2", "44546A"), ("lt2", "E7E6E6"),
                  ("accent1", "4472C4"), ("accent2", "ED7D31"), ("accent3", "A5A5A5"), ("accent4", "FFC000"),
                  ("accent5", "5B9BD5"), ("accent6", "70AD47"), ("hlink", "0563C1"), ("folHlink", "954F72"))
# upstream's blanks carry LibreOffice's "Classic" colours; replaced whole
UPSTREAM_COLOURS = ('<a:clrScheme name="Classic"><a:dk1><a:srgbClr val="000000"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>'
                    '<a:dk2><a:srgbClr val="2E2706"/></a:dk2><a:lt2><a:srgbClr val="EEEEEE"/></a:lt2>'
                    '<a:accent1><a:srgbClr val="3465A4"/></a:accent1><a:accent2><a:srgbClr val="168253"/></a:accent2>'
                    '<a:accent3><a:srgbClr val="D62E4E"/></a:accent3><a:accent4><a:srgbClr val="729FCF"/></a:accent4>'
                    '<a:accent5><a:srgbClr val="5EB91E"/></a:accent5><a:accent6><a:srgbClr val="EA7500"/></a:accent6>'
                    '<a:hlink><a:srgbClr val="0060FF"/></a:hlink><a:folHlink><a:srgbClr val="8020D9"/></a:folHlink></a:clrScheme>')


def _office_colours():
    return ('<a:clrScheme name="Office">' + "".join(f'<a:{n}><a:srgbClr val="{v}"/></a:{n}>' for n, v in OFFICE_COLOURS)
            + '</a:clrScheme>')
NS_A = 'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"'
NS_R = 'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"'
NS_P = 'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"'
HEAD = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
CT = "application/vnd.openxmlformats-officedocument"

# 16:9 as PowerPoint and Google Slides make it: 13.333 in x 7.5 in.
W, H = 12192000, 6858000


def _zip(parts):
    """parts: [(name, text or bytes)] in order; the same bytes every time (fixed dates)."""
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in parts:
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            z.writestr(info, data if isinstance(data, bytes) else data.encode("utf-8"))
    return out.getvalue()


def _rels(items):
    return (HEAD + f'<Relationships xmlns="{PKG_REL}">'
            + "".join(f'<Relationship Id="{i}" Type="{t}" Target="{target}"/>' for i, t, target in items)
            + "</Relationships>")


# ── the presentation ───────────────────────────────────────────────────────

def _theme():
    def font(face):
        return f'<a:latin typeface="{face}"/><a:ea typeface=""/><a:cs typeface=""/>'
    solid = '<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>'
    line = '<a:ln w="{w}" cap="flat" cmpd="sng" algn="ctr">' + solid + '<a:prstDash val="solid"/><a:miter lim="800000"/></a:ln>'
    # pass 13b (Jim 2026-11-30, "PowerPoint's defaults"): Office's own colours, as PowerPoint's Office Theme
    colours = OFFICE_COLOURS
    return (HEAD + f'<a:theme {NS_A} name="Office Theme"><a:themeElements>'
            '<a:clrScheme name="Office">'
            + "".join(f'<a:{n}><a:srgbClr val="{v}"/></a:{n}>' for n, v in colours)
            + '</a:clrScheme>'
            f'<a:fontScheme name="Plain"><a:majorFont>{font(FONT_TITLES)}</a:majorFont><a:minorFont>{font(FONT)}</a:minorFont></a:fontScheme>'
            '<a:fmtScheme name="Plain">'
            f'<a:fillStyleLst>{solid * 3}</a:fillStyleLst>'
            f'<a:lnStyleLst>{line.format(w=6350)}{line.format(w=12700)}{line.format(w=19050)}</a:lnStyleLst>'
            '<a:effectStyleLst>' + '<a:effectStyle><a:effectLst/></a:effectStyle>' * 3 + '</a:effectStyleLst>'
            f'<a:bgFillStyleLst>{solid * 3}</a:bgFillStyleLst>'
            '</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>')


GROUP = ('<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>'
         '<p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>')
CLR_MAP = ('<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" '
           'accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>')
INSETS = 'vert="horz" lIns="91440" tIns="45720" rIns="91440" bIns="45720" rtlCol="0"'


def _box(x, y, w, h):
    return f'<p:spPr><a:xfrm><a:off x="{x}" y="{y}"/><a:ext cx="{w}" cy="{h}"/></a:xfrm></p:spPr>'


def _ph(num, name, ph, box="<p:spPr/>", body="<a:bodyPr/>", lst="<a:lstStyle/>", text=None):
    """One placeholder. text: the paragraphs shown in the layout/master (the prompt), None = empty."""
    paras = text if text is not None else "<a:p><a:endParaRPr/></a:p>"
    return (f'<p:sp><p:nvSpPr><p:cNvPr id="{num}" name="{name}"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr>'
            f'<p:nvPr><p:ph {ph}/></p:nvPr></p:nvSpPr>{box}<p:txBody>{body}{lst}{paras}</p:txBody></p:sp>')


def _para(text, lvl=0):
    ppr = f'<a:pPr lvl="{lvl}"/>' if lvl else ""
    return f'<a:p>{ppr}<a:r><a:rPr/><a:t>{text}</a:t></a:r></a:p>'


TITLE_PROMPT = _para("Click to add title")
BODY_PROMPT = (_para("Click to add text") + _para("Second level", 1) + _para("Third level", 2)
               + _para("Fourth level", 3) + _para("Fifth level", 4))


def _footers(first):
    """Date, footer and slide number: the three small boxes along the bottom."""
    small = lambda algn: (f'<a:bodyPr {INSETS} anchor="ctr"/><a:lstStyle><a:lvl1pPr algn="{algn}"><a:defRPr sz="1200">'
                          '<a:solidFill><a:schemeClr val="tx1"><a:tint val="75000"/></a:schemeClr></a:solidFill></a:defRPr></a:lvl1pPr></a:lstStyle>')
    return (_ph(first, "Date", 'type="dt" sz="half" idx="2"', _box(838200, 6356350, 2743200, 365125), small("l"),
                "", '<a:p><a:endParaRPr/></a:p>')
            + _ph(first + 1, "Footer", 'type="ftr" sz="quarter" idx="3"', _box(4038600, 6356350, 4114800, 365125), small("ctr"),
                  "", '<a:p><a:endParaRPr/></a:p>')
            + _ph(first + 2, "Slide Number", 'type="sldNum" sz="quarter" idx="4"', _box(8610600, 6356350, 2743200, 365125), small("r"),
                  "", '<a:p><a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="slidenum"><a:rPr/><a:t>‹#›</a:t></a:fld><a:endParaRPr/></a:p>'))


def _layout_footers(first):
    return (_ph(first, "Date", 'type="dt" sz="half" idx="10"', text='<a:p><a:endParaRPr/></a:p>')
            + _ph(first + 1, "Footer", 'type="ftr" sz="quarter" idx="11"', text='<a:p><a:endParaRPr/></a:p>')
            + _ph(first + 2, "Slide Number", 'type="sldNum" sz="quarter" idx="12"',
                  text='<a:p><a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="slidenum"><a:rPr/><a:t>‹#›</a:t></a:fld><a:endParaRPr/></a:p>'))


def _levels(sizes, bullets=True):
    """Nine outline levels: a round bullet, hanging indent, each level 0.5 in further in."""
    out = []
    for i in range(9):
        size = sizes[min(i, len(sizes) - 1)]
        bullet = ('<a:buFont typeface="Arial" panose="020B0604020202020204" pitchFamily="34" charset="0"/><a:buChar char="&#8226;"/>'
                  if bullets else "<a:buNone/>")
        out.append(f'<a:lvl{i + 1}pPr marL="{228600 + 457200 * i}" indent="-228600" algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
                   f'<a:lnSpc><a:spcPct val="90000"/></a:lnSpc><a:spcBef><a:spcPts val="{1000 if i == 0 else 500}"/></a:spcBef>{bullet}'
                   f'<a:defRPr sz="{size}" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
                   '<a:latin typeface="+mn-lt"/><a:ea typeface="+mn-ea"/><a:cs typeface="+mn-cs"/></a:defRPr>'
                   f'</a:lvl{i + 1}pPr>')
    return "".join(out)


def _master(layouts):
    title_style = ('<a:lvl1pPr algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
                   '<a:lnSpc><a:spcPct val="90000"/></a:lnSpc><a:spcBef><a:spcPct val="0"/></a:spcBef><a:buNone/>'
                   '<a:defRPr sz="4400" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
                   '<a:latin typeface="+mj-lt"/><a:ea typeface="+mj-ea"/><a:cs typeface="+mj-cs"/></a:defRPr></a:lvl1pPr>')
    other = "".join(
        f'<a:lvl{i + 1}pPr marL="{457200 * i}" algn="l" defTabSz="914400" rtl="0" eaLnBrk="1" latinLnBrk="0" hangingPunct="1">'
        '<a:defRPr sz="1800" kern="1200"><a:solidFill><a:schemeClr val="tx1"/></a:solidFill>'
        '<a:latin typeface="+mn-lt"/><a:ea typeface="+mn-ea"/><a:cs typeface="+mn-cs"/></a:defRPr>'
        f'</a:lvl{i + 1}pPr>' for i in range(9))
    return (HEAD + f'<p:sldMaster {NS_A} {NS_R} {NS_P}><p:cSld>'
            '<p:bg><p:bgRef idx="1001"><a:schemeClr val="bg1"/></p:bgRef></p:bg><p:spTree>' + GROUP
            + _ph(2, "Title", 'type="title"', _box(838200, 365125, 10515600, 1325563),
                  f'<a:bodyPr {INSETS} anchor="ctr"><a:normAutofit/></a:bodyPr>', text=TITLE_PROMPT)
            + _ph(3, "Content", 'type="body" idx="1"', _box(838200, 1825625, 10515600, 4351338),
                  f'<a:bodyPr {INSETS}><a:normAutofit/></a:bodyPr>', text=BODY_PROMPT)
            + _footers(4)
            + '</p:spTree></p:cSld>' + CLR_MAP
            + '<p:sldLayoutIdLst>' + "".join(f'<p:sldLayoutId id="{2147483649 + i}" r:id="rId{i + 1}"/>' for i in range(layouts))
            + '</p:sldLayoutIdLst>'
            f'<p:txStyles><p:titleStyle>{title_style}</p:titleStyle>'
            f'<p:bodyStyle>{_levels((2800, 2400, 2000, 1800, 1800))}</p:bodyStyle>'
            f'<p:otherStyle>{other}</p:otherStyle></p:txStyles></p:sldMaster>')


def _layout(kind, name, shapes):
    return (HEAD + f'<p:sldLayout {NS_A} {NS_R} {NS_P} type="{kind}" preserve="1"><p:cSld name="{name}"><p:spTree>' + GROUP
            + shapes + '</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>')


def _plain_levels(sizes):
    """A layout's own sizes for a text box without bullets (subtitle, section text)."""
    return "<a:lstStyle>" + "".join(
        f'<a:lvl{i + 1}pPr marL="{457200 * i}" indent="0" algn="{sizes[1]}"><a:buNone/><a:defRPr sz="{sizes[0] if i == 0 else 2000}"/></a:lvl{i + 1}pPr>'
        for i in range(9)) + "</a:lstStyle>"


def _centred_levels():
    """PowerPoint's subtitle: centred, no bullets, 24 / 20 / 18 / 16 pt."""
    return "<a:lstStyle>" + "".join(
        f'<a:lvl{i + 1}pPr marL="{457200 * i}" indent="0" algn="ctr"><a:buNone/><a:defRPr sz="{(2400, 2000, 1800)[i] if i < 3 else 1600}"/></a:lvl{i + 1}pPr>'
        for i in range(9)) + "</a:lstStyle>"


def _layouts():
    """The usual six, under the names PowerPoint and Google Slides give them. `type` is what the
    engine reads to know the slide's kind (title → the next new slide is Title and Content)."""
    half = "<a:lstStyle>" + "".join(f'<a:lvl{i + 1}pPr><a:defRPr sz="{s}"/></a:lvl{i + 1}pPr>'
                                    for i, s in enumerate((2800, 2400, 2000, 1800, 1800, 1800, 1800, 1800, 1800))) + "</a:lstStyle>"
    return [
        # pass 13b: PowerPoint's Title Slide (a centred title low on the slide, the subtitle centred under it). A
        # new slide after it is "Title and Content" (the engine takes the next layout: layer.py item 4)
        ("title", "Title Slide",
         _ph(2, "Title", 'type="ctrTitle"', _box(1524000, 1122363, 9144000, 2387600), '<a:bodyPr anchor="b"><a:normAutofit/></a:bodyPr>',
             '<a:lstStyle><a:lvl1pPr algn="ctr"><a:defRPr sz="6000"/></a:lvl1pPr></a:lstStyle>', TITLE_PROMPT)
         + _ph(3, "Subtitle", 'type="subTitle" idx="1"', _box(1524000, 3602038, 9144000, 1655762),
               "<a:bodyPr><a:normAutofit/></a:bodyPr>", _centred_levels(), _para("Click to add subtitle"))
         + _layout_footers(4)),
        # "tx", not PowerPoint's "obj": the engine reads "obj" as its old "Title, Object" and gives the
        # next new slide an empty OBJECT frame instead of a text box (seen with the built engine);
        # "tx" is its "Title, Content". The box itself stays a content placeholder (no type), so
        # PowerPoint still offers table / chart / picture in it.
        ("tx", "Title and Content",
         _ph(2, "Title", 'type="title"', text=TITLE_PROMPT)
         + _ph(3, "Content", 'idx="1"', text=BODY_PROMPT) + _layout_footers(4)),
        ("secHead", "Section Header",
         _ph(2, "Title", 'type="title"', _box(831850, 1709738, 10515600, 2852737),
             '<a:bodyPr anchor="b"><a:normAutofit/></a:bodyPr>',
             '<a:lstStyle><a:lvl1pPr><a:defRPr sz="6000"/></a:lvl1pPr></a:lstStyle>', TITLE_PROMPT)
         + _ph(3, "Text", 'type="body" idx="1"', _box(831850, 4589463, 10515600, 1500187),
               "<a:bodyPr><a:normAutofit/></a:bodyPr>", _plain_levels((2400, "l")).replace(
                   '<a:defRPr sz="2400"/>', '<a:defRPr sz="2400"><a:solidFill><a:schemeClr val="tx1"><a:tint val="75000"/></a:schemeClr></a:solidFill></a:defRPr>'),
               _para("Click to add text"))
         + _layout_footers(4)),
        ("twoObj", "Two Content",
         _ph(2, "Title", 'type="title"', text=TITLE_PROMPT)
         + _ph(3, "Content left", 'sz="half" idx="1"', _box(838200, 1825625, 5181600, 4351338), lst=half, text=BODY_PROMPT)
         + _ph(4, "Content right", 'sz="half" idx="2"', _box(6172200, 1825625, 5181600, 4351338), lst=half, text=BODY_PROMPT)
         + _layout_footers(5)),
        ("titleOnly", "Title Only", _ph(2, "Title", 'type="title"', text=TITLE_PROMPT) + _layout_footers(3)),
        ("blank", "Blank", _layout_footers(2)),
    ]


def _cover():
    """The first slide: the "Title Slide" layout's two boxes, where the layout has them (pass 13b).

    History (2026-11-23 to pass 13b), no longer so: the boxes were moved here and the layout drawn as a
    body slide, because new slides kept the title slide's master. The engine's item 4 now moves them.

    Why the layout itself is not drawn that way: in this engine every layout of a PowerPoint deck
    is a master page, a slide added after another keeps that slide's master, and its boxes are put
    where that master's title and subtitle are (sd: CalcAutoLayoutRectangles). After PowerPoint's
    own title layout the new slide therefore got its text in the small subtitle box under a large
    centred title (measured with the engine built 2026-11-22: a 25.4 x 4.6 cm box; upstream's blank
    gave 25.2 x 1.4 cm). So the "Title Slide" layout here holds its title at the top and its
    subtitle over the text area, the next slide gets a title at the top and a large bulleted box
    (29.2 x 12.1 cm), and the cover's own boxes are placed on the cover."""
    # pass 13b: the layout's own boxes (PowerPoint's Title Slide); the paragraph above is history
    return (_ph(2, "Title 1", 'type="ctrTitle"') + _ph(3, "Subtitle 2", 'type="subTitle" idx="1"'))


def presentation(slides=("cover",)):
    """The blank deck. slides: what the deck's slides are ("cover", or a layout: "title", "tx" …);
    the app's blank has the one cover slide. More than one is only for looking at the layouts."""
    layouts = _layouts()
    kinds = [k for k, _, _ in layouts]
    parts = [("[Content_Types].xml", None), ("_rels/.rels", _rels([
        ("rId1", f"{REL}/officeDocument", "ppt/presentation.xml"),
        ("rId2", f"{PKG_REL}/metadata/core-properties", "docProps/core.xml"),
        ("rId3", f"{REL}/extended-properties", "docProps/app.xml")]))]
    parts.append(("docProps/app.xml", HEAD + '<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties">'
                  '<TotalTime>0</TotalTime><Application>euoffice</Application></Properties>'))
    parts.append(("docProps/core.xml", HEAD + '<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" '
                  'xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" '
                  'xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><cp:revision>1</cp:revision></cp:coreProperties>'))
    n = len(slides)
    parts.append(("ppt/presentation.xml", HEAD + f'<p:presentation {NS_A} {NS_R} {NS_P} saveSubsetFonts="1">'
                  '<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>'
                  '<p:sldIdLst>' + "".join(f'<p:sldId id="{256 + i}" r:id="rId{2 + i}"/>' for i in range(n)) + '</p:sldIdLst>'
                  f'<p:sldSz cx="{W}" cy="{H}"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>'))
    parts.append(("ppt/_rels/presentation.xml.rels", _rels(
        [("rId1", f"{REL}/slideMaster", "slideMasters/slideMaster1.xml")]
        + [(f"rId{2 + i}", f"{REL}/slide", f"slides/slide{i + 1}.xml") for i in range(n)]
        + [(f"rId{2 + n}", f"{REL}/presProps", "presProps.xml"), (f"rId{3 + n}", f"{REL}/theme", "theme/theme1.xml")])))
    parts.append(("ppt/presProps.xml", HEAD + f'<p:presentationPr {NS_A} {NS_R} {NS_P}/>'))
    parts.append(("ppt/theme/theme1.xml", _theme()))
    parts.append(("ppt/slideMasters/slideMaster1.xml", _master(len(layouts))))
    parts.append(("ppt/slideMasters/_rels/slideMaster1.xml.rels", _rels(
        [(f"rId{i + 1}", f"{REL}/slideLayout", f"../slideLayouts/slideLayout{i + 1}.xml") for i in range(len(layouts))]
        + [(f"rId{len(layouts) + 1}", f"{REL}/theme", "../theme/theme1.xml")])))
    for i, (kind, name, shapes) in enumerate(layouts):
        parts.append((f"ppt/slideLayouts/slideLayout{i + 1}.xml", _layout(kind, name, shapes)))
        parts.append((f"ppt/slideLayouts/_rels/slideLayout{i + 1}.xml.rels",
                      _rels([("rId1", f"{REL}/slideMaster", "../slideMasters/slideMaster1.xml")])))
    for i, kind in enumerate(slides):
        if kind == "cover":
            shapes = _cover()
        elif kind == "title":
            shapes = _ph(2, "Title 1", 'type="ctrTitle"') + _ph(3, "Subtitle 2", 'type="subTitle" idx="1"')
        elif kind == "tx":
            shapes = _ph(2, "Title 1", 'type="title"') + _ph(3, "Content 2", 'idx="1"')
        else:
            shapes = _ph(2, "Title 1", 'type="title"') if kind != "blank" else ""
        parts.append((f"ppt/slides/slide{i + 1}.xml", HEAD + f'<p:sld {NS_A} {NS_R} {NS_P}><p:cSld><p:spTree>' + GROUP + shapes
                      + '</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>'))
        parts.append((f"ppt/slides/_rels/slide{i + 1}.xml.rels",
                      _rels([("rId1", f"{REL}/slideLayout",
                              f"../slideLayouts/slideLayout{kinds.index('title' if kind == 'cover' else kind) + 1}.xml")])))
    types = (HEAD + '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
             '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
             '<Default Extension="xml" ContentType="application/xml"/>'
             f'<Override PartName="/ppt/presentation.xml" ContentType="{CT}.presentationml.presentation.main+xml"/>'
             f'<Override PartName="/ppt/presProps.xml" ContentType="{CT}.presentationml.presProps+xml"/>'
             f'<Override PartName="/ppt/theme/theme1.xml" ContentType="{CT}.theme+xml"/>'
             f'<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="{CT}.presentationml.slideMaster+xml"/>'
             + "".join(f'<Override PartName="/ppt/slideLayouts/slideLayout{i + 1}.xml" ContentType="{CT}.presentationml.slideLayout+xml"/>'
                       for i in range(len(layouts)))
             + "".join(f'<Override PartName="/ppt/slides/slide{i + 1}.xml" ContentType="{CT}.presentationml.slide+xml"/>' for i in range(n))
             + '<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>'
             f'<Override PartName="/docProps/app.xml" ContentType="{CT}.extended-properties+xml"/></Types>')
    parts[0] = ("[Content_Types].xml", types)
    return _zip(parts)


# ── the document and the spreadsheet: named edits of upstream's blanks ─────

def _edit(upstream, edits, what):
    """upstream: the bytes of upstream's blank file; edits: {part: [(name, old, new[, count])]}."""
    src = zipfile.ZipFile(io.BytesIO(upstream))
    parts = []
    for info in src.infolist():
        data = src.read(info.filename)
        if info.filename in edits:
            text = data.decode("utf-8")
            for e in edits[info.filename]:
                name, old, new = e[:3]
                count = e[3] if len(e) > 3 else 1
                found = text.count(old)
                if found != count:
                    sys.exit(f"edit '{name}': expected {count} of the text in {what}'s {info.filename}, found {found}. "
                             "Upstream moved it; mend this edit (euoffice/templates/blank_office.py).")
                text = text.replace(old, new)
            data = text.encode("utf-8")
        parts.append((info.filename, data))
    missing = set(edits) - {name for name, _ in parts}
    if missing:
        sys.exit(f"{what} has no {sorted(missing)} at this release: mend euoffice/templates/blank_office.py")
    return _zip(parts)


def _word_style(style, name, based, after, rpr, ppr="", kind="paragraph", extra=""):
    return (f'<w:style w:type="{kind}" w:styleId="{style}"><w:name w:val="{name}"/><w:basedOn w:val="{based}"/>'
            f'{after}{extra}<w:qFormat/>{ppr}<w:rPr>{rpr}</w:rPr></w:style>')


def document(upstream, letter=False):
    """Upstream's blank .docx as Word 2013–2022 starts one: Calibri 11, lines 1.08 with 8 pt after,
    Calibri Light headings in the theme's blue (Word's numbers as remembered, not read from a file
    made by Word). Paper A4, or US Letter when letter=True (the app picks by the locale)."""
    nxt = '<w:next w:val="Normal"/>'
    title_font = f'<w:rFonts w:ascii="{DOC_FONT_TITLES}" w:hAnsi="{DOC_FONT_TITLES}"/>'
    blue = '<w:color w:val="2F5496" w:themeColor="accent1" w:themeShade="BF"/>'
    deep = '<w:color w:val="1F3763" w:themeColor="accent1" w:themeShade="7F"/>'

    def head(n, size, colour, before, more=""):
        return _word_style(
            f"Heading{n}", f"heading {n}", "Normal", nxt, f'{title_font}{more}{colour}<w:sz w:val="{size}"/><w:szCs w:val="{size}"/>',
            f'<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="{before}" w:after="0"/><w:outlineLvl w:val="{n - 1}"/></w:pPr>')
    styles = (head(1, 32, blue, 240) + head(2, 26, blue, 40) + head(3, 24, deep, 40) + head(4, 22, blue, 40, "<w:i/><w:iCs/>")
              + _word_style("Title", "Title", "Normal", nxt, f'{title_font}<w:spacing w:val="-10"/><w:kern w:val="28"/><w:sz w:val="56"/><w:szCs w:val="56"/>',
                            '<w:pPr><w:spacing w:after="0" w:line="240" w:lineRule="auto"/><w:contextualSpacing/></w:pPr>')
              + _word_style("Subtitle", "Subtitle", "Normal", nxt,
                            '<w:color w:val="5A5A5A" w:themeColor="text1" w:themeTint="A5"/><w:spacing w:val="15"/><w:sz w:val="22"/><w:szCs w:val="22"/>'))
    lang = '<w:lang w:val="en-US" w:eastAsia="zh-CN" w:bidi="hi-IN"/>'
    # A4 210 x 297 mm, or US Letter 8.5 x 11 in (upstream's), in twentieths of a point
    paper = '<w:pgSz w:w="12240" w:h="15840"/>' if letter else '<w:pgSz w:w="11906" w:h="16838"/>'
    return _edit(upstream, {
        "word/styles.xml": [
            ("the font", 'w:ascii="Liberation Serif" w:hAnsi="Liberation Serif"', f'w:ascii="{DOC_FONT}" w:hAnsi="{DOC_FONT}"'),
            # no fixed language: the text takes the language euoffice runs in (spelling follows it)
            ("no fixed language", lang, "", 2),
            ("11 pt (the defaults and Normal)", '<w:sz w:val="24"/>', '<w:sz w:val="22"/>', 2),
            ("11 pt (complex scripts)", '<w:szCs w:val="24"/>', '<w:szCs w:val="22"/>'),
            ("lines 1.08, 8 pt after", '<w:pPrDefault><w:pPr><w:suppressAutoHyphens w:val="true"/></w:pPr></w:pPrDefault>',
             '<w:pPrDefault><w:pPr><w:suppressAutoHyphens w:val="true"/><w:spacing w:after="160" w:line="259" w:lineRule="auto"/></w:pPr></w:pPrDefault>'),
            ("Word's headings, title, subtitle", '</w:style></w:styles>', '</w:style>' + styles + '</w:styles>'),
        ],
        "word/document.xml": [
            ("margins: 1 inch",
             '<w:pgMar w:left="1134" w:right="1134" w:gutter="0" w:header="0" w:top="1134" w:footer="0" w:bottom="1134"/>',
             '<w:pgMar w:left="1440" w:right="1440" w:gutter="0" w:header="720" w:top="1440" w:footer="720" w:bottom="1440"/>'),
            ("paper: A4, or Letter where the locale uses it", '<w:pgSz w:w="12240" w:h="15840"/>', paper),
        ],
        "word/settings.xml": [
            ("tab stops every half inch", '<w:defaultTabStop w:val="1134"/>', '<w:defaultTabStop w:val="720"/>'),
            ("no automatic hyphenation (Word's default)", '<w:autoHyphenation w:val="true"/>', '<w:autoHyphenation w:val="false"/>'),
        ],
        "word/fontTable.xml": [
            ("the font named", '<w:font w:name="Liberation Serif"><w:altName w:val="Times New Roman"/><w:charset w:val="01"/><w:family w:val="roman"/>',
             f'<w:font w:name="{DOC_FONT}"><w:charset w:val="00"/><w:family w:val="swiss"/>'),
        ],
        "word/theme/theme1.xml": [
            ("the theme's title font", '<a:majorFont><a:latin typeface="Arial" pitchFamily="0" charset="1"/>', f'<a:majorFont><a:latin typeface="{DOC_FONT_TITLES}"/>'),
            ("the theme's text font", '<a:minorFont><a:latin typeface="Arial" pitchFamily="0" charset="1"/>', f'<a:minorFont><a:latin typeface="{DOC_FONT}"/>'),
            ("the theme's colours: Office's", UPSTREAM_COLOURS, _office_colours()),
        ],
    }, "untitled.docx")


def spreadsheet(upstream, letter=False):
    """Upstream's blank .xlsx as Excel 2013–2022 starts one: Calibri 11, rows 15 pt high, columns 8.43
    wide, Office's theme colours. Paper A4, or US Letter when letter=True (the app picks by the locale)."""
    return _edit(upstream, {
        "xl/styles.xml": [
            ("the font", '<sz val="10"/><name val="Arial"/>', f'<sz val="11"/><name val="{FONT_CELLS}"/>', 4),
        ],
        "xl/worksheets/sheet1.xml": [
            # 8.43 characters as Excel shows it is 9.140625 in the file for a 7-pixel digit ((8.43*7+5)/7)
            ("rows and columns as Excel's", 'defaultColWidth="11.53515625" defaultRowHeight="12.8"',
             'defaultColWidth="9.140625" defaultRowHeight="15"'),
            # Excel's paper codes: 9 = A4, 1 = Letter (upstream's)
            ("paper: A4, or Letter where the locale uses it", '<pageSetup paperSize="1" ',
             '<pageSetup paperSize="%d" ' % (1 if letter else 9)),
        ],
        "xl/theme/theme1.xml": [
            ("the theme's fonts", '<a:latin typeface="Arial" pitchFamily="0" charset="1"/>', f'<a:latin typeface="{FONT_CELLS}"/>', 2),
            ("the theme's colours: Office's", UPSTREAM_COLOURS, _office_colours()),
        ],
    }, "untitled.xlsx")


def upstream_blank(tree, kind):
    r = subprocess.run(["git", "-C", tree, "show", f"HEAD:android/templates/untitled.{kind}"], capture_output=True)
    if r.returncode != 0:
        sys.exit(f"upstream has no android/templates/untitled.{kind} at this release: mend the layer (euoffice/CLAUDE.md)")
    return r.stdout


if __name__ == "__main__":
    if len(sys.argv) != 3: sys.exit(__doc__)
    tree, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    for name, data in (("Presentation.pptx", presentation()),
                       ("Presentation-layouts.pptx", presentation(("title", "tx", "secHead", "twoObj", "titleOnly", "blank"))),
                       ("TextDocument.docx", document(upstream_blank(tree, "docx"))),
                       ("TextDocument-Letter.docx", document(upstream_blank(tree, "docx"), letter=True)),
                       ("Spreadsheet.xlsx", spreadsheet(upstream_blank(tree, "xlsx"))),
                       ("Spreadsheet-Letter.xlsx", spreadsheet(upstream_blank(tree, "xlsx"), letter=True))):
        open(os.path.join(out, name), "wb").write(data)
        print(f"{name}: {len(data)} bytes")
