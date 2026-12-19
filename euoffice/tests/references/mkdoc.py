"""A made-up paper for the References panel's checks: typed citations (one year wrong, one missing from the list),
a heading, a reference list in APA. Works invented. Run: python3 -I mkdoc.py out.docx [long]  (long: past the 60,000 letters the editor hands over at once)"""
import sys, zipfile
from xml.sax.saxutils import escape
ct = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'''
rels = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>'''
def p(t, bold=False):
    look = '<w:rPr><w:b/></w:rPr>' if bold else ''
    return f'<w:p><w:r>{look}<w:t xml:space="preserve">{escape(t)}</w:t></w:r></w:p>'
body = [
    p('Estuaries remember', True),
    p('Sediment keeps a record of the tides (Okafor et al., 2019). Tanaka (2017) calls this a slow archive.'),
    p('Others ask why archives forget (Brandt & Tanaka, 2021), and the north was counted too (Novak, 2016).'),
    p('Here a new citation goes in: '),
    *([p('Filler sentence about tides and rivers, written to make the paper long enough. ' * 12) for _ in range(80)] if 'long' in sys.argv[2:] else []),
    p('References', True),
    p('Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.'),
    p('Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.'),
    p('Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.'),
]
doc = f'''<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>{''.join(body)}<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>'''
with zipfile.ZipFile(sys.argv[1], 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('[Content_Types].xml', ct); z.writestr('_rels/.rels', rels); z.writestr('word/document.xml', doc)
