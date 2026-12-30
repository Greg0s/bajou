"""Prints the version of the app, or with `notes` the text of its release. Fails if CHANGELOG.md does not start with this version."""
import re
import sys
from pathlib import Path

version = re.search(r'versionName = "(.+)"', Path("app/build.gradle.kts").read_text()).group(1)
latest = re.search(r"^## (\S+)[^\n]*\n(.*?)(?=^## |\Z)", Path("CHANGELOG.md").read_text(), re.M | re.S)
if not latest or latest.group(1) != version or not latest.group(2).strip():
    sys.exit(f"CHANGELOG.md must start with a section about version {version}.")

if sys.argv[1:] == ["notes"]:
    page = f"https://github.com/Greg0s/bajou/blob/v{version}"
    print(f"""{latest.group(2).strip()}

**Install:** on a phone with Android 12 or later, download `bajou-{version}.apk` below and open it. It installs over the previous version.

Test build, signed with a public test key: only install it from this page, and keep a backup of your photos. [What Bajou does]({page}/README.md) · [Earlier versions]({page}/CHANGELOG.md)""")
else:
    print(version)
