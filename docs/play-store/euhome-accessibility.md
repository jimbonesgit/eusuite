# euhome on Google Play: what its accessibility services would need

A note for Jim (2026-11-22). euhome is sideloaded beside eumeter today,
so none of this blocks anything. It is what would have to be done before
euhome could be published on Google Play.

## What euhome declares

Three separate accessibility services, each switched on by the person on
its own:

| Service | What it does | What it is told / reads |
|---|---|---|
| `com.eumeter.eulock.LockService` ("euhome") | lock the screen, power menu, pull the shade | nothing: no events, no window content |
| `com.eumeter.euhome.BlockService` ("euhome · App blocking") | keeps the apps a routine's block names closed | which app came to the front (window state changed); no window content |
| `com.eumeter.euhome.ClockCoverService` ("euhome · Hide the clock") | covers the system's clock in other apps while eumeter hides the clock | while a hide runs: that windows changed, and the position of the system bar's own clock views. `canRetrieveWindowContent="true"` |

## What Play requires for any app with an accessibility service

1. **Accessibility API declaration** in Play Console (App content ›
   Accessibility): for each use, what the API is used for and which user
   benefit it serves. None of the three is an accessibility tool for people
   with disabilities, so `isAccessibilityTool` must stay unset (it is), and
   each use must be declared and is reviewed.
2. **Prominent disclosure and consent inside the app**, before the person
   is sent to Android's switch: what is accessed, why, and how it is used,
   in the app itself and not only in the privacy policy. euhome's page
   already does this per service, above the button ("Hide the clock in
   other apps": what it is for, that the access can see the screen, what
   euhome does with it). Play asks for an explicit affirmative step (an
   "I agree"-style button, not only "Turn on…"); the wording of the button
   would need to change to that.
3. **A short video** of the feature and of the disclosure, linked in the
   declaration.
4. **Privacy policy** naming the accessibility use, and the Data safety
   form (euhome collects and sends nothing; it has no internet permission).
5. **A permitted use.** Play's policy forbids using the API to change
   settings without consent, to work around Android's own controls, or in a
   deceptive way. The uses that carry risk at review:
   - *Hide the clock* draws over the system's status bar and lock screen.
     Covering system UI is the kind of use reviewers look at closely; the
     case to make is that it is asked for by the person, for a stated time,
     with an always-present way back ("Show the clock" on the notification),
     and covers nothing but the clock.
   - *App blocking* is an accepted category (digital-wellbeing blockers ship
     with the same mechanism), with the disclosure above.
   - *Lock / power menu / shade* are global actions with no data read.
6. **Target API.** euhome targets 32 on purpose (Bluetooth switching, see
   `euhome/build.gradle.kts`); Play requires a recent target, so that
   decision would have to be revisited first, whatever happens with the
   accessibility declaration.

## What is already true in the code, for the declaration

- `ClockCoverService` asks Android for no events and no windows while no
  hide is active; while one is, for `TYPE_WINDOWS_CHANGED` only.
- It opens only windows of type `TYPE_SYSTEM`, and asks only for views by
  the system bar's own resource names; it reads visibility and bounds, never
  text.
- Nothing is logged, stored (beyond "this phone names its clock") or sent.
- No feedback type on any service.

## Likely outcome

Unknown until submitted. If the clock cover were refused, it could ship in
the sideloaded build only, or as a separate build flavour without that
service; the other two services do not depend on it.
