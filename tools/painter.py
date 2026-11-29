"""Pincel para texturas de entidades de 64x64 con sombreado.

Cada cara de una caja se pinta con luz según hacia dónde mira (arriba más clara, abajo más
oscura), un degradado vertical, ruido suave (no píxel a píxel) y un borde un poco más oscuro
para que las formas se lean de lejos. Encima van los detalles: vetas de pelo, costuras,
grietas que brillan, reflejos...
"""
import math
import random

from PIL import Image

LIGHT = {'top': 1.16, 'bottom': 0.66, 'front': 1.0, 'back': 0.84, 'right': 0.9, 'left': 0.9}


def rgb(c):
    if isinstance(c, str):
        c = c.lstrip('#')
        return (int(c[0:2], 16), int(c[2:4], 16), int(c[4:6], 16))
    return tuple(c[:3])


def mix(a, b, t):
    a, b = rgb(a), rgb(b)
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def scale(c, f):
    c = rgb(c)
    return tuple(max(0, min(255, int(round(v * f)))) for v in c)


class Noise:
    """Ruido de valor suave (interpolado) para manchas y variaciones naturales."""

    def __init__(self, seed, cell=3.0):
        self.rnd = random.Random(seed)
        self.cell = cell
        self.grid = {}

    def _g(self, i, j):
        k = (i, j)
        if k not in self.grid:
            self.grid[k] = self.rnd.random()
        return self.grid[k]

    def __call__(self, x, y):
        fx, fy = x / self.cell, y / self.cell
        i, j = math.floor(fx), math.floor(fy)
        tx, ty = fx - i, fy - j
        tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
        a = self._g(i, j) + (self._g(i + 1, j) - self._g(i, j)) * tx
        b = self._g(i, j + 1) + (self._g(i + 1, j + 1) - self._g(i, j + 1)) * tx
        return a + (b - a) * ty


class Canvas:
    def __init__(self, seed, size=64):
        self.im = Image.new('RGBA', (size, size), (0, 0, 0, 0))
        self.px = self.im.load()
        self.size = size
        self.rnd = random.Random(seed)
        self.noise = Noise(seed, 2.6)
        self.fine = Noise(seed + 7, 1.2)

    # ------------------------------------------------------------ básico

    def set(self, x, y, c, a=255):
        if 0 <= x < self.size and 0 <= y < self.size:
            r, g, b = rgb(c)
            self.px[x, y] = (r, g, b, a)

    def get(self, x, y):
        return self.px[x, y]

    def clear(self, x, y, w, h):
        for xx in range(x, x + w):
            for yy in range(y, y + h):
                self.px[xx, yy] = (0, 0, 0, 0)

    def tint(self, x, y, f):
        r, g, b, a = self.px[x, y]
        if a:
            self.px[x, y] = scale((r, g, b), f) + (a,)

    def rect(self, x, y, w, h, c, a=255):
        for xx in range(x, x + w):
            for yy in range(y, y + h):
                self.set(xx, yy, c, a)

    def line(self, x0, y0, x1, y1, c, a=255):
        n = max(abs(x1 - x0), abs(y1 - y0), 1)
        for i in range(n + 1):
            self.set(round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n), c, a)

    # ------------------------------------------------------------ caras sombreadas

    def face(self, rect, base, light=1.0, grad=0.2, noise=0.16, edge=0.14, alpha=255, alpha_grad=0, flip=False):
        """Rellena una cara con luz, degradado vertical, ruido suave y borde oscuro."""
        x0, y0, w, h = rect
        for x in range(x0, x0 + w):
            for y in range(y0, y0 + h):
                t = (y - y0) / max(1, h - 1)
                if flip:
                    t = 1 - t
                f = light * (1 + grad * (0.5 - t))
                f *= 1 + noise * (self.noise(x, y) - 0.5) * 2 + noise * 0.4 * (self.fine(x, y) - 0.5)
                if w > 2 and (x == x0 or x == x0 + w - 1):
                    f *= 1 - edge
                if h > 2 and y == y0 + h - 1:
                    f *= 1 - edge * 0.8
                a = int(alpha * (1 - alpha_grad * t))
                self.set(x, y, scale(base, f), a)

    @staticmethod
    def faces(u, v, w, h, d):
        return {'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d), 'right': (u, v + d, d, h),
                'front': (u + d, v + d, w, h), 'left': (u + d + w, v + d, d, h), 'back': (u + 2 * d + w, v + d, w, h)}

    def box(self, u, v, w, h, d, base, top=None, bottom=None, alpha=255, alpha_grad=0, **kw):
        f = self.faces(u, v, w, h, d)
        for name, r in f.items():
            col = top if name == 'top' and top else bottom if name == 'bottom' and bottom else base
            self.face(r, col, LIGHT[name], alpha=alpha, alpha_grad=0 if name in ('top', 'bottom') else alpha_grad, **kw)
        return f

    # ------------------------------------------------------------ detalles

    def streaks(self, rect, c, density=0.35, length=(2, 4), a=None, vertical=True):
        """Vetas de pelo o de tela."""
        x0, y0, w, h = rect
        for x in range(x0, x0 + w) if vertical else range(y0, y0 + h):
            if self.rnd.random() > density:
                continue
            start = self.rnd.randrange(0, (h if vertical else w))
            n = self.rnd.randint(*length)
            for k in range(n):
                xx, yy = (x, y0 + start + k) if vertical else (x0 + start + k, x)
                if x0 <= xx < x0 + w and y0 <= yy < y0 + h:
                    r, g, b, aa = self.px[xx, yy]
                    self.set(xx, yy, mix((r, g, b), c, 0.55), aa if a is None else a)

    def speckle(self, rect, colors, n, a=None):
        x0, y0, w, h = rect
        for _ in range(n):
            x, y = self.rnd.randrange(x0, x0 + w), self.rnd.randrange(y0, y0 + h)
            aa = self.px[x, y][3] if a is None else a
            self.set(x, y, self.rnd.choice(colors), aa)

    def glow(self, x, y, c, halo=None, rect=None):
        """Un punto brillante con un halo tenue alrededor (ojos, cristales, runas)."""
        self.set(x, y, c)
        halo = halo or scale(c, 0.6)
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            xx, yy = x + dx, y + dy
            if rect and not (rect[0] <= xx < rect[0] + rect[2] and rect[1] <= yy < rect[1] + rect[3]):
                continue
            r, g, b, a = self.px[xx, yy] if 0 <= xx < self.size and 0 <= yy < self.size else (0, 0, 0, 0)
            if a:
                self.set(xx, yy, mix((r, g, b), halo, 0.45), a)

    def crack(self, x, y, steps, c, rect, glow=None):
        """Una grieta que serpentea dentro de la cara."""
        x0, y0, w, h = rect
        for _ in range(steps):
            if x0 <= x < x0 + w and y0 <= y < y0 + h:
                if glow:
                    self.glow(x, y, c, glow, rect)
                else:
                    self.set(x, y, c, self.px[x, y][3] or 255)
            x += self.rnd.choice((-1, 0, 1))
            y += self.rnd.choice((0, 1, 1))

    def seam(self, rect, x, c='#1A0E1A', thread='#D8C8B0'):
        """Una costura vertical (quimeras)."""
        x0, y0, w, h = rect
        for y in range(y0, y0 + h):
            self.set(x, y, c, self.px[x, y][3] or 255)
            if (y - y0) % 2 == 0:
                for dx in (-1, 1):
                    if x0 <= x + dx < x0 + w:
                        self.set(x + dx, y, thread, self.px[x + dx, y][3] or 255)

    def outline_bottom(self, rect, c, rows=1):
        x0, y0, w, h = rect
        for y in range(y0 + h - rows, y0 + h):
            for x in range(x0, x0 + w):
                self.set(x, y, c, self.px[x, y][3] or 255)

    def save(self, path):
        self.im.save(path)


# ------------------------------------------------------------ jugador (formato moderno 64x64)

HEAD = (0, 0, 8, 8, 8)
HAT = (32, 0, 8, 8, 8)
BODY = (16, 16, 8, 12, 4)
JACKET = (16, 32, 8, 12, 4)
R_ARM = (40, 16, 4, 12, 4)
R_SLEEVE = (40, 32, 4, 12, 4)
L_ARM = (32, 48, 4, 12, 4)
L_SLEEVE = (48, 48, 4, 12, 4)
R_LEG = (0, 16, 4, 12, 4)
R_PANTS = (0, 32, 4, 12, 4)
L_LEG = (16, 48, 4, 12, 4)
L_PANTS = (0, 48, 4, 12, 4)


def part_faces(part):
    return Canvas.faces(*part)


def rows(rect, y_from, y_to):
    """Sub-rectángulo de una cara: filas [y_from, y_to)."""
    x, y, w, h = rect
    return (x, y + y_from, w, y_to - y_from)
