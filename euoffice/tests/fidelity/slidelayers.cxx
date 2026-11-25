// slidelayers: draws every slide of a deck the way the slideshow does (docs/EUOFFICE.md §17.8).
// The app's slideshow (Collabora's JS presenter) asks the engine for one bitmap per layer of a slide:
// the background, the master's objects, then the slide's objects, with every animated shape on a
// layer of its own. This asks the built engine for those same layers, headless, through the engine's
// own client API (COKit: createSlideRenderer / renderNextSlideLayer), and writes them for slideshow.py.
//
//   slidelayers INSTDIR_PROGRAM PROFILE_URL DECK OUTDIR [WIDTH HEIGHT]
//
// OUTDIR gets layers.jsonl (one line per layer: slide, index, the engine's own JSON) and one raw
// RGBA file per bitmap layer. Built by slideshow.py with the engine's headers (no engine build).
#include <COKit/COKitInit.h>
#include <cstdio>
#include <unistd.h>
#include <fstream>
#include <regex>
#include <string>
#include <vector>

static void ignore(COKitCallbackType, const char*, void*) {}

int main(int argc, char** argv)
{
    if (argc < 5) { fprintf(stderr, "usage: slidelayers PROGRAM PROFILE_URL DECK OUTDIR [W H]\n"); return 2; }
    const unsigned nWidth = argc > 5 ? atoi(argv[5]) : 640, nHeight = argc > 6 ? atoi(argv[6]) : 360;
    COKit* pKit = cok_init_2(argv[1], argv[2]);
    if (!pKit) { fprintf(stderr, "slidelayers: the engine did not start\n"); return 1; }
    const std::string aUrl = std::string("file://") + argv[3], aOut = argv[4];
    COKitDocument* pDoc = pKit->documentLoadWithOptions(aUrl.c_str(), "en-US");
    if (!pDoc) { fprintf(stderr, "slidelayers: %s\n", pKit->getError().c_str()); return 1; }
    pDoc->initializeForRendering("{}");
    pDoc->registerCallback(ignore, nullptr);
    const std::string aInfo = pDoc->getPresentationInfo();
    std::ofstream(aOut + "/presentation.json") << aInfo;
    std::vector<std::pair<std::string, int>> aSlides;
    const std::regex aSlide("\"hash\": *\"([^\"]+)\", *\"index\": *([0-9]+)");
    for (auto it = std::sregex_iterator(aInfo.begin(), aInfo.end(), aSlide); it != std::sregex_iterator(); ++it)
        aSlides.emplace_back((*it)[1], std::stoi((*it)[2]));
    std::ofstream aIndex(aOut + "/layers.jsonl");
    for (auto& [aHash, nSlide] : aSlides)
    {
        auto oSize = pDoc->createSlideRenderer(aHash.c_str(), nSlide, COKitPixelSize{ nWidth, nHeight }, true, true);
        if (!oSize) { aIndex << "{\"slide\":" << nSlide + 1 << ",\"error\":\"no renderer\"}\n"; continue; }
        for (int k = 0;; ++k)
        {
            std::vector<unsigned char> aBuf(size_t(4) * oSize->nWidth * oSize->nHeight, 0);
            const COKitSlideLayer aLayer = pDoc->renderNextSlideLayer(aBuf, 1.0);
            if (aLayer.bIsDone) break;
            if (aLayer.aJsonMessage.empty()) continue;
            std::string aFile;
            if (aLayer.bIsBitmapLayer)
            {
                char aName[64];
                snprintf(aName, sizeof aName, "s%03d_l%03d.rgba", nSlide + 1, k);
                aFile = aName;
                std::ofstream(aOut + "/" + aFile, std::ios::binary).write(reinterpret_cast<char*>(aBuf.data()), aBuf.size());
            }
            aIndex << "{\"slide\":" << nSlide + 1 << ",\"k\":" << k << ",\"w\":" << oSize->nWidth << ",\"h\":" << oSize->nHeight
                   << ",\"file\":\"" << aFile << "\",\"msg\":" << aLayer.aJsonMessage << "}\n";
        }
        pDoc->postSlideshowCleanup();
    }
    aIndex.close();
    // Tearing the engine down after this can crash on some decks; the layers are written, so leave.
    fflush(nullptr);
    _exit(0);
}
