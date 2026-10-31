# The `fast` phone build only (app/build.gradle.kts): shrink and optimise,
# but NEVER rename — freeze.log stacks, crash reports and the few messages
# built from class names must read the same as a debug build's. The speed
# comes from a non-debuggable, ART-compiled app, not from short names.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
