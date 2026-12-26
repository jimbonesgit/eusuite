/* A program whose exit never finishes, for closesall.py: what the C library runs last at every exit waits for ever here, as
   it did in euinstaller on 2026-12-23 (Java done and frozen, its process there for two days). Loaded with LD_PRELOAD into
   the play's own copies and nothing else. Only the program itself, not what it starts. */
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <dirent.h>
static void never(void) {
    int n = 0; DIR *d = opendir("/proc/self/task");
    if (d) { while (readdir(d)) n++; closedir(d); }
    if (n > 12) for (;;) pause();   /* (Java, not a small helper it runs) */
}
__attribute__((constructor)) static void begin(void) { atexit(never); }
