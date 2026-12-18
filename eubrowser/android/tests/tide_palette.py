#!/usr/bin/env python3
"""eubrowser: Firefox's own light and dark palette, as the tide needs it (tide_test.sh).

    tide_palette.py <firefox source tree>

Prints lines "dark surface #FF2B2A33": the grounds and the texts on them, read from Fenix's colour resources
(values/ and values-night/colors.xml, through android-components' Nova and Photon colours), which are what the View
screens' themes name. It also checks that the Compose scheme (AcornColors.kt, acornLight/DarkColorScheme) names the
same colour for each of them, and fails if Firefox ever lets the two drift: then the overlays and the Compose screens
would move different grounds.
"""
import os, re, sys

src = sys.argv[1]
AND = os.path.join(src, "mobile/android")
FENIX_RES = os.path.join(AND, "fenix/app/src/main/res")
UI = os.path.join(AND, "android-components/components/ui/colors/src/main/res/values")
ACORN = os.path.join(AND, "android-components/components/compose/base/src/main/java/mozilla/components/compose/base/theme/AcornColors.kt")
COLOR = re.compile(r'<color name="([^"]+)"[^>]*>\s*([^<\s]+)\s*</color>')

def read(path):
    return dict(COLOR.findall(open(path, encoding="utf-8").read())) if os.path.isfile(path) else {}

base = {}
for f in sorted(os.listdir(UI)):
    if f.endswith(".xml"): base.update(read(os.path.join(UI, f)))
day = {**base, **read(os.path.join(FENIX_RES, "values/colors.xml"))}
night = {**day, **read(os.path.join(FENIX_RES, "values-night/colors.xml"))}

def resolve(table, name, seen=()):
    v = table[name]
    if v.startswith("@color/"):
        if name in seen: sys.exit(f"colour loop at {name}")
        return resolve(table, v[7:], seen + (name,))
    v = v.lstrip("#").upper()
    if len(v) == 6: v = "FF" + v
    if not re.fullmatch(r"[0-9A-F]{8}", v): sys.exit(f"tide_palette: {name} is not a colour: {table[name]}")
    return "#" + v

def nova_name(table, name):
    """The Nova/Photon colour a fx_mobile_ colour stands for (its last @color/ before a value)."""
    v = table[name]
    while v.startswith("@color/") and table.get(v[7:], "").startswith("@color/"): v = table[v[7:]]
    return v[7:] if v.startswith("@color/") else None

# role (as the scheme names it) -> Fenix's colour resource
ROLES = {
    "background": "fx_mobile_background", "onBackground": "fx_mobile_on_background",
    "surface": "fx_mobile_surface", "onSurface": "fx_mobile_on_surface",
    "surfaceVariant": "fx_mobile_surface_variant", "onSurfaceVariant": "fx_mobile_on_surface_variant",
    "surfaceDim": "fx_mobile_surface_dim", "surfaceBright": "fx_mobile_surface_bright",
    "surfaceContainerLowest": "fx_mobile_surface_container_lowest", "surfaceContainerLow": "fx_mobile_surface_container_low",
    "surfaceContainer": "fx_mobile_surface_container", "surfaceContainerHigh": "fx_mobile_surface_container_high",
    "surfaceContainerHighest": "fx_mobile_surface_container_highest",
    # Fenix's own grounds beyond Material's (attrs colorSurfaceContainerSelected, colorSheetOutline, layer2)
    "surfaceContainerSelected": "fx_mobile_surface_container_selected", "sheetOutline": "fx_mobile_sheet_outline",
    "layer2": "fx_mobile_layer_color_2",
}

acorn = open(ACORN, encoding="utf-8").read()
def scheme_block(fn):
    m = re.search(r"fun %s\(\): ColorScheme =\s*\w+ColorScheme\((.*?)\n    \)" % fn, acorn, re.S)
    if not m: sys.exit(f"tide_palette: {fn} moved in AcornColors.kt; mend tide_palette.py")
    return dict(re.findall(r"(\w+) = NovaColors\.(\w+),", m.group(1)))

drift = []
for mode, table, fn in (("light", day, "acornLightColorScheme"), ("dark", night, "acornDarkColorScheme")):
    kt = scheme_block(fn)
    for role, res in ROLES.items():
        print(mode, role, resolve(table, res))
        if role in kt:
            xml = nova_name(table, res)
            if xml is None or xml.lower() != ("nova" + kt[role]).lower():
                drift.append(f"{mode} {role}: Compose NovaColors.{kt[role]}, Views @color/{xml}")
if drift:
    sys.exit("tide_palette: Firefox's Compose and View palettes differ:\n  " + "\n  ".join(drift))
