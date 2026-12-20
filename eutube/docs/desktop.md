# eutube on the computer: the window (2026-12-20)

Jim: "eutube desktop shouldnt force jump to full screen like it does, the logo doesnt show, its really bad please work heavily
on fixing its unusuable."

## What it is now

`eutube` opens an ordinary window: the system's title bar, a size and place it remembers, eutube's mark as its icon. Inside, one
bar of ours and either eutube's start page or **YouTube's ordinary page**. The television page of before (remote.md §20) is a mode:
the gear › "Use as a TV screen", the menu entry's own action "As a TV screen", or `eutube --tv`.

**Why YouTube's ordinary page.** The television page is made for a remote: no pointer, its own on-screen keyboard, a ten-foot
size. No frame round it makes that a program for a desk. SmartTube and our phone interface are Android views and do not run here.
A player of our own would mean reading YouTube's streams ourselves, which the desktop has never done. The ordinary page already
does sign-in, search, subscriptions, captions and quality with a mouse and a keyboard, so eutube adds the frame, the start page,
going on where a video was left, skipping marked parts, films and series, and being found by phones.

| In the window | |
|---|---|
| Start page | Search (has the keys at once; an address pasted there opens), "Go on watching" (what was played here, kept in eutube's own profile, with Clear and Undo), the person's pages (Home, Subscriptions, Watch later, Playlists, History: YouTube's own, after signing in on its page), and places to look |
| Bar | The mark (start page), back, forward, reload, what is on, a search field while the page shows none of its own, films and series, full screen, the gear |
| Gear | Skip marked parts, Phones can find this computer, Films and series, Use as a TV screen, and on a page "Open in my browser" |
| Full screen | Only when asked: the button, F on a video, a double click on it, F11. Escape leaves. Never on opening, even if it was closed that way |
| Keys | Alt+Left, Alt+Right, Alt+Home, Ctrl+W, and YouTube's own |
| A link that leaves YouTube | Opens in the person's own browser |
| A phone casting here | The television page opens in the window; Back returns to what was there |
| eutube opened again | The one window comes to the front; with an address, that video opens in it |

On the TV screen, Escape twice goes back to the window, with the video that was on.

## The faults and their causes

- **Full screen:** the launcher always started the engine with `--kiosk`. Now only for the TV screen.
- **Full screen again, after it was "fixed"** (Jim, 2026-12-20: "still … forcing full screen NOT in a window as you claimed you
  fixed"): the window was on the computer, in `/usr/share/eusuite/eutube`, but the menu started the copy in the home folder from the
  day before, and the package replaced that one only at the next login, without a word. Now the newer of the two is always the one
  that starts: laid when the package is installed, and again before any start (`make-layer-debs.sh`, the launchers' `EU_FRESH`;
  `scripts/desktop-updates/test-layer-start.sh`).
- **The United States:** the films' country came from the language (en_US). Now the clock's place, or the person is asked.
- **No logo:** `gtk-update-icon-cache` without `-f` believes a cache written in the same second as a new picture is up to date.
  `install-desktop.sh` puts eubrowser, eumail and eutube on within a second, so eutube's picture was on disk and missing from the
  cache, and the desktop believes the cache. Now `-f`, in all three installers. The window also shows the mark itself now.

## Where it is

| File | What |
|---|---|
| `desktop/eutube` | The launcher: window or TV screen, the size kept, going from one to the other (`again`) |
| `desktop/layer/EutubeTv.sys.mjs` | Both modes: what is shown, addresses, phones, keys |
| `desktop/layer/EutubeBar.sys.mjs` | The bar, its menu, the start page, their look |
| `desktop/layer/EutubeWatched.sys.mjs` | "Go on watching" |
| `desktop/layer/EutubeTvChild.sys.mjs` | In the page: as in remote.md §20, and what is played and how far |

`desktop/tests/window_test.py` installs it in a made-up home and uses the window; `tv_screen_test.py` does the TV screen. Both
ask only `standin.py` or their own stand-in, on this computer.

## Not proven

Everything was run against **stand-in pages**, never YouTube: whether its ordinary page behaves in this engine, signing in, its
full-screen button and search field being where the layer looks for them (if not: F11 still fills the screen, and our own search
field comes), and advertising. The part that takes adverts out of the page's data is as it was; it was written for the television
page and is not extended, so a video opened straight from an address may show adverts on the ordinary page.
