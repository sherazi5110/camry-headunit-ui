"""Cuts the car pictures in art/cars into ready-to-use transparent PNGs (art/cars/cut).

They are not part of the app (it shows the Camry); they're here for anyone who forks the
project for another car. See art/cars/README.md.

Each view is upscaled 4x with Real-ESRGAN's illustration model (sharp lines, no JPEG noise),
resized to its size in the app, then cut out: the white background is flood-filled from the
edges and stops at the car's black outline, so the white paint stays. Side views are turned to
face right (like the Camry's), top views face up.

Needs: pip install ncnn numpy scipy pillow, and the Real-ESRGAN ncnn release unpacked somewhere
(github.com/xinntao/Real-ESRGAN/releases, realesrgan-ncnn-vulkan-*-ubuntu.zip); pass its
models folder as the first argument.  python3 tools/car_art.py /path/to/models
"""
import os, sys
import numpy as np
import ncnn
from PIL import Image
from scipy import ndimage

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'art', 'cars')
OUT = os.path.join(SRC, 'cut')

# out name: (source, crop box, size (w or h), mirror)
JOBS = {
    'corolla_rear': ('rear-corolla-rav4.jpg', (30, 120, 625, 600), ('w', 600), False),
    'rav4_rear':    ('rear-corolla-rav4.jpg', (660, 80, 1240, 600), ('w', 600), False),
    'hilux_rear':   ('rear-hilux-prado-hatch.jpg', (35, 50, 470, 450), ('w', 600), False),
    'prado_rear':   ('rear-hilux-prado-hatch.jpg', (462, 75, 845, 450), ('w', 600), False),
    'hatch_rear':   ('rear-hilux-prado-hatch.jpg', (845, 125, 1240, 420), ('w', 600), False),
    'hiace_rear':      ('rear-eight.jpg', (28, 39, 346, 375), ('w', 600), False),
    'kluger_rear':     ('rear-eight.jpg', (373, 97, 691, 375), ('w', 600), False),
    'ccross_rear':     ('rear-eight.jpg', (719, 109, 1031, 375), ('w', 600), False),
    'lc70_rear':       ('rear-eight.jpg', (1063, 77, 1353, 375), ('w', 600), False),
    'corolla80_rear':  ('rear-eight.jpg', (32, 456, 328, 693), ('w', 600), False),
    'camry90_rear':    ('rear-eight.jpg', (377, 456, 682, 693), ('w', 600), False),
    'rav4b_rear':      ('rear-eight.jpg', (722, 429, 1029, 702), ('w', 600), False),
    'yariscross_rear': ('rear-eight.jpg', (1061, 440, 1360, 702), ('w', 600), False),
    'corolla_side': ('side-corolla-rav4.jpg', (15, 320, 630, 545), ('w', 1120), False),
    'rav4_side':    ('side-corolla-rav4.jpg', (650, 300, 1250, 545), ('w', 1120), True),
    'prado_side':   ('side-prado-lc300-hilux.jpg', (15, 320, 428, 510), ('w', 1120), True),
    'lc300_side':   ('side-prado-lc300-hilux.jpg', (428, 330, 836, 510), ('w', 1120), True),
    'hilux_side':   ('side-prado-lc300-hilux.jpg', (836, 330, 1250, 512), ('w', 1120), True),
    'prado_top':    ('top-prado-lc300-hilux.jpg', (55, 30, 405, 795), ('h', 1000), False),
    'lc300_top':    ('top-prado-lc300-hilux.jpg', (450, 30, 825, 795), ('h', 1000), False),
    'hilux_top':    ('top-prado-lc300-hilux.jpg', (880, 30, 1230, 795), ('h', 1000), False),
}


def upscaler(models):
    net = ncnn.Net()
    net.opt.use_vulkan_compute = False
    net.opt.num_threads = os.cpu_count() or 4
    m = os.path.join(models, 'realesrgan-x4plus-anime')
    net.load_param(m + '.param'); net.load_model(m + '.bin')

    def up4(img, tile=192, pad=12):
        a = np.asarray(img.convert('RGB')).astype(np.float32) / 255.0
        h, w, _ = a.shape
        out = np.zeros((h * 4, w * 4, 3), np.float32)
        for y in range(0, h, tile):
            for x in range(0, w, tile):
                y0, x0, y1, x1 = max(0, y - pad), max(0, x - pad), min(h, y + tile + pad), min(w, x + tile + pad)
                ex = net.create_extractor()
                ex.input('data', ncnn.Mat(np.ascontiguousarray(a[y0:y1, x0:x1].transpose(2, 0, 1))))
                _, o = ex.extract('output')
                o = np.array(o).transpose(1, 2, 0)
                th, tw = min(tile, h - y) * 4, min(tile, w - x) * 4
                out[y * 4:y * 4 + th, x * 4:x * 4 + tw] = o[(y - y0) * 4:(y - y0) * 4 + th, (x - x0) * 4:(x - x0) * 4 + tw]
        return Image.fromarray(np.clip(out * 255 + .5, 0, 255).astype(np.uint8))
    # The network's very first run can come out garbled: do a throw-away run first.
    up4(Image.new('RGB', (64, 64), 'white'))
    return up4


def cut(img):
    """White background -> transparent; keeps the biggest object; crops to it."""
    im = np.asarray(img.convert('RGB')).astype(np.float32)
    mx, mn = im.max(2), im.min(2)
    lab, _ = ndimage.label((mn > 228) & (mx - mn < 18))
    edge = set(np.unique(np.concatenate([lab[0], lab[-1], lab[:, 0], lab[:, -1]]))) - {0}
    bg = np.isin(lab, list(edge))
    fringe = ndimage.binary_dilation(bg, iterations=2) & ~bg & (mn > 165)
    alpha = np.where(bg, 0, 255).astype(np.float32)
    alpha[fringe] = np.clip((255 - mn[fringe]) / (255 - 165) * 255, 0, 255)
    obj, k = ndimage.label(alpha > 0)
    sizes = ndimage.sum(np.ones_like(obj), obj, range(1, k + 1))
    alpha[obj != 1 + int(np.argmax(sizes))] = 0
    # un-premultiply the white out of the soft edge so it doesn't glow on dark themes
    a = alpha[..., None] / 255.0
    rgb = np.where(a > 0.02, (im - 255 * (1 - a)) / np.maximum(a, 0.02), im)
    ys, xs = np.where(alpha > 0)
    rgba = np.dstack([np.clip(rgb, 0, 255), alpha]).astype(np.uint8)[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    return Image.fromarray(rgba, 'RGBA')


def main():
    up4 = upscaler(sys.argv[1])
    os.makedirs(OUT, exist_ok=True)
    only = sys.argv[2:]
    for name, (src, box, (side, size), mirror) in JOBS.items():
        if only and name not in only:
            continue
        big = up4(Image.open(os.path.join(SRC, src)).crop(box))
        w, h = big.size
        f = size / (w if side == 'w' else h)
        img = cut(big.resize((round(w * f), round(h * f)), Image.LANCZOS))
        if mirror:
            img = img.transpose(Image.FLIP_LEFT_RIGHT)
        img.save(os.path.join(OUT, name + '.png'), optimize=True)
        print(name, img.size, os.path.getsize(os.path.join(OUT, name + '.png')) // 1024, 'KB')


if __name__ == '__main__':
    main()
