// SPDX-License-Identifier: GPL-3.0-only
// eukeyboard: the keyboard's door to the open swipe engine (engine/, MIT). Three calls, no state of its own.
// The engine never throws and never touches a file but the model it is told to read.
#include <jni.h>
#include <cstdlib>
#include <string>
#include <utility>
#include <vector>
#include "swipekb/swipe_engine.hpp"
#include "swipekb/swipe_layout.hpp"

using namespace swipekb;

namespace {
std::string text(JNIEnv *env, jbyteArray a) {
    std::string s(static_cast<size_t>(env->GetArrayLength(a)), '\0');
    if (!s.empty()) env->GetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte *>(s.data()));
    return s;
}
}

#define EU_FN(type, name) extern "C" JNIEXPORT type JNICALL Java_com_eumeter_eukeyboard_swipe_EuSwipeJni_##name

// labels: one code point per letter key; boxes: centre x, centre y, half width, half height per key, 0..1 of the
// letter area; words: UTF-8 "word<TAB>frequency 0..255<NEWLINE>" lines; model: the model file's path, or empty for
// shape matching alone. Returns the engine, or 0. out[0] says whether the model was read (1) or not (0).
EU_FN(jlong, nativeCreate)(JNIEnv *env, jclass, jbyteArray model, jintArray labels, jfloatArray boxes, jbyteArray words, jintArray out) {
    const jsize n = env->GetArrayLength(labels);
    if (n == 0 || env->GetArrayLength(boxes) != 4 * n) return 0;
    std::vector<jint> l(static_cast<size_t>(n));
    std::vector<jfloat> b(static_cast<size_t>(4 * n));
    env->GetIntArrayRegion(labels, 0, n, l.data());
    env->GetFloatArrayRegion(boxes, 0, 4 * n, b.data());
    std::vector<SwipeKey> keys;
    keys.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) keys.push_back({char32_t(l[i]), b[4 * i], b[4 * i + 1], b[4 * i + 2], b[4 * i + 3]});
    std::vector<std::pair<std::string, int>> list;
    const std::string all = text(env, words);
    for (size_t start = 0, end; (end = all.find('\n', start)) != std::string::npos; start = end + 1) {
        const size_t tab = all.find('\t', start);
        if (tab == std::string::npos || tab > end || tab == start) continue;
        int f = std::atoi(all.c_str() + tab + 1);
        list.emplace_back(all.substr(start, tab - start), f < 0 ? 0 : (f > 255 ? 255 : f));
    }
    auto *engine = new SwipeEngine();
    engine->setLayout(SwipeLayout(std::move(keys)));
    engine->setWords(list);
    const std::string path = text(env, model);
    // a model that does not read leaves the engine matching by shape: swiping never depends on the model
    const bool withModel = !path.empty() && engine->loadModel(path);
    if (!engine->ready()) { delete engine; return 0; }
    if (out && env->GetArrayLength(out) > 0) { jint v = withModel ? 1 : 0; env->SetIntArrayRegion(out, 0, 1, &v); }
    return reinterpret_cast<jlong>(engine);
}

// points: x, y (0..1 of the letter area) and milliseconds since the first, per point; aspect: the letter area's
// height over its width. Returns up to count lines "word<TAB>score", best first; the score is in nats relative to
// the best (0 or less).
EU_FN(jbyteArray, nativeDecode)(JNIEnv *env, jclass, jlong handle, jfloatArray points, jfloat aspect, jint count) {
    std::string out;
    auto *engine = reinterpret_cast<SwipeEngine *>(handle);
    if (engine) {
        std::vector<jfloat> p(static_cast<size_t>(env->GetArrayLength(points)));
        if (!p.empty()) env->GetFloatArrayRegion(points, 0, static_cast<jsize>(p.size()), p.data());
        std::vector<SwipePoint> trace;
        trace.reserve(p.size() / 3);
        for (size_t i = 0; i + 2 < p.size(); i += 3) trace.push_back({p[i], p[i + 1], p[i + 2]});
        if (trace.size() >= 2) {
            const auto found = engine->decode(trace, aspect, count);
            for (const auto &c : found) {
                out += engine->lexicon().text(c.word);
                out += '\t';
                out += std::to_string(c.score - found.front().score);
                out += '\n';
            }
        }
    }
    jbyteArray result = env->NewByteArray(static_cast<jsize>(out.size()));
    if (result && !out.empty()) env->SetByteArrayRegion(result, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}

EU_FN(void, nativeDestroy)(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<SwipeEngine *>(handle);
}
