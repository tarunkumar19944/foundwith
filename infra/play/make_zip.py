"""Everything for the upload to Google Play (28 Dec 2026): make_zip.py <whohas-caller-id.aab> <folder>.

Writes two files: the app file without our signature, and one zip of that file, the guide and the pictures. The listing
takes only the developers' own upload key ("signed with the wrong key", 31 Dec 2026), so they sign the file themselves.
Stops when a text names another version than the app file, so an old guide never goes out with a new file.
"""
import pathlib
import re
import sys
import zipfile

HERE = pathlib.Path(__file__).parent
TOP = "WhoHas-for-Google-Play/"
APP = "whohas-unsigned.aab"
SIGNATURE = re.compile(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))")


def version(aab: str) -> str:
    """The version name in the bundle's manifest (a protobuf: the text is in it as it is)."""
    with zipfile.ZipFile(aab) as z:
        found = set(re.findall(rb"1\.0\.\d{3,}", z.read("base/manifest/AndroidManifest.xml")))
    if len(found) != 1:
        raise SystemExit(f"no single version in the app file: {found}")
    return found.pop().decode()


def unsigned(aab: str, out: pathlib.Path) -> None:
    """The same file without our signature. A second signature beside ours would be refused as well."""
    with zipfile.ZipFile(aab) as old, zipfile.ZipFile(out, "w") as new:
        for entry in old.infolist():
            if SIGNATURE.fullmatch(entry.filename):
                continue
            data = old.read(entry)
            entry.create_system = entry.external_attr = 0     # no file permissions: jarsigner warns about them
            new.writestr(entry, data, compress_type=entry.compress_type)
    with zipfile.ZipFile(aab) as old, zipfile.ZipFile(out) as new:
        kept = [n for n in old.namelist() if not SIGNATURE.fullmatch(n)]
        if new.namelist() != kept or any(old.read(n) != new.read(n) for n in kept):
            raise SystemExit("the file without the signature isn't the same app")


def main(aab: str, folder: str) -> None:
    name = version(aab)
    for text in ("START-HERE.txt", "README.md"):
        if name not in (HERE / text).read_text():
            raise SystemExit(f"{text} doesn't name {name}: update it, and the guide, first")
    out = pathlib.Path(folder)
    out.mkdir(parents=True, exist_ok=True)
    unsigned(aab, out / APP)
    files = [("START-HERE.txt", HERE / "START-HERE.txt"), ("WhoHas Google Play upload guide.pdf", HERE / "upload-guide.pdf"),
             (APP, out / APP)]
    files += [("pictures/" + p.name, p) for p in sorted((HERE / "graphics").glob("*.png"))]
    zipped = out / "WhoHas-for-Google-Play.zip"
    with zipfile.ZipFile(zipped, "w", zipfile.ZIP_DEFLATED) as z:
        for where, path in files:
            z.write(path, TOP + where)
            print(f"{path.stat().st_size:>9} {where}")
    print(name, zipped.stat().st_size, "bytes")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
