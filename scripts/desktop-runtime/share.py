#!/usr/bin/env python3
"""One Java runtime for the family's desktop apps (Jim, 2026-11-27; docs/SHARED_RUNTIME.md).

  share.py --shared eu-runtime/build/shared --out <folder> <app.deb>…

Makes the package euruntime<id> (/opt/euruntime/<id>: the runtime, the libraries every app has, Skia, and an archive of
their classes made ready, which the running apps keep in memory once between them), and beside it each app's package
without its own copy of those. Prints one line each:

  runtime <deb>
  shared  <app> <deb>
  whole   <app> <the deb given> <why>      it keeps its own copy, and works as it always did

<id> is made from what is in it, so a runtime never changes once it is on a computer: a new one gets a folder of its own
beside it, under the running apps' feet nothing moves, and the last app to leave an old one takes it along
(scripts/desktop-updates/eu-apply-updates). An app is only ever slimmed when each part taken out is the same, byte for
byte, as the one it is pointed to."""
import argparse, hashlib, os, re, shutil, subprocess, sys, tempfile, zipfile

FORMAT = "1"
WHEN = 1577836800          # every file's time: the class archive is only used with the very files it was made from
HERE = os.path.dirname(os.path.abspath(__file__))
PLACE = "/opt/euruntime"


def run(*cmd, **kw):
    r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, **kw)
    if r.returncode:
        raise RuntimeError(f"{os.path.basename(cmd[0])}: " + r.stdout.strip()[-600:])
    return r.stdout


def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def modules(runtime):
    with open(os.path.join(runtime, "release"), encoding="utf-8") as f:
        said = f.read()
    return set(re.search(r'MODULES="([^"]*)"', said).group(1).split()), re.search(r'JAVA_VERSION="([^"]*)"', said).group(1), said


def plain(name):
    """jpackage's name for a library without the mark Compose puts on it: ui-desktop-1.7.3-1465….jar → ui-desktop-1.7.3.jar"""
    return re.sub(r"-[0-9a-f]{24,40}\.jar$", ".jar", name)


def settle(root):
    for d, dirs, files in os.walk(root):
        for n in files + dirs + ["."]:
            p = os.path.join(d, n)
            if not os.path.islink(p):
                os.utime(p, (WHEN, WHEN))
                os.chmod(p, 0o755 if os.path.isdir(p) or os.access(p, os.X_OK) else 0o644)


def control(tree, **change):
    path = os.path.join(tree, "DEBIAN/control")
    lines = open(path, encoding="utf-8").read().rstrip("\n").split("\n")
    for k, v in change.items():
        k = k.replace("_", "-")
        at = next((i for i, l in enumerate(lines) if l.startswith(k + ":")), None)
        if at is None:
            lines.append(f"{k}: {v}")
        else:
            lines[at] = f"{k}: {v}"
    open(path, "w", encoding="utf-8").write("\n".join(lines) + "\n")


def size(tree):
    return sum(os.lstat(os.path.join(d, f)).st_size for d, _, fs in os.walk(tree) for f in fs if not d.startswith(os.path.join(tree, "DEBIAN"))) // 1024


def pack(tree, deb):
    sums = os.path.join(tree, "DEBIAN/md5sums")
    if os.path.exists(sums):
        os.unlink(sums)
    control(tree, Installed_Size=size(tree))
    run("dpkg-deb", "--root-owner-group", "-Zzstd", "-z6", "--build", tree, deb)


class Runtime:
    def __init__(self, shared, out):
        jars = os.path.join(shared, "jars")
        self.jars = {n: sha(os.path.join(jars, n)) for n in sorted(os.listdir(jars))}
        self.skia = sha(os.path.join(shared, "native/libskiko-linux-x64.so"))
        self.modules, self.java, said = modules(os.path.join(shared, "runtime"))
        classes = os.path.join(HERE, "classes.txt")
        mark = hashlib.sha256(repr((FORMAT, sorted(self.jars.items()), self.skia, said, sha(classes))).encode()).hexdigest()
        self.id = mark[:10]
        self.package, self.at = "euruntime" + self.id, f"{PLACE}/{self.id}"
        self.deb = os.path.join(out, self.package + ".deb")
        if not os.path.exists(self.deb):
            self.build(shared, classes)

    def classpath(self):
        return [f"{self.at}/jars/{n}" for n in self.jars]

    def build(self, shared, classes):
        with tempfile.TemporaryDirectory(dir=os.path.dirname(self.deb)) as t:
            root = os.path.join(t, "opt/euruntime", self.id)
            shutil.copytree(shared, root, symlinks=True)
            settle(root)
            # made where it will stand: the archive holds the libraries' full names. Nothing is written to the real /opt.
            said = run("bwrap", "--ro-bind", "/", "/", "--dev", "/dev", "--proc", "/proc", "--tmpfs", "/opt", "--bind", os.path.join(t, "opt/euruntime"), PLACE, "--unshare-net",
                       f"{self.at}/runtime/bin/java", "-Xshare:dump", "-XX:+UseG1GC", "-Xmx1g", f"-XX:SharedClassListFile={classes}",
                       f"-XX:SharedArchiveFile={self.at}/family.jsa", "-cp", ":".join(self.classpath()))
            if not os.path.exists(os.path.join(root, "family.jsa")):
                raise RuntimeError("no class archive: " + said[-600:])
            settle(root)
            os.makedirs(os.path.join(t, "DEBIAN"))
            open(os.path.join(t, "DEBIAN/control"), "w").write(
                f"Package: {self.package}\nVersion: {self.java}-1\nSection: misc\nPriority: optional\nArchitecture: amd64\n"
                "Maintainer: eu family <eu@example.invalid>\nDescription: the Java the eu family's desktop apps share\n"
                " Put on and taken off with the apps that use it.\n")
            pack(t, self.deb)

    def slim(self, deb, out):
        """[deb] without what is in this runtime → (its name, the new deb); raises with why when it must stay whole."""
        with tempfile.TemporaryDirectory(dir=out) as t:
            run("dpkg-deb", "-R", deb, t)
            app = re.search(r"^Package: (\S+)$", open(os.path.join(t, "DEBIAN/control"), encoding="utf-8").read(), re.M).group(1)
            lib = os.path.join(t, "opt", app, "lib")
            cfg, own = os.path.join(lib, "app", app + ".cfg"), os.path.join(lib, "runtime")
            mine, java, _ = modules(own)
            if java != self.java or not mine <= self.modules:
                raise RuntimeError(f"its Java differs ({java}; {' '.join(sorted(mine - self.modules)) or 'same modules'})")
            lines = open(cfg, encoding="utf-8").read().split("\n")
            gone, kept = [], []
            versions = {re.sub(r"-\d[^-]*\.jar$", "", n): n for n in self.jars}
            for l in lines:
                if not l.startswith("app.classpath="):
                    continue
                name = l.split("/")[-1]
                p, here = plain(name), os.path.join(lib, "app", name)
                if p.startswith("skiko-awt-runtime-"):      # Skia's jar, empty since Compose took the library out of it
                    if any(not e.startswith("META-INF/") for e in zipfile.ZipFile(here).namelist()):
                        raise RuntimeError("its Skia is packed another way")
                    gone.append(here)
                    continue
                if p in self.jars:
                    if sha(here) != self.jars[p]:
                        raise RuntimeError(f"its {p} differs")
                    gone.append(here)
                elif re.sub(r"-\d[^-]*\.jar$", "", p) in versions:
                    raise RuntimeError(f"it has {p}, the others {versions[re.sub(r'-[0-9][^-]*[.]jar$', '', p)]}")
                else:
                    kept.append(l)
            if len(gone) < 20:
                raise RuntimeError("little of it is the family's")
            skia = os.path.join(lib, "app/libskiko-linux-x64.so")
            if os.path.exists(skia):
                if sha(skia) != self.skia:
                    raise RuntimeError("its Skia differs")
                gone += [f for f in (skia, skia + ".sha256") if os.path.exists(f)]
            new, first = [], True
            for l in lines:
                if l.startswith("app.runtime="):
                    continue
                if l.startswith("app.classpath="):
                    if first:      # the shared ones first and in one order: the class archive asks for that
                        new += [f"app.classpath={c}" for c in self.classpath()] + kept
                        first = False
                    continue
                if l.startswith("java-options=-Dskiko.library.path="):
                    l = f"java-options=-Dskiko.library.path={self.at}/native"
                new.append(l)
                if l == "[Application]":
                    new.append(f"app.runtime={self.at}/runtime")
                if l == "[JavaOptions]":
                    new.append(f"java-options=-XX:SharedArchiveFile={self.at}/family.jsa")
            if first or f"app.runtime={self.at}/runtime" not in new or not any("SharedArchiveFile" in l for l in new):
                raise RuntimeError("its launcher settings are not as expected")
            open(cfg, "w", encoding="utf-8").write("\n".join(new))
            for p in gone:
                os.unlink(p)
            shutil.rmtree(own)
            said = open(os.path.join(t, "DEBIAN/control"), encoding="utf-8").read()
            needs = re.search(r"^Depends: (.*)$", said, re.M)
            control(t, Depends=", ".join(([needs.group(1).strip()] if needs else []) + [self.package]))
            to = os.path.join(out, app + ".deb")
            pack(t, to)
            return app, to


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--shared", required=True); a.add_argument("--out", required=True); a.add_argument("debs", nargs="*")
    o = a.parse_args()
    os.makedirs(o.out, exist_ok=True)
    r = Runtime(o.shared, o.out)
    print("runtime", r.deb, flush=True)
    for deb in o.debs:
        try:
            print("shared ", *r.slim(deb, o.out), flush=True)
        except Exception as e:
            name = subprocess.run(["dpkg-deb", "-f", deb, "Package"], capture_output=True, text=True).stdout.strip() or os.path.basename(deb)
            print("whole  ", name, deb, " ".join(str(e).split()), flush=True)


if __name__ == "__main__":
    main()
