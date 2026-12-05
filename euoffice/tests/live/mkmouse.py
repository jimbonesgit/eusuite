# mkmouse.py <outdir>: the pass-13 mouse deck (our own; never Jim's). 16:9, 33.867 x 19.05 cm.
#  1 "Objects": two pictures, a rectangle, an ellipse, a text box (PowerPoint's click model, multi-select, resize)
#  2 "Overflow": a text box whose text runs below its frame (no autofit), a box with shrink-on-overflow (point 10)
#  3 "Off the slide": a text box hanging off the right edge, a picture off the bottom (points 11, 12)
#  4 "Line and table": a line (endpoint pointer), a table (contextual tabs)
#  5 "Crop": one picture to crop (point 9)
import sys
sys.path.insert(0, '/home/jim/Documents/GitHub/measure/euoffice/tests/fidelity')
from corpus import *

d = Deck("mouse_test")
d.add_part("ppt/media/image1.png", png(200, 100), None); d.defaults["png"] = "image/png"
IMG = [("rIdImg", "image", "../media/image1.png", False)]


def pic(ids, name, geo, crop=""):
    i = ids()
    return (f'<p:pic><p:nvPicPr><p:cNvPr id="{i}" name="{name}"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>'
            f'<p:blipFill><a:blip r:embed="rIdImg"/>{crop}<a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>{xfrm(*geo)}'
            f'<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>')


def shape(ids, name, geo, prst, rgb):
    i = ids()
    return (f'<p:sp><p:nvSpPr><p:cNvPr id="{i}" name="{name}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr>{xfrm(*geo)}'
            f'<a:prstGeom prst="{prst}"><a:avLst/></a:prstGeom>{solid(rgb)}</p:spPr></p:sp>')


def tbox(ids, name, geo, paras, bodypr='<a:bodyPr wrap="square" rtlCol="0"><a:noAutofit/></a:bodyPr>', sz=2400):
    i = ids()
    ps = "".join(f'<a:p><a:r><a:rPr lang="en-US" sz="{sz}" dirty="0"/><a:t>{t}</a:t></a:r></a:p>' for t in paras)
    return (f'<p:sp><p:nvSpPr><p:cNvPr id="{i}" name="{name}"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr>{xfrm(*geo)}'
            f'<a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody>{bodypr}<a:lstStyle/>{ps}</p:txBody></p:sp>')


def title(ids, t):
    return sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body([t]))[0]


ids = Ids()
d.slide("titleOnly" if "titleOnly" in d.layouts else "obj",
        title(ids, "Objects")
        + pic(ids, "Picture A", (cm(2), cm(5), cm(8), cm(4)))
        + pic(ids, "Picture B", (cm(12), cm(5), cm(6), cm(3)))
        + shape(ids, "Rectangle", (cm(20), cm(5), cm(5), cm(3)), "rect", "4472C4")
        + shape(ids, "Ellipse", (cm(27), cm(5), cm(4), cm(4)), "ellipse", "ED7D31")
        + tbox(ids, "TextBox", (cm(2), cm(12), cm(14), cm(3)), ["Click into this text", "and a second line here"]),
        rels=IMG)
ids = Ids()
d.slide("titleOnly" if "titleOnly" in d.layouts else "obj",
        title(ids, "Overflow")
        # four lines of 24 pt in a frame tall enough for two: the last two hang below the frame
        + tbox(ids, "Overflowing", (cm(2), cm(5), cm(14), cm(2.2)), ["First line of text", "Second line of text", "Third line of text", "Bottom line of text"])
        + tbox(ids, "Shrinking", (cm(18), cm(5), cm(14), cm(3)), ["Shrink first line", "Shrink second line", "Shrink third line", "Shrink bottom line"],
               bodypr='<a:bodyPr wrap="square" rtlCol="0"><a:normAutofit fontScale="62500" lnSpcReduction="20000"/></a:bodyPr>'),
        rels=IMG)
ids = Ids()
d.slide("titleOnly" if "titleOnly" in d.layouts else "obj",
        title(ids, "Off the slide")
        + tbox(ids, "Hanging right", (cm(26), cm(6), cm(12), cm(3)), ["This box hangs off the right edge", "second line"],
               bodypr='<a:bodyPr wrap="square" rtlCol="0"><a:noAutofit/></a:bodyPr>')
        + pic(ids, "Below the slide", (cm(4), cm(16), cm(8), cm(4))),
        rels=IMG)
ids = Ids()
li = ids()
line = (f'<p:cxnSp><p:nvCxnSpPr><p:cNvPr id="{li}" name="Line"/><p:cNvCxnSpPr/><p:nvPr/></p:nvCxnSpPr><p:spPr>{xfrm(cm(2), cm(6), cm(10), cm(4))}'
        f'<a:prstGeom prst="line"><a:avLst/></a:prstGeom><a:ln w="38100">{solid("000000")}</a:ln></p:spPr></p:cxnSp>')
cols = [cm(4)] * 3
cell = lambda t: f'<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="1800" dirty="0"/><a:t>{t}</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>'
trs = "".join(f'<a:tr h="{cm(1.2)}">' + "".join(cell(f"r{r}c{c}") for c in range(3)) + "</a:tr>" for r in range(3))
ti = ids()
tbl = (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{ti}" name="Table"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/>'
       f'</p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x="{cm(16)}" y="{cm(5)}"/><a:ext cx="{sum(cols)}" cy="{cm(3.6)}"/></p:xfrm>'
       f'<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr firstRow="1"/>'
       f'<a:tblGrid>{"".join(f"<a:gridCol w={chr(34)}{c}{chr(34)}/>" for c in cols)}</a:tblGrid>{trs}</a:tbl></a:graphicData></a:graphic></p:graphicFrame>')
d.slide("titleOnly" if "titleOnly" in d.layouts else "obj", title(ids, "Line and table") + line + tbl)
ids = Ids()
d.slide("titleOnly" if "titleOnly" in d.layouts else "obj",
        title(ids, "Crop") + pic(ids, "To crop", (cm(6), cm(5), cm(16), cm(8))), rels=IMG)
d.write(sys.argv[1])
