"""The same for a sheet and a deck (two slides, a comment on each; a comment on each of two sheets).   python3 mkcomments_more.py OUT.xlsx|OUT.pptx"""
import sys, zipfile, shutil, os
out = sys.argv[1]
if out.endswith("xlsx"):
    X = '<?xml version="1.0" encoding="UTF-8"?>'; M = 'xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"'; T = "application/vnd.openxmlformats-officedocument.spreadsheetml."
    R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"; P = "http://schemas.openxmlformats.org/package/2006/"
    rels = lambda *r: f'{X}<Relationships xmlns="{P}relationships">' + "".join(f'<Relationship Id="rId{i + 1}" Type="{R}/{t}" Target="{g}"/>' for i, (t, g) in enumerate(r)) + "</Relationships>"
    with zipfile.ZipFile(out, "w") as z:
        z.writestr("[Content_Types].xml", f'{X}<Types xmlns="{P}content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="{T}sheet.main+xml"/>' + "".join(f'<Override PartName="/xl/worksheets/sheet{k}.xml" ContentType="{T}worksheet+xml"/><Override PartName="/xl/comments{k}.xml" ContentType="{T}comments+xml"/>' for k in (1, 2)) + "</Types>")
        z.writestr("_rels/.rels", rels(("officeDocument", "xl/workbook.xml")))
        z.writestr("xl/_rels/workbook.xml.rels", rels(("worksheet", "worksheets/sheet1.xml"), ("worksheet", "worksheets/sheet2.xml")))
        z.writestr("xl/workbook.xml", f'{X}<workbook {M} xmlns:r="{R}"><sheets><sheet name="One" sheetId="1" r:id="rId1"/><sheet name="Two" sheetId="2" r:id="rId2"/></sheets></workbook>')
        for k in (1, 2):
            z.writestr(f"xl/worksheets/sheet{k}.xml", f'{X}<worksheet {M}><sheetData><row r="2"><c r="B2" t="inlineStr"><is><t>cell</t></is></c></row></sheetData></worksheet>')
            z.writestr(f"xl/worksheets/_rels/sheet{k}.xml.rels", rels(("comments", f"../comments{k}.xml")))
            z.writestr(f"xl/comments{k}.xml", f'{X}<comments {M}><authors><author>Ada Example</author></authors><commentList><comment ref="B2" authorId="0"><text><r><t>Made-up comment {k}</t></r></text></comment></commentList></comments>')
else:
    from pptx import Presentation
    p = Presentation()
    for i in range(2): p.slides.add_slide(p.slide_layouts[5]).shapes.title.text = f"Slide {i + 1}"
    p.save(out + ".t")
    R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"; N = 'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"'; X = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
    with zipfile.ZipFile(out + ".t") as i, zipfile.ZipFile(out, "w") as o:
        for n in i.namelist():
            d = i.read(n).decode("utf8") if n.endswith(("xml", "rels")) else i.read(n)
            if n == "[Content_Types].xml":
                d = d.replace("</Types>", '<Override PartName="/ppt/commentAuthors.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.commentAuthors+xml"/>' + "".join(f'<Override PartName="/ppt/comments/comment{k}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.comments+xml"/>' for k in (1, 2)) + "</Types>")
            if n == "ppt/_rels/presentation.xml.rels": d = d.replace("</Relationships>", f'<Relationship Id="rId900" Type="{R}/commentAuthors" Target="commentAuthors.xml"/></Relationships>')
            for k in (1, 2):
                if n == f"ppt/slides/_rels/slide{k}.xml.rels": d = d.replace("</Relationships>", f'<Relationship Id="rId900" Type="{R}/comments" Target="../comments/comment{k}.xml"/></Relationships>')
            o.writestr(n, d)
        o.writestr("ppt/commentAuthors.xml", f'{X}<p:cmAuthorLst {N}><p:cmAuthor id="0" name="Ada Example" initials="AE" lastIdx="2" clrIdx="0"/></p:cmAuthorLst>')
        for k in (1, 2): o.writestr(f"ppt/comments/comment{k}.xml", f'{X}<p:cmLst {N}><p:cm authorId="0" dt="2026-12-0{k}T10:00:00.000" idx="{k}"><p:pos x="100" y="100"/><p:text>Made-up comment {k}</p:text></p:cm></p:cmLst>')
    os.remove(out + ".t")
