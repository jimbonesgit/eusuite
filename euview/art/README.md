# eu file-app marks

Two apps, two marks (Jim, 2026-11-13):

- **euview**: `mark-I4.xml`, now in `src/main/res/drawable/ic_launcher_foreground.xml`.
  A fan of the kinds of thing it opens (photo, document, media), with the
  dial's dots bowing up beneath them.
- **eufiles** (the file manager, not built yet): `mark-J.xml`. An open
  folder with the dial's dots taking off out of it (eusync's takeoff grammar:
  dots growing along one smooth path). It goes into eufiles' module when
  that exists.

`candidates*.py` hold every round; `family_sheet.py` renders candidates beside
the live family icons: `python3 family_sheet.py <repo> <this dir> I4,J out.png`.
Every mark from round 4 on is fitted inside the adaptive-icon safe zone
(radius ≤ 31.5 of 33).
