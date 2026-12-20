"""The add-ons' built files, read: the Word manifest well-formed and every address in it under the base it was built
for; the Google Docs project asking exactly its two scopes; the pages loading nothing from anywhere but Office.js.
    python3 -I static_test.py <out folder> <base>"""
import json, re, sys, xml.etree.ElementTree as ET
from pathlib import Path

out, base = Path(sys.argv[1]), sys.argv[2]
passed = failed = 0
def check(name, ok, detail=""):
    global passed, failed
    if ok: passed += 1
    else: failed += 1; print("FAIL", name, ("\n  " + str(detail)[:400]) if detail else "")

NS = {"o": "http://schemas.microsoft.com/office/appforoffice/1.1", "bt": "http://schemas.microsoft.com/office/officeappbasictypes/1.0"}
try:
    root = ET.parse(out / "manifest.xml").getroot()
    check("manifest: well-formed, a task pane add-in", root.tag == "{%s}OfficeApp" % NS["o"])
    check("manifest: provider Jim Bones", root.findtext("o:ProviderName", namespaces=NS) == "Jim Bones")
    check("manifest: name eureferences", root.find("o:DisplayName", NS).get("DefaultValue") == "eureferences")
    check("manifest: an id that is a GUID", re.fullmatch(r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}", root.findtext("o:Id", namespaces=NS) or ""))
    check("manifest: Word", [h.get("Name") for h in root.find("o:Hosts", NS)] == ["Document"])
    urls = [e.get("DefaultValue") for e in root.iter() if (e.get("DefaultValue") or "").startswith("http")]
    check("manifest: every address under " + base, urls and all(u.startswith(base) for u in urls), urls)
    check("manifest: the pane at " + base + "taskpane.html", root.find("o:DefaultSettings/o:SourceLocation", NS).get("DefaultValue") == base + "taskpane.html")
    check("manifest: read and write the document, nothing more", root.findtext("o:Permissions", namespaces=NS) == "ReadWriteDocument")
except ET.ParseError as e:
    check("manifest: well-formed", False, e)
site = out / "word-site"
for f in ["taskpane.html", "pane.js", "pane.css", "word-host.js", "eureferences.js", "styles.js", "STYLES-NOTICE.txt", "index.html", "manifest.xml"] + [f"assets/icon-{n}.png" for n in (16, 32, 64, 80, 128)]:
    check("site has " + f, (site / f).is_file())
for n in (16, 32, 64, 80, 128):
    png = (site / f"assets/icon-{n}.png").read_bytes()
    check(f"icon {n}: a {n}x{n} PNG", png[:8] == b"\x89PNG\r\n\x1a\n" and int.from_bytes(png[16:20], "big") == n and int.from_bytes(png[20:24], "big") == n)
pane = (site / "taskpane.html").read_text()
external = re.findall(r'(?:src|href)="(https?:[^"]+)"', pane)
check("task pane: only Office.js from elsewhere", external == ["https://appsforoffice.microsoft.com/lib/1/hosted/office.js"], external)

gd = out / "gdocs"
manifest = json.loads((gd / "appsscript.json").read_text())
check("appsscript.json: exactly the current document and the sidebar", manifest.get("oauthScopes") == [
    "https://www.googleapis.com/auth/documents.currentonly", "https://www.googleapis.com/auth/script.container.ui"], manifest)
check("appsscript.json: no other service", set(manifest) <= {"timeZone", "runtimeVersion", "oauthScopes"}, manifest)
code = (gd / "Code.gs").read_text()
check("Code.gs: @OnlyCurrentDoc", "@OnlyCurrentDoc" in code)
check("Code.gs: no fetch, no Drive, no other service", not re.search(r"UrlFetchApp|DriveApp|PropertiesService|CacheService|MailApp|GmailApp", code))
side = (gd / "Sidebar.html").read_text()
check("Sidebar.html: nothing loaded from anywhere", not re.search(r'(?:src|href)\s*=\s*["\']?(?:https?:)?//', side))
check("Sidebar.html: the rules, the Docs side and the pane inlined", "useLibrary" in side and "euRead" in side and "eu-pane" in side and "{{" not in side)
for f in ["pane.js", "word-host.js"]:
    check(f + ": no long dashes in what a person reads", "—" not in re.sub(r"/\*.*?\*/|//[^\n]*", "", (site / f).read_text(), flags=re.S))
print(f"static: {passed} passed, {failed} failed")
sys.exit(1 if failed else 0)
