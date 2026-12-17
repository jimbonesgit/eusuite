# For Jim: start here

Last updated 2026-12-17. This was one long file; it is now four, by what each is for.

| File | For |
|---|---|
| [TRANSITION.md](TRANSITION.md) | **The guide for anyone moving to eusuite**, you included: one old program at a time, what to do, how it should work, what to test. Getting eutube onto a projector is step 11 |
| [FOR_JIM_DECISIONS.md](FOR_JIM_DECISIONS.md) | **To decide.** Every open question, with what happens if you say nothing |
| [FOR_JIM_UPDATES.md](FOR_JIM_UPDATES.md) | **To read.** What you asked for and where it stands, what was built, found and changed |
| [FOR_JIM_JOBS.md](FOR_JIM_JOBS.md) | **Long jobs, when wanted.** Publishing eumaps (section 2), rebuilding eumail (3) and euoffice (3b) |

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
| 2 eufiles | "Show in folder" from other programs is mine to build |
| 4 eumail, phone | Never seen on a phone by me. Google's own sign-in: [decision M3](FOR_JIM_DECISIONS.md) (set it "In production", not "Testing", or sign-ins end every 7 days) |
| 6 eumessages | Neither link has ever talked to the real service. If one fails, send me the exact words. Which app to silence: [decision M1](FOR_JIM_DECISIONS.md). Telegram needs an `api_id`: [jobs, section 5](FOR_JIM_JOBS.md#5-only-when-you-want-them) |
| 7 eubooks | All highlights at once from your notebook page: [a decision](FOR_JIM_DECISIONS.md) (eubooks B3) |
| 8 eureferences | Your library was 4,829 works when I read it. The Word check in the guide is the one I cannot do |
| 9 euoffice | The version of 17 December has not been seen on a phone. At the moment WPS opens your office files. The long checklist is `docs/EUOFFICE.md` §12 |
| 11 eutube | Never run on a projector or TV by me, nor the computer's TV page against the real YouTube, nor the films search with a real key. Restoring a SmartTube backup is untried |
