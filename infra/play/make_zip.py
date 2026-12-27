"""One zip of everything for the upload to Google Play (28 Dec 2026): make_zip.py <whohas-caller-id.aab> <out.zip>.

Stops when a text names another version than the app file, so an old guide never goes out with a new file.
"""
import pathlib
import re
import sys
import zipfile

HERE = pathlib.Path(__file__).parent
TOP = "WhoHas-for-Google-Play/"


def version(aab: str) -> str:
    """The version name in the bundle's manifest (a protobuf: the text is in it as it is)."""
    with zipfile.ZipFile(aab) as z:
        found = set(re.findall(rb"1\.0\.\d{3,}", z.read("base/manifest/AndroidManifest.xml")))
    if len(found) != 1:
        raise SystemExit(f"no single version in the app file: {found}")
    return found.pop().decode()


def main(aab: str, out: str) -> None:
    name = version(aab)
    for text in ("START-HERE.txt", "README.md"):
        if name not in (HERE / text).read_text():
            raise SystemExit(f"{text} doesn't name {name}: update it, and the guide, first")
    files = [("START-HERE.txt", HERE / "START-HERE.txt"), ("WhoHas Google Play upload guide.pdf", HERE / "upload-guide.pdf"),
             ("whohas-caller-id.aab", pathlib.Path(aab))]
    files += [("pictures/" + p.name, p) for p in sorted((HERE / "graphics").glob("*.png"))]
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for where, path in files:
            z.write(path, TOP + where)
            print(f"{path.stat().st_size:>9} {where}")
    print(name, pathlib.Path(out).stat().st_size, "bytes")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
