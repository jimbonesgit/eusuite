// SPDX-License-Identifier: GPL-3.0-only
// eukeyboard: the open swipe engine and its model, tried on the desk exactly as the keyboard uses them
// (jni_euswipe.cpp: a layout of rectangles, a word list from memory, the model read from a file, decode).
// Run by swipe_desk.sh. Made-up swipes only: the ideal path through a word's keys, with a seeded wobble.
//
//   swipe_desk MODEL WORDS            WORDS: "word<TAB>frequency 1..255" lines; the first COMMON lines are swiped
//
// Prints the figures by shape alone and with the model, side by side, and ends 0 only when the engine read the model
// and, with it, found at least four in five of the swiped words among its first three, on QWERTY and on AZERTY.
// It does not ask the model to beat shape here: these paths are straight lines, which is what shape matching is
// made for, and the model was trained on real fingers.
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <random>
#include <string>
#include <utility>
#include <vector>
#include "swipekb/swipe_engine.hpp"
#include "swipekb/swipe_layout.hpp"
using namespace swipekb;

static std::vector<SwipeKey> board(const char *const rows[3]) {
    // three rows of letters as a phone draws them: ten columns wide, the shorter rows centred
    std::vector<SwipeKey> keys;
    for (int r = 0; r < 3; ++r) {
        const std::string row = rows[r];
        const float left = (10.f - float(row.size())) / 2.f;
        for (size_t i = 0; i < row.size(); ++i)
            keys.push_back({char32_t(row[i]), (left + float(i) + 0.5f) / 10.f, (float(r) + 0.5f) / 3.f, 0.05f, 1.f / 6.f});
    }
    return keys;
}

struct Figures { int tried = 0, first = 0, three = 0; };

static Figures run(SwipeEngine &e, const std::vector<std::string> &swiped, float wobble, float aspect) {
    Figures f;
    std::mt19937 rng(20261222);
    std::normal_distribution<float> n(0.f, 1.f);
    for (const auto &word : swiped) {
        const auto keys = e.layout().wordKeys(word);
        if (keys.size() < 2) continue;
        std::vector<SwipePoint> trace;
        float t = 0;
        for (size_t k = 0; k + 1 <= keys.size(); ++k) {
            const auto &a = e.layout().keys()[size_t(keys[k])];
            const float ax = a.cx + n(rng) * wobble * 0.1f, ay = a.cy + n(rng) * wobble * 0.1f / aspect * 0.3f;
            if (k + 1 == keys.size()) { trace.push_back({ax, ay, t}); break; }
            const auto &b = e.layout().keys()[size_t(keys[k + 1])];
            const float bx = b.cx + n(rng) * wobble * 0.1f, by = b.cy + n(rng) * wobble * 0.1f / aspect * 0.3f;
            const int steps = std::max(2, int(std::hypot((bx - ax) * 10.f, (by - ay) * 3.f) * 4.f));
            for (int s = 0; s < steps; ++s) {
                const float u = float(s) / float(steps);
                trace.push_back({ax + (bx - ax) * u, ay + (by - ay) * u, t});
                t += 12.f;
            }
        }
        const auto found = e.decode(trace, aspect, 3);
        ++f.tried;
        for (size_t i = 0; i < found.size(); ++i)
            if (e.lexicon().text(found[i].word) == word) { if (i == 0) ++f.first; ++f.three; break; }
    }
    return f;
}

int main(int argc, char **argv) {
    if (argc != 4) return 2;
    const int common = std::atoi(argv[3]);
    std::vector<std::pair<std::string, int>> words;
    std::vector<std::string> swiped;
    std::ifstream in(argv[2]);
    for (std::string line; std::getline(in, line);) {
        const size_t tab = line.find('\t');
        if (tab == std::string::npos || tab == 0) continue;
        words.emplace_back(line.substr(0, tab), std::atoi(line.c_str() + tab + 1));
        if (int(swiped.size()) < common) swiped.push_back(words.back().first);
    }
    if (words.empty()) { std::puts("no words"); return 1; }
    const char *const qwerty[3] = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    const char *const azerty[3] = {"azertyuiop", "qsdfghjklm", "wxcvbn"};
    bool good = true;
    for (int which = 0; which < 2; ++which) {
        SwipeEngine shape, model;
        for (SwipeEngine *e : {&shape, &model}) { e->setLayout(SwipeLayout(board(which ? azerty : qwerty))); e->setWords(words); }
        if (!model.loadModel(argv[1]) || !model.hasModel()) { std::puts("THE MODEL WAS NOT READ by this engine"); return 1; }
        if (shape.hasModel() || !shape.ready() || !model.ready()) { std::puts("an engine is not as asked"); return 1; }
        for (float wobble : {0.15f, 0.30f, 0.45f}) {
            const Figures s = run(shape, swiped, wobble, 0.42f), m = run(model, swiped, wobble, 0.42f);
            std::printf("%s wobble %.2f of a key, %d words of %zu: shape alone first %d%% in three %d%%; with the model first %d%% in three %d%%\n",
                        which ? "AZERTY" : "QWERTY", wobble, s.tried, words.size(), 100 * s.first / s.tried, 100 * s.three / s.tried,
                        100 * m.first / m.tried, 100 * m.three / m.tried);
            if (m.tried == 0 || 100 * m.three / m.tried < 80) good = false;
        }
    }
    std::puts(good ? "swipe desk test passed: the model is read and the words swiped are found" : "swipe desk test FAILED");
    return good ? 0 : 1;
}
