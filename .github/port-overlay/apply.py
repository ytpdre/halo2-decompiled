#!/usr/bin/env python3
"""Put the port's own changes back into a freshly synced upstream tree.

The crash reporter is not part of the upstream project. This script copies it
in and adds its calls, so that a sync of the upstream tree keeps it. Running
the script again changes nothing.
"""

import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
APP = ROOT / "port/android/app"

COPIES = {
    HERE / "port/android/app/java/CrashCatcher.java": APP / "java/CrashCatcher.java",
}

EDITS = [
    (APP / "java/Main.java",
     "        setContentView(R.layout.main);\n        preferences = getPreferences(MODE_PRIVATE);",
     "        setContentView(R.layout.main);\n"
     "        CrashCatcher.install(this, \"launcher\");\n"
     "        preferences = getPreferences(MODE_PRIVATE);"),
    (APP / "java/Main.java",
     "        worker.execute(() -> {\n            State state = new State();",
     "        worker.execute(() -> {\n            boolean crashed = CrashCatcher.pending(this);\n"
     "            State state = new State();"),
    (APP / "java/Main.java",
     "                status.setText(pendingMessage != null ? pendingMessage : state.installationStatus);",
     "                status.setText(pendingMessage != null ? pendingMessage\n"
     "                        : crashed ? getString(R.string.crash_saved) : state.installationStatus);"),
    (APP / "java/Main.java",
     "            String report = Report.make(build, Build.MODEL, Build.VERSION.RELEASE, driver, log);\n"
     "            Intent send",
     "            String report = Report.make(build, Build.MODEL, Build.VERSION.RELEASE, driver, log);\n"
     "            String crash = CrashCatcher.take(this);\n"
     "            if (!crash.isEmpty())\n"
     "                report = crash + \"\\n\\n\" + report;\n"
     "            Intent send"),
    (APP / "java/Play.java",
     "        super.onCreate(state);\n"
     "        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);",
     "        super.onCreate(state);\n"
     "        CrashCatcher.install(this, \"game\");\n"
     "        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);"),
    (APP / "res/values/strings.xml",
     "    <string name=\"native_error\">",
     "    <string name=\"crash_saved\">The app stopped last time. Its report comes with the next shared "
     "report.</string>\n    <string name=\"native_error\">"),
]


def copy_files():
    """Copy the port's own files in, replacing an older copy."""
    for source, target in COPIES.items():
        origin = ROOT / source
        if origin.resolve() == target.resolve():
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(origin, target)
        print("copied %s" % target.relative_to(ROOT))


def edit_files():
    """Add the calls the crash reporter needs, once."""
    changed = 0
    for file, old, new in EDITS:
        text = file.read_text(encoding="utf-8")
        if new in text:
            continue
        if text.count(old) != 1:
            sys.exit("cannot find one place to change in %s" % file.relative_to(ROOT))
        file.write_text(text.replace(old, new, 1), encoding="utf-8", newline="")
        changed += 1
    print("changed %d places" % changed)


def main():
    """Copy the files in and add the calls, then check that they landed."""
    copy_files()
    edit_files()
    for file in [APP / "java/Main.java", APP / "java/Play.java"]:
        if "CrashCatcher" not in file.read_text(encoding="utf-8"):
            sys.exit("%s has no crash reporter" % file.relative_to(ROOT))
    print("the crash reporter is in place")


if __name__ == "__main__":
    main()
