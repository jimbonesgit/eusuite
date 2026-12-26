/* What froze euinstaller on 2026-12-23, made certain instead of one close in some hundred (closesall.py; docs/FAMILY_UI.md
   §22): Java's X11 thread is told "no such window" by the X server, inside libX11 with the display's lock held, at the
   moment Java leaves. The window kit's own leaving step frees its keyboard (XkbFreeKeyboard); from there on a few events
   arrive, each making that thread ask about a window that is not there, and the telling takes half a second. Loaded with
   LD_PRELOAD into the play's own copies only. */
#define _GNU_SOURCE
#include <X11/Xlib.h>
#include <dlfcn.h>
#include <pthread.h>
#include <string.h>
#include <unistd.h>
static XErrorHandler java;
static __thread int asking;
static volatile int leaving;
static Display *shown;
#define REAL(f) static __typeof__(&f) real; if (!real) real = dlsym(RTLD_NEXT, #f)
#define X(f) ((__typeof__(&f)) dlsym(RTLD_DEFAULT, #f))
static int slow(Display *d, XErrorEvent *e) { if (asking) usleep(500000); return java ? java(d, e) : 0; }
XErrorHandler XSetErrorHandler(XErrorHandler h) {
    REAL(XSetErrorHandler);
    Dl_info i; if (h && dladdr((void *)h, &i) && i.dli_fname && strstr(i.dli_fname, "libawt_xawt")) { java = h; real(slow); return 0; }
    return real(h);
}
int XNextEvent(Display *d, XEvent *ev) {
    REAL(XNextEvent);
    int r = real(d, ev); char name[32] = "";
    pthread_getname_np(pthread_self(), name, sizeof name);
    if (!strncmp(name, "AWT-XAWT", 8)) {
        shown = d;
        if (leaving) { char *n = 0; asking = 1; X(XFetchName)(d, 0x7fffff1, &n); asking = 0; }
    }
    return r;
}
void XkbFreeKeyboard(void *k, unsigned w, int all) {
    static void (*real)(void *, unsigned, int); if (!real) real = dlsym(RTLD_NEXT, "XkbFreeKeyboard");
    real(k, w, all);
    if (shown && !leaving) {
        Window w = X(XCreateSimpleWindow)(shown, X(XDefaultRootWindow)(shown), 0, 0, 1, 1, 0, 0, 0);
        XEvent e; memset(&e, 0, sizeof e); e.xclient.type = ClientMessage; e.xclient.window = w; e.xclient.format = 32; e.xclient.message_type = 1;
        leaving = 1;
        for (int i = 0; i < 6; i++) X(XSendEvent)(shown, w, False, 0, &e);
        X(XFlush)(shown);
    }
}
