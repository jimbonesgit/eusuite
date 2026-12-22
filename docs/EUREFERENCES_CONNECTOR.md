# eureferences in eubrowser: catching a reference from the web

Status: **a first build on the computer (2026-12-21), tested headless against stand-ins only; never yet pressed in a
real window or on a real site.** Jim, 2026-12-21, on this document: "all in the doc and decision recs look good go
ahead", so §6 is decided as recommended. What is built, what is not, and what was never tried is in §5.1. The
research and design below stand as written. They answer Jim, 2026-12-21:

> "zotero connector browser replacement- we can do better. We want that functionality certainly but in our own
> self improved way. So research about the common issue and complaints and design it to be even better. Making
> use of like pubmed or Scopus or etc records better is one option, build on the public stuff available"

The short answer: the Zotero Connector takes whatever the page says, through code written for each site, and hands
it to a program that must be running. Ours should work out **which work** the page is about (its DOI, PMID, arXiv
number, ISBN), take the record of that work from the **public registries**, lay the sources side by side by rule,
show the person each field with where it came from and whether they already have it, and only then save. The page
itself is the second source, a rule for one site the last. eubrowser does the asking; eureferences stays without
internet on the phone and the computer alike.

How this was researched: public pages read with the web tools on 2026-12-21, no scripted request to any service.
Forum threads were found by search and mostly read as the search's summary of them, not each opened in full; where
I rely on one, it is linked, and the wording is mine unless in quotation marks. Four pages refused the fetch or came back empty
(gnu.org, NCBI's E-utilities book, dblp's FAQ, Unpaywall's API page): what I say of those is marked.

Contents: 1 what the Zotero Connector does · 2 what people complain about · 3 the public records and how to merge
them · 4 the design · 5 the build in stages, and what is built · 6 what Jim decided · 7 what I am unsure of.

---

## 1. What the Zotero Connector does, and how

### 1.1 The pieces

- **A browser extension** for Firefox, Chrome and Safari with one toolbar button. Its picture follows the page: an
  article, a book, a folder for a page of results, a PDF, or a grey page where nothing is recognised
  ([adding items](https://www.zotero.org/support/adding_items_to_zotero),
  [the Connector](https://www.zotero.org/support/connector)).
- **Translators**: one JavaScript file per site or format, "at the core of one of Zotero's most popular features".
  Four kinds: *web* (read a site), *import* and *export* (BibTeX, RIS and so on), *search* (an identifier in, a
  record out). A web translator names a `target`, a pattern for the page's address; where it fits, its `detectWeb`
  says whether there is one item or "multiple", and that lights the button; `doWeb` then fetches what it needs
  (often the site's own RIS or BibTeX export, by further requests) and builds the item. Translators with an empty
  target fit every page and run last: the DOI translator and "Embedded Metadata"
  ([translators, developer page](https://www.zotero.org/support/dev/translators)). Zotero's own page says there are
  "600+" of them ([translators](https://www.zotero.org/support/translators); I did not count the files).
- **Embedded metadata**: the generic translator reads what the page's own head declares: Highwire Press
  `citation_*` tags (the ones Google Scholar asks publishers for), Dublin Core, PRISM, eprints, Open Graph,
  schema.org prefixes, plus ordinary `author`/`description` tags and a guess at the byline. As read today it does
  **not** read JSON-LD or COinS in that file ([Embedded Metadata.js](https://github.com/zotero/translators/blob/master/Embedded%20Metadata.js));
  COinS and unAPI are separate translators. Zotero's advice to site owners names four ways to be read: those meta
  tags, COinS ("somewhat limited"), unAPI (its site "appears to be no longer maintained") and, through unAPI, MODS
  ([exposing metadata](https://www.zotero.org/support/dev/exposing_metadata)).
- **Identifiers**: "Add Item by Identifier" takes an "ISBN, DOI, PubMed ID, arXiv ID, or ADS Bibcode"
  ([adding items](https://www.zotero.org/support/adding_items_to_zotero)); these are the search translators.
- **The desktop program does the saving.** The extension speaks to Zotero on the same computer over a local port
  (23119; [Is Zotero running?](https://www.zotero.org/support/kb/connector_zotero_unavailable)). With Zotero
  closed it can save to the person's zotero.org account instead, once authorised, and the item arrives by sync
  ([Connector preferences](https://www.zotero.org/support/connector_preferences)).
- **PDFs**: the PDF the translator names is fetched; if there is none or it cannot be had, Zotero looks for an open
  copy "using data from Unpaywall", through a lookup service Zotero runs itself (it "subscribes to the Unpaywall
  Data Feed" and says it does "no logging of the contents of requests"). "Find Available PDF" later does the same:
  first the page behind the DOI or URL, then open copies, in the order published, accepted, submitted version.
  Through a web proxy only open copies come by themselves. Other sources can be added as "custom PDF resolvers"
  ([Unpaywall announcement, 2018](https://www.zotero.org/blog/improved-pdf-retrieval-with-unpaywall-integration/),
  [how Find Available PDF works](https://forums.zotero.org/discussion/103321/how-does-find-available-pdf-works)).
- **Snapshots**: a copy of the web page as one file (SingleFile), kept under the item
  ([improved snapshots](https://forums.zotero.org/discussion/comment/366364)).
- **Proxies**: it notices an institution's proxy (EZproxy-style addresses), remembers it, and sends later visits to
  the same sites through it; not in Safari ([Connector preferences](https://www.zotero.org/support/connector_preferences)).
- **At the save**: a small popup names the collection, lets it be changed and tags typed
  ([adding items](https://www.zotero.org/support/adding_items_to_zotero)). A page of results opens a list to tick.
- **Other**: RIS, BibTeX and Refer files opened in the browser are offered for import; styles install in one click;
  translators update themselves from Zotero's repository ([Connector preferences](https://www.zotero.org/support/connector_preferences)).
- **translation-server**: the same translators run without Zotero under Node (or Docker, or AWS Lambda), with
  `/web` (a URL in, items out; a page of several answers 300 and a list to choose from), `/search` (DOI, ISBN,
  PMID, arXiv), `/import`, `/export` ([translation-server](https://github.com/zotero/translation-server)).
  Wikipedia's Citoid is built on it ([Citoid](https://www.mediawiki.org/wiki/Citoid/Creating_Zotero_translators)).
- **Retractions**: Zotero marks retracted works it holds, for items with a DOI or PMID, from Retraction Watch data
  (now through Crossref), without sending the library ([announcement](https://www.zotero.org/blog/retracted-item-notifications/),
  [thread](https://forums.zotero.org/discussion/130655/)). That is the library's doing, not the Connector's: at the
  save it says nothing.

### 1.2 The licences, and what we may do

- **Ours**: this repository is under the **GNU GPL, version 3** (`LICENSE`, `README.md` "Licences"; not "or later"
  as far as those two say). Firefox under eubrowser is MPL 2.0.
- **Theirs**: translators carry, file by file, "GNU Affero General Public License … either version 3 of the
  License, or (at your option) any later version" (read in
  [Embedded Metadata.js](https://github.com/zotero/translators/blob/master/Embedded%20Metadata.js); Zotero asks
  contributors for exactly that, [developer page](https://www.zotero.org/support/dev/translators)). The
  translation-server and Zotero itself are AGPL v3 ([COPYING](https://github.com/zotero/translation-server/blob/master/COPYING)).
- **Are they compatible? Yes, one way.** Section 13 of our own `LICENSE` (lines 552–561) gives "permission to link
  or combine any covered work with a work licensed under version 3 of the GNU Affero General Public License into a
  single combined work, and to convey the resulting work", each part keeping its own licence. So, plainly:
  - We **may ship** Zotero's translators and the code that runs them beside our GPL code, in the public repo and in
    the installed apps, as long as those files **stay AGPL**, keep their notices, and their source is offered (it
    would be: everything is published). The AGPL's extra clause is about people using a program over a network; a
    browser on the person's own machine does not make us a network service.
  - We **may not** relicense them as GPL, and anything we **port or adapt** from a translator (rewriting one in
    Kotlin, lifting its selectors) is a derived work and is AGPL too. A file of ours that copies from them becomes
    AGPL.
  - **Reading the public standards** (the Highwire tag names, Dublin Core, schema.org, COinS, the registries' APIs)
    and writing our own reader from them takes nothing from Zotero and stays GPL. This is how the family already
    treats Zotero's citeproc.js: run beside ours as a check, "never copied here, read or ported"
    (docs/EUREFERENCES.md "The styles").
  - I am not a lawyer; this is the plain reading of the two texts. gnu.org's own page on it refused the fetch today.
- **What follows for the design**: translators are not needed for the first stages and are not the foundation
  (§4.5 says why: they are the part that breaks). If Jim wants them later for the long tail of sites, they come
  as a **separate, optional, clearly AGPL pack** (the translators plus Zotero's translate framework, run shut in),
  never mixed into our files. That is question 6.5.

---

## 2. What people complain about

Zotero's Connector is the best of its kind and most of these are consequences of its shape (a page reader in the
browser, a separate program that saves), not of carelessness. Each is something ours can be built not to have.

1. **"Is Zotero running?"** The extension cannot reach the desktop program, sometimes while it plainly runs:
   wrong port after an upgrade, a browser's own blocking, status 0 with the ping page answering. Zotero keeps a
   help page for it and the forum has years of threads
   ([help page](https://www.zotero.org/support/kb/connector_zotero_unavailable),
   ["Stubborn" thread](https://forums.zotero.org/discussion/128455/stubborn-is-zotero-running-error-and-timeout),
   [port 23124](https://forums.zotero.org/discussion/comment/506696),
   [another](https://forums.zotero.org/discussion/comment/484687)).
2. **Saved as a bare "Web Page".** A journal article comes in as a web page with no authors, date or journal, on
   PubMed, Nature, Science, ScienceDirect, Ovid, ResearchGate, in every browser, over years
   ([2025–26 thread](https://forums.zotero.org/discussion/131747/zotero-connector-not-saving-journal-articles),
   [PubMed](https://forums.zotero.org/discussion/71398/pubmed-zotero-connector-article-recognised-as-webpage-instead-of-article),
   [Nature](https://forums.zotero.org/discussion/comment/315264),
   [Edge](https://forums.zotero.org/discussion/comment/511432/),
   [Zotero 9, Chrome](https://forums.zotero.org/discussion/131330/incorrect-citation-when-saving-journal-article-in-chrome-extension-for-zotero-9)).
3. **Thin or wrong fields.** Only title and journal; authors or DOI empty; names garbled or in one field; the
   abstract missing, or only its "CONCLUSIONS" part; the journal's abbreviation never filled; a place name stuck
   on the journal's title. Often the site's own translator does worse than the generic one, and the advice is to
   right-click and pick "Embedded Metadata"
   ([Chicago Journals](https://forums.zotero.org/discussion/129480/connector-problem-saving-from-chicago-journals),
   [empty authors](https://forums.zotero.org/discussion/comment/515845/),
   [PsycNET](https://forums.zotero.org/discussion/comment/249371),
   [ASCE](https://forums.zotero.org/discussion/comment/358325/),
   [Ovid title/abstract](https://forums.zotero.org/discussion/comment/373990/),
   [AMS journal fields](https://forums.zotero.org/discussion/comment/487859),
   ["Hoboken, NJ"](https://forums.zotero.org/discussion/comment/505865/)).
4. **It breaks when a site changes.** Each site's reader depends on that site's layout or export address. Zotero
   keeps a page of translators known to be broken, and fixes arrive site by site after someone reports with a
   debug ID ([known translator issues](https://www.zotero.org/support/known_translator_issues),
   [a URL format changed](https://forums.zotero.org/discussion/118951/problems-with-the-translator-for-fachportal-paedagogik),
   [Mastodon](https://forums.zotero.org/discussion/comment/521037/),
   [X](https://forums.zotero.org/discussion/comment/441353)).
5. **A duplicate is saved again, silently.** Nothing says "you already have this" before or at the save; Find
   Duplicates works only afterwards. People ask for it repeatedly and use a third-party plugin (Zoplicate) that
   warns after the item is already in. One report has a second save wiping the first item's tags
   ([prevent duplicate during import](https://forums.zotero.org/discussion/78188/prevent-duplicate-during-import/p2),
   [request, 2025](https://forums.zotero.org/discussion/comment/500044),
   [tags deleted](https://forums.zotero.org/discussion/comment/372099/),
   [duplicates in Zotero 10](https://forums.zotero.org/discussion/comment/517467/)). The search's summary of these
   threads has a developer explaining that the Connector often does not know what it is saving until it has made
   further requests after the click; I did not find that sentence myself when I opened the page.
6. **The PDF does not come.** The reference saves, the PDF does not: ScienceDirect's "zealous anti-bot
   protections", a CAPTCHA that opens in the Zotero program (not the browser) or loops, IEEE Xplore behind
   OpenAthens, Wiley and PubMed through a university proxy, timeouts. The usual advice: download it yourself and
   drag it on ([ScienceDirect, long thread](https://forums.zotero.org/discussion/109940/),
   [ScienceDirect and IEEE](https://forums.zotero.org/discussion/131758/zotero-connector-cannot-save-pdfs-from-sciencedirect-and-ieee-xplore),
   [Mac/Chrome, proxy](https://forums.zotero.org/discussion/comment/521049/),
   [PubMed timeout](https://forums.zotero.org/discussion/comment/519462/),
   [no longer saved](https://forums.zotero.org/discussion/133978/pdf-attachments-are-no-longer-saved-automatically-when-saving-items-with-zotero-connector)).
   The root is that a second program fetches the file without the browser's session; Zotero has been moving the
   download into the browser for that reason ([comment](https://forums.zotero.org/discussion/comment/487986/)).
7. **The wrong PDF, or the wrong work for a PDF.** "Retrieve Metadata" on a PDF picks an ISBN or a cited paper
   from the first pages and names the PDF after the wrong work; an organisation's reports got someone else's PDF
   ([majority wrong](https://forums.zotero.org/discussion/comment/314592/),
   [wrong metadata](https://forums.zotero.org/discussion/132190/wrong-metadata-retrieved-for-pdf),
   [wrong PDF](https://forums.zotero.org/discussion/comment/508456/)). A PDF opened straight in the browser saves as
   a bare file and then depends on that guess ([adding items](https://www.zotero.org/support/adding_items_to_zotero)).
8. **No real say at the save.** The popup closes by itself within seconds; items land in whichever collection was
   last open; tags typed there sometimes never arrive; nothing can be corrected before it is in
   (["Saving too soon"](https://forums.zotero.org/discussion/comment/493804),
   [tags lost](https://forums.zotero.org/discussion/comment/374122/),
   [tags not syncing](https://forums.zotero.org/discussion/comment/371754)).
9. **Pages of results lock people out.** Saving many from Google Scholar or Web of Science makes one request per
   item to the site, the site takes it for a robot and shuts the person out for hours; the error then looks like
   a broken translator. Zotero's own advice is to save from the article's page instead
   ([site access limits](https://www.zotero.org/support/kb/site_access_limits),
   [Scholar](https://forums.zotero.org/discussion/comment/519527/),
   [Web of Science, fails after 3](https://forums.zotero.org/discussion/comment/521136/)).
10. **Phones.** Nothing official for an Android browser: the share sheet into the Android app is "more limited"
    than on iOS, people run the desktop extension in Firefox Nightly, and in October 2026 a user posted a prototype
    needing changed copies of both the Connector and the app, with no reply from staff
    ([prototype](https://forums.zotero.org/discussion/134432/),
    [can extensions support mobile?](https://forums.zotero.org/discussion/comment/480563),
    [mobile](https://www.zotero.org/support/mobile)).
11. **What was saved goes stale.** A preprint stays a preprint after the paper is published; an "ahead of print"
    item never gets its volume and pages; updating from the DOI has been "in development for years" and people
    add the work again and merge by hand
    ([arXiv preprints](https://forums.zotero.org/discussion/83310/updating-publication-information-for-arxiv-pre-prints),
    [update by DOI](https://forums.zotero.org/discussion/comment/472834/),
    [old preprint in a bibliography](https://forums.zotero.org/discussion/comment/506519/)).
12. **With the program closed it needs their cloud.** Saving without Zotero open means an account at zotero.org
    and sync ([the Connector](https://www.zotero.org/support/connector)).
13. **Snapshots**: slow on pages with many frames, sometimes incomplete, and on by default so that every web page
    saved carries a copy ([timing](https://forums.zotero.org/discussion/comment/503473),
    [missing graphics](https://forums.zotero.org/discussion/comment/494925),
    [how to switch off](https://forums.zotero.org/discussion/comment/498420)).
14. **Proxy redirection surprises**: on by default, it rewrites addresses, and goes wrong with Google Scholar
    ([thread](https://forums.zotero.org/discussion/comment/497414/)).

For contrast, the others:

15. **Mendeley Web Importer** (Elsevier): needs a Mendeley account; its makers say it looks for identifiers on
    the page (DOIs, ISSNs) and so fails where there are none; its help admits it "does not work equally well on
    all websites" and that it can announce a PDF that is not there; about 2.2 of 5 stars in Chrome's store
    ([Chrome store](https://chrome.google.com/webstore/detail/dagcmkpagjlhakfdhnbomgmjdpkdklff),
    [Firefox reviews](https://addons.mozilla.org/en-US/firefox/addon/mendeley-web-importer/reviews/?score=2),
    [PDF said available](https://www.elsevier.support/mendeley/answer/what-can-i-do-if-web-importer-says-pdf-available-but-there-isnt)).
    Worth noting: identifier-first is their approach too; what they lack is a second rung when there is none, and
    the person's say.
16. **Paperpile**: well rated in Chrome (about 4.7), a paid service tied to Google's Drive and Docs, its Firefox
    add-on newer and marked experimental with mixed reviews
    ([Chrome store](https://chrome.google.com/webstore/detail/paperpile-extension/bomfdkbfpdhijjbeoicnfhjbdhncfhig),
    [Firefox](https://addons.mozilla.org/en-US/firefox/addon/paperpile-addon/)). Paperpile is the one that marks
    works you already have while you browse; I could not confirm that from a page today.
17. **EndNote** ("Capture Reference", EndNote Click): my searches returned nothing usable; no claim made.

What none of them does: show each field's source, lay the page beside the registries, say "retracted" or
"published since" at the moment of saving, or work on a phone's browser.

---

## 3. The public records to build on

### 3.1 Each source

Every figure below is from the linked page as read on 2026-12-21; limits change (Crossref's changed in December
2025 and again in July 2026), so the code must read the limits a service states in its answers and never assume.

| Source | What it gives | Quality | Limits | Key | Terms |
|---|---|---|---|---|---|
| **Crossref** | The record the publisher deposited for a DOI: title, authors (often ORCID), journal, volume, issue, pages, dates (print and online apart), type, ISSN/ISBN, licence and full-text links, references, relations (preprint of, version of), updates (corrections, retractions, with Retraction Watch's data) | The registry of record for most journal DOIs. As good as the publisher's deposit: titles sometimes in capitals or with markup, abstracts often absent, given names sometimes initials | One DOI: 5 a second without a contact address, 10 with one ("polite"); searches 1 and 3 a second ([access](https://crossref.org/documentation/retrieve-metadata/rest-api/access-and-authentication/), [2025 change](https://crossref.org/blog/announcing-changes-to-rest-api-rate-limits/)) | None | Bibliographic metadata treated as facts, no restriction; Crossref's own additions and Retraction Watch CC0; **abstracts stay the publisher's or author's** ([licence page](https://crossref.org/documentation/retrieve-metadata/rest-api/rest-api-metadata-license-information)) |
| **PubMed / NCBI E-utilities** | For a PMID: title, full author names, journal with its **NLM abbreviation**, volume/issue/pages, structured abstract, MeSH terms, publication types (review, retraction of…), language, DOI and PMCID; an ID converter between PMID, PMCID and DOI | Curated by indexers; the best source for biomedical abstracts, abbreviations and types. Nothing outside biomedicine | 3 requests a second without a key, 10 with ([key page](https://support.nlm.nih.gov/knowledgebase/article/KA-05318/en-us)); many IDs fit in one request | Optional, the person's own, free | NCBI asks tools to name themselves (`tool`, `email`) so it can write before blocking; I could not read the usage page itself today (it showed a CAPTCHA). Abstracts are the publishers' |
| **Europe PMC** | PubMed's records plus preprints (bioRxiv, medRxiv and others), agricultural and patent records, full-text links, whether open, grants, preprint ↔ article links; JSON, XML or Dublin Core | Same core as PubMed, wider | 10 requests a second per address, said by its staff ([developer forum](https://groups.google.com/a/ebi.ac.uk/g/epmc-webservices/c/x3PLL09mels)) | None | Free, commercial use allowed ([forum](https://groups.google.com/a/ebi.ac.uk/g/epmc-webservices/c/nm1b_nIeKIg)); the formal terms page refused the fetch |
| **OpenAlex** | One record per work joined from Crossref, PubMed, repositories: every identifier (DOI, PMID, PMCID), all locations of the work incl. open copies with version and licence, type, authors with institutions, topics, citations | Very wide (books, theses, datasets too). A join made by machine: good for identifiers and open copies, not the authority for a title or a name | Since 2026-02-13 a budget: a single-record lookup costs nothing; lists and searches count against 0.10 USD a day without a key, 1 USD with a free one ([authentication](https://help.openalex.org/api-reference/authentication), [announcement](https://groups.google.com/g/openalex-users/c/rI1GIAySpVQ)) | Not for single lookups; free key for more | Data CC0 |
| **DataCite** | The record for DOIs it registers: datasets, software, many theses and reports, Zenodo, figshare, arXiv's own DOIs | The registry of record for those; fields vary with the repository | Per 5 minutes and address: 500 unnamed, 1000 with a contact in the User-Agent, 3000 signed in ([rate limit](https://support.datacite.org/docs/rate-limit)) | None | Public API, no sign-in ([REST API](https://support.datacite.org/docs/rest-api)); metadata licence not read today (CC0 to my knowledge) |
| **arXiv** | For an arXiv number: title, authors, abstract, categories, versions, the journal reference and DOI once the authors add them, the PDF | Authors' own words; authoritative for the preprint, slow to know about publication | "no more than one request every three seconds", one connection ([terms](https://info.arxiv.org/help/api/tou.html)) | None | Metadata CC0; the PDFs are not to be re-served by others, link to arXiv (a person's own copy for reading is the ordinary use) |
| **Semantic Scholar** | Graph of papers: identifiers across sources (DOI, arXiv, PMID, ACL, DBLP), abstracts, citations, open PDF link | Wide in computer science; machine-made | Without a key a pool "shared among all unauthenticated users", often exhausted; a key starts at 1 a second ([API](https://www.semanticscholar.org/product/api)) | Optional, by request, the person's own | A licence agreement: non-transferable, ended at will, asks for attribution, no redistribution of the API ([licence](https://www.semanticscholar.org/product/api/license)). **The most restrictive of the open ones: last resort, off unless switched on** |
| **Unpaywall** | For a DOI: every known legal open copy, with host (publisher or repository), version (published, accepted, submitted), licence, and the PDF's address; a "best" one | The standard for open copies; Zotero uses it | 100,000 a day asked for, **an email address required in every request** ([API](https://unpaywall.org/products/api), read through [roadoi's manual](https://packages.ropensci.org/roadoi/doc/manual.html) because the page itself came back empty) | None, but the email | Free. Its data also sits inside OpenAlex's locations, which need no email (OpenAlex and Unpaywall are one organisation's; to my knowledge, not re-read today) |
| **Open Library** (Internet Archive) | Books by ISBN, OCLC, LCCN: title, authors, publisher, year, edition, pages, subjects; search | Uneven: community-edited, editions confused, non-English thinner | 1 a second unnamed, 3 with app name and a contact in the User-Agent ([developers](https://openlibrary.org/developers/api)) | None | Open data, monthly dumps; "don't bulk download" by API |
| **National libraries** (books) | Catalogue records by ISBN: Library of Congress, Deutsche Nationalbibliothek, **BnF** (France), **NDL** (Japan), K10plus | The authority for books in their language; what a French or Japanese book needs | Each its own; public search interfaces (SRU/OpenSearch) | Mostly none | **Not researched in this round**: each needs its own reading before use. Named because Jim reads French and Japanese and Open Library alone will disappoint there |
| **DBLP** | Computer-science papers and proceedings: clean author identities, the venue's proper name, BibTeX per record | Curated; the best source for conference papers, which Crossref often has thin | Too many requests answer 429; heavy users are told to take the dump ([FAQ, via search](https://dblp1.uni-trier.de/faq/1474706.html)) | None | CC0 to my knowledge; its FAQ refused the fetch today |
| **Scopus** (Elsevier) | Curated records, abstracts, citation counts, affiliations | High | Weekly quotas per key | **Yes, and more: see below** | **Closed. See below** |

**Scopus, exactly.** What is and is not possible ([use policies](https://dev.elsevier.com/policy.html),
[access](https://pybliometrics.readthedocs.io/en/stable/access.html)):

- Anyone can register a key at dev.elsevier.com, but what a key returns depends on **where the request comes
  from**: inside a subscribing institution's network it answers in full; from home it needs an "institutional
  token" that Elsevier gives only to subscribers through their library, tied to the key and revocable; with
  neither, the search answers thinly and "the abstract and all authors … will not be returned".
- The policy lists the allowed uses one by one. The nearest to ours is "federated search": only for organisations
  that subscribe, core bibliographic data only ("abstracts and references are off-limits"), and the data "cannot
  be indexed or stored in a data repository, other than temporarily for performance reasons". **Keeping a Scopus
  record in a personal library is not among the allowed uses as I read them.** Academic research use needs an
  approved institutional representative and forbids third parties.
- So: **Scopus's API cannot be a source of ours.** No key of ours can ship (the family's rule on capped and keyed
  things, and Elsevier's terms). A person's own key would work only on campus, and what it returned could not
  lawfully be kept.
- **What does work, and is the better answer anyway:** a person looking at Scopus (or Web of Science) in eubrowser
  with their institution's access is looking at a page that names the work's DOI. We read the DOI from the page
  they are on and take the record from Crossref, PubMed and OpenAlex. Scopus is then a place to *find* things, the
  open registries the place the record *comes from*. And Scopus's own Export button gives a RIS or BibTeX file,
  which eureferences already reads. The same holds for Web of Science, EBSCO, ProQuest, Ovid.

### 3.2 Which registry is the authority for a work

By rule, from the identifier, never from the page's opinion:

1. A **DOI** belongs to one registration agency (doi.org answers which, for a DOI's prefix). Crossref's DOIs take
   Crossref's record as the base; DataCite's take DataCite's. Other agencies (mEDRA, JaLC for Japanese journals,
   CNKI, KISTI, Airiti) answer through doi.org's own content negotiation in CSL-JSON; that is the base for those.
   (The agency lookup and negotiation are doi.org services as I know them; their pages were not re-read today.)
2. A **PMID** or **PMCID** takes PubMed's record as the base, and its DOI (PubMed carries it) then brings
   Crossref's beside it.
3. An **arXiv number** takes arXiv's record; if arXiv or Crossref names a published version, that is offered
   (§4.2, "published since").
4. An **ISBN** takes the national library of the book's language where one answers, else Open Library.
5. No identifier: the page's own embedded metadata is the base, and a search of Crossref by title, first author
   and year is offered as a second act (it sends words of the title, so it is asked for, not assumed). A hit is a
   **candidate shown with its differences**, never merged silently: eureferences' `Resolver` and `Compare` already
   work this way.

### 3.3 Which source wins, field by field

One table in `eureferences-core`, read by the merge and by its tests; "base" is the registry of §3.2.

| Field | Order of trust | Rules |
|---|---|---|
| Kind (article, chapter, preprint, thesis, dataset…) | base registry's type → PubMed publication type → page's `citation_*` family (journal/conference/dissertation tags) → schema.org type | The page never overrides a registry. Crossref "posted-content" is a preprint. Unknown stays unknown and is asked, never "Web Page" by default when an identifier exists |
| Title | base → PubMed → page | Markup (`<i>`, MathML, JATS) becomes the library's own italics/sub/superscript or is stripped, never left as tags. A title all in capitals loses to a source with mixed case. Case is otherwise kept as given (sentence or title case is the style's job, `Capitals.kt`). A trailing full stop from PubMed is dropped |
| Authors, editors | base's order and count → PubMed → page | Same people when family names agree in order (`Names.sameFamily`). Then **the fuller given name wins** (PubMed's "Maria Elena" over Crossref's "M. E."). A different count or order is a conflict, shown, never averaged. Group authors stay groups. ORCIDs are kept |
| Journal / book / proceedings title | base → PubMed → DBLP (proceedings) → page | A place name after the title ("Hoboken, NJ") is not part of it |
| Journal abbreviation | PubMed's NLM abbreviation → Crossref `short-container-title` | Fills what eureferences lacks today ("Journal names are not abbreviated", docs/EUREFERENCES.md) |
| Volume, issue, pages, article number | base → PubMed → page | Pages and an article number are two fields; "e12345" is a number, not a page |
| Date | base | Crossref gives online and print dates apart. With a volume or issue assigned, the issue's date is the date and the online date is kept beside it; without, the online date, and the work is marked "not yet in an issue" so a later check knows to look again. When the two years differ the row says so |
| Abstract | PubMed / Europe PMC → Crossref → arXiv (for preprints) → page | Kept whole, with its section headings; never only the last section. It is the publisher's or author's text: fine in a person's own library, never republished by us |
| Identifiers (DOI, PMID, PMCID, arXiv, ISBN, ISSN) | union of all sources | Two sources giving different DOIs for "the same" work means they are not the same work: stop and show |
| Language | PubMed → page (`citation_language`, `lang`) → registry | |
| Publisher, place, edition, ISBN (books) | national library → Open Library → Crossref (book DOIs) → page | |
| Keywords | PubMed MeSH, page keywords | Offered as tags, **unticked**: the person's tags are theirs (the Connector's automatic tags are a known annoyance; they can be switched off there for that reason) |
| Open copy | Crossref licence + link → OpenAlex locations → Europe PMC → arXiv → Unpaywall if the person gave an email | §4.4 |
| Retracted, corrected, concern | Crossref updates (with Retraction Watch) → PubMed publication type | Shown before saving; never hidden behind a merge |
| Published since (for a preprint) | Crossref relation → arXiv's DOI/journal reference → Europe PMC link → OpenAlex | Offered: save the published one, the preprint, or both related |

### 3.4 How a conflict is shown

- Every field row carries a quiet word for its source: Crossref, PubMed, arXiv, the page, you.
- Where sources disagree in a way that matters (`Compare` already knows which differences matter: capitals and
  punctuation do not), the row has one small mark; pressing it lists the other values with their sources, and one
  press takes another. No dialog, no "resolve all".
- Anything the person types wins from then on and is marked "you". A later "check against the record" proposes,
  one by one, and never writes over a "you" field without being told (the rule eureferences already keeps for
  corrections).
- Where each field came from is kept with the work (in the CSL-JSON item under `custom.eureferences`, beside
  folders and tags), so it survives to the phone and the add-ons and can be read by anyone.
- Amber is for news the person could not know: **already in your library**, **retracted**, **published since**.
  Source words and ordinary differences stay plain.

---

## 4. The design

### 4.1 Principles

1. **Identifier first, the page second, a site's rule last** (§4.5).
2. **The person sees it before it is in.** The save is a panel that stays until they act, not a popup on a timer.
3. **Nothing leaves the computer until the person acts**, and then only an identifier, to named services, listed
   on the panel as they are asked. No account anywhere. No service of ours in the middle (Zotero runs one for open
   copies; we will not).
4. **eubrowser asks, eureferences reads.** eureferences keeps no internet on the phone ("ever", CLAUDE.md) and
   needs none on the computer: the browser fetches the registries' answers and hands them over as text, the way it
   already fetches for eusafe's breach check. The rules (which DOI is the page's, how answers are read, the merge,
   "already yours") live once, in `eureferences-core`.
5. **Works with eureferences closed**, with no cloud: a helper of eureferences is started for the moment (§4.6).
6. **Never forced**: the button exists only where eureferences is installed and the switch is on; Zotero's own
   Connector still installs in eubrowser like any Firefox extension and is not touched (to be checked against
   `policies.json` at build time).
7. **Rules, not guesses.** No AI. A match without an identifier is a candidate with its differences shown.

### 4.2 What the person sees (computer)

**The button.** In eubrowser's bar, eureferences' mark as it is (no new mark). Three states, decided from the
page already loaded, with no request to anyone:
- plain: nothing found (the button still works: "Save this page as a web page", and "Find a reference…" to paste
  a DOI or a reference);
- lit: this page names a work (an identifier or embedded metadata), or several (a results page: a small count);
- lit with the family's amber dot: **this work is already in your library** (a question to eureferences on this
  computer only; question 6.3 is whether to ask it while browsing or only at the press).

**The panel** (press the button, or Ctrl+Shift+S; Jim may prefer another key). It stays open until Save or
Close. From top to bottom:

- One line of news when there is any: "Already in your library, in Thesis › Methods. Open it" · "Retracted
  2024/03/02 (Crossref). Details" · "Published since in *Journal*, 2025. Take that one".
- The work as it will be saved: kind, title, authors, where and when, identifiers. Each field editable in place,
  each with its source word and, where sources differ, the mark of §3.4. Everything selectable and copyable. The
  list scrolls; nothing is cut.
- **Where it goes**: the folder (the one last used, shown with its path; pressing opens eureferences' own folder
  tree in its own order, with search) and tags (the person's tags to pick, suggested keywords unticked).
- **The file**: one line saying what can be attached and why it is allowed: "The publisher's PDF (you have access
  on this page)" · "An open copy: accepted manuscript, from HAL, CC BY" · "No copy found that is yours to keep".
  A tick, on when there is one. Never a page snapshot unless asked ("Keep a copy of the page" under More).
- **Asked**: a quiet line listing what was asked of whom: "Crossref and PubMed were asked about
  10.1000/example. Nothing else was sent." Pressing it shows the exact addresses.
- **Save** (the one filled button) · Close. Under **More**: "Copy as a citation" (in the last style used), "Save
  as a file" (RIS, BibTeX, CSL-JSON), "Keep a copy of the page", "Check again".
- After Save the panel says "Saved to Methods" with **Undo** (the family's chip, about ten seconds) and "Open in
  eureferences".

If the work is already in the library, the panel opens on the library's copy with what the record would change
(the existing one-by-one corrections), and offers "Add to another folder" and "Attach this PDF to it" in place of
Save. A second copy is made only by pressing "Save another copy" under More.

**Many items** (a results page, a table of contents, a reference list at the foot of an article): the panel is a
list with a tick per row, each row a title, first author and year as the page shows them, a mark on those already
yours, "Tick all not yet mine". One folder and tags for the lot; each row opens to the single-item view to fix.
The records come from the registries in **one request per source for the whole list** (PubMed, Crossref, OpenAlex
and Europe PMC all take several identifiers at once), never one request per item to the site being looked at:
that is what gets people locked out of Scholar and Web of Science (§2.9). Rows with no identifier (Scholar shows
none) are searched in Crossref by title only when ticked and "Find these" is pressed, a few a second at most, and
come back as candidates.

**A selection, or a DOI anywhere.** Right-click on selected text → "Find this reference": a DOI, PMID, arXiv
number or ISBN in the selection goes the identifier's way; a whole written reference ("Smith J, … 2019;12:34–56")
is read by eureferences' own reference reader (`RefList`) into fields and searched; several lines are several
items. A right-click on a link to doi.org, PubMed or arXiv offers "Save this reference" without opening it. The
address bar's own search takes `ref 10.1000/example` if Jim wants that (small, later).

**A PDF open in the tab.** The button reads, in this order: the address (arxiv.org/pdf/…, …/doi/pdf/10.…), the
PDF's own properties (its XMP and Info fields name a DOI more often than people expect), then the first page's
text. A DOI found in the first page counts as *this* work only when it is the only one there or sits in the
page's header or footer; otherwise the DOIs found are listed as candidates and the person picks. That is the
rule that keeps a cited paper's DOI from naming the file (§2.7). The PDF already loaded is the file attached: no
second download.

### 4.3 What is asked of which service, and when

| Moment | What happens | What leaves the computer |
|---|---|---|
| A page loads | The layer reads the loaded page for identifiers and metadata tags, to light the button | Nothing |
| (if 6.3 is yes) | eureferences on this computer is asked whether it holds that identifier | Nothing |
| The button is pressed | The base registry for the identifier is asked (§3.2), and the others that know that kind of identifier | The identifier, to each named service. No cookie, no referrer, no page address, no account; User-Agent `eureferences` |
| "Find it in the public record" (no identifier) | Crossref is searched | Title, first author's family name, year |
| The file tick is on, at Save | The page's own PDF link is fetched with the browser's session, as if clicked; else the open copy's address | An ordinary request to the publisher or repository the person is already on |
| "Check again" on a saved work (from eureferences, through eubrowser) | The same as the press | The identifier |

Never: a request while only browsing; the library's contents; a list of what was looked at; anything to a
service of ours. Each source has a switch in eubrowser's options under "References" (all the keyless ones on;
Semantic Scholar off; Unpaywall off until an email is given, question 6.2). A service that answers "too many
requests" is left alone for the time it names and the panel says so in plain words: "PubMed asked us to wait; the
record shown is Crossref's."

The requests are made by eubrowser's own layer in the parent process, not by the page and not as the page, so a
site's scripts never see them. They go through the browser's network settings (a person's VPN or proxy applies).

### 4.4 The PDF, when it is legitimately there

In this order, stopping at the first that gives a real PDF (the bytes begin `%PDF`, and where the text can be
read the title's words are in the first pages; otherwise it is refused and the next is tried):

1. **The PDF this page offers** (`citation_pdf_url`, a `rel="alternate"` PDF link, the open tab if it is the
   PDF), fetched by the browser itself with the person's own session. If they can read it here, by subscription,
   by their institution's sign-in or because it is open, they can keep their copy; if the site answers with a
   login page or a challenge, we say "Open the PDF in a tab and press the button there" and do nothing clever.
   Because it is the browser that fetches, the anti-robot walls that stop Zotero's desktop program (§2.6) mostly
   do not arise. No CAPTCHA is ever answered for the person and no wall worked around.
2. **An open copy named by a registry**, with its version and licence said in words: Crossref's licence and
   full-text link, OpenAlex's locations, Europe PMC / PMC, arXiv, and Unpaywall where switched on. Published
   version before accepted before submitted, as Zotero orders them.
3. Nothing: the work is saved without a file, and says so. Never a shadow library, never a guess at an address.

Supplementary files are never taken as the article (a PDF link whose text or address says "supp", "SI",
"appendix" is not the page's PDF unless it is the only one and the person picks it). The file is handed to
eureferences, which keeps it with the work as its files are kept now ("Links to files"; the library helper being
built this week decides where files live).

Institutional proxies: we do not rewrite addresses or redirect anything. A person signed in through their
library's proxy is on a proxied address already and the PDF link on that page is proxied too; that is enough for
stage 3. Remembering a proxy and offering "open this through my library" is a later, explicit button if wanted,
never an automatic redirect (§2.14).

### 4.5 How it stays working when sites change

Three rungs, each tried only when the one above gives nothing, and all decided in the core from the same plain
list of facts the page reader collects:

1. **Identifiers.** A site can redesign every week and its article is still `10.1234/abcd`. Read from, in order
   of trust: the page's metadata (`citation_doi`, `citation_pmid`, `citation_arxiv_id`, `citation_isbn`,
   `dc.identifier`, `prism.doi`, JSON-LD `identifier`/`sameAs`), the address itself (doi.org/…, /doi/10.…,
   pubmed.ncbi.nlm.nih.gov/123…, arxiv.org/abs/…, an ISBN in a catalogue address), `rel="canonical"` and
   `rel="cite-as"` links (the Signposting convention repositories such as Zenodo follow), and last the visible
   text. **A DOI seen only in the text is "on this page", never "this page's"**: an article's reference list is
   full of other works' DOIs. Several of them make the many-items list.
2. **Embedded metadata**, read from the published conventions, by our own reader: Highwire `citation_*`, Dublin
   Core, PRISM, eprints, bepress, schema.org as JSON-LD and microdata (ScholarlyArticle, Book, Thesis, Dataset,
   NewsArticle), Open Graph for news and web pages, COinS spans, and links the page offers to its own export
   (`rel="alternate"` BibTeX, RIS, CSL-JSON; unAPI). Following such a link is a request to the site the person is
   on, made only at the press. These conventions exist because Google Scholar and libraries require them of
   publishers, so they are kept working by the sites themselves.
3. **A site's rule**, for the few important places that have neither: one small table of ours (`sites.json`: a
   host, and where on its pages the identifier or the export link is), data and not code, each row with a made-up
   test page, shipped with eubrowser's updates. When a row stops fitting, rungs 1 and 2 still apply and the worst
   case is a thinner item that says where each field came from.

What we do not carry: six hundred per-site programs that fetch and parse each site's private export formats. That
is the part of the Connector that breaks (§2.4) and the part that is AGPL (§1.2). If the long tail matters to
Jim in use, question 6.5.

News sites, blogs, videos, forum posts (things with no registry): rung 2 only, saved as what schema.org or Open
Graph says they are, with the date read and the date published. Honest and plain; Zotero's translators do more
here (newspapers especially) and that is the one place they would be missed.

### 4.6 Where the code lives, and the seam

```
eubrowser (has the internet)                       eureferences (has the library, no internet)
┌───────────────────────────────────┐              ┌──────────────────────────────────────────┐
│ page reader: DOM → plain facts     │  facts       │ eureferences-core                        │
│ button, panel                      │ ───────────▶ │  Catch: which work(s) is this page about │
│ fetches the addresses it is given  │ ◀─────────── │  Sources: the address to ask, per source │
│ and returns the answers as text    │  asks        │  and how each answer is read             │
│ fetches the PDF                    │ ───────────▶ │  Merge: the table of §3.3, with sources  │
│                                    │  answers     │  Library: already yours? folders, tags   │
│                                    │ ◀─────────── │  save                                    │
└───────────────────────────────────┘  the item    └──────────────────────────────────────────┘
```

**In `eureferences-core`** (plain Kotlin, compiles to JavaScript like the rest of the core):
- `Catch.kt`: page facts in, the work or works the page is about out (the rules of §4.5 and of the PDF case).
- `Sources.kt`: for each source, the address to ask for an identifier or a list of them, and a reader of its
  answer into a `Work` with a source word per field. `Crossref.kt`'s reader is the first; `WorkLookup` stays.
  No networking here: an address out, text in. Tested on hand-written answers in each service's shape, as the
  Crossref client is, and never against the services.
- `Merge.kt`: the table of §3.3 as data, and the merge; `Compare` supplies "differences that matter".
- `CatchHelper.kt`: the pipe, like `EditorHelper`: one JSON line each way.

**The seam's words** (the same on the computer and the phone):

| Word | In | Out |
|---|---|---|
| `catch.see` | the page's facts | the work(s) found, each with its identifiers and what the page alone gives; for each, `have` |
| `catch.asks` | a work's identifiers, the sources switched on | the addresses to fetch, each with the service's name and what it carries |
| `catch.read` | the answers, by address | the merged item, every field with its source and the other values; news (retracted, published since); the open copies |
| `catch.have` | identifiers (or title, author, year) | whether the library holds it, and where |
| `catch.places` | nothing | folders in their order, tags, the folder last used |
| `catch.save` | the item as the person left it, folder, tags, the file's path if any | saved, with an undo token; or "already yours" |
| `catch.undo` | the token | undone |

**On the computer.** `eubrowser/desktop/layer/eureferences/`: `EureferencesCatch.sys.mjs` (button, panel,
fetching, the pipe), an actor pair that reads the page (`EureferencesCatchChild/Parent.sys.mjs`), and
`EureferencesPage.mjs`, the page reader itself, which only collects (meta tags, JSON-LD, COinS, links, address,
selection, DOIs in text, capped in size) and decides nothing. Loaded by `eubrowser.cfg`, behind the pref
`eubrowser.eureferences.catch`, absent where eureferences is not installed; the pattern is `layer/eulock/`.
The engine is not modified.

Who answers: eubrowser starts `eureferences --catch` (found as euoffice's door finds `eureferences --editor`)
over a pipe at the first press and lets it go after some idle minutes. The helper answers see/asks/read/have/
places by itself: the library file is read, not written. **Saving has one writer**: if eureferences' window is
open (its family socket `$XDG_RUNTIME_DIR/eu/eureferences.sock` answers), `catch.save` and `catch.undo` go to the
window, so the work appears in the open list at once and two programs never write one file; if it is closed, the
helper writes, by the library's own safe write, and a window started meanwhile reads the result. The family
socket's 64 KB a line is enough for one item; the PDF travels as a path in a folder both can read, never through
the socket.

**Without eureferences installed** nothing shows (stage 1). Whether eubrowser should carry the core (compiled to
JavaScript, as the Word and Docs add-ons do) so that the panel can still copy a citation or give a RIS file to a
person who has only eubrowser, or only Zotero, is question 6.4.

### 4.7 The phone

eubrowser on Android is Firefox for Android with our layer; eureferences on the phone has no internet and no
permission. The same split holds and needs **no new permission in either app**:

- **In eubrowser** (`eubrowser/android/layer/eureferences/`, laid by `apply.py`): the same `EureferencesPage`
  reader, run in the page as a built-in extension of the engine (the way Firefox for Android ships its own
  reader view; to be confirmed against Fenix's source when built), a menu entry **Save reference** that appears
  when the page names a work, and a bottom sheet drawing the same panel: fields with their sources, news line,
  folder and tags, the file line, Save. A long press on selected text or on a link offers "Find this reference".
- **The seam**: eureferences' family provider (`com.eumeter.eureferences.family`, the family's signature-level
  seam) answers the same seven words. eubrowser fetches; eureferences reads, merges, knows what is already there
  and saves. The PDF is downloaded by eubrowser and handed over as a granted file link, which eureferences copies
  into its own storage.
- **Many items**: the same list, ticked with a thumb.
- **Alone**: eubrowser without eureferences shows nothing of this; eureferences without eubrowser is as today
  (the library comes in as a file). A person with another browser can share a link *to eubrowser*; eureferences
  itself takes no link, having no internet.
- Not in the first phone stage: PDFs opened inside the browser (the phone hands those to a viewer), site rules.

This is the thing no one else has: a real reference catch in a phone's browser, into a library on the phone,
with no account.

### 4.8 Privacy, in one place

- No account, no server of ours, no telemetry. The Zotero route for open copies goes through Zotero's service;
  ours asks the registries directly and only names the work.
- What a registry learns: that someone at this address asked about this DOI. Nothing ties it to a library, and
  nothing is asked while merely browsing.
- No email is sent unless the person typed theirs for that purpose (Crossref's faster pool, Unpaywall, NCBI's
  `email`; all three work or have substitutes without). Keys (OpenAlex, NCBI, Semantic Scholar) are the person's
  own, typed into options, kept in the profile, never in the source or a build.
- The panel's "Asked" line is the record of it, there every time.
- Tests and scripts never contact a registry: hand-written answers and a stand-in server on 127.0.0.1.
- Nothing assumes a country: national libraries are chosen by the book's language or ISBN group, and the person
  orders them in options.

### 4.9 For people who use real Zotero

- **eureferences already reads their Zotero** (read only) and its exports; that does not change.
- **From the panel**: "Save as a file" gives RIS, BibTeX or CSL-JSON of the corrected, merged item. Zotero's own
  Connector offers to import RIS and BibTeX files a browser opens, and Zotero imports all three
  ([Connector preferences](https://www.zotero.org/support/connector_preferences)). So a Zotero user can use ours
  as the better *reader* and keep Zotero as the library, if question 6.4 is yes.
- **Zotero's Connector itself** can be installed in eubrowser beside ours; neither knows of the other.
- **Writing straight into a running Zotero** is possible in principle (the port its own Connector uses) but the
  family's rule is that Zotero is only ever read. Question 6.6.
- Items caught by ours and later brought into Zotero keep their identifiers, so Zotero's own duplicate and
  retraction checks work on them.

### 4.10 Against the complaints

| Complaint (§2) | Ours |
|---|---|
| 1 "Is Zotero running?" | No port, no second program to be running: a helper is started for the moment; one writer |
| 2, 3 bare web page, thin fields | The record comes from the registry of the identifier; the page is the second source; every field says where from |
| 4 breaks when sites change | Identifier → conventions → a small table; no per-site programs |
| 5 duplicates | "Already in your library" before the save, and Save becomes "add to folder / attach" |
| 6 no PDF | The browser fetches with the person's own session; open copies by registry; says plainly when there is none |
| 7 wrong PDF, wrong work | `%PDF` and title check; a DOI in body text is never assumed; supplementary files refused |
| 8 no say at the save | The panel stays; fields, folder and tags are there; Undo after |
| 9 lockouts on results pages | One request per registry for the whole list; nothing asked of the site being read |
| 10 phones | The same thing in eubrowser on Android |
| 11 goes stale | "Published since" and "retracted" at the save; "Check again" later, proposing field by field |
| 12 needs their cloud when closed | No cloud at all |
| 13 snapshots | Off unless asked |
| 14 proxy surprises | Nothing is redirected |

---

## 5. The build, in stages

Each stage ends installed, tested on made-up pages and hand-written answers (never the services), with its store
page lines for eubrowser and eureferences, and an honest note of what was not tried on a real site or phone.

1. **A DOI, anywhere (computer). Small and useful by itself.** The button and "Find this reference" on a
   selection or link; identifiers only (DOI, PMID, arXiv number, from metadata, address, selection); Crossref,
   DataCite and PubMed as sources, the first two through the reader that exists; the panel with fields, source
   words, "already in your library", folder and tags, Save and Undo; `eureferences --catch`; the one-writer rule.
   No PDF, no merge beyond "base registry, PubMed fills abbreviation and abstract". This alone already beats
   complaints 1, 2, 5 and 8 for every page that names a DOI, which is nearly every journal page.
2. **The page as a source, and the merge.** The embedded-metadata reader (rung 2), the full table of §3.3 with
   conflicts shown, Europe PMC, arXiv and OpenAlex, retracted and published-since, pages with no identifier, web
   pages and news.
3. **The file.** The page's PDF by the browser's session, open copies, the checks; the PDF open in a tab.
4. **Many items.** Results pages, tables of contents, a selected reference list; batched asks.
5. **The phone.** Stages 1, 2 and 4 in eubrowser for Android over the seam; then the file.
6. **Books and the long tail.** ISBN with Open Library and the national libraries (each read and agreed first),
   DBLP for proceedings, `sites.json`, "Save as a file", the person's own keys, "Check again" from eureferences.
7. **Only if Jim says** (6.5): the optional AGPL translators pack.

Stage 1 touches: `eureferences-core` (Catch, Sources, CatchHelper; additive), `eureferences-desktop` (the
`--catch` word and three socket words), `eubrowser/desktop/layer/eureferences/` and one line in `eubrowser.cfg`.
It needs the library helper's work on folders and tags to have landed (it has: 2a1f3884) and should wait for the
PDF reader before stage 3.

### 5.1 What is built (2026-12-21), and what is not

Built, on the computer, cut across the stages above by what Jim asked for first (the page's own data, the button
and the hand-over, the page's PDF, the public record):

- **Reading the page** (`eureferences-core` `Catch.kt`; the layer's `EureferencesPage.mjs` only collects). The
  identifier in the order of §4.2: the page's metadata (Highwire `citation_*`, bepress, eprints, PRISM, Dublin
  Core, schema.org as JSON-LD or microdata), then the address, then canonical and cite-as links. A DOI that only
  stands in the text is another work's as far as the page says, and is offered, never taken. Fields from the same
  sources plus a single COinS, Open Graph and the plain title; type, people, date, container, pages, language,
  abstract, keywords. A page with no identifier is still read (a web page, a news article). A selection or a typed
  line is read as an identifier or as a reference written out (the reference reader that exists).
- **The merge** (`CatchMerge.kt`): §3.3's table for the sources that exist. Each field carries its source's name;
  a title in capitals gives way; the fuller given names win person by person; abstract, short journal name and
  language prefer the page or PubMed as the table says; a difference that matters is kept beside the field ("≠",
  the other value, Take); a DOI that the record contradicts is said.
- **The public record** (`CatchDesk.kt` `CatchRecords`): Crossref and PubMed through the `RecordSource`s that
  exist, asked by eubrowser, never by eureferences. PubMed in its two steps (by the DOI, then by the number it
  answered); it gives its short journal name, PMID and PMCID, and its silence about a work Crossref has is not said. Retracted, expression of concern, corrected, "published since" for a preprint
  (with "Take that one"). Failures in words (not found, too many requests with the wait, no answer, an answer that
  is not this DOI's). A work with no identifier is searched for only by its own button and comes back as a
  candidate with its differences; "It is this work" takes it.
- **The button and the panel** (`eubrowser/desktop/layer/eureferences/`): eureferences' own mark in the address
  bar, plain / lit / with the family's dot when the library has the work; Ctrl+Shift+S; "Find this reference" on
  a selection and "Save this reference" on a link to a DOI, in the page's menu. The panel stays until Save or
  Close: kind, every field editable with its source word (what is typed says "you"), the news, folder (the last
  one remembered) and tags (the library's, the page's keywords as suggestions, a new one typed), the PDF line, the
  "asked" line with the very addresses, Save, Undo for about ten seconds, "Open in eureferences". Already in the
  library: where, "Add to this folder", "Add these tags", "Attach this PDF to it", and no second copy.
- **The hand-over** (`eureferences --catch`, `CatchHelper.kt`; `CatchSave`): a helper over a pipe, started by the
  first question, gone after ten idle minutes. It reads the library; a save goes to the open window over the
  family socket (`catch.save`, `catch.undo`) so the file has one writer, and is written by the helper only when no
  window is open. An open window older than this build is never written beside: the panel says to reopen it.
  Where each field came from is kept with the work in the plain file (`custom."eureferences-sources"`).
- **The PDF** (§4.4, the page's own only): the address the page gives (`citation_pdf_url`, eprints, one
  `rel=alternate` PDF that is not a supplement) or the PDF open in the tab, fetched at Save as the page would
  fetch it. Kept only if it is a PDF and, where its words can be read (the installed program; the family's PDF
  reading), its first pages carry the title. Kept under `<library>/pdfs/Family Year Title.pdf` and linked. A
  sign-in page in its place: the work is saved, the file is not, and the panel says to open the PDF in a tab.
- **Switches** (options › References): No reference button · Do not look in my library while browsing · Do not ask
  Crossref · Do not ask PubMed · Do not ask Open Library · Ctrl+Shift+S takes a screenshot.
- **A book by its ISBN** (2026-12-22; Jim left ISBN to judgement, and it is on): a page that names a book by an
  ISBN (schema.org `isbn`, `citation_isbn`, an `/isbn/…` address) and gives no DOI is asked about at Open Library,
  by that ISBN, under the same rules as the others: at the press only, at its one constant host
  (`https://openlibrary.org/api/books?`), no cookie, no referrer, no redirect followed, named among the addresses
  asked. The record is eureferences' own (`OpenLibrarySource`); eureferences leaves it out until eubrowser says it
  may be named, which the layer does when it starts the helper (`-Deureferences.catch.openlibrary=` through
  `JAVA_TOOL_OPTIONS`). The national libraries of §3.2 are not asked: Open Library is the only book record.

Tests (no service, no real site, no library of anyone's): `:eureferences-core:test --tests '*Catch*'` (the reader
on made-up page facts, the merge, the record's answers hand-written, save / already / into / undo, the PDF checks,
the one-writer rule, the pipe); `eubrowser/desktop/tests/eureferences_catch_test.py` (a real headless Firefox on a
copy of the engine, made-up pages, stand-ins for Crossref and PubMed and a made-up PDF on 127.0.0.1, eureferences' helper from
the core's jar on a made-up library: nothing asked before the press, at it one request to Crossref and PubMed's two, none with a cookie or a
referrer, the merged fields and their sources, save into a folder with tags and the PDF, Undo, already yours while
browsing, attach, a sign-in page for a PDF, the search by its own button, an address that is not the record's own
not fetched, the switches).

**Never tried:** in a real window with a person's hand (the panel was drawn headless and read, not looked at); on
any real publisher's, PubMed's, arXiv's or a news site's page; against the real Crossref or PubMed from the panel
(their answers in the tests are written by hand from their documented shape); with the
installed eureferences (the test runs the helper from the jar: the `--catch` word of the packed program, its
window's `catch.save` over the socket and the first-pages check with the real PDF reader are compiled and
unit-tested in their parts, not run end to end); a site that changes its pages in place; a PDF behind a real
institutional sign-in.

**Not built** (each is where §5 puts it): DataCite, Europe PMC, arXiv, OpenAlex and Unpaywall as sources, so a DOI
that neither Crossref nor PubMed knows is saved as the page gives it; a PubMed number or an arXiv number without a
DOI is read from the page but no record is asked by it; the agency lookup at doi.org; open copies from the
registries; reading an identifier from a PDF's own properties or first page; following a page's export link or
unAPI; `sites.json`; many items at once (a selection with several references takes the first and says how many
were left); the national libraries for books; the phone; the panel's "More" (copy a citation, save as a file, keep a copy of the
page, check again); "Save another copy"; taking a record's corrections one by one into a work already in the
library (Check online in eureferences does that); the email field of 6.2 (none is sent, and Unpaywall is not
asked at all); a search field over many folders (a plain list for now).

---

## 6. What Jim decided

Jim, 2026-12-21: "all in the doc and decision recs look good go ahead". Each is decided as recommended; what that
means today is said after each.

1. **Does pressing the button ask the registries at once, or show the page's own data first and wait for a second
   press?** Recommend: at once (the press is the act), with the "Asked" line every time and one sentence the
   first time saying which services and that only the identifier is sent.
   **Decided: at once.** Built so, with the line and the first-time sentence.
2. **An email address for the services that ask for one** (Crossref's faster pool, NCBI's courtesy field,
   Unpaywall, which requires it)? Recommend: send none by default; a field in options where a person may type
   their own; Unpaywall off until they do, since OpenAlex, Crossref, Europe PMC and arXiv cover most open copies.
   (This also settles the open Crossref question in docs/EUREFERENCES.md.)
   **Decided: none by default.** No address is sent; the field for a person's own is not built yet, and Unpaywall is not asked.
3. **Should the button show "already in your library" while browsing**, which means asking eureferences on this
   computer (never the network) about each page that names a work? Recommend: yes; it is the thing people ask
   Zotero for and it costs one local question.
   **Decided: yes.** Built, with its switch.
4. **Should the catch work for a person with eubrowser but no eureferences** (copy a citation, save a RIS/BibTeX
   file, so Zotero users can use it), by eubrowser carrying the core compiled to JavaScript? Recommend: yes, as
   part of stage 6, not before.
   **Decided: yes, in stage 6.** Not built.
5. **Zotero's translators as an optional AGPL pack for sites the three rungs do not reach?** Recommend: not now.
   Build stages 1 to 4, use it, and decide from the sites that actually disappoint; most can be one row in our
   own table. If yes later: a separate download, labelled AGPL, run shut in, never mixed into our files.
   **Decided: not now.**
6. **May the panel hand an item straight to a running Zotero** (through the port its own Connector uses), or only
   by file? Recommend: only by file; "Zotero is only ever read" has served well.
   **Decided: only by file.** Nothing is ever sent to Zotero.
7. **Scopus and Web of Science**: agree that we read the DOI from their pages and their export files, and never
   use their APIs? Recommend: yes (§3.1 says why nothing else is possible).
   **Decided: yes.** Their pages' DOI is read like any page's; their APIs are never used.
8. **A copy of the web page** (snapshot) for web pages and news: off unless asked, as designed, or on for pages
   with no registry (they change and vanish)? Recommend: off, with "Keep a copy of the page" one press away.
   **Decided: off.** "Keep a copy of the page" is not built yet.
9. **The key**: Ctrl+Shift+S is Zotero's and familiar to its users; eubrowser may want it for something else.
   Recommend: Ctrl+Shift+S.
   **Decided: Ctrl+Shift+S.** Built. It is also Firefox's own screenshot key, which the recommendation did not say: the switch "Ctrl+Shift+S takes a screenshot" gives it back, and the screenshot stays in the page's menu. Worth Jim's second look.
10. **Other browsers**: an extension of ours for Firefox and Chrome carrying the same reader, for people without
    eubrowser? Recommend: not until ours has been used for a while; the design does not prevent it.
   **Decided: not yet.**

---

**After the build (Jim, 2026-12-21: "all sounds good there yes"), the four that came out of it, all as built:**

- Ctrl+Shift+S opens the reference panel; the switch gives it back to the screenshot, which stays in the right-click menu.
- The small helper that answers "already in your library" may run while pages that name a work are read, and leaves after ten idle minutes.
- A saved PDF goes into `pdfs/` beside the library, named "Family Year Title.pdf", until the PDFs move to the folder eusync carries.
- Where each field came from stays in the library file under `custom."eureferences-sources"`.

## 7. What I am unsure of

- Forum threads were read mostly through search summaries; counts of how common each complaint is are not known,
  only that each recurs over years. The developer's remark in §2.5 is second-hand.
- Not read today (refused or empty): gnu.org's licence list and FAQ (the claim rests on §13 of our own LICENSE
  file, which is the text itself); NCBI's E-utilities usage chapter (the 3 and 10 a second are from NLM's support
  page; the `tool`/`email` request from memory and a third-party quotation); dblp's FAQ and licence; Unpaywall's
  API page (through a client library's manual); Europe PMC's formal terms; DataCite's metadata licence; the
  Semantic Scholar licence text itself (two versions appeared in search).
- From my own knowledge and not re-read: doi.org's agency lookup and content negotiation; that Unpaywall's data
  is inside OpenAlex's locations; which national libraries Zotero's own ISBN lookup asks; Paperpile's "already in
  your library" marks. Each must be read before the stage that leans on it.
- The national libraries (BnF, NDL, DNB, Library of Congress, K10plus) were not researched: interfaces, limits and
  terms are all to do before stage 6.
- Engineering not yet tried: reading a PDF's properties and first-page text from eubrowser's layer (Firefox's
  viewer has the text; whether the layer can ask it cleanly is unknown, and the alternative is the PDF reader
  eureferences is getting); starting a helper over a pipe from the layer (Firefox has a module for it; euoffice's
  door does the same from Python); a built-in extension inside eubrowser for Android; whether `policies.json`
  leaves Zotero's own Connector installable.
- Legal reading in §1.2 and of Elsevier's policy in §3.1 is a careful layman's, not advice.
- Every limit in §3.1 is a snapshot of 2026-12-21.
