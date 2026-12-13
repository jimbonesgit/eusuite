/* A PDF ATTACHMENT WHILE eumail IS A TAB OF eubrowser (Jim, 2026-12-08: "if eumail open in browser a download opens
   new tab in eumails reader not browsers, and doesnt show up as download in the browser download box").

   Thunderbird opens a PDF attachment in a tab of its own, in its own copy of the PDF reader. Lent to eubrowser that
   was a second reader inside the browser, without what the person keeps in the browser's, and the file was nowhere in
   the browser's downloads. Now, while lent to eubrowser:
   - the attachment is written to a private temporary file (Thunderbird's own: a 0700 folder, removed at exit),
   - eubrowser is told `open {url, saved, name}` over the tab line; it checks the file is a PDF, saves it as a download
     of its own (its downloads folder, its downloads list) and opens that in ITS reader, as a tab after eumail's,
   - eubrowser not answering within 5 s, saying no (an older one), or anything failing: Thunderbird's own way, as before.
   In its own window nothing changes: Thunderbird's reader, in a tab of eumail. (The signatures kept in the reader are
   shared between the two programs whichever opens the file: EuPdfSignatures.sys.mjs.)
   Pref `eumail.pdf.inHolder` false: always Thunderbird's own way. */

import * as Tabs from "resource://eumail-ui/EumailTabs.sys.mjs";

const PREF = "eumail.pdf.inHolder";
let started = false;

function report(what, e) { console.error("eumail pdf: " + what, e); }

function isPdf(att) {
  const name = String(att.name || "");
  return att.contentType == "application/pdf" || /\.pdf$/i.test(name);
}

/** True when the holder took it. */
async function toHolder(att) {
  if (!att.hasFile || (await att.isEmpty())) return false;   // Thunderbird's own words for an empty or missing one
  const { DownloadPaths } = ChromeUtils.importESModule("resource://gre/modules/DownloadPaths.sys.mjs");
  let name = DownloadPaths.sanitize(String(att.name || "")) || "document.pdf";
  if (!/\.pdf$/i.test(name)) name += ".pdf";
  const file = await att.setupTempFile(name);
  await att.saveToFile(file.path, true);
  return Tabs.openInHolder(Services.io.newFileURI(file).spec, false, { saved: file.path, name }, 5000);
}

/** Called once from EumailUi.init. */
export function init() {
  if (started) return;
  started = true;
  const { AttachmentInfo } = ChromeUtils.importESModule("resource:///modules/AttachmentInfo.sys.mjs");
  const own = AttachmentInfo.prototype.open;
  if (typeof own != "function" || typeof AttachmentInfo.prototype.saveToFile != "function" || typeof AttachmentInfo.prototype.setupTempFile != "function") {
    report("wrap", new Error("Thunderbird's AttachmentInfo moved: PDFs open as Thunderbird opens them"));
    return;
  }
  AttachmentInfo.prototype.open = async function (browsingContext) {
    try {
      if (isPdf(this) && Services.prefs.getBoolPref(PREF, true) && Tabs.lentTo() === "eubrowser" && (await toHolder(this))) return undefined;
    } catch (e) { report("holder", e); }
    return own.call(this, browsingContext);
  };
}
