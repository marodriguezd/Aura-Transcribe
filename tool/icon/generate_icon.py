#!/usr/bin/env python3
"""Generate Aura Transcribe's app-icon assets from one shared geometry.

Design C (chosen by Miguel, 17 Dec 2026): a voice waveform in Verdigris
greens — seven rounded bars rising and falling like a spoken phrase, the
central bar the peak — over two soft-white subtitle lines, on the slate
ground #11131A. Reference render: ~/workspace/aura-130/icono/
(candidate C). The geometry and colours below were measured from that
render; the house palette anchors them (primary #A5D48B, secondary
#85D7AE, surface #11131A from the Verdigris table).

One command regenerates every shipped asset:

  python3 tool/icon/generate_icon.py        (needs rsvg-convert)

Outputs:
  tool/icon/icon.svg              full master: ground + art
  tool/icon/icon_foreground.svg   art only, transparent, scaled into
                                  the adaptive-icon safe zone
  tool/icon/icon_monochrome.svg   art only, white shapes (themed icons)
  tool/icon/icon.png              1024 master render (+ fg/mono renders)
  app/src/main/res/drawable/ic_launcher_background.xml
  app/src/main/res/drawable/ic_launcher_foreground.xml
  app/src/main/res/drawable/ic_launcher_monochrome.xml
  app/src/main/res/drawable/ic_launcher_aura_transcribe.xml
                                  (background + foreground in one vector;
                                  the IME/accessibility services' icon)
  app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/
      ic_launcher.png, ic_launcher_round.png   legacy raster set
  fastlane/metadata/android/en-US/images/icon.png   512 store icon

The mipmap-anydpi-v26 adaptive-icon XMLs need no regeneration: they
already point at the three layer drawables above.
"""

import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent

# --- Palette (Verdigris table + values sampled from the reference) -----
GROUND_CORE = "#11131A"   # slate ground (house surface)
GROUND_MID = "#14161E"    # subtle radial glow, mid
GROUND_GLOW = "#1B1E29"   # subtle radial glow, centre
GREEN_TOP = "#A5D48B"     # primary: bar tops read yellow-green
GREEN_BOTTOM = "#85D7AE"  # secondary: bar bottoms read mint
LINE = "#ECE8E5"          # soft white of the subtitle lines (sampled)

# --- Geometry (512 canvas, measured from the reference render) ---------
CX = 256.0
BAR_W = 21.0              # fully rounded (radius = BAR_W / 2)
BAR_PITCH = 40.2
BAR_HEIGHTS = [41.0, 72.0, 120.0, 169.0, 120.0, 72.0, 41.0]
WAVE_AXIS_Y = 236.0       # bars are centred on this axis
LINE_H = 20.0             # fully rounded (radius = LINE_H / 2)
LINE1_W, LINE1_CY = 212.0, 346.0
LINE2_W, LINE2_CY = 125.0, 385.0

# Art bounding box: x 124.9..387.1, y 151.5..395.0, centre (256, 273.25).
ART_CY = 273.25
# Adaptive foreground: scale the art into the safe zone and centre it.
FG_SCALE = 1.15


def bars():
    """(x, y, w, h) per bar, left to right."""
    out = []
    for i, h in enumerate(BAR_HEIGHTS):
        cx = CX + (i - 3) * BAR_PITCH
        out.append((cx - BAR_W / 2, WAVE_AXIS_Y - h / 2, BAR_W, h))
    return out


def lines():
    """(x, y, w, h) for the two subtitle lines."""
    return [
        (CX - LINE1_W / 2, LINE1_CY - LINE_H / 2, LINE1_W, LINE_H),
        (CX - LINE2_W / 2, LINE2_CY - LINE_H / 2, LINE2_W, LINE_H),
    ]


def fmt(v):
    return f"{v:.2f}".rstrip("0").rstrip(".")


def svg_rect(x, y, w, h, fill):
    r = min(w, h) / 2
    return (f'<rect x="{fmt(x)}" y="{fmt(y)}" width="{fmt(w)}" '
            f'height="{fmt(h)}" rx="{fmt(r)}" fill="{fill}"/>')


def art_group(monochrome=False):
    bar_fill = "#FFFFFF" if monochrome else "url(#barGrad)"
    line_fill = "#FFFFFF" if monochrome else LINE
    parts = [svg_rect(*b, bar_fill) for b in bars()]
    parts += [svg_rect(*ln, line_fill) for ln in lines()]
    return "<g>" + "".join(parts) + "</g>"


DEFS = f"""<defs>
  <radialGradient id="groundGrad" cx="50%" cy="46%" r="75%">
    <stop offset="0%" stop-color="{GROUND_GLOW}"/>
    <stop offset="55%" stop-color="{GROUND_MID}"/>
    <stop offset="100%" stop-color="{GROUND_CORE}"/>
  </radialGradient>
  <linearGradient id="barGrad" x1="0" y1="151.5" x2="0" y2="320.5" gradientUnits="userSpaceOnUse">
    <stop offset="0%" stop-color="{GREEN_TOP}"/>
    <stop offset="100%" stop-color="{GREEN_BOTTOM}"/>
  </linearGradient>
</defs>"""

HEADER = ('<svg width="512" height="512" viewBox="0 0 512 512" '
          'xmlns="http://www.w3.org/2000/svg">')
FG_TRANSFORM = (f"translate(256 256) scale({FG_SCALE}) "
                f"translate(-256 -{ART_CY})")


def write_svgs():
    (HERE / "icon.svg").write_text(
        HEADER + DEFS
        + '<rect width="512" height="512" fill="url(#groundGrad)"/>'
        + art_group() + "</svg>\n", encoding="utf-8")
    (HERE / "icon_foreground.svg").write_text(
        HEADER + DEFS + f'<g transform="{FG_TRANSFORM}">'
        + art_group() + "</g></svg>\n", encoding="utf-8")
    (HERE / "icon_monochrome.svg").write_text(
        HEADER + f'<g transform="{FG_TRANSFORM}">'
        + art_group(monochrome=True) + "</g></svg>\n", encoding="utf-8")
    print("wrote icon.svg, icon_foreground.svg, icon_monochrome.svg")


# --- Android vector drawables (108 viewport) -----------------------------
S = 108.0 / 512.0  # 512-canvas units -> viewport units


def fg_point(x, y):
    """Apply the foreground transform, then scale to the 108 viewport."""
    return ((CX + (x - CX) * FG_SCALE) * S,
            (256.0 + (y - ART_CY) * FG_SCALE) * S)


def rounded_rect_path(x, y, w, h):
    r = min(w, h) / 2

    def line(nx, ny, cx, cy):
        # Skip the straight segment when the corner arcs already meet
        # (pill shapes: width or height exactly 2r).
        return "" if abs(nx - cx) < 0.005 and abs(ny - cy) < 0.005 \
            else f"L{fmt(nx)},{fmt(ny)} "

    return (
        f"M{fmt(x + r)},{fmt(y)} "
        + line(x + w - r, y, x + r, y)
        + f"A{fmt(r)},{fmt(r)} 0 0 1 {fmt(x + w)},{fmt(y + r)} "
        + line(x + w, y + h - r, x + w, y + r)
        + f"A{fmt(r)},{fmt(r)} 0 0 1 {fmt(x + w - r)},{fmt(y + h)} "
        + line(x + r, y + h, x + w - r, y + h)
        + f"A{fmt(r)},{fmt(r)} 0 0 1 {fmt(x)},{fmt(y + h - r)} "
        + line(x, y + r, x, y + h - r)
        + f"A{fmt(r)},{fmt(r)} 0 0 1 {fmt(x + r)},{fmt(y)} Z")


def fg_paths():
    """(bars pathData, lines pathData) in the 108 viewport."""
    bar_subs, line_subs = [], []
    for (x, y, w, h) in bars():
        nx, ny = fg_point(x, y)
        bar_subs.append(rounded_rect_path(nx, ny, w * FG_SCALE * S,
                                          h * FG_SCALE * S))
    for (x, y, w, h) in lines():
        nx, ny = fg_point(x, y)
        line_subs.append(rounded_rect_path(nx, ny, w * FG_SCALE * S,
                                           h * FG_SCALE * S))
    return " ".join(bar_subs), " ".join(line_subs)


def wave_grad_y():
    """Gradient span (viewport units) across the transformed waveform."""
    _, top = fg_point(0, WAVE_AXIS_Y - BAR_HEIGHTS[3] / 2)
    _, bottom = fg_point(0, WAVE_AXIS_Y + BAR_HEIGHTS[3] / 2)
    return top, bottom


VECTOR_HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
               '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
               '    xmlns:aapt="http://schemas.android.com/aapt"\n'
               '    android:width="108dp"\n'
               '    android:height="108dp"\n'
               '    android:viewportWidth="108"\n'
               '    android:viewportHeight="108">\n')
BACKGROUND_PATH = f"""    <path
        android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="radial"
                android:centerX="54"
                android:centerY="49.7"
                android:gradientRadius="81"
                android:startColor="{GROUND_GLOW}"
                android:centerColor="{GROUND_MID}"
                android:endColor="{GROUND_CORE}" />
        </aapt:attr>
    </path>
"""


def foreground_paths_xml():
    bars_d, lines_d = fg_paths()
    top, bottom = wave_grad_y()
    return f"""    <path
        android:pathData="{bars_d}">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="54"
                android:startY="{fmt(top)}"
                android:endX="54"
                android:endY="{fmt(bottom)}"
                android:startColor="{GREEN_TOP}"
                android:endColor="{GREEN_BOTTOM}" />
        </aapt:attr>
    </path>
    <path
        android:fillColor="{LINE}"
        android:pathData="{lines_d}" />
"""


def write_android_vectors():
    res = ROOT / "app/src/main/res/drawable"
    (res / "ic_launcher_background.xml").write_text(
        VECTOR_HEAD + "\n" + BACKGROUND_PATH + "</vector>\n",
        encoding="utf-8")
    (res / "ic_launcher_foreground.xml").write_text(
        VECTOR_HEAD + "\n" + foreground_paths_xml() + "</vector>\n",
        encoding="utf-8")
    bars_d, lines_d = fg_paths()
    (res / "ic_launcher_monochrome.xml").write_text(
        VECTOR_HEAD + f"""
    <path
        android:fillColor="#FFFFFF"
        android:pathData="{bars_d}" />
    <path
        android:fillColor="#FFFFFF"
        android:pathData="{lines_d}" />
</vector>
""", encoding="utf-8")
    (res / "ic_launcher_aura_transcribe.xml").write_text(
        VECTOR_HEAD + "\n" + BACKGROUND_PATH + "\n"
        + foreground_paths_xml() + "</vector>\n", encoding="utf-8")
    print("wrote the 4 Android vector drawables")


# --- Raster renders -------------------------------------------------------
def render(svg_path, out_path, size):
    subprocess.run(
        ["rsvg-convert", "-w", str(size), "-h", str(size),
         str(svg_path), "-o", str(out_path)],
        check=True)


def write_rasters():
    render(HERE / "icon.svg", HERE / "icon.png", 1024)
    render(HERE / "icon_foreground.svg", HERE / "icon_foreground.png", 1024)
    render(HERE / "icon_monochrome.svg", HERE / "icon_monochrome.png", 1024)
    # Legacy density set + round variant (circle-clipped master).
    round_svg = (
        HEADER + DEFS
        + '<clipPath id="roundClip"><circle cx="256" cy="256" r="256"/></clipPath>'
        + '<g clip-path="url(#roundClip)">'
        + '<rect width="512" height="512" fill="url(#groundGrad)"/>'
        + art_group() + "</g></svg>\n")
    with tempfile.TemporaryDirectory() as tmp:
        round_path = Path(tmp) / "icon_round.svg"
        round_path.write_text(round_svg, encoding="utf-8")
        for density, size in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96),
                              ("xxhdpi", 144), ("xxxhdpi", 192)]:
            folder = ROOT / f"app/src/main/res/mipmap-{density}"
            folder.mkdir(exist_ok=True)
            render(HERE / "icon.svg", folder / "ic_launcher.png", size)
            render(round_path, folder / "ic_launcher_round.png", size)
    render(HERE / "icon.svg",
           ROOT / "fastlane/metadata/android/en-US/images/icon.png", 512)
    print("wrote PNG renders, legacy mipmaps and the fastlane store icon")


if __name__ == "__main__":
    write_svgs()
    write_android_vectors()
    write_rasters()
