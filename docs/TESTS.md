# Tests: the rules

Short, and for whoever writes or runs a test here, person or helper.

## A test never sees the real home

A test uses made-up data in folders of its own. It never reads or writes the record (`~/eumeter`), a vault, mail,
messages, a browser profile, or the settings and data of a running family app, and it never talks to the family
socket the running apps listen on. This is not left to each test to remember (one did not, see below): the build
makes it so.

**Gradle tests, every module** (the root `build.gradle.kts`, "A TEST NEVER SEES THE REAL HOME"). Every `Test` task,
the phone modules' unit tests included, runs with:

| What a program asks | What a test gets |
|---|---|
| `user.home`, `HOME` | `<module>/build/eu-test/<task>/home`, made new for each run |
| `XDG_CONFIG_HOME`, `XDG_DATA_HOME`, `XDG_STATE_HOME`, `XDG_CACHE_HOME` | that home's `.config`, `.local/share`, `.local/state`, `.cache` |
| `XDG_RUNTIME_DIR` (the family socket `eu/<app>.sock`, the session bus) | a folder made new for each run and removed after: `$XDG_RUNTIME_DIR/eu-test/<module>-<task>` |
| `DISPLAY`, `WAYLAND_DISPLAY`, `DBUS_SESSION_BUS_ADDRESS` | not set: no window of the person's is listed, raised or drawn over, no notification of theirs is reached |

The two folders are told to the tests as the system properties `eu.test.home` and `eu.test.run`.

**The proof runs with every module.** `gradle/test-guard/com/eumeter/testhome/EuTestHomeGuardTest.java` is compiled
into the tests of every module that has a `src/test` folder. It fails the module's run if `user.home`, `HOME` or any
XDG folder seen inside the test JVM is the real one (the real home's path is read from the account list and only
compared; nothing in it is opened), or if a display or a session bus is set.

What follows from it when writing a test:

- Need a file from the real world (a phone's recording, an office document)? Make one up and commit it as a test
  resource. `desktop/src/test/resources/phone-recording/` holds two recordings of a made-up tone written by Android's
  own encoder and container writer; `desktop/src/test/phone-recording-source/Tone.java` says how they were made.
- Need something outside the repo that is not anybody's data (upstream source beside the repo, a tool)? The build
  names it with a property, as `eureferences-core/build.gradle.kts` does for Collabora's test documents
  (`euoffice.collabora`); the test skips with a sentence where it is not there. Never through the home folder.
- A test that must swap `user.home` itself (eufiles-desktop does, to lay out a made-up home) may: it starts from the
  test home and goes back to it.
- A module's own `tasks.test { … }` is added to the shared settings. It may add; it may not point one of the folders
  above back.
- A probe meant to be run by hand on the real session (a real notification, the real window list) is switched on by
  name and is off otherwise: `-Peu.test.session=1` keeps the display and the session bus, and the probe has its own
  switch besides (`EUMETER_NOTIF_PROBE`, `EUMETER_X11_PROBE`, `-Peumessages.live=1`). The microphone is the
  same: `EUMETER_MIC_PROBE` (desktop's `AudioRecorderTest`), and no suite opens it otherwise. A test that reads a real
  library or a real file is given it by name (`EUREF_LIBRARY`) and runs on nothing otherwise.

**Script tests** (the `tests/` folders of the layer apps and of eushell, `scripts/*test*`). The same rule by the
same means: `HOME`, the XDG folders and `XDG_RUNTIME_DIR` point into a folder from `mktemp` before any program is
started, the session's display and bus are taken out of the environment, and a test that ends programs by name runs
with processes of its own (`bwrap --unshare-pid`). eubrowser's desktop tests pass their environment through
`eubrowser/desktop/tests/own_home.py`.

**A test's browser asks nobody outside.** A release Firefox ignores a stand-in settings server and
`app.update.disabledForTesting` outside Mozilla's own automation: started by a test with the network open, it asks
Mozilla for settings, push and updates, and stages an engine update into the test's copy when one is waiting (the
next start is then that staged copy, not what the test laid: by all that can be seen without asking Mozilla, that
is what failed nine checks of `translate_site_test.py` until 2026-12-23). So every test profile takes `own_home.no_way_out()`: whatever
is not local goes to a proxy that is not there, no name is looked up, no update. What Firefox would fetch and the
test needs is handed to it made up (`TranslateModelsStandIn.sys.mjs`: the languages the translator knows).

## Why this is written down

Until 2026-12-22 `desktop`'s `AudioPlaybackTest` (written 2026-08-27) opened the real record on every
`:desktop:test` run where one existed: the first `.m4a` in `~/eumeter/audio` (decoded in memory, up to 100 frames),
and `~/eumeter/data.json` (parsed, the first five recording rows looked at, the files they name checked). It only
read; it wrote, copied, printed and kept nothing. It now uses the made-up recordings above and a made-up
`data.json` in a temp folder, and asserts where it used to skip.

Found in the same pass and closed the same way: desktop's `X11WindowsProbeTest` listed the windows open on the
screen of whoever ran the suite into the test report; `AudioRecorderTest` and one test of `AudioPlaybackTest`
recorded under half a second from the microphone into a temp file they deleted at once; eight of eubrowser's
desktop tests started their copy of the browser with the real home, two of them (the translate tests) in a way that, by the code as read, takes the
running eubrowser's place on the family socket; eushell's test could end the person's running euhome by name; one of
eumaps' runners gave Chrome no profile of its own.

## Running them

One module per call, through `scripts/gb` (root CLAUDE.md, "Leave nothing running"): `scripts/gb :desktop:test`,
`scripts/gb :euweather:testDebugUnitTest`. Several desktop modules' tests in one call have been ended for memory.
