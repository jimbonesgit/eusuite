"""Two decks for the table checks (pass 13b): A has a table as PowerPoint writes one (Medium Style 2 –
Accent 1, cell text 14 pt with sz on the runs; a second table whose runs carry no size, so the size is the
master's otherStyle 18 pt, as many decks have), B is another deck (another master: otherStyle 18 pt, no
tableStyles part)."""
import sys, os
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fidelity"))
from corpus import *

def table(ids, name, y, rows, sz, rowh, style):
    def cell(t):
        rpr = f'<a:rPr lang="en-US" sz="{sz}" dirty="0"/>' if sz else '<a:rPr lang="en-US" dirty="0"/>'
        return f'<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r>{rpr}<a:t>{t}</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>'
    cols = [cm(6), cm(4), cm(4), cm(6)]
    grid = "".join(f'<a:gridCol w="{c}"/>' for c in cols)
    trs = "".join(f'<a:tr h="{rowh}">' + "".join(cell(c) for c in r) + "</a:tr>" for r in rows)
    i = ids()
    return (f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="{i}" name="{name}"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/>'
            f'</p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x="{cm(2)}" y="{cm(y)}"/><a:ext cx="{sum(cols)}" cy="{rowh * len(rows)}"/></p:xfrm>'
            f'<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr firstRow="1" bandRow="1">'
            f'<a:tableStyleId>{style}</a:tableStyleId></a:tblPr><a:tblGrid>{grid}</a:tblGrid>{trs}</a:tbl></a:graphicData></a:graphic></p:graphicFrame>')

STYLE = "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}"
ROWS = [["Region", "Q1", "Q2", "Note"], ["North", "12", "15", "up"], ["South", "9", "8", "down"], ["East", "14", "14", "flat"]]

def deck_a(out):
    d = Deck("tables_a"); ids = Ids()
    d.add_part("ppt/tableStyles.xml", table_styles(STYLE), CT + "presentationml.tableStyles+xml")
    d.pres_rels.append(("rIdTS", "tableStyles", "tableStyles.xml"))
    t = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Tables"]))[0]
    # PowerPoint's own row height for 14 pt text: 0.37 in = 338328 EMU
    d.slide("titleOnly" if "titleOnly" in d.layouts else "obj",
            t + table(ids, "Sized table", 4, ROWS, 1400, 338328, STYLE) + table(ids, "Unsized table", 9, ROWS, None, 370840, STYLE))
    d.write(out)

def deck_b(out):
    d = Deck("tables_b", major="Arial", minor="Arial"); ids = Ids()
    t = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Another deck"]))[0]
    b = sp(ids, "Content Placeholder 2", None, ph='<p:ph idx="1"/>', txbody=body(["One", "Two"]))[0]
    d.slide("obj", t + b)
    d.slide("obj", t + b)
    d.write(out)

if __name__ == "__main__":
    deck_a(sys.argv[1]); deck_b(sys.argv[1])
