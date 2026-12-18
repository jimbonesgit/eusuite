# For Jim: start here

Last updated 2026-12-17. Three notes, by what each is for.

| Note | For |
|---|---|
| **1. [Transition](TRANSITION.md)** | Anyone moving to eusuite, you included: one old program at a time, what to do, how it should work, what to test |
| **2. [Decisions](FOR_JIM_DECISIONS.md)** and **[Updates](FOR_JIM_UPDATES.md)** | What is open for you to decide, and what was asked, built and found |
| **3. [Developer steps](DEVELOPER_STEPS.md)** | One sitting, in order: publishing the source, the maps and releases under jimbonesgit; every key and registration; the eumail and euoffice builds |

To put the newest of everything on your devices:

    ./install-desktop.sh                      # then close and reopen what was open
    eushell/install.sh                        # then log out and in
    ./install-phone.sh

## When you go through the guide yourself

You are the first to do most of it. These are the places I have not been able to prove, so look hardest there. Tell me
the step and the line that did not hold ("2, Show in folder"), and what you saw.

| Step | Not proven, or waiting |
|---|---|
| 1 eusafe | The import has never met a real 1Password file. The phone's app has only been compiled, never run. Passkeys on the computer: [decision B14](FOR_JIM_DECISIONS.md), number 1 |
| 2 eufiles | Built: the switch in eufiles' Settings; only trying it here is left |
| 4 eumail, phone | Never seen on a phone by me. Google's own sign-in: [decision M3](FOR_JIM_DECISIONS.md), then [developer steps, 4](DEVELOPER_STEPS.md#4-register-eumail-with-google-20-minutes) |
| 6 eumessages | Neither link has ever talked to the real service. If one fails, send me the exact words. Which app to silence: [decision M1](FOR_JIM_DECISIONS.md). Telegram needs an `api_id`: [developer steps, 8](DEVELOPER_STEPS.md#8-telegram-5-minutes) |
| 7 eubooks | All highlights at once from your notebook page: [a decision](FOR_JIM_DECISIONS.md) (eubooks B3) |
| 8 eureferences | Your library was 4,829 works when I read it. The Word check in the guide is the one I cannot do |
| 9 euoffice | The version of 17 December has not been seen on a phone. At the moment WPS opens your office files. The long checklist is `docs/EUOFFICE.md` §12 |
| 11 eutube | Never run on a projector or TV by me, nor the computer's TV page against the real YouTube, nor the films search with a real key, on any of the three. On the computer: whether Netflix and Disney+ play in eutube's window. Restoring a SmartTube backup is untried |
