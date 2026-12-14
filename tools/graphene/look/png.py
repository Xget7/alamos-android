"""Minimal 8-bit PNG reader and writer on numpy, so the look tools need no imaging library.

Reads non-interlaced greyscale, RGB and RGBA images at bit depth 8 (what macOS sips writes).
Writes RGB or RGBA arrays of dtype uint8.
"""
import struct
import zlib

import numpy as np

SIGNATURE = b'\x89PNG\r\n\x1a\n'
CHANNELS = {0: 1, 2: 3, 4: 2, 6: 4}


def read(path):
    data = open(path, 'rb').read()
    if not data.startswith(SIGNATURE):
        raise ValueError(f'{path} is not a PNG')
    offset, idat, header = 8, [], None
    while offset < len(data):
        length, kind = struct.unpack('>I4s', data[offset:offset + 8])
        body = data[offset + 8:offset + 8 + length]
        offset += 12 + length
        if kind == b'IHDR':
            header = struct.unpack('>IIBBBBB', body)
        elif kind == b'IDAT':
            idat.append(body)
        elif kind == b'IEND':
            break
    width, height, depth, colour, _, _, interlace = header
    if depth != 8 or interlace or colour not in CHANNELS:
        raise ValueError(f'{path}: unsupported PNG (depth {depth}, colour {colour}, '
                         f'interlace {interlace})')
    bpp = CHANNELS[colour]
    raw = np.frombuffer(zlib.decompress(b''.join(idat)), np.uint8)
    rows = raw.reshape(height, 1 + width * bpp)
    out = np.zeros((height, width * bpp), np.int32)
    previous = np.zeros(width * bpp, np.int32)
    for y in range(height):
        kind, line = rows[y, 0], rows[y, 1:].astype(np.int32)
        if kind == 0:
            current = line
        elif kind == 2:
            current = (line + previous) & 255
        else:
            # Sub, Average and Paeth depend on the pixel to the left, so they run per pixel.
            current = np.zeros_like(line)
            for x in range(0, line.size, bpp):
                left = current[x - bpp:x] if x else np.zeros(bpp, np.int32)
                up = previous[x:x + bpp]
                if kind == 1:
                    value = line[x:x + bpp] + left
                elif kind == 3:
                    value = line[x:x + bpp] + (left + up) // 2
                elif kind == 4:
                    upleft = previous[x - bpp:x] if x else np.zeros(bpp, np.int32)
                    p = left + up - upleft
                    pa, pb, pc = abs(p - left), abs(p - up), abs(p - upleft)
                    value = line[x:x + bpp] + np.where(
                        (pa <= pb) & (pa <= pc), left, np.where(pb <= pc, up, upleft))
                else:
                    raise ValueError(f'{path}: bad filter {kind} on row {y}')
                current[x:x + bpp] = value & 255
        out[y] = current
        previous = current
    image = out.reshape(height, width, bpp).astype(np.uint8)
    if bpp == 1:
        image = np.repeat(image, 3, axis=2)
    elif bpp == 2:
        image = np.concatenate([np.repeat(image[..., :1], 3, axis=2), image[..., 1:]], axis=2)
    return image


def write(path, image):
    height, width, bpp = image.shape
    colour = {3: 2, 4: 6}[bpp]
    rows = np.concatenate([np.zeros((height, 1), np.uint8),
                           image.reshape(height, width * bpp)], axis=1)

    def chunk(kind, body):
        return (struct.pack('>I', len(body)) + kind + body
                + struct.pack('>I', zlib.crc32(kind + body) & 0xffffffff))

    with open(path, 'wb') as stream:
        stream.write(SIGNATURE)
        stream.write(chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, colour, 0, 0, 0)))
        stream.write(chunk(b'IDAT', zlib.compress(rows.tobytes(), 9)))
        stream.write(chunk(b'IEND', b''))
