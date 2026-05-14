#!/usr/bin/env bash
# scripts/build.sh — convenience wrappers for common Gradle tasks
set -e

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

case "${1:-help}" in
  debug)
    echo "▶ Assembling debug APK..."
    ./gradlew assembleDebug
    echo "✓ APK: app/build/outputs/apk/debug/app-debug.apk"
    ;;
  release)
    echo "▶ Assembling release APK (minified)..."
    ./gradlew assembleRelease
    echo "✓ APK: app/build/outputs/apk/release/"
    ;;
  test)
    echo "▶ Running unit tests..."
    ./gradlew test
    ;;
  lint)
    echo "▶ Running lint..."
    ./gradlew lint
    ;;
  clean)
    echo "▶ Cleaning build outputs..."
    ./gradlew clean
    ;;
  *)
    echo "Usage: $0 {debug|release|test|lint|clean}"
    exit 1
    ;;
esac
