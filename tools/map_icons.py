#!/usr/bin/env python3
"""Cuts the map icons out of the two icon sheets in art/map-icons into
app/src/main/assets/maptheme/icons/<name>.png (64 x 64, see-through background).
icon-sheet-2.png (already see-through) is used first; icon-sheet.png fills the gaps.

Usage: python3 tools/map_icons.py
"""
import os

import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHEET = os.path.join(ROOT, 'art', 'map-icons', 'icon-sheet.png')
SHEET2 = os.path.join(ROOT, 'art', 'map-icons', 'icon-sheet-2.png')
OUT = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'maptheme', 'icons')

# icon-sheet-2.png: name -> number, counting icons left to right, top to bottom (see sheet2_order())
ICONS2 = {
    'fuel': 63, 'restaurant': 19, 'fastfood': 46, 'pub': 14, 'bar': 10, 'bottleshop': 81, 'supermarket': 38,
    'clothes': 29, 'hairdresser': 66, 'gym': 65, 'pharmacy': 31, 'bank': 15, 'atm': 7, 'carwash': 21,
    'mechanic': 92, 'parking': 17, 'airport': 3, 'busstation': 18, 'train': 136, 'boat': 47, 'marina': 120,
    'home': 121, 'golf': 64, 'jewellery': 67, 'electronics': 44, 'shoes': 51, 'music': 115, 'clock': 149,
    'finish': 117, 'charging': 43, 'caravan': 135, 'fishing': 49, 'lookout': 20, 'library': 84, 'search': 83,
}

# icon-sheet.png: name: (row, column) on its 12 x 9 grid
ICONS = {
    'restaurant': (0, 0), 'fastfood': (0, 1), 'drinks': (0, 2), 'pub': (0, 3), 'cafe': (0, 4),
    'bottleshop': (0, 5), 'bar': (0, 6), 'home': (0, 11),
    'clothes': (1, 0), 'shoes': (1, 2), 'electronics': (1, 3), 'hairdresser': (1, 4), 'pharmacy': (1, 8),
    'gym': (1, 11),
    'supermarket': (2, 2), 'jewellery': (2, 3), 'court': (2, 4), 'lookout': (2, 7), 'cinema': (2, 10),
    'mechanic': (2, 11),
    'police': (3, 5), 'bank': (3, 8), 'marina': (3, 10),
    'atm': (4, 8),
    'taxi': (5, 3), 'finish': (5, 5), 'clinic': (5, 6), 'tennis': (5, 8), 'golf': (5, 9), 'nightclub': (5, 10),
    'carservice': (6, 0), 'airport': (6, 2), 'attraction': (6, 6), 'busstation': (6, 8), 'towing': (6, 9),
    'train': (6, 11),
    'fuel': (7, 8), 'carwash': (7, 9), 'garage': (7, 10), 'parking': (7, 11),
    'destination': (8, 0), 'car': (8, 1), 'music': (8, 3), 'hospital': (8, 4), 'clock': (8, 7),
}


def sheet2_order():
    """Icons on sheet 2 in reading order: list of (y0, x0, y1, x1)."""
    rgba = Image.open(SHEET2).convert('RGBA')
    a = np.asarray(rgba)
    lab, _ = ndimage.label(ndimage.binary_closing(a[..., 3] > 20, iterations=2))
    big = [sl for sl in ndimage.find_objects(lab)
           if sl[0].stop - sl[0].start > 50 and sl[1].stop - sl[1].start > 50 and sl[0].start < 1060]
    big.sort(key=lambda sl: (round(sl[0].start / 96), sl[1].start))
    return rgba, [(sl[0].start, sl[1].start, sl[0].stop, sl[1].stop) for sl in big]


def square(img):
    s = max(img.size)
    sq = Image.new('RGBA', (s, s))
    sq.paste(img, ((s - img.width) // 2, (s - img.height) // 2))
    return sq.resize((64, 64), Image.LANCZOS)


def main():
    os.makedirs(OUT, exist_ok=True)
    rgba2, boxes = sheet2_order()
    for name, i in ICONS2.items():
        y0, x0, y1, x1 = boxes[i]
        square(rgba2.crop((x0, y0, x1, y1))).save(os.path.join(OUT, name + '.png'), optimize=True)
    im = Image.open(SHEET).convert('RGB')
    a = np.asarray(im).astype(np.float32)
    lum = a.mean(2)
    # Each icon has a closed black outline: fill it in to get the icon's shape.
    filled = ndimage.binary_fill_holes(lum < 70)
    lab, n = ndimage.label(filled)
    cells = {}
    for i, sl in enumerate(ndimage.find_objects(lab)):
        h, w = sl[0].stop - sl[0].start, sl[1].stop - sl[1].start
        if h < 40 or w < 40:
            continue
        row = int((sl[0].start + sl[0].stop) / 2 / 96)
        col = int((sl[1].start + 20) / 96)
        cells[(row, col)] = (sl, i + 1)
    for name, rc in ICONS.items():
        if name in ICONS2:
            continue
        sl, idx = cells[rc]
        y0, y1 = max(0, sl[0].start - 2), min(a.shape[0], sl[0].stop + 2)
        x0, x1 = max(0, sl[1].start - 2), min(a.shape[1], sl[1].stop + 2)
        m = (lab[y0:y1, x0:x1] == idx)
        # soft edge: grow by one pixel through the dark anti-aliased rim, then smooth
        # the sheet's background is a blurry dark grey: cut just inside the black outline's edge
        m = ndimage.binary_erosion(m, iterations=1)
        alpha = ndimage.gaussian_filter(m.astype(np.float32), 0.7)
        alpha = np.clip((alpha - 0.3) / 0.45, 0, 1)
        rgba = np.dstack([a[y0:y1, x0:x1], alpha * 255]).astype(np.uint8)
        img = Image.fromarray(rgba, 'RGBA')
        square(img).save(os.path.join(OUT, name + '.png'), optimize=True)
    print(len(set(ICONS) | set(ICONS2)), 'icons ->', OUT)


if __name__ == '__main__':
    main()
