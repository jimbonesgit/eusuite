# eustudio, the code studio: a sketch (2026-12-27)

Jim, 2026-12-27: *"Comparable to rstudio, eustudio would be for code editing and building, based on open source
alternative, with good mechanism of course to interact with Claude subscription and be able to improve ai user
cooperation and smooth workflows"*. And on the base: *"code-oss is ideal then ... positron also familiar to me. so we
build from that most definitely"*.

**State: a sketch. Nothing is built, no mark is chosen, no module or layer exists, nothing was downloaded.** The name
eustudio is free only after today's eustudio (music, [EUSTUDIO.md](EUSTUDIO.md)) has moved under eucreate, as its own
piece after the together-test ([IDEAS_2026-12-27.md](IDEAS_2026-12-27.md), C5, Q1 to Q3). Until then the folders
`eustudio/`, `eustudio-core/` and `eustudio-desktop/` are the music app's, and this page is the only place the code
studio lives. Everything about other people's programs here is from memory: see "What I do not know".

## 1. What it is

A place to write code, run it and see what it made, with helpers working beside you. Its first face is RStudio's: the
script, a live R console under it, what is in memory, the plots. Its second face is a board of the agents working in
the project: what each was asked, where it works, what it waits for, what it left running. Between the two lies a
sketchpad that both the person and an agent can draw on. Underneath it is Code-OSS, the open core of VS Code, with a
thin layer of ours, as eubrowser is Firefox. The person's own Claude subscription does the agent work, through
Claude's own official ways.

## 2. The screen

The family's rule holds ([FAMILY_UI.md](FAMILY_UI.md) §13): screens start as a familiar grid; everything can be
rearranged. The familiar grid here is RStudio's four panes.

```
┌─ ← project ▾ ───────────────── Code │ Agents │ Sketch ────────── ⌕  ⚙ ─┐
│ analysis.R  ×  report.qmd  ×          │ Environment   History           │
│  1  library(ggplot2)                  │  d      data  1 204 × 9     ▸   │
│  2  d <- read.csv("walks.csv")        │  fit    lm                  ▸   │
│  3  ggplot(d, aes(day, km)) + ...     │  n      int   1204              │
│                      Run ▸  Source    │                                 │
├───────────────────────────────────────┼─────────────────────────────────┤
│ Console (R 4.x)   Terminal   Jobs     │ Files  Plots  Help  Viewer      │
│ > d <- read.csv("walks.csv")          │  ◂ 3 of 7 ▸   Export  Sketch ↗  │
│ > summary(d$km)                       │        (the plot)               │
│ >                                     │                                 │
└───────────────────────────────────────┴─────────────────────────────────┘
```

The second arrangement, for working with agents. One row per helper, the newest news first; the person's questions
gathered on the right; the queue and what is still running at the foot.

```
┌─ ← project ▾ ───────────────── Code │ Agents │ Sketch ────────── ⌕  ⚙ ─┐
│ Helper     Task                    Branch / worktree   Waits for   Left  │ Questions for you (3)
│ lead       the round of 27 Dec     main                you         0     │ 1 Rename now or later?
│ reader     hostile walk, eubooks   walk-eubooks  ~/.c… heavy queue 0     │   Recommended: later ▸
│ mender     plots pane export       plots-export  ~/.c… nothing     1 ●   │ 2 ...
│ ▸ brief   ▸ STATE.md   ▸ diff   ▸ talk to it   ▸ stop                    │ Approvals (1)
├──────────────────────────────────────────────────────────────────────────┤ "mender wants to delete
│ Heavy queue: 1 running (suite, 12 min), 2 waiting   Light: 1             │  the folder build/. Yes / No"
│ Left running: mender: Xvfb since 14:02   [End it]                        │
└──────────────────────────────────────────────────────────────────────────┘
```

Code, Agents and Sketch are three arrangements of one window, not three programs: any pane can be dragged into any of
them, and an arrangement can be saved under a name. Amber is used only for real news (a question, an approval, a thing
left running), never for decoration.

## 3. The three things it must get right first

### (a) The RStudio half

- **Run a line or a selection.** Ctrl+Enter sends the line under the caret, or the selection, to a live R console and
  moves to the next line. The same key in a Python file sends to a Python console. The console keeps its state until
  the person restarts it.
- **The environment pane** lists what is in memory with kind and size, and updates after every run. A press on a table
  opens the data viewer.
- **The data viewer** is a grid that scrolls, sorts and filters without loading the whole table into the window.
  Everything in it can be copied.
- **The plots pane** keeps every plot of the session with back and forward, and exports to PNG, SVG or PDF at a chosen
  size. A plot can be sent to the sketchpad with one press.
- **R Markdown and Quarto**: Render makes the document and shows it in the Viewer pane beside the source; a chunk can
  be run by itself, its result under it.
- **A project is a folder.** Opening the folder is opening the project; what belongs to eustudio in it is plain files
  in one small folder (`.eustudio/`), readable without eustudio. An existing `.Rproj` is read, never required.

### (b) Working with Claude

- **The person's own subscription, Claude's own ways only**: the Claude Code extension as Anthropic publishes it, and
  the Claude Agent SDK where the board needs more than the extension shows. The person signs in themselves, in
  Claude's own sign-in. Never a key of ours, never anything capped shipped in a build, no other door to Claude.
- **The agent board** (drawing above): every helper with its task in one line, its branch and worktree, what it waits
  for (the person, the queue, another helper, nothing), and what it left running. A row opens its brief, its notes,
  its diff against main and a way to talk to it.
- **Briefs and hand-over notes are plain files in the project**, which is this repo's own practice made visible: one
  common brief every helper reads, a `STATE.md` per helper (what is on main, what on which branch, what is proved,
  what is queued, the next steps), a lead's note. The board reads these files; it keeps no hidden store. Close the
  computer, open it tomorrow, and the board says the same, because the files do.
- **A queue of heavy jobs**: one heavy job at a time and a light lane beside it, shown as a list with who waits and
  for how long. In this repo that is `scripts/gb` and `scripts/eu-run`; in another project the person names the
  commands that count as heavy.
- **"Leave nothing running" as a visible state**: the foot of the board says "nothing left running" or names each
  thing, whose it is and since when, with End it. In this repo it shows what `scripts/eu-left` answers.
- **Questions for the person in one place**, each a whole question with a recommendation and the helper that asked,
  answerable with one press or a typed line. The answer is written into the project's notes with its date.
- **Approvals in plain words**: "mender wants to delete the folder build/", never a raw command alone; the command is
  one press away. What is allowed for good is listed on one page and can be taken back there.

### (c) The shared sketchpad

- **A whiteboard that is a plain file in the project** (`sketches/plan.excalidraw`). The person draws on it with mouse,
  pen or finger; an agent reads the same file and edits it; the window follows a change made under it and says so, as
  today's eustudio follows a helper editing a song's files.
- **Excalidraw is the candidate.** As far as I know: MIT licence; its file is one JSON text (a list of shapes with
  place, size, text and arrows, plus embedded pictures), so a helper can read "a box named Console with an arrow to
  Plots" straight from it. The other well-known board, tldraw, is from memory not free to ship: not the candidate.
- **Plots and pictures can be dropped on it**: a plot from the plots pane, a screenshot, a picture from eufiles. They
  can be drawn over, and a helper may answer on the board beside the person's drawing.
- **A sketch handed to an agent as a brief**: select a part of the board, press "Hand to a helper", add a line of
  words. The helper gets the selection as a picture and as its JSON, and the brief is kept as a file like any other.

## 4. On what it stands

**Code-OSS, built the way VSCodium does it.** Microsoft's VS Code is the MIT source plus Microsoft's own build
settings. VSCodium builds the same source without them. From memory that removes: telemetry and crash reporting, the
link to Microsoft's proprietary marketplace, Microsoft's name, icon and update service, and a few closed parts
(settings sync against Microsoft's servers among them). We would do what VSCodium does, with our name and look.

**Extensions from Open VSX, never Microsoft's marketplace.** The marketplace's terms allow its use only from
Microsoft's own products, so a fork may not point at it. Open VSX (Eclipse Foundation) is the open registry forks use.
eustudio shows Open VSX and installs from a file; it ships with the few extensions it needs already inside.

**Microsoft extensions that do not run on a fork** (licence, or a check inside them), and what stands in:

| Not usable | What stands in |
|---|---|
| Pylance (Python language server) | Pyright or basedpyright, or Jedi through the open Python extension |
| Remote SSH, Dev Containers, WSL | An open remote-SSH extension from Open VSX (VSCodium's community keeps one); containers later, or not |
| C/C++ (cpptools) | clangd |
| Live Share | nothing at first; the family's own sharing is rooms |

The open Python and Jupyter extensions themselves are MIT as far as I know and are on Open VSX.

**The R parts.** Ark is Positron's R kernel: R talked to as a Jupyter kernel, with a language server and a debugger in
it; as far as known MIT by itself. The open R extension (REditorSupport's vscode-R) gives run-a-line, a workspace
viewer, a data viewer and help pages today, with the `languageserver` R package behind it and `httpgd` as its plot
viewer (plots with history, served to a pane). Positron as a whole is Elastic License 2.0 as far as known, which is
not an open licence: Positron is **studied, not copied**. Its panes are what Jim knows, so they are the picture to
aim at; their code is not ours to take. Ark alone, if its licence reads as remembered, is.

**Electron beside eubrowser's engine.** Code-OSS runs on Electron, which carries Chromium. That costs a download of
roughly 100 MB and several hundred on disk (from memory), a second web engine on a machine where eubrowser already
has one, and security updates of our own to follow, since Electron's holes are Chromium's. The other road: Code-OSS
also builds as a server with a web page, which could be shown in eubrowser's engine as eutube's desktop window is
([eutube/CLAUDE.md](../eutube/CLAUDE.md)). That would save the second engine and give tabs for free. It would lose:
some keys the engine keeps for itself, native menus and drag from the desktop, a server that has to be ended when
the window closes ("close means close"), and above all certainty, since VS Code's web page is tested on Chromium and
only somewhat on Firefox, and extensions' own pages (the Claude Code panel, plot viewers) may not behave.

| Part | From where | Licence as far as known | What ours adds |
|---|---|---|---|
| Editor, panes, terminal, git | Code-OSS (microsoft/vscode) | MIT | name, look, default arrangement, the three faces |
| Build recipe | VSCodium | MIT | our pin, our edits by `apply.py` |
| Extensions' source | Open VSX | each its own | a short list inside; no marketplace of Microsoft |
| R console and kernel | Ark (posit-dev) | MIT | wiring to console, environment and plots |
| R editing, data viewer, help | vscode-R, `languageserver` | MIT | RStudio keys, the family's grid |
| Plots | `httpgd` | GPL, version to check | history, export, "to the sketchpad" |
| Python | open Python extension, Pyright, ipykernel | MIT, MIT, BSD | the same console and panes as R |
| Documents | Quarto and its extension | MIT (older Quarto: GPL) | Render into the Viewer pane |
| Claude | Claude Code extension, Claude Agent SDK | Anthropic's own terms, not open | nothing inside them; the board around them |
| Sketchpad | Excalidraw | MIT | file in the project, follows edits, hand to a helper |
| R itself | the person's own R | GPL | found, never shipped at first |

## 5. The layer, the family's way

As [eubrowser](../eubrowser/CLAUDE.md), [eumail](../eumail/CLAUDE.md) and eutube:

- **`eustudio/` holds scripts and our layer only**, with a `CLAUDE.md` of its own. Upstream's source lives outside the
  repo (`../eustudio-codeoss/`), disposable and re-fetchable. It is fetched only on Jim's word.
- **A pin**: one named Code-OSS commit, and one each for the build recipe and every extension inside. Moving a pin is
  a deliberate step: move it, run the script, mend what it names.
- **`apply.py`**: resets upstream's tree, lays our files at their paths, makes each named edit. Every edit must find
  its text exactly once or the build stops and names it. Prefer a file of ours and one line of theirs pointing at it.
  Most of ours should not be edits at all but extensions of our own (the board, the sketchpad, the R panes' wiring),
  which survive upstream's updates best.
- **The family look**: dark by default on `#0D0A08`, the family's tones as the one built-in theme (others stay
  installable), amber only for real news, the family's top bar and corners where Electron lets us.
- **The family socket and tabs** ([SHARED_TABS.md](SHARED_TABS.md)): `$XDG_RUNTIME_DIR/eu/eustudio.sock`, so a file or
  an `eu://eustudio/…` link opens in the running window, and its window can sit as a tab in any family strip as any
  program's window can (§22). The Viewer pane may hold a family tab the other way round, if that proves cheap.
- **eufiles for files where installed, never forced**: the open and save dialogs are the person's choice.
- **eusafe for secrets**: tokens (git hosts, registries) are asked from eusafe where it is installed, else from the
  system's keyring; never written in plain files, never into a brief or a `STATE.md`. Claude's own sign-in stays
  Claude's.
- **No telemetry**, ours or upstream's, checked in the built program and not only in settings.
- **Internet allowed and never required**: extensions and Claude need it; editing, R, Python, plots, the sketchpad and
  the board's files do not. Offline, nothing waits or complains.

## 6. Steps

1. **The first slice, a week of work: R in the family's window.** Code-OSS built the VSCodium way with our name and
   tones, Open VSX, the open R extension inside, the four panes as the default arrangement. Seen running: a script
   opened, a line run with Ctrl+Enter, a plot in the plots pane, the table in the viewer. This slice also answers the
   size of the build and whether Electron behaves on this computer.
2. **The RStudio half made whole**: Ark behind the console (or the reasons it cannot be), the environment pane, plot
   history and export, Quarto render into the Viewer, Python in the same panes. Seen: one `.qmd` with an R and a
   Python chunk rendered beside its source.
3. **Claude and the board**: the Claude Code extension installed the official way, the person's sign-in, the board
   reading briefs and `STATE.md` files, worktrees and what is left running. Seen: two helpers at work in a made-up
   project, one question answered from the board, one thing left running named and ended.
4. **The sketchpad**: an Excalidraw file as a pane, a plot dropped on it, a helper editing the file while the window
   follows, a selection handed over as a brief. Seen: a box drawn by hand, a helper's answer appearing beside it.
5. **The family**: the socket and tabs, eufiles and eusafe where installed, the `.deb` and its line in
   `install-desktop.sh`, the store page, euinstaller. Seen: installed from the package, opened from the menu, lent
   as a tab to euhome, closed and really gone.

## 7. What I do not know

Nothing below was checked today. **To check before the first line is built**, each where it would be checked:

- Code-OSS is MIT, and what Microsoft's build adds and VSCodium removes: microsoft/vscode's `LICENSE.txt` and
  `product.json`, VSCodium's README and build scripts. Which Microsoft extensions refuse a fork: each one's licence.
- The marketplace's terms forbid forks: Microsoft's Visual Studio Marketplace terms of use.
- Open VSX's terms for a program that ships pointing at it, and for bundling extensions: open-vsx.org and Eclipse's
  publisher agreement.
- Ark's licence by itself, and that of its parts: the LICENSE file of posit-dev/ark. Positron's: its LICENSE file.
- vscode-R, `languageserver`, `httpgd` (GPL 2 or 3?), Quarto and its extension, Pyright, ipykernel: each
  repository's licence file. A GPL plot viewer run as a separate R package is likely fine; shipping it inside needs
  reading.
- Excalidraw's licence and whether its file format is promised stable: its repository and its docs. tldraw's terms.
- **What the Claude Code extension allows**: whether it is on Open VSX, whether its terms let it be shipped inside
  another program or only installed by the person, whether it runs on a fork. And whether Anthropic's terms let a
  program of ours drive the person's subscription through the Agent SDK at all, or only through Claude Code itself.
  This decides the shape of (b); if the SDK is closed to it, the board reads what Claude Code writes and starts
  helpers through Claude Code's own command. To read: Anthropic's terms and the Claude Code and Agent SDK docs.
- **Ark outside Positron**: it is a Jupyter kernel, but its environment, data viewer and plots talk to Positron over
  messages of Positron's own. How much of that an extension of ours can speak is unknown until tried.
- **The size and the time of the build**: a guess of 100 MB packed. Code-OSS builds with Node and needs many
  downloads; how that sits with "one heavy job at a time" and a spotty line is unknown.
- **Wayland and GNOME**: Electron's title bar, fractional scaling, pen input on the sketchpad, and whether the
  window lends itself as a tab as cleanly as the other programs do.
- **The phone**: there is none in this sketch. Desktop first. On a phone the likely use is reading and reviewing
  agents' work: the board, the questions, a diff, a sketch, an approval. That could be a small app of our own reading
  the same plain files through eusync, not Code-OSS on a phone. Not promised.
- What happens to the names on disk: today's music app wrote `eustudio` into folders, ids and links. The rename's
  own piece must settle that the two never read each other's files.

## 8. The marks

Words only; no sheet yet, and nothing is wired in until Jim picks. The family's grammar: tone, one icon, the dial's
dots, LogoOrange to LogoAmber on `#0D0A08`. The music's mark S6 belongs to the music and goes where Jim says.

- **The prompt**: a solid `>` with the dots as what is typed after it. The plainest; says console at once.
- **The braces**: `{ }` with the dots between them as the code inside.
- **The four panes**: a square cut in four, one pane filled, the dots as a plot's points in another. Says RStudio
  most; may read as a window at small sizes.
- **Two carets**: one solid, one made of dots: the person and the helper writing in the same place.

## 9. Questions for Jim

**Answered 2026-12-27:** *"all good on the studio qs, carry on"*. So every recommendation below stands: R first, Python
in the same panes at the end of step 2; Electron first, the web build tried once in step 5; the agent board is
eustudio's, on plain files, with a small reader in eu-common so euhome can show it; Claude's extension is not shipped
inside, the person installs it the official way until Anthropic's terms are read; RStudio's keys for running code and
panes, VS Code's elsewhere, one switch; Excalidraw for the sketchpad. Nothing is built before the checks of section 7
(the first: Anthropic's terms for the extension and the Agent SDK on a fork) and before the music app's move to eucreate.

The questions as they were asked:

- **Q1. R first, or R and Python together?** *Recommended: R first (steps 1 and 2 judge themselves against RStudio,
  which he knows best), with Python in the same panes as the end of step 2, not a later product.*
- **Q2. Electron, or the web build in eubrowser's engine?** *Recommended: Electron first, as every other fork does,
  so the first slice is judged on R and not on a browser's quirks; try the web build once in step 5 and keep it if
  it holds, since it would save the second engine.*
- **Q3. Is the agent board a part of eustudio only, or a family piece euhome can show?** *Recommended: built as
  eustudio's, on plain files and a small reader in eu-common from the start, so euhome on the desktop (and later a
  phone) can show the same board without a second copy.*
- **Q4. Ship the Claude Code extension inside, or have the person install it?** *Recommended: the person installs it
  from its official place with one press on a first-run page, until Anthropic's terms are read; nothing of Claude's
  travels in our build.*
- **Q5. RStudio's keys or VS Code's as the default?** *Recommended: RStudio's for running code and moving between
  panes, VS Code's for everything else, one switch to make it all one or the other.*
- **Q6. The sketchpad: Excalidraw as it is, or a board of our own later shared with eucreate's drawing?**
  *Recommended: Excalidraw now, since its file is plain and agents already read it well; eucreate is paint, this is
  boxes and arrows, and they need not be one engine.*

Sources: none read on 2026-12-27; written from memory, see What I do not know.
