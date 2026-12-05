import sys
sys.path.insert(0, '/home/jim/Documents/GitHub/measure/euoffice/tests/fidelity')
from corpus import *
d = Deck("caret_test")
d.add_part("ppt/media/image1.png", png(64, 36), None); d.defaults["png"] = "image/png"
def box(ids, name, y, text, rgb):
    return sp(ids, name, (cm(2), cm(y), cm(22), cm(2.2)), txBox=True,
              txbody=body([para(run(text, f' sz="2800"><a:solidFill><a:srgbClr val="{rgb}"/></a:solidFill>'))], '<a:bodyPr wrap="square"/>'))[0]
def bg(rgb): return f'<p:bg><p:bgPr><a:solidFill><a:srgbClr val="{rgb}"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>'
for name, b, fg, rels in [("Light slide", bg("FFFFFF"), "000000", None), ("Dark slide", bg("000000"), "FFFFFF", None),
                          ("Grey slide", bg("808080"), "000000", None),
                          ("Picture slide", '<p:bg><p:bgPr><a:blipFill><a:blip r:embed="rIdImg"/><a:stretch><a:fillRect/></a:stretch></a:blipFill><a:effectLst/></p:bgPr></p:bg>', "FFFFFF", [("rIdImg", "image", "../media/image1.png", False)])]:
    ids = Ids()
    t = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body([para(run(name, f'><a:solidFill><a:srgbClr val="{fg}"/></a:solidFill>'))]))[0]
    d.slide("obj", t + box(ids, "TextBox A", 6, "Click here into this text box words", fg) + box(ids, "TextBox B", 10, "Second box with more words to select", fg), bg=b, rels=rels)
d.write(sys.argv[1])
# group deck
g = Deck("group_test")
ids = Ids()
t = sp(ids, "Title 1", None, ph='<p:ph type="title"/>', txbody=body(["Group slide"]))[0]
inner = box(ids, "GBox A", 6, "Grouped text box words here", "000000") + box(ids, "GBox B", 10, "Other grouped box words", "000000")
gi = ids()
grp = (f'<p:grpSp><p:nvGrpSpPr><p:cNvPr id="{gi}" name="Group 9"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr>'
       f'<a:xfrm><a:off x="{cm(2)}" y="{cm(6)}"/><a:ext cx="{cm(22)}" cy="{cm(6.2)}"/><a:chOff x="{cm(2)}" y="{cm(6)}"/><a:chExt cx="{cm(22)}" cy="{cm(6.2)}"/></a:xfrm></p:grpSpPr>'
       + inner + '</p:grpSp>')
g.slide("obj", t + grp, bg=bg("FFFFFF"))
g.write(sys.argv[1])
