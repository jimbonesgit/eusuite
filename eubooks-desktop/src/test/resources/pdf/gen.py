#!/usr/bin/env python3
"""Made-up PDFs that look like real ones, for eubooks' PDF-to-book tests (docs/EUBOOKS.md §6).

Every word here is invented; nothing is anyone's book. Writes flat OpenDocument files which LibreOffice
turns into PDFs (run under scripts/eu-run), and one scan drawn with PIL.

  gen.py <out folder>           writes the .fodt sources (and scan.pdf)
  gen.py <out folder> pages     reads <out>/*.txt (pdftotext of a first pass) and writes them again with the
                                contents pages' numbers right
"""
import base64, io, os, random, re, sys
from xml.sax.saxutils import escape

NS = ('xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" '
      'xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" '
      'xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" '
      'xmlns:xlink="http://www.w3.org/1999/xlink" xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0" '
      'xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:meta="urn:oasis:names:tc:opendocument:xmlns:meta:1.0"')


def doc(title, author, lang, styles, auto, masters, body):
    return (f'<?xml version="1.0" encoding="UTF-8"?>\n<office:document {NS} office:version="1.3" office:mimetype="application/vnd.oasis.opendocument.text">'
            f'<office:meta><dc:title>{escape(title)}</dc:title><meta:initial-creator>{escape(author)}</meta:initial-creator><dc:creator>{escape(author)}</dc:creator><dc:language>{lang}</dc:language></office:meta>'
            f'<office:styles>{styles}</office:styles><office:automatic-styles>{auto}</office:automatic-styles><office:master-styles>{masters}</office:master-styles>'
            f'<office:body><office:text>{body}</office:text></office:body></office:document>')


def pstyle(name, parent=None, para='', text='', extra='', inner=''):
    p = f' style:parent-style-name="{parent}"' if parent else ''
    return (f'<style:style style:name="{name}" style:family="paragraph"{p}{extra}><style:paragraph-properties {para}>{inner}</style:paragraph-properties>'
            f'<style:text-properties {text}/></style:style>')


TSTYLES = ('<style:style style:name="I" style:family="text"><style:text-properties fo:font-style="italic"/></style:style>'
           '<style:style style:name="B" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style>'
           '<style:style style:name="SC" style:family="text"><style:text-properties fo:font-variant="small-caps"/></style:style>'
           '<style:style style:name="Sup" style:family="text"><style:text-properties style:text-position="super 58%"/></style:style>')

_fn = [0]


def cap(s): return s[:1].upper() + s[1:]

def inline(s):
    """*italic*, **bold**, ^raised^, [[fn:a footnote]], \\t a tab."""
    out = escape(s)
    def note(m):
        _fn[0] += 1
        return (f'<text:note text:id="ftn{_fn[0]}" text:note-class="footnote"><text:note-citation>{_fn[0]}</text:note-citation>'
                f'<text:note-body><text:p text:style-name="Footnote">{inline_plain(m.group(1))}</text:p></text:note-body></text:note>')
    out = re.sub(r'\[\[fn:(.*?)\]\]', note, out)
    return inline_plain(out, esc=False)


def inline_plain(s, esc=False):
    out = escape(s) if esc else s
    out = re.sub(r'\*\*(.+?)\*\*', r'<text:span text:style-name="B">\1</text:span>', out)
    out = re.sub(r'\*(.+?)\*', r'<text:span text:style-name="I">\1</text:span>', out)
    out = re.sub(r'\^(.+?)\^', r'<text:span text:style-name="Sup">\1</text:span>', out)
    return out.replace('\t', '<text:tab/>')


def p(style, s):
    return f'<text:p text:style-name="{style}">{inline(s)}</text:p>'


def h(style, level, s):
    return f'<text:h text:style-name="{style}" text:outline-level="{level}">{inline(s)}</text:h>'


def png(draw_fn, w, h_):
    from PIL import Image, ImageDraw
    im = Image.new('RGB', (w, h_), 'white'); draw_fn(ImageDraw.Draw(im), w, h_)
    b = io.BytesIO(); im.save(b, 'PNG', optimize=True); return base64.b64encode(b.getvalue()).decode()


def picture(style, data, w_cm, h_cm, name):
    return (f'<text:p text:style-name="{style}"><draw:frame draw:name="{name}" text:anchor-type="as-char" svg:width="{w_cm}cm" svg:height="{h_cm}cm">'
            f'<draw:image><office:binary-data>{data}</office:binary-data></draw:image></draw:frame></text:p>')


# ── made-up prose ───────────────────────────────────────────────────────────

WHO = ['Mara', 'Tobias', 'the old ferryman', 'Mrs Ellery', 'the boy', 'her brother', 'the schoolmaster', 'the younger sister', 'the doctor', 'Captain Orrin']
DID = ['walked slowly along', 'remembered', 'had never quite forgiven', 'watched', 'spoke quietly about', 'turned away from', 'waited beside',
       'could not find', 'had long suspected', 'wrote at length about', 'was unaccountably frightened of', 'thought constantly about']
WHAT = ['the harbour wall', 'the letter from Antwerp', 'an unfinished conversation', "the lamplighter's daughter", 'the long road to Kesterholm',
        'a circumstance nobody had foreseen', 'the extraordinarily patient shopkeeper', 'the consequences of that afternoon',
        "the instrument-maker's workshop", 'an understanding between the families', 'the whitewashed observatory', 'the half-forgotten inheritance']
THEN = ['while the tide went out', 'as though nothing whatever had happened', 'and the afternoon grew unaccountably cold',
        'before the bells had finished ringing', 'although it was nearly midnight', 'with a carefulness that surprised everyone',
        'until the lamps were lit along the embankment', 'because there was nothing else to be done', 'and for a considerable time nobody spoke',
        'which was characteristic of the whole neighbourhood', 'notwithstanding the disappointment of the morning']
SAID = ['“I never said anything of the kind,”', '“You will understand it differently tomorrow,”', '“There is no going back across the water,”',
        '“Was it really so extraordinary?”', '“Nobody asked the ferryman,”', '“Then we shall have to wait,”']
SHIP = ['the *Marguerite*', 'the *Northern Star*', '*The Kesterholm Gazette*']


def sentence(r):
    k = r.random()
    if k < 0.12: return f'{r.choice(SAID)} said {r.choice(WHO)}.'
    if k < 0.2: return f'{cap(r.choice(WHO))} {r.choice(DID)} {r.choice(SHIP)}, {r.choice(THEN)}.'
    if k < 0.3: return f'It was {r.choice(["not", "*not*", "hardly", "certainly"])} what {r.choice(WHO)} had expected; {r.choice(WHO)} {r.choice(DID)} {r.choice(WHAT)}.'
    if k < 0.4: return f'{cap(r.choice(WHO))} {r.choice(DID)} {r.choice(WHAT)}.'
    return f'{cap(r.choice(WHO))} {r.choice(DID)} {r.choice(WHAT)}, {r.choice(THEN)}.'


def para(r, n=None):
    return ' '.join(sentence(r) for _ in range(n or r.randint(3, 7)))


def page_of(txt_pages, heading, after=0):
    key = re.sub(r'\W+', ' ', heading).strip().lower()
    for i, t in enumerate(txt_pages):
        if i < after: continue
        if key in re.sub(r'\W+', ' ', t).lower(): return i + 1
    return 0


# ── the novel ───────────────────────────────────────────────────────────────

def novel(pages=None):
    _fn[0] = 0
    r = random.Random(7)
    font = 'fo:font-family="Linux Libertine O" fo:font-size="10.5pt" fo:language="en" fo:country="GB" fo:hyphenate="true" fo:hyphenation-remain-char-count="2" fo:hyphenation-push-char-count="2"'
    styles = (
        f'<style:default-style style:family="paragraph"><style:paragraph-properties fo:orphans="2" fo:widows="2"/><style:text-properties {font}/></style:default-style>'
        + pstyle('Standard', None, 'fo:text-align="justify" fo:text-indent="0.45cm" fo:line-height="13.5pt"')
        + pstyle('First', 'Standard', 'fo:text-indent="0cm"')
        + pstyle('Drop', 'First', '', inner='<style:drop-cap style:lines="3" style:length="1" style:distance="0.05cm"/>')
        + pstyle('Break', 'Standard', 'fo:text-align="center" fo:text-indent="0cm" fo:margin-top="0.35cm" fo:margin-bottom="0.35cm"')
        + pstyle('Footnote', 'Standard', 'fo:text-indent="0cm" fo:line-height="10.5pt"', 'fo:font-size="8.5pt"')
        + pstyle('Head', None, 'fo:text-align="center"', 'fo:font-size="8.5pt" fo:font-style="italic"')
        + pstyle('Foot', None, 'fo:text-align="center"', 'fo:font-size="9pt"')
        + pstyle('TitleBig', None, 'fo:text-align="center" fo:margin-top="4.5cm" fo:margin-bottom="0.6cm"', 'fo:font-size="26pt"')
        + pstyle('TitleSub', None, 'fo:text-align="center" fo:margin-bottom="5cm"', 'fo:font-size="13pt" fo:font-style="italic"')
        + pstyle('TitleBy', None, 'fo:text-align="center"', 'fo:font-size="14pt"')
        + pstyle('Small', None, 'fo:text-align="start" fo:margin-bottom="0.2cm" fo:break-before="page"', 'fo:font-size="8.5pt"')
        + pstyle('Small2', None, 'fo:text-align="start" fo:margin-bottom="0.2cm"', 'fo:font-size="8.5pt"')
        + pstyle('ContentsHead', None, 'fo:text-align="center" fo:margin-top="1.5cm" fo:margin-bottom="1cm" fo:break-before="page"', 'fo:font-size="16pt"')
        + pstyle('ContentsPart', None, 'fo:margin-top="0.4cm" fo:margin-bottom="0.1cm"', 'fo:font-variant="small-caps"',
                 inner='<style:tab-stops><style:tab-stop style:position="10.3cm" style:type="right"/></style:tab-stops>')
        + pstyle('ContentsLine', None, 'fo:margin-left="0.5cm"', '', inner='<style:tab-stops><style:tab-stop style:position="9.8cm" style:type="right"/></style:tab-stops>')
        + pstyle('Part', None, 'fo:text-align="center" fo:margin-top="5cm" fo:margin-bottom="0.5cm"', 'fo:font-size="20pt" fo:letter-spacing="0.08cm"',
                 extra=' style:master-page-name="Opening" style:default-outline-level="1"')
        + pstyle('PartName', None, 'fo:text-align="center"', 'fo:font-size="14pt" fo:font-style="italic"')
        + pstyle('ChapNo', None, 'fo:text-align="center" fo:margin-top="2.2cm" fo:margin-bottom="0.3cm"', 'fo:font-size="11pt" fo:letter-spacing="0.06cm"',
                 extra=' style:master-page-name="Opening"')
        + pstyle('Chap', None, 'fo:text-align="center" fo:margin-bottom="1.1cm"', 'fo:font-size="17pt" fo:font-style="italic"', extra=' style:default-outline-level="2"')
        + TSTYLES)
    auto = ('<style:page-layout style:name="pm" style:page-usage="mirrored"><style:page-layout-properties fo:page-width="13.97cm" fo:page-height="21.59cm" '
            'fo:margin-top="1.5cm" fo:margin-bottom="1.4cm" fo:margin-left="1.9cm" fo:margin-right="1.6cm">'
            '<style:footnote-sep style:width="0.018cm" style:distance-before-sep="0.25cm" style:distance-after-sep="0.15cm" style:rel-width="25%"/></style:page-layout-properties>'
            '<style:header-style><style:header-footer-properties fo:min-height="0.8cm" fo:margin-bottom="0.45cm"/></style:header-style>'
            '<style:footer-style><style:header-footer-properties fo:min-height="0.7cm" fo:margin-top="0.4cm"/></style:footer-style></style:page-layout>'
            '<style:page-layout style:name="pt"><style:page-layout-properties fo:page-width="13.97cm" fo:page-height="21.59cm" fo:margin-top="1.5cm" fo:margin-bottom="1.4cm" fo:margin-left="1.9cm" fo:margin-right="1.6cm"/></style:page-layout>')
    masters = ('<style:master-page style:name="Standard" style:page-layout-name="pm">'
               '<style:header><text:p text:style-name="Head"><text:chapter text:display="name" text:outline-level="2"/></text:p></style:header>'
               '<style:header-left><text:p text:style-name="Head">The Tide at Kesterholm</text:p></style:header-left>'
               '<style:footer><text:p text:style-name="Foot"><text:page-number text:select-page="current"/></text:p></style:footer></style:master-page>'
               '<style:master-page style:name="Opening" style:page-layout-name="pm" style:next-style-name="Standard">'
               '<style:footer><text:p text:style-name="Foot"><text:page-number text:select-page="current"/></text:p></style:footer></style:master-page>'
               '<style:master-page style:name="Front" style:page-layout-name="pt" style:next-style-name="Front"/>')
    parts = [('Part One', 'The Outgoing Water', ['The Letter from Antwerp', 'What the Ferryman Knew', 'A Conversation Unfinished']),
             ('Part Two', 'The Returning Water', ['The Observatory', 'Kesterholm in Winter', 'The *Marguerite* Comes Home'])]
    notes = ['The *Gazette* was printed on Thursdays, and reached the outer villages by the Saturday.',
             'So the ferryman said afterwards; the harbour books do not agree with him, and give the hour as nearly eleven.',
             'An old measure of the district, something under two English miles.',
             'The observatory was pulled down in the following spring, and nothing remains of it but the foundations.',
             'See the earlier account of the same evening.']
    b = []
    b.append('<text:p text:style-name="TitleBigF">The Tide at Kesterholm</text:p>' + p('TitleSub', 'A Novel in Two Parts') + p('TitleBy', 'Ada Example'))
    b.append(p('Small', 'First published in this made-up edition for the tests of eubooks.') + p('Small2', 'Every name, place and event in it is invented. Nothing here is taken from any book.')
             + p('Small2', 'Set in Linux Libertine.'))
    b.append(p('ContentsHead', 'Contents'))
    n = 0
    for (pn, pname, chs) in parts:
        b.append(p('ContentsPart', f'{pn}: {pname}\t{(pages or {}).get(pname, 0)}'))
        for c in chs:
            n += 1
            b.append(p('ContentsLine', f'{n}. {c}\t{(pages or {}).get(re.sub("[*]", "", c), 0)}'))
    n = 0; fn = iter(notes)
    for (pn, pname, chs) in parts:
        b.append(h('Part', 1, pn.upper()) + p('PartName', pname))
        for c in chs:
            n += 1
            b.append(p('ChapNo', f'CHAPTER {["ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX"][n - 1]}') + h('Chap', 2, c))
            paras = [para(r) for _ in range(r.randint(17, 22))]
            # a footnote or two in the chapter, after a word in mid-sentence and at a sentence's end
            if n in (1, 2, 4, 5):
                i = 3; s = paras[i]; cut = s.index(',') if ',' in s else len(s) - 1
                paras[i] = s[:cut] + f'[[fn:{next(fn)}]]' + s[cut:]
            if n == 2:
                paras[9] = paras[9][:-1] + f'.[[fn:{next(fn)}]]'
            b.append(p('Drop', paras[0]))
            for i, t in enumerate(paras[1:], 1):
                if i == 8: b.append(p('Break', '* * *')); b.append(p('First', t))
                else: b.append(p('Standard', t))
    body = ''.join(b)
    auto += pstyle('TitleBigF', 'TitleBig', '', extra=' style:master-page-name="Front"')
    return doc('The Tide at Kesterholm', 'Ada Example', 'en-GB', styles, auto, masters, body), \
        [pname for (_, pname, _) in parts] + [re.sub('[*]', '', c) for (_, _, chs) in parts for c in chs]


# ── the non-fiction book ────────────────────────────────────────────────────

TOPIC = ['the orchard', 'a young tree', 'the grower', 'the rootstock', 'a late frost', 'the prevailing wind', 'the soil', 'a careful record', 'the first season', 'the harvest']
TDID = ['determines', 'is rarely improved by', 'depends on', 'must be weighed against', 'should be measured before', 'is often mistaken for', 'gradually changes', 'does not replace']
TWHAT = ['the spacing between rows', 'the choice of variety', 'the drainage of the lower ground', 'the timing of the winter pruning', 'the yield of the following year',
         'the management of the understorey', 'a systematic programme of observation', 'the disappointment of an inexperienced grower', 'the establishment of a windbreak']
TTHEN = ['particularly in exposed situations', 'as the following sections show', 'although the evidence is incomplete', 'whatever the catalogue may say',
         'and the difference is considerable', 'which is seldom acknowledged', 'at least in the first five years', 'provided that the ground has been prepared']


def tsent(r):
    k = r.random()
    if k < 0.15: return f'In practice, {r.choice(TOPIC)} {r.choice(TDID)} {r.choice(TWHAT)}.'
    if k < 0.3: return f'{cap(r.choice(TOPIC))} {r.choice(TDID)} {r.choice(TWHAT)}; {r.choice(TOPIC)} {r.choice(TDID)} {r.choice(TWHAT)}.'
    return f'{cap(r.choice(TOPIC))} {r.choice(TDID)} {r.choice(TWHAT)}, {r.choice(TTHEN)}.'


def tpara(r, n=None):
    return ' '.join(tsent(r) for _ in range(n or r.randint(3, 6)))


def chart(d, w, h_):
    d.rectangle([0, 0, w - 1, h_ - 1], outline='#444')
    vals = [30, 55, 80, 120, 95, 140]
    for i, v in enumerate(vals):
        x = 60 + i * 80; d.rectangle([x, h_ - 40 - v * 2, x + 50, h_ - 40], fill='#c77a2a' if i % 2 else '#8a5a2b')
    d.line([40, h_ - 40, w - 20, h_ - 40], fill='black', width=2); d.line([40, 20, 40, h_ - 40], fill='black', width=2)


def plan(d, w, h_):
    d.rectangle([0, 0, w - 1, h_ - 1], fill='#eef3e6', outline='#444')
    for row in range(5):
        for col in range(9):
            x = 50 + col * 60; y = 40 + row * 55; d.ellipse([x - 14, y - 14, x + 14, y + 14], fill='#5b8a3a', outline='#2f4f1f')
    d.line([20, h_ - 20, w - 20, h_ - 20], fill='#7a5a3a', width=6)


def nonfiction(pages=None):
    _fn[0] = 0
    r = random.Random(11)
    font = 'fo:font-family="Gentium Book Basic" fo:font-size="11pt" fo:language="en" fo:country="GB" fo:hyphenate="true"'
    sans = 'fo:font-family="DejaVu Sans"'
    styles = (
        f'<style:default-style style:family="paragraph"><style:paragraph-properties fo:orphans="2" fo:widows="2"/><style:text-properties {font}/></style:default-style>'
        + pstyle('Standard', None, 'fo:text-align="justify" fo:margin-bottom="0.25cm" fo:line-height="15pt"')
        + pstyle('H1', None, 'fo:margin-top="1.5cm" fo:margin-bottom="0.8cm" fo:break-before="page" fo:keep-with-next="always"', f'{sans} fo:font-size="20pt" fo:font-weight="bold"', extra=' style:default-outline-level="1"')
        + pstyle('H2', None, 'fo:margin-top="0.6cm" fo:margin-bottom="0.3cm" fo:keep-with-next="always"', f'{sans} fo:font-size="14pt" fo:font-weight="bold"', extra=' style:default-outline-level="2"')
        + pstyle('H3', None, 'fo:margin-top="0.4cm" fo:margin-bottom="0.2cm" fo:keep-with-next="always"', f'{sans} fo:font-size="11pt" fo:font-weight="bold"', extra=' style:default-outline-level="3"')
        + pstyle('Quote', 'Standard', 'fo:margin-left="1.2cm" fo:margin-right="1.2cm"', 'fo:font-size="10pt"')
        + pstyle('Bullet', 'Standard', 'fo:margin-left="1.1cm" fo:text-indent="-0.5cm" fo:margin-bottom="0.1cm" fo:text-align="start"', '',
                 inner='<style:tab-stops><style:tab-stop style:position="0cm"/></style:tab-stops>')
        + pstyle('Caption', None, 'fo:text-align="center" fo:margin-bottom="0.4cm"', 'fo:font-size="9.5pt"')
        + pstyle('Pic', None, 'fo:text-align="center" fo:margin-top="0.3cm" fo:margin-bottom="0.15cm"')
        + pstyle('Cell', None, 'fo:text-align="start"', 'fo:font-size="9.5pt"')
        + pstyle('CellH', None, 'fo:text-align="start"', 'fo:font-size="9.5pt" fo:font-weight="bold"')
        + pstyle('Head', None, 'fo:text-align="end"', f'{sans} fo:font-size="8pt"')
        + pstyle('Foot', None, 'fo:text-align="center"', f'{sans} fo:font-size="8pt"')
        + pstyle('TitleBig', None, 'fo:text-align="start" fo:margin-top="6cm" fo:margin-bottom="0.5cm"', f'{sans} fo:font-size="30pt" fo:font-weight="bold"')
        + pstyle('TitleSub', None, 'fo:text-align="start" fo:margin-bottom="8cm"', f'{sans} fo:font-size="14pt"')
        + pstyle('TitleBy', None, 'fo:text-align="start"', f'{sans} fo:font-size="13pt"')
        + pstyle('Toc1', None, 'fo:margin-top="0.25cm"', 'fo:font-weight="bold"', inner='<style:tab-stops><style:tab-stop style:position="15.9cm" style:type="right" style:leader-style="dotted" style:leader-text="."/></style:tab-stops>')
        + pstyle('Toc2', None, 'fo:margin-left="0.6cm"', '', inner='<style:tab-stops><style:tab-stop style:position="15.3cm" style:type="right" style:leader-style="dotted" style:leader-text="."/></style:tab-stops>')
        + pstyle('Toc3', None, 'fo:margin-left="1.3cm"', 'fo:font-size="10pt"', inner='<style:tab-stops><style:tab-stop style:position="14.6cm" style:type="right" style:leader-style="dotted" style:leader-text="."/></style:tab-stops>')
        + pstyle('Note', None, 'fo:margin-left="0.7cm" fo:text-indent="-0.7cm" fo:margin-bottom="0.12cm"', 'fo:font-size="9.5pt"')
        + pstyle('Index', None, 'fo:margin-left="0.5cm" fo:text-indent="-0.5cm"', 'fo:font-size="9pt"')
        + pstyle('IndexSub', None, 'fo:margin-left="1cm" fo:text-indent="-0.5cm"', 'fo:font-size="9pt"')
        + pstyle('IndexLetter', None, 'fo:margin-top="0.3cm" fo:margin-bottom="0.1cm"', 'fo:font-size="10pt" fo:font-weight="bold"')
        + TSTYLES)
    auto = ('<style:page-layout style:name="pm"><style:page-layout-properties fo:page-width="21cm" fo:page-height="29.7cm" fo:margin-top="1.8cm" fo:margin-bottom="1.6cm" fo:margin-left="2.5cm" fo:margin-right="2.5cm"/>'
            '<style:header-style><style:header-footer-properties fo:min-height="0.9cm" fo:margin-bottom="0.6cm" fo:border-bottom="0.5pt solid #000000"/></style:header-style>'
            '<style:footer-style><style:header-footer-properties fo:min-height="0.8cm" fo:margin-top="0.5cm"/></style:footer-style></style:page-layout>'
            '<style:page-layout style:name="pt"><style:page-layout-properties fo:page-width="21cm" fo:page-height="29.7cm" fo:margin-top="1.8cm" fo:margin-bottom="1.6cm" fo:margin-left="2.5cm" fo:margin-right="2.5cm"/></style:page-layout>'
            + pstyle('TitleBigF', 'TitleBig', '', extra=' style:master-page-name="Front"')
            + pstyle('ContentsHead', 'H1', '', extra=' style:master-page-name="Standard"')
            + '<style:style style:name="Tbl" style:family="table"><style:table-properties style:width="16cm" table:align="center" fo:margin-top="0.2cm" fo:margin-bottom="0.2cm"/></style:style>'
            + '<style:style style:name="TblC" style:family="table-cell"><style:table-cell-properties fo:padding="0.1cm" fo:border="0.5pt solid #000000"/></style:style>'
            + '<style:style style:name="TblCol" style:family="table-column"><style:table-column-properties style:column-width="4cm"/></style:style>'
            + '<style:style style:name="Cols" style:family="section"><style:section-properties><style:columns fo:column-count="2" fo:column-gap="0.8cm"/></style:section-properties></style:style>')
    masters = ('<style:master-page style:name="Standard" style:page-layout-name="pm">'
               '<style:header><text:p text:style-name="Head">The Keeping of Small Orchards  ·  <text:chapter text:display="name" text:outline-level="1"/></text:p></style:header>'
               '<style:footer><text:p text:style-name="Foot">Page <text:page-number text:select-page="current"/> of <text:page-count/></text:p></style:footer></style:master-page>'
               '<style:master-page style:name="Front" style:page-layout-name="pt" style:next-style-name="Standard"/>')
    chapters = [
        ('1', 'Choosing the Ground', [('1.1', 'Aspect and Shelter', ['1.1.1 Reading the Slope', '1.1.2 Planting a Windbreak']), ('1.2', 'Soil and Drainage', ['1.2.1 A Simple Drainage Test'])]),
        ('2', 'Varieties and Rootstocks', [('2.1', 'What a Rootstock Does', []), ('2.2', 'Choosing for a Small Plot', ['2.2.1 Pollination Groups', '2.2.2 Keeping Qualities'])]),
        ('3', 'The Working Year', [('3.1', 'Winter', ['3.1.1 Formative Pruning']), ('3.2', 'Spring and Summer', []), ('3.3', 'Harvest and Store', [])]),
    ]
    P = pages or {}
    endnotes = []
    def note(text):
        endnotes.append(text); return f'^{len(endnotes)}^'
    b = []
    b.append('<text:p text:style-name="TitleBigF">The Keeping of Small Orchards</text:p>' + p('TitleSub', 'A practical handbook, with tables and plans') + p('TitleBy', 'Ada Example'))
    b.append('<text:h text:style-name="ContentsHead" text:outline-level="1">Contents</text:h>')
    heads = []
    for (n1, t1, subs) in chapters:
        heads.append(f'{n1} {t1}'); b.append(p('Toc1', f'{n1}  {t1}\t{P.get(heads[-1], 0)}'))
        for (n2, t2, subsubs) in subs:
            heads.append(f'{n2} {t2}'); b.append(p('Toc2', f'{n2}  {t2}\t{P.get(heads[-1], 0)}'))
            for s3 in subsubs:
                heads.append(s3); b.append(p('Toc3', s3.replace(' ', '  ', 1) + f'\t{P.get(s3, 0)}'))
    for extra in ['Notes', 'Index']:
        heads.append(extra); b.append(p('Toc1', f'{extra}\t{P.get(extra, 0)}'))
    fig = 0
    for ci, (n1, t1, subs) in enumerate(chapters):
        b.append(h('H1', 1, f'{n1}  {t1}'))
        b.append(p('Standard', tpara(r) + note('This is argued at greater length in the *Handbook of Northern Fruit*, an invented work.')))
        b.append(p('Standard', tpara(r)))
        for si, (n2, t2, subsubs) in enumerate(subs):
            b.append(h('H2', 2, f'{n2}  {t2}'))
            b.append(p('Standard', tpara(r) + ' A **rootstock** is the root system on to which a variety is grafted; a **scion** is the variety itself.' if n2 == '2.1' else tpara(r)))
            if si == 0:
                b.append(p('Standard', 'Three things should be settled before anything is planted:'))
                for it in ['the direction from which the worst weather comes, which is not always the direction of the prevailing wind;', 'how long the ground lies wet after heavy rain;', 'where the frost collects on a still night.']:
                    b.append(p('Bullet', '•\t' + it))
                b.append(p('Standard', tpara(r, 3)))
            if n2 == '1.2':
                b.append(p('Standard', 'An older writer put the matter plainly:'))
                b.append(p('Quote', 'He who plants in wet ground plants twice, and he who plants in the wind plants for his neighbour. Let the grower therefore walk his land in February, when it is at its worst, and choose then; for in June every field looks like an orchard, and every slope seems kind.' + note('The quotation is made up for this book.')))
                b.append(p('Standard', tpara(r)))
            if n2 == '2.2':
                b.append(p('Standard', 'Table 2.1 sets out four invented varieties and what may be expected of them.'))
                rows = [('Variety', 'Season', 'Keeps until', 'Vigour'), ('Kesterholm Russet', 'Late', 'March', 'Moderate'), ('Ellery’s Seedling', 'Early', 'September', 'Weak'),
                        ('Harbour Pippin', 'Mid', 'December', 'Strong'), ('Orrin’s Late', 'Very late', 'April', 'Moderate')]
                t = '<table:table table:name="T1" table:style-name="Tbl"><table:table-column table:style-name="TblCol" table:number-columns-repeated="4"/>'
                for ri, row in enumerate(rows):
                    t += '<table:table-row>' + ''.join(f'<table:table-cell table:style-name="TblC" office:value-type="string">{p("CellH" if ri == 0 else "Cell", c)}</table:table-cell>' for c in row) + '</table:table-row>'
                b.append(t + '</table:table>' + p('Caption', 'Table 2.1: Four varieties for a small plot.'))
                b.append(p('Standard', tpara(r)))
            if n2 == '3.1':
                b.append(p('Standard', 'The order of the work is always the same:'))
                for k, it in enumerate(['Remove what is dead, damaged or diseased.', 'Remove one of any two branches that cross, keeping the better placed, even where that means losing the stronger of the two.', 'Shorten the leaders by a third.', 'Stand back and look.'], 1):
                    b.append(p('Bullet', f'{k}.\t{it}'))
            for s3 in subsubs:
                b.append(h('H3', 3, s3.replace(' ', '  ', 1)))
                b.append(p('Standard', tpara(r)))
                if s3.startswith('1.1.2'):
                    fig += 1; b.append(picture('Pic', png(plan, 620, 340), 12, 6.6, 'plan') + p('Caption', 'Figure 1.1: A plan of forty-five trees behind a windbreak on the northern side.'))
                if s3.startswith('2.2.2'):
                    fig += 1; b.append(picture('Pic', png(chart, 560, 340), 10, 6.1, 'chart') + p('Caption', 'Figure 2.1: Weight of fruit in store, month by month (invented figures).'))
                b.append(p('Standard', tpara(r) + (note('Compare section 1.2.') if s3.startswith('2.2.1') else '')))
            b.append(p('Standard', tpara(r)))
            b.append(p('Standard', tpara(r)))
    b.append(h('H1', 1, 'Notes'))
    for i, t in enumerate(endnotes, 1): b.append(p('Note', f'{i}.\t{t}'))
    b.append(h('H1', 1, 'Index'))
    b.append('<text:section text:style-name="Cols" text:name="idx">')
    idx = {'A': [('aspect', '3, 4–5'), ('apple scab', '9'), ('-resistant varieties', '10')], 'D': [('drainage', '5–6'), ('-simple test for', '6')], 'F': [('frost', '3, 12'), ('-pockets', '4'), ('formative pruning', '12–13')],
           'H': [('harvest', '14'), ('Harbour Pippin', '10')], 'K': [('keeping qualities', '10–11'), ('Kesterholm Russet', '10')], 'P': [('pollination groups', '9'), ('pruning', '12–13'), ('-winter', '12')],
           'R': [('rootstock', '8'), ('-dwarfing', '8, 9')], 'S': [('scion', '8'), ('shelter', '3–4'), ('soil', '5'), ('store', '14')], 'W': [('windbreak', '4'), ('winter', '12')]}
    for L, es in idx.items():
        b.append(p('IndexLetter', L))
        for (e, pg) in es: b.append(p('IndexSub' if e.startswith('-') else 'Index', f'{e.lstrip("-")}, {pg}'))
    b.append('</text:section>')
    return doc('The Keeping of Small Orchards', 'Ada Example', 'en-GB', styles, auto, masters, ''.join(b)), [re.sub(r'\s+', ' ', x) for x in heads]


# ── the two-column paper ────────────────────────────────────────────────────

def paper():
    _fn[0] = 0
    r = random.Random(23)
    font = 'fo:font-family="Liberation Serif" fo:font-size="10pt" fo:language="en" fo:country="US" fo:hyphenate="true"'
    styles = (
        f'<style:default-style style:family="paragraph"><style:paragraph-properties fo:orphans="2" fo:widows="2"/><style:text-properties {font}/></style:default-style>'
        + pstyle('Standard', None, 'fo:text-align="justify" fo:text-indent="0.4cm"')
        + pstyle('First', 'Standard', 'fo:text-indent="0cm"')
        + pstyle('Title', None, 'fo:text-align="center" fo:margin-bottom="0.3cm"', 'fo:font-size="17pt" fo:font-weight="bold"')
        + pstyle('Authors', None, 'fo:text-align="center" fo:margin-bottom="0.1cm"', 'fo:font-size="11pt"')
        + pstyle('Affil', None, 'fo:text-align="center" fo:margin-bottom="0.5cm"', 'fo:font-size="9pt" fo:font-style="italic"')
        + pstyle('Abstract', None, 'fo:text-align="justify" fo:margin-left="1.5cm" fo:margin-right="1.5cm" fo:margin-bottom="0.5cm"', 'fo:font-size="9pt"')
        + pstyle('H1', None, 'fo:margin-top="0.35cm" fo:margin-bottom="0.15cm" fo:keep-with-next="always"', 'fo:font-size="11pt" fo:font-weight="bold"', extra=' style:default-outline-level="1"')
        + pstyle('H2', None, 'fo:margin-top="0.25cm" fo:margin-bottom="0.1cm" fo:keep-with-next="always"', 'fo:font-size="10pt" fo:font-weight="bold"', extra=' style:default-outline-level="2"')
        + pstyle('Eq', None, 'fo:margin-top="0.15cm" fo:margin-bottom="0.15cm"', 'fo:font-style="italic"', inner='<style:tab-stops><style:tab-stop style:position="4.1cm" style:type="center"/><style:tab-stop style:position="8.2cm" style:type="right"/></style:tab-stops>')
        + pstyle('Caption', None, 'fo:text-align="start" fo:margin-bottom="0.3cm"', 'fo:font-size="8.5pt"')
        + pstyle('Pic', None, 'fo:text-align="center" fo:margin-top="0.2cm" fo:margin-bottom="0.1cm"')
        + pstyle('Cell', None, 'fo:text-align="center"', 'fo:font-size="8.5pt"')
        + pstyle('Ref', None, 'fo:margin-left="0.6cm" fo:text-indent="-0.6cm" fo:text-align="start"', 'fo:font-size="8.5pt"')
        + pstyle('Footnote', None, 'fo:margin-left="0.3cm" fo:text-indent="-0.3cm"', 'fo:font-size="8pt"')
        + pstyle('Head', None, 'fo:text-align="center"', 'fo:font-size="8pt" fo:font-style="italic"')
        + pstyle('Foot', None, 'fo:text-align="center"', 'fo:font-size="9pt"')
        + TSTYLES)
    auto = ('<style:page-layout style:name="pm"><style:page-layout-properties fo:page-width="21.59cm" fo:page-height="27.94cm" fo:margin-top="1.5cm" fo:margin-bottom="1.5cm" fo:margin-left="2cm" fo:margin-right="2cm"/>'
            '<style:header-style><style:header-footer-properties fo:min-height="0.7cm" fo:margin-bottom="0.4cm"/></style:header-style>'
            '<style:footer-style><style:header-footer-properties fo:min-height="0.7cm" fo:margin-top="0.4cm"/></style:footer-style></style:page-layout>'
            '<style:style style:name="Cols" style:family="section"><style:section-properties><style:columns fo:column-count="2" fo:column-gap="0.8cm"/></style:section-properties></style:style>'
            '<style:style style:name="Tbl" style:family="table"><style:table-properties style:width="8.2cm" table:align="center"/></style:style>'
            '<style:style style:name="TblC" style:family="table-cell"><style:table-cell-properties fo:padding="0.05cm" fo:border-bottom="0.5pt solid #000000"/></style:style>'
            '<style:style style:name="TblCol" style:family="table-column"><style:table-column-properties style:column-width="2.05cm"/></style:style>')
    masters = ('<style:master-page style:name="Standard" style:page-layout-name="pm">'
               '<style:header><text:p text:style-name="Head">Example and Ellery: Tidal Lag in a Made-up Estuary</text:p></style:header>'
               '<style:footer><text:p text:style-name="Foot"><text:page-number text:select-page="current"/></text:p></style:footer></style:master-page>')
    S = ['The lag between high water at the mouth and at the upper gauge', 'A simple friction model', 'The observed record', 'Each of the forty-one tides', 'The spring–neap cycle', 'The residual error']
    V = ['is well described by', 'cannot be explained without', 'increases almost linearly with', 'was measured independently of', 'is insensitive to', 'differs significantly from']
    O = ['the depth of the channel', 'the freshwater discharge', 'the amplitude of the incoming tide', 'the classical approximation', 'the roughness coefficient', 'earlier estimates for comparable estuaries']
    T = ['over the whole period of observation', 'as Figure 1 shows', 'in agreement with [2]', 'at least for moderate discharges', 'although the scatter is considerable', 'which simplifies the analysis [1, 3]']
    def sp(n=None): return ' '.join(f'{r.choice(S)} {r.choice(V)} {r.choice(O)}, {r.choice(T)}.' for _ in range(n or r.randint(3, 6)))
    def curve(d, w, h_):
        d.rectangle([0, 0, w - 1, h_ - 1], outline='#444'); pts = [(30 + i * 5, h_ - 30 - int((i ** 1.3) * 0.9) - (i * 37 % 11)) for i in range(0, 78)]
        d.line(pts, fill='#1f4f8a', width=3); d.line([30, h_ - 30, w - 15, h_ - 30], fill='black', width=2); d.line([30, 15, 30, h_ - 30], fill='black', width=2)
    b = []
    b.append(p('Title', 'Tidal Lag in a Made-up Estuary: Forty-one Tides at Kesterholm') + p('Authors', 'Ada Example^1^ and A. Ellery^2^')
             + p('Affil', '^1^Kesterholm Harbour Board   ^2^Institute for Invented Hydrography'))
    b.append(p('Abstract', '**Abstract.** ' + sp(5)))
    b.append('<text:section text:style-name="Cols" text:name="body">')
    b.append(h('H1', 1, '1  Introduction') + p('First', sp() + '[[fn:All measurements in this paper are invented for the tests of eubooks.]]') + p('Standard', sp()) + p('Standard', sp()))
    b.append(h('H1', 1, '2  Methods') + p('First', sp()))
    b.append(h('H2', 2, '2.1  The gauges') + p('First', sp()) + p('Standard', sp()))
    b.append(h('H2', 2, '2.2  The friction model') + p('First', 'The lag *τ* is taken to depend on the depth *h* and the discharge *Q* as'))
    b.append(p('Eq', '\tτ = α L / √(g h) + β Q\t(1)'))
    b.append(p('First', 'where *L* is the length of the channel and *α*, *β* are fitted. ' + sp(3)) + p('Standard', sp()))
    b.append(h('H1', 1, '3  Results') + p('First', sp()))
    b.append(picture('Pic', png(curve, 440, 260), 7.6, 4.5, 'curve') + p('Caption', '**Figure 1.** Lag against tidal amplitude for the forty-one tides (invented data).'))
    b.append(p('Standard', sp()) + p('Standard', sp()))
    rows = [('Tide', 'Range (m)', 'Lag (min)', 'Model'), ('Spring', '4.82', '37', '36.1'), ('Mean', '3.40', '44', '45.0'), ('Neap', '2.15', '58', '55.7')]
    t = '<table:table table:name="T1" table:style-name="Tbl"><table:table-column table:style-name="TblCol" table:number-columns-repeated="4"/>'
    for row in rows: t += '<table:table-row>' + ''.join(f'<table:table-cell table:style-name="TblC" office:value-type="string">{p("Cell", c)}</table:table-cell>' for c in row) + '</table:table-row>'
    b.append(p('Caption', '**Table 1.** Observed and modelled lag.') + t + '</table:table>')
    b.append(p('Standard', sp()) + p('Standard', sp()) + p('Standard', sp()))
    b.append(h('H1', 1, '4  Discussion') + p('First', sp()) + p('Standard', sp() + '[[fn:The second gauge was moved once during the period; see Section 2.1.]]') + p('Standard', sp()) + p('Standard', sp()) + p('Standard', sp()))
    b.append(h('H1', 1, '5  Conclusion') + p('First', sp()) + p('Standard', sp()))
    b.append(h('H1', 1, 'References'))
    for i, ref in enumerate(['A. Example. *Notes on an Invented Estuary*. Kesterholm Harbour Board, 1987.', 'A. Ellery and T. Orrin. Friction and the upper gauge. *Journal of Made-up Hydrography*, 12(3):201–219, 1994.',
                             'M. Tobias. A reconsideration of the classical approximation for shallow channels. *Proceedings of the Invented Society*, 44:17–58, 2001.',
                             'A. Example and A. Ellery. Forty-one tides. Unpublished report, 2003.'], 1):
        b.append(p('Ref', f'[{i}]\t{ref}'))
    b.append('</text:section>')
    return doc('Tidal Lag in a Made-up Estuary', 'Ada Example; A. Ellery', 'en-US', styles, auto, masters, ''.join(b)), []


# ── ligatures and accents ───────────────────────────────────────────────────

def french():
    _fn[0] = 0
    font = 'fo:font-family="Linux Libertine O" fo:font-size="11pt" fo:language="fr" fo:country="FR" fo:hyphenate="false"'
    styles = (
        f'<style:default-style style:family="paragraph"><style:text-properties {font}/></style:default-style>'
        + pstyle('Standard', None, 'fo:text-align="justify" fo:text-indent="0.5cm" fo:line-height="14.5pt"')
        + pstyle('Title', None, 'fo:text-align="center" fo:margin-top="1.5cm" fo:margin-bottom="1cm"', 'fo:font-size="18pt"', extra=' style:default-outline-level="1"')
        + pstyle('H', None, 'fo:text-align="center" fo:margin-top="0.6cm" fo:margin-bottom="0.4cm"', 'fo:font-size="12pt" fo:font-variant="small-caps"', extra=' style:default-outline-level="2"')
        + pstyle('Foot', None, 'fo:text-align="center"', 'fo:font-size="9pt"') + pstyle('Footnote', None, '', 'fo:font-size="9pt"') + TSTYLES)
    auto = ('<style:page-layout style:name="pm"><style:page-layout-properties fo:page-width="14.8cm" fo:page-height="21cm" fo:margin-top="1.6cm" fo:margin-bottom="1.4cm" fo:margin-left="1.8cm" fo:margin-right="1.8cm"/>'
            '<style:footer-style><style:header-footer-properties fo:min-height="0.7cm" fo:margin-top="0.4cm"/></style:footer-style></style:page-layout>')
    masters = ('<style:master-page style:name="Standard" style:page-layout-name="pm"><style:footer><text:p text:style-name="Foot">— <text:page-number text:select-page="current"/> —</text:p></style:footer></style:master-page>')
    ps = ['Le greffier affirmait, avec une confiance difficile à souffrir, que l’office n’avait jamais été si bien tenu. « Il suffit, disait-il, de classer les fiches et de ne rien confier à la mémoire. » Sa sœur, plus réfléchie, trouvait l’affaire moins simple.',
          'Au fil des années, les affluents du fleuve avaient déplacé la rive ; le vieux café, où l’on offrait autrefois des œufs à la coque et un flacon de vin clair, s’était effondré dans l’eau. Personne n’en fut réellement affligé.',
          'Elle écrivit enfin à son frère aîné : « Tout ce qui a été défini ici l’a été à la hâte. Je ne m’y fie guère. » Puis elle signa, souffla la bougie, et laissa la fenêtre entrouverte sur le fleuve.',
          'Ce fut à Noël que l’on apprit la nouvelle. Le maître d’école, d’ordinaire si efficace, demeura stupéfait ; l’officier du port, lui, feignit de n’avoir rien entendu, et s’en alla siffler sur le quai.']
    b = [h('Title', 1, 'L’Office et le Fleuve')]
    for k, t in enumerate(['i. Le greffier', 'ii. La rive', 'iii. La lettre']):
        b.append(h('H', 2, t))
        for j in range(7): b.append(p('Standard', ps[(k + j) % 4] + ' ' + ps[(k + j + 1) % 4] + ('[[fn:Fiction, bien entendu ; aucun greffier n’a été consulté.]]' if j == 1 and k == 0 else '')))
    return doc('L’Office et le Fleuve', 'Ada Example', 'fr-FR', styles, auto, masters, ''.join(b)), []


# ── a scan: pictures of pages, no words ─────────────────────────────────────

def scan(path):
    from PIL import Image, ImageDraw, ImageFont, ImageFilter
    r = random.Random(5)
    f = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf', 26); fh = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf', 40)
    pages = []
    for n in range(6):
        im = Image.new('L', (1240, 1754), 238); d = ImageDraw.Draw(im); y = 150
        if n in (0, 3): d.text((620, y), f'Chapter {"One" if n == 0 else "Two"}', font=fh, fill=30, anchor='mm'); y += 110
        while y < 1560:
            line = ''
            while d.textlength(line, font=f) < 880: line += re.sub('[*]', '', sentence(r)) + ' '
            words = line.split()
            while d.textlength(' '.join(words), font=f) > 940: words.pop()
            d.text((150, y), ' '.join(words), font=f, fill=40); y += 40
            if r.random() < 0.12: y += 28
        d.text((620, 1650), str(n + 1), font=f, fill=40, anchor='mm')
        im = im.rotate(r.uniform(-0.7, 0.7), fillcolor=238).filter(ImageFilter.GaussianBlur(0.6))
        pages.append(im.convert('RGB'))
    pages[0].save(path, 'PDF', save_all=True, append_images=pages[1:], resolution=150.0, quality=55)


def main():
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    second = len(sys.argv) > 2 and sys.argv[2] == 'pages'
    for name, make in [('novel', novel), ('nonfiction', nonfiction)]:
        pages = None
        if second:
            txt = open(os.path.join(out, name + '.txt'), encoding='utf-8').read().split('\f')
            _, heads = make()
            first = next(i for i, t in enumerate(txt) if 'Contents' in t) + 1
            # in the non-fiction book the contents may run over a page
            pages = {hd: page_of(txt, hd, first) for hd in heads}
            # the printed number, not the PDF's: the novel counts from its first page, as LibreOffice does
        xml, _ = make(pages)
        open(os.path.join(out, name + '.fodt'), 'w', encoding='utf-8').write(xml)
    if not second:
        open(os.path.join(out, 'paper.fodt'), 'w', encoding='utf-8').write(paper()[0])
        open(os.path.join(out, 'french.fodt'), 'w', encoding='utf-8').write(french()[0])
        scan(os.path.join(out, 'scan.pdf'))


if __name__ == '__main__':
    main()
