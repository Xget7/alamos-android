#!/usr/bin/env python3
"""Tint the Android SDK's Pixel 8 emulator skin blue, as a local emulator skin.

The skin's display is 1080x2400, the flagship profile's exact resolution, so the frame adds
only window chrome and never changes the guest's resolution or density. The SDK's frame art is
not copied into the repository: this reads it from the local SDK and writes the tinted skin
under .build, where launch-mac.py points the emulator at it.

  python3 tools/graphene/look/make_frame.py   ->  .build/graphene-mac/look/skins/blue_pixel_8/

Near-black pixels (the bezel around the display and the camera hole) stay as they are; the
metal frame takes a blue whose luminance follows the original shading.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile

import numpy as np

import png

SOURCE = Path.home() / 'Library/Android/sdk/skins/pixel_8'
ROOT = Path(__file__).resolve().parents[3]
OUTPUT = ROOT / '.build/graphene-mac/look/skins/blue_pixel_8'
BLUE = np.array([0x2C, 0x6A, 0xDB]) / 255


def linear(srgb):
    return np.where(srgb <= 0.04045, srgb / 12.92, ((srgb + 0.055) / 1.055) ** 2.4)


def encode(lin):
    lin = np.clip(lin, 0, 1)
    return np.where(lin <= 0.0031308, lin * 12.92, 1.055 * lin ** (1 / 2.4) - 0.055)


def tint(image):
    rgb, alpha = image[..., :3] / 255, image[..., 3:]
    weights = np.array([0.2126, 0.7152, 0.0722])
    lum = linear(rgb) @ weights
    # Lift the frame's dark anodised tones into a mid blue, keep its highlights.
    target = 0.06 + 0.94 * lum ** 0.8
    blue = linear(BLUE)
    scaled = blue[None, None] * (target / (blue @ weights))[..., None]
    # Past full blue, mix toward white so highlights stay bright instead of clipping.
    excess = np.clip((target - blue @ weights) / (1 - blue @ weights), 0, 1)[..., None]
    scaled = np.where(excess > 0, blue * (1 - excess) + excess, scaled)
    tinted = encode(scaled)
    keep = np.clip((lum - 0.004) / 0.02, 0, 1)[..., None]
    out = rgb * (1 - keep) + tinted * keep
    return np.concatenate([np.round(out * 255), alpha], axis=2).astype(np.uint8)


def main():
    layout = (SOURCE / 'layout').read_text()
    if 'width 1080' not in layout or 'height 2400' not in layout:
        raise SystemExit(f'{SOURCE}/layout no longer has a 1080x2400 display; refusing')
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as scratch:
        decoded = Path(scratch) / 'back.png'
        subprocess.run(['sips', '-s', 'format', 'png', str(SOURCE / 'back.webp'),
                        '--out', str(decoded)], check=True, capture_output=True)
        png.write(OUTPUT / 'back.png', tint(png.read(decoded)))
    shutil.copyfile(SOURCE / 'mask.webp', OUTPUT / 'mask.webp')
    (OUTPUT / 'layout').write_text(layout.replace('back.webp', 'back.png'))
    print(OUTPUT)


if __name__ == '__main__':
    main()
