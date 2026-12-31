"""Prints emulator test results, app logs and small screenshots in the job log, readable without any download."""
import base64
import glob
import re
import xml.etree.ElementTree as ElementTree

for path in sorted(glob.glob("*/build/outputs/androidTest-results/**/*.xml", recursive=True)):
    for case in ElementTree.parse(path).getroot().iter("testcase"):
        failure = case.find("failure")
        print("ok" if failure is None else "FAILED", case.get("classname"), case.get("name"), case.get("time"))
        if failure is not None:
            print((failure.text or failure.get("message") or "")[:3000])

lines = []
for path in glob.glob("*/build/outputs/androidTest-results/**/*logcat*", recursive=True):
    with open(path, errors="replace") as log:
        lines += [line.rstrip()[:400] for line in log if re.search(r" (Compression|Bench|Bajou) *:|AndroidRuntime: | F (?:libc|DEBUG) *: | ActivityTaskManager: .*fr\.bajou", line)]
print("\n".join(lines[:160]))

for path in sorted(glob.glob("*/build/outputs/managed_device_android_test_additional_output/**/*.apercu.jpg", recursive=True)):
    with open(path, "rb") as image:
        print("PREVIEW", path.rsplit("/", 1)[-1], base64.b64encode(image.read()).decode())
