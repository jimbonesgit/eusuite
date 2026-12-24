# One runtime for the family's desktop apps (Jim, 2026-11-27)

"sharing where possible is always preferred in general" — decided:

1. **One installed runtime** for every JVM family app (eumeter, eufiles, euview, euweather, eutime, eumessages, eusafe,
   eusync), instead of a copy inside each package; one update moves them all.
2. **One class-data archive** (AppCDS / dynamic CDS) of the shared libraries (Compose, Kotlin, eu-look, eu-desk, eu-common,
   Java's own classes), mapped read-only by every app so the pages are shared in memory.
3. **Process groups**:
   - offline apps — eumeter, eufiles, euview, eutime — run in ONE process (eumeter never has internet: nothing in this
     process may open a network connection; the guarantee stays structural, checked by tests);
   - online apps — euweather, eusync, eumessages — in another;
   - eusafe alone (secrets).
   Each app keeps its own windows, tray, menu entry, settings and identity (WM class, .desktop id); starting one of a group
   starts the group's process if needed; quitting the last window of an app ends only that app; a crash takes only its group.

## Where it stands (2026-12-17): 1 and 2 are built, 3 is not

**How.** `./install-desktop.sh` builds each app's package as before, then `scripts/desktop-runtime/share.py` makes one
package `euruntime<id>` (`/opt/euruntime/<id>`: Java, the common libraries, Skia, and the archive of their classes) and
takes those out of each app's own. What is gathered is `eu-runtime/build.gradle.kts`.

- `<id>` is made from the contents: a runtime never changes once it is on a computer. A new one stands beside the old; the
  last app to leave an old one takes it along (`scripts/desktop-updates/eu-apply-updates`).
- An app is only slimmed when every part taken out is the same to the byte as the shared one. Anything else, or any
  failure: that app goes on whole, as before, and the script says so.
- An app whose runtime is not on the computer is not installed; the version it had stays.
- The archive holds the classes named in `scripts/desktop-runtime/classes.txt`; after a library changes, make the list
  again with `classes.sh` (an old list only means a slower start).

**When the list of modules changes** (2026-12-24: `jdk.net` added, docs/EUSAFE.md §14.35). The runtime's name is made
from what is in it, so a runtime with one more module is a NEW runtime, and every app built after it names the new one.
What a person who has the old one gets:

- Nothing changes until an app is updated. The eusafe already installed goes on with the old Java, and so without the
  check that asks who connects to it (the browser's bridge and the SSH agent on the folder's permissions alone, the
  terminal command not working), until eusafe itself is updated. The fix arrives with eusafe's update and no sooner.
- An updated app needs the new runtime: the helper puts the runtime on first, then the app; an app that is open is
  updated when it is closed, as always, and runs on the old runtime until then.
- For a while both runtimes are on the computer (about 170 MB more). The old one is taken off by the helper once no
  installed app names it, none waits that does, and no running program has it open (`sweep_runtimes`).
- An eusafe built with its own Java inside (not slimmed) carries `jdk.net` in that Java from the same date.

A module an app's own code uses and no list names cannot reach a package any more, for any desktop app (`checkPackedJava`,
from the root build file since 2026-12-24, which also adds `jdk.net` to every app's list: the family socket asks the kernel
who is at its other end, eu-desk `FamilyPeer`), and
the shared runtime checks itself against every app's `modules(...)` when it is made.

**Measured**, all 13 apps as packaged, just started, four at a time (`scripts/desktop-runtime/test.sh`):

| | own copies | shared |
|---|---|---|
| on disk | 2305 MB | 378 MB |
| the packages | 1270 MB | 240 MB |
| memory, added up | 2300 MB | 1754 MB |
| processor time to start them | 41 s | 29 s |

**Not built: the process groups (3).** Each app is still a process of its own.

**These tests run shut off from the computer**: an empty home, no network, a system bus of their own with nobody on it, a
memory cap, and never beside a build. On 2026-12-16 the computer powered off while an earlier form of `test.sh` had all 13
open with the real system bus in reach and a build beside it. The journal shows an orderly power-off and not who asked for
it, so the test is not cleared; the new form cannot ask.
