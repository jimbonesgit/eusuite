#!/usr/bin/env python3
"""The look check's rule for selectable words (kind select), tried on made-up Kotlin. Nothing is built or started.

  python3 scripts/check-family-look-test.py      "look check good" and exit 0, or what it got wrong and exit 1
"""
import importlib.util
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("look", os.path.join(HERE, "check-family-look.py"))
look = importlib.util.module_from_spec(spec)
spec.loader.exec_module(look)


def found(kotlin):
    """What the check says of a file that holds [kotlin]: the lines of its select findings."""
    out = []
    look.scan_kotlin("app/src/main/kotlin/Made.kt", kotlin, lambda kind, rel, no, was, should: out.append((kind, no, was)))
    return [(no, was) for kind, no, was in out if kind == "select"]


FAULTS = [  # (what it is, the Kotlin, the line the finding is on)
    ("a weight", "Row {\n  SelectionContainer(Modifier.weight(1f)) { Text(a) }\n  Button() }", 2),
    ("a weight after other things", "SelectionContainer(Modifier.padding(4.dp).weight(1f, fill = false)) { Text(a) }", 1),
    ("an align", "SelectionContainer(Modifier.align(Alignment.CenterHorizontally)) { Text(a) }", 1),
    ("a weight over two lines", "SelectionContainer(\n  modifier = Modifier\n    .weight(1f),\n) { Text(a) }", 1),
    ("a weight in a val", "val share = Modifier.weight(1f)\nSelectionContainer(share) { Text(a) }", 2),
    ("a weight in a val, then more", "val share = Modifier.weight(1f)\nSelectionContainer(share.padding(4.dp)) { Text(a) }", 2),
    ("a modifier handed on", "fun Words(modifier: Modifier = Modifier) {\n  SelectionContainer(modifier) { Text(a) } }", 2),
    ("a modifier handed on, named", "fun Words(m: Modifier) {\n  SelectionContainer(modifier = m.padding(2.dp)) { Text(a) } }", 2),
    ("a modifier it cannot read", "SelectionContainer(theirs.share) { Text(a) }", 1),
    ("a weight on what is inside", "Row { SelectionContainer { Text(a, Modifier.weight(1f)) }\n Button() }", 1),
    ("the whole name", "androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(1f)) { Text(a) }", 1),
]
FINE = [
    ("no modifier", "SelectionContainer { Text(a) }"),
    ("its own padding", "SelectionContainer(Modifier.padding(horizontal = 16.dp)) { Text(a) }"),
    ("its own scroll", "SelectionContainer(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) { Text(a) }"),
    ("a val with no weight", "val pad = Modifier.padding(4.dp)\nSelectionContainer(pad) { Text(a) }"),
    ("a weight deeper inside", "SelectionContainer { Row { Text(a, Modifier.weight(1f)); Button() } }"),
    ("the family's form", "EuSelectable(Modifier.weight(1f)) { Text(a) }"),
    ("a box around it", "Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer { Text(a) } }"),
    ("a part of the file's own of that name", "internal fun SelectionContainer(modifier: Modifier = Modifier, content: @Composable () -> Unit) =\n    EuSelectable(modifier.ownsHold(), content)"),
    ("said in a comment", "// SelectionContainer(Modifier.weight(1f)) loses the weight\nText(a)"),
    ("said in words", 'Text("SelectionContainer(Modifier.weight(1f))")'),
    ("the import", "import androidx.compose.foundation.text.selection.SelectionContainer\nText(a)"),
]

wrong = []
for what, kotlin, line in FAULTS:
    got = found(kotlin)
    if [no for no, _ in got] != [line]:
        wrong.append("not found, or not once on line %d: %s: %r" % (line, what, got))
for what, kotlin in FINE:
    got = found(kotlin)
    if got:
        wrong.append("found where nothing is lost: %s: %r" % (what, got))
for path, needle in look.SELECT_WAITS:
    if "SelectionContainer(" not in needle:
        wrong.append("a wait that names no SelectionContainer: %s" % path)
if wrong:
    print("look check WRONG:\n  " + "\n  ".join(wrong))
    sys.exit(1)
print("look check good: %d faults found, %d sound forms passed" % (len(FAULTS), len(FINE)))
