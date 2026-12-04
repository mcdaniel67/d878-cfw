#!/usr/bin/env python3
"""make_icon.py : generate D878 Remote's icons from one set of shapes (handheld radio + two signal waves).

Writes the Android adaptive icon (foreground, monochrome for themed icons, background color) and
site/icon.svg. Run from the repo root after changing the shapes or scales below.
"""
import os

TEAL, BG = "#2EE6C5", "#0B0F14"
R = "app/src/main/res"
CX, CY = 58.5, 50.0                     # centre of the artwork below (108-unit design grid)


def shapes(scale):
    T = lambda x, y: (54 + (x - 3 - CX) * scale, 54 + (y + 4 - CY) * scale)

    def rr(x, y, w, h, r):
        (x0, y0), (x1, y1) = T(x, y), T(x + w, y + h)
        r *= scale
        return (f"M{x0+r:.2f},{y0:.2f} H{x1-r:.2f} A{r:.2f},{r:.2f} 0 0 1 {x1:.2f},{y0+r:.2f} V{y1-r:.2f} "
                f"A{r:.2f},{r:.2f} 0 0 1 {x1-r:.2f},{y1:.2f} H{x0+r:.2f} A{r:.2f},{r:.2f} 0 0 1 {x0:.2f},{y1-r:.2f} "
                f"V{y0+r:.2f} A{r:.2f},{r:.2f} 0 0 1 {x0+r:.2f},{y0:.2f} Z")

    def arc(x, y0, y1, r):
        (a, b), (c, d) = T(x, y0), T(x, y1)
        return f"M{a:.2f},{b:.2f} A{r*scale:.2f},{r*scale:.2f} 0 0 1 {c:.2f},{d:.2f}"

    return dict(
        antenna=rr(57, 22, 4, 22, 2), body=rr(40, 40, 26, 44, 6),
        cut=[rr(44, 46, 18, 11, 2), rr(45, 63, 16, 2.6, 1.3), rr(45, 68, 16, 2.6, 1.3), rr(45, 73, 16, 2.6, 1.3)],
        screen=[rr(45.5, 48, 9, 2.4, 1.2), rr(45.5, 52, 13, 2.4, 1.2)],
        waves=[(arc(66, 21, 35, 9), 1.0), (arc(71, 16, 40, 15), 0.7)], sw=3.2 * scale)


def vector(paths):
    return ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
            + "".join("    " + p + "\n" for p in paths) + "</vector>\n")


def main():
    s = shapes(0.84)                      # launcher: inside the 66 dp safe circle (0.95 got clipped)
    fg = [f'<path android:fillColor="{TEAL}" android:pathData="{s["antenna"]} {s["body"]}"/>',
          f'<path android:fillColor="{BG}" android:pathData="{" ".join(s["cut"])}"/>']
    fg += [f'<path android:fillColor="{TEAL}" android:pathData="{d}"/>' for d in s["screen"]]
    fg += [f'<path android:strokeColor="{TEAL}" android:strokeAlpha="{a}" android:strokeWidth="{s["sw"]:.2f}" '
           f'android:strokeLineCap="round" android:pathData="{d}"/>' for d, a in s["waves"]]
    mono = [f'<path android:fillColor="#FFFFFFFF" android:fillType="evenOdd" android:pathData="{" ".join([s["body"]] + s["cut"])}"/>',
            f'<path android:fillColor="#FFFFFFFF" android:pathData="{s["antenna"]}"/>']
    mono += [f'<path android:strokeColor="#FFFFFFFF" android:strokeWidth="{s["sw"]:.2f}" android:strokeLineCap="round" '
             f'android:pathData="{d}"/>' for d, _ in s["waves"]]
    os.makedirs(f"{R}/drawable", exist_ok=True)
    os.makedirs(f"{R}/mipmap-anydpi-v26", exist_ok=True)
    open(f"{R}/drawable/ic_launcher_foreground.xml", "w").write(vector(fg))
    open(f"{R}/drawable/ic_launcher_monochrome.xml", "w").write(vector(mono))
    open(f"{R}/values/ic_launcher_background.xml", "w").write(
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">{BG}</color>\n</resources>\n')
    adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <background android:drawable="@color/ic_launcher_background"/>\n'
                '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n'
                '    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n</adaptive-icon>\n')
    for n in ("ic_launcher", "ic_launcher_round"):
        open(f"{R}/mipmap-anydpi-v26/{n}.xml", "w").write(adaptive)

    s = shapes(1.18)                      # favicon: no mask, fill the tile
    svg = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><rect width="108" height="108" rx="24" fill="{BG}"/>',
           f'<path fill="{TEAL}" d="{s["antenna"]} {s["body"]}"/>'] + [f'<path fill="{BG}" d="{d}"/>' for d in s["cut"]]
    svg += [f'<path fill="{TEAL}" d="{d}"/>' for d in s["screen"]]
    svg += [f'<path fill="none" stroke="{TEAL}" stroke-opacity="{a}" stroke-width="{s["sw"]:.2f}" stroke-linecap="round" d="{d}"/>'
            for d, a in s["waves"]]
    open("site/icon.svg", "w").write("".join(svg) + "</svg>\n")
    print("icons written")


if __name__ == "__main__":
    main()
