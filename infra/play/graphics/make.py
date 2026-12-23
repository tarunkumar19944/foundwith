"""The Play Store pictures (1080 x 1920), made of WhoHas's real screens (23 Dec 2026).

    python3 infra/play/graphics/make.py [folder of the demo run's pictures]

With a folder (demo-out of the "Demo video" run), its screens are copied to screens/ first; the caller ID
card is own-1-card.png of an "Own calls" run, put into that folder's screens/ by hand. The November
pictures were drawn by hand; one said "38 people you call aren't on WhoHas", which Google doesn't allow
and the app no longer does. Needs playwright with Chromium, and Pillow.
"""
import base64
import io
import pathlib
import sys

from PIL import Image
from playwright.sync_api import sync_playwright

HERE = pathlib.Path(__file__).parent
FONTS = HERE.parents[2] / "android/app/src/main/res/font"
# file, headline, second line, the demo run's picture, pixels cut from its top, dark phone background below
PICTURES = [
    ("screenshot-1-ringing", "Unknown number calling?", "Caller ID that shows who knows it", "ring-1-unknown.png", 0, 1150),
    ("screenshot-2-name", "See who is calling", "Callers on WhoHas show their own name", "ring-3-named.png", 0, 1150),
    ("screenshot-3-ask", "Ask someone you know", "See which of your people have the number", "screens/demo-6-page.png", 96, None),
    ("screenshot-4-private", "Only you see your calls", "They never count for other people", "screens/own-1-card.png", 96, None),
    ("screenshot-5-your-number", "See who has your number", "And when more people get it", "screens/demo-9-your-number.png", 96, None),
]


def data(raw: bytes, kind: str) -> str:
    return f"data:{kind};base64," + base64.b64encode(raw).decode()


def screen(path: pathlib.Path, top: int) -> str:
    image = Image.open(path).convert("RGB")
    out = io.BytesIO()
    image.crop((0, top, image.width, image.height)).save(out, "PNG")
    return data(out.getvalue(), "image/png")


def page(title: str, line: str, image: str, dark_from: int | None) -> str:
    faces = "".join("@font-face{font-family:A;font-weight:%d;src:url(%s)}" % (w, data((FONTS / f"atkinson_hyperlegible_next_{n}.ttf").read_bytes(), "font/ttf"))
                    for w, n in ((600, "semibold"), (700, "bold")))
    # The ringing screen ends above the home screen's icons (other companies' logos don't belong here).
    shade = "" if dark_from is None else (f'<div style="position:absolute;left:0;right:0;top:{dark_from - 160}px;bottom:0;'
                                          f'background:linear-gradient(to bottom,transparent,#0b0b14 160px)"></div>')
    return f"""<!doctype html><meta charset="utf-8"><style>{faces}
*{{box-sizing:border-box;margin:0}}
body{{width:1080px;height:1920px;overflow:hidden;position:relative;font-family:A;text-align:center;
 background:radial-gradient(1200px 700px at 50% 0,#D8E7FF 0,#EEF2F8 62%,#F0F2F5 100%)}}
h1{{font-weight:700;font-size:80px;line-height:88px;color:#050505;padding:96px 40px 0;letter-spacing:-1px}}
p{{font-weight:600;font-size:42px;line-height:54px;color:#0862F5;padding:22px 60px 0}}
.phone{{position:absolute;left:100px;top:392px;width:880px;height:1640px;border:14px solid #111;border-bottom:0;
 border-radius:72px 72px 0 0;overflow:hidden;background:#fff;box-shadow:0 30px 80px #1b2a4a40}}
.phone img{{display:block;width:100%}}</style>
<h1>{title}</h1><p>{line}</p><div class="phone"><img src="{image}">{shade}</div>"""


def main() -> None:
    kept = HERE / "screens"
    kept.mkdir(exist_ok=True)
    if len(sys.argv) > 1:
        for name, _, _, source, _, _ in PICTURES:
            Image.open(pathlib.Path(sys.argv[1]) / source).convert("RGB").quantize(256).save(kept / f"{name}.png")
    with sync_playwright() as p:
        browser = p.chromium.launch()
        tab = browser.new_page(viewport={"width": 1080, "height": 1920})
        for name, title, line, _, top, dark in PICTURES:
            tab.set_content(page(title, line, screen(kept / f"{name}.png", top), dark))
            tab.evaluate("document.fonts.ready")
            tab.wait_for_timeout(200)
            Image.open(io.BytesIO(tab.screenshot(type="png"))).convert("RGB").save(HERE / f"{name}.png")
            print(name)
        browser.close()


if __name__ == "__main__":
    main()
