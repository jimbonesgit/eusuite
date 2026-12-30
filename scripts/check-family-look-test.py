#!/usr/bin/env python3
"""The look check's rules for selectable words (kind select) and for a box with a field in it (kind field), tried on
made-up Kotlin. Nothing is built or started.

  python3 scripts/check-family-look-test.py      "look check good" and exit 0, or what it got wrong and exit 1
"""
import importlib.util
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("look", os.path.join(HERE, "check-family-look.py"))
look = importlib.util.module_from_spec(spec)
spec.loader.exec_module(look)


def found(kotlin, of="select"):
    """What the check says of a file that holds [kotlin]: the lines of its findings of one kind."""
    out = []
    look.scan_kotlin("app/src/main/kotlin/Made.kt", kotlin, lambda kind, rel, no, was, should: out.append((kind, no, was)))
    return [(no, was) for kind, no, was in out if kind == of]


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

BOXES = [  # a box with a field in it that is still Material's: (what it is, the Kotlin, the line the finding is on)
    ("a field in its text", 'AlertDialog(onDismissRequest = close, title = { Text("Rename") },\n  text = { OutlinedTextField(name, { name = it }) },\n  confirmButton = { TextButton(keep) { Text("Keep") } })', 1),
    ("the family's field", 'AlertDialog(\n  onDismissRequest = close,\n  text = { Column { Text(about); EuOutlinedTextField(name, { name = it }) } },\n  confirmButton = { })', 1),
    ("a search field over a list", 'if (open) {\n  AlertDialog(onDismissRequest = close, text = { Column { EuSearchField(q, { q = it }); LazyColumn { } } }, confirmButton = { })\n}', 2),
    ("the whole name", 'androidx.compose.material3.AlertDialog(onDismissRequest = close, text = { BasicTextField(v, { v = it }) }, confirmButton = { })', 1),
    ("a bracket in its words", 'AlertDialog(onDismissRequest = close, title = { Text("Rename (1)") }, text = { TextField(v, { v = it }) }, confirmButton = { })', 1),
    ("the second of two boxes", 'AlertDialog(onDismissRequest = close, text = { Text(a) }, confirmButton = { })\nAlertDialog(onDismissRequest = close, text = { TextField(v, { v = it }) }, confirmButton = { })', 2),
]
NO_BOX = [
    ("a question with no field", 'AlertDialog(onDismissRequest = close, title = { Text("Delete?") }, text = { Text(what) }, confirmButton = { TextButton(go) { Text("Delete") } })'),
    ("a field after the box", 'AlertDialog(onDismissRequest = close, text = { Text(a) }, confirmButton = { })\nOutlinedTextField(v, { v = it })'),
    ("the family's box", 'EuFieldBox(close, "Rename", confirmButton = { }) { OutlinedTextField(name, { name = it }) }'),
    ("the box the family's one is made of", 'BasicAlertDialog(onDismissRequest = close) { Surface { OutlinedTextField(v, { v = it }) } }'),
    ("a part of the file's own of that name", 'fun AlertDialog(content: @Composable () -> Unit) { OutlinedTextField(v, { v = it }) }'),
    ("said in a comment", '// AlertDialog(text = { OutlinedTextField(v) })\nText(a)'),
    ("a field named in its words only", 'AlertDialog(onDismissRequest = close, text = { Text("Type in the TextField(below)") }, confirmButton = { })'),
]

wrong = []
for what, kotlin, line in BOXES:
    got = found(kotlin, "field")
    if [no for no, _ in got] != [line]:
        wrong.append("a box with a field not found, or not once on line %d: %s: %r" % (line, what, got))
for what, kotlin in NO_BOX:
    got = found(kotlin, "field")
    if got:
        wrong.append("a box with a field found where there is none: %s: %r" % (what, got))
for path, needle, holder in look.FIELD_WAITS:
    if "AlertDialog(" not in needle or len(holder) < 12:
        wrong.append("a wait that names no AlertDialog, or no holder: %s" % path)
    elif not os.path.isfile(os.path.join(look.ROOT, path)):
        wrong.append("a wait for a file that is not there: %s" % path)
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
print("look check good: %d faults found, %d sound forms passed; %d boxes with a field found, %d passed" % (len(FAULTS), len(FINE), len(BOXES), len(NO_BOX)))
