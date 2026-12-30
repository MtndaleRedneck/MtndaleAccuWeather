#!/usr/bin/env python3
"""Fail a release whose notes do not label each changed app."""
import argparse, re, subprocess, sys
from pathlib import Path

APPS = {"AccuWeather": {"accuweather"}}
OWN = {"AccuWeather": re.compile(r"^patches/.*/accuweather/")}


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def changed_apps(paths):
    return {"AccuWeather"} if any(OWN["AccuWeather"].search(p) for p in paths) else set()


def labeled_apps(notes):
    apps = set()
    for scope in re.findall(r"^\s*[*+-] \*\*(.+?):\*\*", notes, re.M):
        for part in re.split(r"[/&,]", scope.split(" - ")[0]):
            key = "".join(c for c in part if c.isalnum()).lower()
            apps |= {app for app, names in APPS.items() if key in names}
    return apps


def section(version):
    text = Path("CHANGELOG.md").read_text()
    match = re.search(rf"^#{{1,3}} \[?{re.escape(version)}[\] (].*?(?=^#{{1,3}} \[?\d|\Z)", text, re.M | re.S)
    return match.group(0) if match else ""


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--version")
    parser.add_argument("--notes")
    args = parser.parse_args()
    version = args.version
    if not version:
        version = re.search(r"^version\s*=\s*(\S+)", Path("gradle.properties").read_text(), re.M).group(1)
        if git("tag", "--list", f"v{version}"):
            print(f"release notes: v{version} is already tagged, nothing to check")
            return
    describe = ["describe", "--tags", "--abbrev=0", "--match", "v*", "--exclude", f"v{version}"]
    if "-" not in version:
        describe += ["--exclude", "*-dev.*"]
    try:
        previous = git(*describe)
        paths = git("diff", "--name-only", "--no-renames", previous, "HEAD").splitlines()
    except subprocess.CalledProcessError:
        previous = "initial"
        paths = git("ls-files").splitlines()
    changed = changed_apps(paths)
    notes = Path(args.notes).read_text() if args.notes else section(version)
    labeled = labeled_apps(notes)
    problems = [f"{app} changed since {previous} but no note starts with **{app}:**" for app in sorted(changed - labeled)]
    problems += [f"a note is labeled {app}, which did not change since {previous}" for app in sorted(labeled - changed)]
    if problems:
        sys.exit("release notes FAIL: " + "; ".join(problems))
    print(f"release notes: OK for {version}, labeled {sorted(labeled)}")
    if subprocess.run([sys.executable, str(Path(__file__).with_name("check_oxford_commas.py"))]).returncode:
        sys.exit("release notes FAIL: missing Oxford comma")


if __name__ == "__main__":
    main()
