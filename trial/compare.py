"""Compares files rewritten on the phone with their originals: everything they say, and how they look.

python -I compare.py ORIGINALS RESULTS [--ffmpeg FOLDER] [--exiftool PATH]
Prints one block per file, and nothing about the pictures themselves.
"""
import argparse, hashlib, json, pathlib, re, subprocess

p = argparse.ArgumentParser()
p.add_argument("originals", type=pathlib.Path)
p.add_argument("results", type=pathlib.Path)
p.add_argument("--ffmpeg", default="")
p.add_argument("--exiftool", default="exiftool")
a = p.parse_args()
tool = lambda name: str(pathlib.Path(a.ffmpeg) / name) if a.ffmpeg else name


def run(*command):
    done = subprocess.run([str(c) for c in command], capture_output=True, text=True, encoding="utf-8", errors="replace")
    return done.stdout, done.stderr


def says(f):
    """Every tag, embedded pictures and videos included. Leaves out what belongs to the copy on the disk."""
    out, _ = run(a.exiftool, "-j", "-G1", "-a", "-ee", "-api", "largefilesupport=1", f)
    tags = json.loads(out)[0] if out.strip() else {}
    return {k: v for k, v in tags.items() if not k.startswith(("System:", "ExifTool:", "Composite:", "SourceFile"))}


def tracks(f):
    out, _ = run(tool("ffprobe"), "-v", "error", "-show_entries", "stream=codec_type,codec_tag_string,codec_name,width,height,nb_frames,duration,color_transfer", "-of", "json", f)
    return json.loads(out or "{}").get("streams", [])


def alike(old, new):
    """Lowest and mean SSIM over all frames, in order. A frame that cannot be decoded is reported."""
    _, broken = run(tool("ffmpeg"), "-v", "error", "-i", new, "-f", "null", "-")
    graph = "[0:v:0]setpts=N/30/TB,format=yuv420p[a];[1:v:0]setpts=N/30/TB,format=yuv420p[b];[a][b]ssim=stats_file=-"
    out, err = run(tool("ffmpeg"), "-v", "error", "-i", old, "-i", new, "-lavfi", graph, "-f", "null", "-")
    values = [float(x) for x in re.findall(r"All:([\d.]+)", out)]
    if not values:
        return "not compared: " + err.strip()[-200:]
    low = min(range(len(values)), key=values.__getitem__)
    return f"{len(values)} frames, mean {sum(values) / len(values):.4f}, lowest {values[low]:.4f} at frame {low}" + (", DECODING ERRORS: " + broken.strip()[:200] if broken.strip() else "")


for old in sorted(a.originals.iterdir()):
    new = a.results / old.name
    print("==", old.name)
    if not new.exists():
        print("   MISSING")
        continue
    if hashlib.sha256(old.read_bytes()).digest() == hashlib.sha256(new.read_bytes()).digest():
        print("   identical")
        continue
    print(f"   {old.stat().st_size} to {new.stat().st_size} bytes")
    before, after = says(old), says(new)
    for k in sorted(set(before) | set(after)):
        if before.get(k) != after.get(k):
            print(f"   {k}: {str(before.get(k))[:80]} -> {str(after.get(k))[:80]}")
    if old.suffix.lower() in (".mp4", ".mov"):
        for name, f in (("before", old), ("after", new)):
            for t in tracks(f):
                print(f"   {name}: {t}")
    print("  ", alike(old, new))
