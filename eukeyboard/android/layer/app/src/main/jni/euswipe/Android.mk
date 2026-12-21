# eukeyboard: the open swipe engine as a second library of the app's own native build (eukeyboard/CLAUDE.md).
# engine/ is laid here by eukeyboard/android/apply.py from ../eukeyboard-swipe at its pin: OpenSwipe's engine
# (MIT, (c) 2026 Destin Moss) with LeanBitLab's changes (MIT). jni_euswipe.cpp is ours.
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := libeuswipe
LOCAL_SRC_FILES := jni_euswipe.cpp \
    engine/src/swipe_layout.cpp \
    engine/src/swipe_net.cpp \
    engine/src/swipe_beam.cpp \
    engine/src/swipe_geo.cpp \
    engine/src/swipe_engine.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)/engine/include
LOCAL_CPPFLAGS := -std=c++20 -O3 -fvisibility=hidden -fvisibility-inlines-hidden -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections -Wl,--build-id=none -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL
LOCAL_CLANG := true
LOCAL_SDK_VERSION := 21
LOCAL_NDK_STL_VARIANT := c++_static
include $(BUILD_SHARED_LIBRARY)
