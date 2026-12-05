// tableclip (pass 13b, from ../slidepanel/slideclip.cxx; adds save, unoargs, click, key): drives the slide panel's clipboard and moves in the built engine, headless, the way
// the app's editor does (docs/EUOFFICE.md §18). The editor names slides by their id, makes one
// current (setclientpart), selects the others (selectclientpart: the kit leaves the current slide
// alone), then sends .uno:CopySlide / .uno:DeletePage / .uno:Paste or moveselectedclientparts.
// A clipboard provider like the desktop app's is installed, so every document shares one
// clipboard, as in the desktop app (qt/QtClipboard.cpp), and the copy stays ours.
// The engine runs its main loop as the kit runs it ("unipoll": kit/Kit.cpp), one command per
// turn of the loop, so UNO commands run at once and in order, as in the app; outside that mode
// they are queued and a selection sent after them could overtake them.
//
//   slideclip INSTDIR_PROGRAM PROFILE_URL < script
//
// The script, one command per line (slides counted from 0):
//   load NAME PATH     open a deck and make it the document the next lines act on
//   doc NAME           act on that open deck
//   cur I              make slide I the current one (setclientpart)
//   sel I HOW          select (1), deselect (0) or toggle (2) slide I (selectclientpart)
//   only I             what a plain click does: cur I, every other slide deselected
//   uno CMD            post a UNO command (.uno:CopySlide, .uno:Paste, .uno:DeletePage ...)
//   move POS           moveselectedclientparts position=POS (insert after POS; -1 = first)
//   parts LABEL        print LABEL, the slide names and ids in order, one JSON line
#include <COKit/COKitInit.h>
#include <cstdio>
#include <iostream>
#include <map>
#include <sstream>
#include <string>
#include <unistd.h>
#include <vector>

static void ignore(COKitCallbackType, const char*, void*) {}

// The desktop app's provider, reduced to what the engine asks: the platform clipboard always
// still holds our own copy, so every paste is served from the engine's in-memory clipboard.
static void advertise(const char**) {}
static bool owns() { return true; }
static std::vector<std::string> mimeTypes() { return {}; }
static bool dataFor(const char*, std::vector<char>*) { return false; }

static std::string json(const std::string& s)
{
    std::string r = "\"";
    for (char c : s)
        r += (c == '"' || c == '\\') ? std::string("\\") + c : std::string(1, c);
    return r + "\"";
}

struct Script
{
    COKit* pKit;
    std::vector<std::string> aLines;
    size_t nNext = 0;
    std::map<std::string, COKitDocument*> aDocs;
    COKitDocument* pDoc = nullptr;
};

static void wake(void*) {}

// One command of the script per turn of the engine's loop; the end of the script ends the run.
static int poll(void* pData, int)
{
    Script& s = *static_cast<Script*>(pData);
    if (s.nNext >= s.aLines.size())
    {
        fflush(nullptr);
        // Tearing the engine down can crash on some decks; everything is printed, so leave.
        _exit(0);
    }
    COKit* pKit = s.pKit;
    auto& aDocs = s.aDocs;
    COKitDocument*& pDoc = s.pDoc;
    const std::string aLine = s.aLines[s.nNext++];
    {
        std::istringstream in(aLine);

        std::string aCmd;
        in >> aCmd;
        if (aCmd.empty() || aCmd[0] == '#')
            return 0;
        if (aCmd == "load")
        {
            std::string aName, aPath;
            in >> aName >> aPath;
            pDoc = pKit->documentLoadWithOptions(("file://" + aPath).c_str(), "en-US");
            if (!pDoc) { fprintf(stderr, "slideclip: %s\n", pKit->getError().c_str()); _exit(1); }
            pDoc->initializeForRendering("{}");
            pDoc->registerCallback(ignore, nullptr);
            aDocs[aName] = pDoc;
            return 0;
        }
        if (aCmd == "doc")
        {
            std::string aName;
            in >> aName;
            pDoc = aDocs.at(aName);
            return 0;
        }
        if (!pDoc) { fprintf(stderr, "slideclip: no document loaded\n"); _exit(1); }
        // Every command of the editor's comes with its view made current (kit/ChildSession.cpp).
        pDoc->setView(pDoc->getView());
        if (aCmd == "cur")
        {
            int i; in >> i;
            const std::string aId = pDoc->getPartId(i, 0);
            if (aId != pDoc->getPart())
                pDoc->setPart(aId.c_str());
        }
        else if (aCmd == "sel" || aCmd == "only")
        {
            int i, how = 1; in >> i;
            if (aCmd == "sel") in >> how;
            if (aCmd == "only")
            {
                const std::string aId = pDoc->getPartId(i, 0);
                if (aId != pDoc->getPart())
                    pDoc->setPart(aId.c_str());
                for (int k = 0; k < pDoc->getParts(); ++k)
                    if (pDoc->getPartId(k, 0) != pDoc->getPart())
                        pDoc->selectPart(pDoc->getPartId(k, 0).c_str(), 0);
                return 0;
            }
            const std::string aId = pDoc->getPartId(i, 0);
            if (aId != pDoc->getPart()) // as the kit does: the current slide is left alone
                pDoc->selectPart(aId.c_str(), how);
        }
        else if (aCmd == "uno")
        {
            std::string aUno; in >> aUno;
            pDoc->postUnoCommand(aUno.c_str(), nullptr, false);
        }
        else if (aCmd == "move")
        {
            int nPos; in >> nPos;
            pDoc->moveSelectedParts(nPos, false, -1);
        }
        else if (aCmd == "save")
        {
            std::string aPath; in >> aPath;
            if (!pDoc->saveAs(("file://" + aPath).c_str(), "pptx", nullptr))
                fprintf(stderr, "tableclip: save failed: %s\n", pKit->getError().c_str());
        }
        else if (aCmd == "unoargs")
        {
            std::string aUno, aArgs; in >> aUno; std::getline(in, aArgs);
            pDoc->postUnoCommand(aUno.c_str(), aArgs.c_str(), false);
        }
        else if (aCmd == "click")
        {
            int x, y, n = 1; in >> x >> y >> n;
            pDoc->postMouseEvent(COKitMouseEventType(0), x, y, n, 1, 0);
            pDoc->postMouseEvent(COKitMouseEventType(1), x, y, n, 1, 0);
        }
        else if (aCmd == "key")
        {
            int c, k; in >> c >> k;
            pDoc->postKeyEvent(COKitKeyEventType(0), c, k); pDoc->postKeyEvent(COKitKeyEventType(1), c, k);
        }
        else if (aCmd == "parts")
        {
            std::string aLabel; in >> aLabel;
            std::string aOut = "{\"label\":" + json(aLabel) + ",\"current\":";
            int nCurrent = pDoc->getPartIndex(pDoc->getPart().c_str(), 0);
            aOut += std::to_string(nCurrent) + ",\"slides\":[";
            for (int k = 0; k < pDoc->getParts(); ++k)
                aOut += (k ? "," : "") + json(pDoc->getPartName(k));
            aOut += "],\"ids\":[";
            for (int k = 0; k < pDoc->getParts(); ++k)
                aOut += (k ? "," : "") + json(pDoc->getPartId(k, 0));
            std::cout << aOut << "]}" << std::endl;
        }
        else
        {
            fprintf(stderr, "slideclip: unknown command %s\n", aCmd.c_str());
            _exit(2);
        }
    }
    return 0;
}

int main(int argc, char** argv)
{
    if (argc < 3) { fprintf(stderr, "usage: slideclip PROGRAM PROFILE_URL < script\n"); return 2; }
    setenv("SAL_KIT_OPTIONS", "unipoll", 1); // the kit's own way of running the engine
    COKit* pKit = cok_init_2(argv[1], argv[2]);
    if (!pKit) { fprintf(stderr, "slideclip: the engine did not start\n"); return 1; }
    static COKitClipboardProvider aProvider{};
    aProvider.advertiseToPlatform = advertise;
    aProvider.ownsClipboard = owns;
    aProvider.getMimeTypes = mimeTypes;
    aProvider.getDataForMimeType = dataFor;
    pKit->installClipboardProvider(&aProvider);

    Script aScript{ pKit };
    std::string aLine;
    while (std::getline(std::cin, aLine))
        aScript.aLines.push_back(aLine);
    pKit->runLoop(poll, wake, &aScript);
    fprintf(stderr, "slideclip: the engine's loop ended early\n");
    _exit(1);
}
