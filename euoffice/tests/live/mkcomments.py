"""A made-up text document with two comments, by the names given.   python3 mkcomments.py OUT.docx "Name" ["Other name"]   (FAR=1: pages of text between them)"""
import os, sys, zipfile
FAR = "<w:p><w:r><w:t>A line of a long document.</w:t></w:r></w:p>" * 150 if os.environ.get("FAR") else ""
names = (sys.argv[2:] + ["Somebody Else"])[:2]
W = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
T = "application/vnd.openxmlformats-officedocument.wordprocessingml."
R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
P = "http://schemas.openxmlformats.org/package/2006/"
X = '<?xml version="1.0" encoding="UTF-8"?>'
with zipfile.ZipFile(sys.argv[1], "w") as z:
    z.writestr("[Content_Types].xml", f'{X}<Types xmlns="{P}content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="{T}document.main+xml"/><Override PartName="/word/comments.xml" ContentType="{T}comments+xml"/></Types>')
    z.writestr("_rels/.rels", f'{X}<Relationships xmlns="{P}relationships"><Relationship Id="rId1" Type="{R}/officeDocument" Target="word/document.xml"/></Relationships>')
    z.writestr("word/_rels/document.xml.rels", f'{X}<Relationships xmlns="{P}relationships"><Relationship Id="rId1" Type="{R}/comments" Target="comments.xml"/></Relationships>')
    z.writestr("word/comments.xml", f'{X}<w:comments {W}>' + "".join(f'<w:comment w:id="{i}" w:author="{n}" w:date="2026-12-0{i + 1}T10:00:00Z"><w:p><w:r><w:t>Made-up comment {i + 1}</w:t></w:r></w:p></w:comment>' for i, n in enumerate(names)) + "</w:comments>")
    z.writestr("word/document.xml", f'{X}<w:document {W}><w:body>' + "".join(f'<w:p><w:r><w:t xml:space="preserve">Before it </w:t></w:r><w:commentRangeStart w:id="{i}"/><w:r><w:t>the place of comment {i + 1}</w:t></w:r><w:commentRangeEnd w:id="{i}"/><w:r><w:commentReference w:id="{i}"/></w:r></w:p>' + FAR for i in range(2)) + "</w:body></w:document>")
