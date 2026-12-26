// euview's side of the bridge, stood in for (pdf_sign_test.py): what the page posts is kept for the driver; the kept
// signatures' file is a string here; a picture asked for is answered with the one the driver made.
window.__msgs = []
window.__store = null      // the file's text, as PdfSignatures.kt would hand it
window.__pick = null       // the address of the picture the "system's picker" answers with (null: cancelled)
window.__writes = 0
window.euview = {
  post(type, json) {
    const d = JSON.parse(json)
    window.__msgs.push([type, d])
    if (type === 'sigLoad') setTimeout(() => window.euHost.signatures(window.__store), 0)
    if (type === 'sigStore') { window.__store = d.text; window.__writes++ }
    if (type === 'pickImage') setTimeout(() => window.euHost.picked(window.__pick), 0)
  },
}
