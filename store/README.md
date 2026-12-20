# The store's pages

What euinstaller shows of each app before and after it is installed, on the phone and on the computer
(docs/EUINSTALLER.md, "The store"). **An app, or a change a person would notice, is not done until its page says so**
(Jim, 2026-12-20): the page, its pictures and "what's new" change with the code.

| | |
|---|---|
| `apps/<app>.json` | one app's page, hand-written, in the fields `build.py` checks |
| `shots/<app>-<n>.webp` | its pictures: real screens of the real app, holding made-up data only. Never anyone's record, mail or files |
| `icons/` | each app's own mark as a picture, drawn from the app's files by `icons.sh` (run it again when a mark changes) |
| `build.py` | checks every page and picture; `build.py <release folder>` writes `eu-store.json` and the pictures into a release |

Fields of a page:
- `app`, `line` (one sentence, at most 100 characters), `about` (paragraphs), `platforms` (`phone`, `computer`, `tv`)
- `groups`: what it does, `[{ "title": …, "items": [ { "title": …, "text": … } ] }]`
- `custom`: every way a person can make it theirs, `[{ "title": …, "text": … }]`
- `together`: what it does more with another app of the family, `[{ "app": …, "text": … }]`
- `needs`: `internet` (a sentence: none, or with whom it talks and why), `permissions` (`[{ "name": …, "why": … }]`, Android's),
  `account` (a sentence), `system` (a sentence)
- `notyet`: what it cannot do, or what is new and little tried. Plain and honest.
- `source`: its folder here; `builton`: whose program it is built on, with the licence, or empty
- `shots`: `[{ "file": …, "where": "phone" | "computer" | "tv", "caption": … }]`, in the order shown
- `new`: newest first, `[{ "date": "2026-12-20", "items": [ … ] }]`: what a person notices, not how it was made

## Taking the pictures

Real screens, made-up people, places and data; phone 1080 wide, computer about 1680, webp, at most 400 KB, no words drawn
on top. No account, number, device name or real channel in view (the computer's name holds its owner's). Each needs the
folder to write to, and asks nothing of the network:

| Pictures of | Made by |
|---|---|
| eumeter, eusafe, eufiles, eureferences, euweather, euinstaller (also as a TV) | `StoreShotsTest` in each `*-desktop` or `desktop` module: `STORE_SHOTS=<folder> scripts/gb :<module>:test --tests '*StoreShotsTest'` (euinstaller also wants `STORE_REL=<a gathered release>`) |
| eubrowser | `eubrowser/desktop/tests/store_shots.py <folder>` |
| eumail on the computer | `eumail/desktop/tests/store_shots.py <engine> <folder>` |
| eutube on the computer | `EUTUBE_SHOTS=<folder> python3 eutube/desktop/tests/window_test.py` |
| eustudio | its `PicturesTest` |
| the phone apps | an emulator in airplane mode, filled by hand with made-up data |

Look at every picture before it goes in. Doing so for the first time found six faults no test had.

Words: app names lowercase; "tile", not panel; no em dashes; plain words; nothing claimed that the code does not do.
The public name is Jim.
