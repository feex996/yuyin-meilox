#!/usr/bin/env python3
"""Generate original, deterministic vinyl surfaces; no borrowed photo/texture assets.

Pillow + NumPy are authoring-only dependencies, never app runtime dependencies.
Two 768px RGBA WebPs: rotationally symmetric grooves + stationary studio light.
"""
from pathlib import Path
import argparse
import hashlib
import json
import numpy as np
from PIL import Image

SIZE = 768
ROOT = Path(__file__).resolve().parents[1]
DEFAULT = ROOT / 'app/src/main/res/drawable-nodpi'

def smooth(a, b, value):
    t = np.clip((value - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)

def angular_lobe(angle, direction, width):
    delta = np.arctan2(np.sin(angle - direction), np.cos(angle - direction))
    return np.exp(-0.5 * (delta / width) ** 2)

def rgba(rgb, alpha):
    if np.ndim(rgb) == 1:
        rgb = np.broadcast_to(rgb, (*alpha.shape, 3))
    return Image.fromarray(np.dstack((np.clip(rgb, 0, 255), np.clip(alpha, 0, 1) * 255)).round().astype('uint8'), 'RGBA')

def generate(output):
    output.mkdir(parents=True, exist_ok=True)
    axis = (np.arange(SIZE, dtype=np.float32) + 0.5 - SIZE / 2) / (SIZE / 2)
    x, y = np.meshgrid(axis, axis)
    radius = np.sqrt(x*x + y*y)
    angle = np.arctan2(y, x)
    aa = 1.8 / SIZE
    coverage = 1.0 - smooth(0.984 - aa, 0.984 + aa, radius)
    band = smooth(0.568, 0.592, radius) * (1 - smooth(0.947, 0.962, radius))
    # Narrow engraved hairlines, subtly variable pitch; no thick grey washer rings.
    phase = radius * 1180 + 1.8*np.sin(radius*71) + 0.5*np.sin(radius*173)
    fine = np.power(0.5 + 0.5*np.cos(phase), 7)
    fine2 = np.power(0.5 + 0.5*np.cos(phase + 0.48), 9)
    cut = (fine*4.0 - fine2*2.8) * band
    track_breaks = sum(0.55*np.exp(-((radius-c)/0.0035)**2) for c in (0.668, 0.757, 0.855, 0.913))
    base = 15.6 + 1.7*np.exp(-((radius-0.75)/0.24)**2) + cut - track_breaks
    # Smooth run-in land and a gently bevelled edge, not a chrome circle.
    base += 5.0*np.exp(-((radius-0.971)/0.006)**2)
    base -= 6.5*np.exp(-((radius-0.982)/0.003)**2)
    base -= 4.0*np.exp(-((radius-0.555)/0.006)**2)
    # Radial microtexture is rotationally invariant: no high-frequency shimmer.
    base += band * 0.22*np.sin(radius*2291)
    rgb = np.stack((base*0.965, base, base*1.045), axis=-1)
    rgba(rgb, coverage).save(output / 'player_vinyl_surface.webp', lossless=True, method=6)

    # Two broad softbox reflections with no polygon edges, fixed to the room.
    key = angular_lobe(angle, -2.30, 0.31)
    fill = angular_lobe(angle, 0.84, 0.24)
    ambient = angular_lobe(angle, -1.73, 0.92)
    radial = smooth(0.552, 0.61, radius) * (1 - smooth(0.957, 0.982, radius))
    groove_response = 0.66 + 0.34*np.power(0.5 + 0.5*np.cos(phase), 4)
    strength = (0.20*key + 0.09*fill + 0.023*ambient) * radial * groove_response
    rim = np.exp(-((radius-0.975)/0.0032)**2) * (0.20*key + 0.08*fill)
    strength = (strength + rim) * coverage
    tint = np.broadcast_to(np.array([199, 205, 211], dtype=np.float32), (*radius.shape, 3))
    rgba(tint, strength).save(output / 'player_vinyl_reflection.webp', lossless=True, method=6)
    result = {}
    for name in ('player_vinyl_surface.webp', 'player_vinyl_reflection.webp'):
        path = output / name
        result[name] = dict(size=SIZE, bytes=path.stat().st_size, sha256=hashlib.sha256(path.read_bytes()).hexdigest())
    print(json.dumps(result, indent=2))

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, default=DEFAULT)
    generate(parser.parse_args().output)
