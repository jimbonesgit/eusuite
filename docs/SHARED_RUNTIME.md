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

Order of work: after euoffice's memory round; measure before/after per app (RSS/PSS idle and in use). Nothing built yet.
