"""Texturas de los monstruos nuevos (diseños originales, 64x64 con sombreado):

- Skins de jugador (formato moderno, con capa exterior) de los humanoides: Niños del Culto
  (3.º, 2.º y 1.º), Poseído fallido, bandido y luchador del foso.
- Texturas de las bestias con modelo propio (las cajas coinciden con MonstersClient.java).
- Ítems nuevos y las texturas del Caballero del Vacío (a partir del Caballero de la Mesa Redonda).

Uso: python3 tools/monsters.py [--force]   (requiere Pillow)
"""
import colorsys, os, random, sys
sys.path.insert(0, os.path.dirname(__file__))
import skins
from skins import hexc, OUT
from painter import (Canvas, mix, scale, rgb, part_faces, rows, HEAD, HAT, BODY, JACKET, R_ARM, R_SLEEVE,
                     L_ARM, L_SLEEVE, R_LEG, R_PANTS, L_LEG, L_PANTS, LIGHT)
from PIL import Image

MON = os.path.join(OUT, 'monster')
SIDES = ('front', 'right', 'left', 'back')


def save(c, name):
    full = os.path.join(MON, name + '.png')
    if os.path.exists(full) and not skins.FORCE:
        print('se conserva (ya existe):', name)
        return
    os.makedirs(MON, exist_ok=True)
    c.save(full)
    print('textura', name)


def limb(c, part, bands, top=None, bottom=None, **kw):
    """Brazo/pierna/torso por franjas: bands = [(fila_desde, fila_hasta, color), ...]."""
    f = part_faces(part)
    for name in SIDES:
        x, y, w, h = f[name]
        for y0, y1, col in bands:
            c.face((x, y + y0, w, y1 - y0), col, LIGHT[name], grad=0.12, **kw)
    first, last = bands[0][2], bands[-1][2]
    c.face(f['top'], top or first, LIGHT['top'], grad=0, **kw)
    c.face(f['bottom'], bottom or last, LIGHT['bottom'], grad=0, **kw)
    return f


def head_base(c, skin, hair=None, hair_rows=2):
    f = c.box(*HEAD, skin, grad=0.1, noise=0.06)
    if hair:
        c.face(f['top'], hair, LIGHT['top'], noise=0.2)
        for name in ('right', 'left', 'back'):
            x, y, w, h = f[name]
            c.face((x, y, w, h if name == 'back' else hair_rows + 2), hair, LIGHT[name], noise=0.2)
        x, y, w, h = f['front']
        c.face((x, y, w, hair_rows), hair, 1.0, noise=0.2)
    return f


def eyes(c, fx, fy, iris, white='#F2EEE8', row=4, gap=(1, 5)):
    for ex in gap:
        c.set(fx + ex, fy + row, white)
        c.set(fx + ex + 1, fy + row, iris)
    c.set(fx + gap[0], fy + row - 1, scale(c.get(fx + gap[0], fy + row - 1), 0.75))
    c.set(fx + gap[1] + 1, fy + row - 1, scale(c.get(fx + gap[1] + 1, fy + row - 1), 0.75))


# ------------------------------------------------------------------ Niños del Culto

RANK = {3: ('#B0001E', '#6A0010'), 2: ('#C8CCD8', '#7A7E8A'), 1: ('#E0B040', '#8A6418')}


def child(rank):
    c = Canvas(90 + rank)
    trim, trim_dark = RANK[rank]
    suit, plate = '#1E1B24', '#38353F'
    # Cabeza: máscara de porcelana bajo la capucha.
    f = head_base(c, '#CBB8A6', '#121016', 1)
    x, y, w, h = f['front']
    c.face((x, y + 1, w, 6), '#E9E6E1', 1.04, grad=0.25, noise=0.05)
    for k in range(w):                                           # sombra de la capucha
        c.set(x + k, y + 1, scale(c.get(x + k, y + 1), 0.72))
    for ex in (1, 5):                                            # rendijas de los ojos
        c.rect(x + ex, y + 3, 2, 1, '#5A000E')
        c.set(x + ex + (1 if ex == 1 else 0), y + 3, '#FF2038')
        c.set(x + ex + (1 if ex == 1 else 0), y + 4, '#C8A8A8')  # lágrima roja pintada
    c.set(x + 2, y + 4, '#A0001A'); c.set(x + 5, y + 4, '#A0001A')
    for k in {3: (3, 4), 2: (2, 5), 1: (1, 3, 4, 6)}[rank]:      # marcas de rango en la frente
        c.set(x + k, y + 2, trim)
    c.line(x + 2, y + 6, x + 5, y + 6, '#B4AEA8')                # rejilla
    c.set(x + 3, y + 5, '#D2CEC8'); c.set(x + 4, y + 5, '#D2CEC8')
    c.face((x, y + 7, w, 1), suit, 0.8)                          # cuello del traje
    # Capucha (capa exterior).
    hf = c.box(*HAT, '#141218', noise=0.18, grad=0.25)
    hx, hy, hw, hh = hf['front']
    c.clear(hx + 1, hy + 1, 6, 7)
    for name in ('right', 'left'):
        rx, ry, rw, rh = hf[name]
        c.clear(rx, ry + 6, rw, 2)
        c.streaks((rx, ry, rw, 6), '#262330', 0.4, (2, 4))
    bx, by, bw, bh = hf['back']
    c.streaks((bx, by, bw, bh), '#262330', 0.45, (2, 5))
    c.line(hx, hy, hx + 7, hy, trim_dark)                        # ribete
    # Torso.
    t = limb(c, BODY, [(0, 9, suit), (9, 11, '#24212A'), (11, 12, suit)])
    x, y, w, h = t['front']
    c.face((x + 1, y + 1, 6, 4), plate, 1.08, grad=0.3)          # peto
    c.line(x + 1, y + 1, x + 6, y + 1, mix(plate, '#FFFFFF', 0.25))
    c.line(x + 3, y + 5, x + 3, y + 8, '#0E0C12'); c.line(x + 4, y + 5, x + 4, y + 8, '#26232E')   # cierre
    c.line(x, y + 9, x + 7, y + 9, trim_dark)                    # cinturón
    c.rect(x + 3, y + 9, 2, 2, trim); c.set(x + 3, y + 10, trim_dark)
    for k in range(4 - rank):                                    # galones de rango
        c.line(x + 1, y + 2 + k, x + 2, y + 2 + k, trim)
    bx, by, bw, bh = t['back']
    c.face((bx + 1, by + 1, 6, 5), plate, 0.95, grad=0.3)
    # Brazos.
    for part, sleeve in ((R_ARM, R_SLEEVE), (L_ARM, L_SLEEVE)):
        a = limb(c, part, [(0, 6, suit), (6, 9, plate), (9, 12, '#0F0E13')])
        for name in SIDES:
            ax, ay, aw, ah = a[name]
            c.line(ax, ay + 7, ax + aw - 1, ay + 7, trim)        # brazal
        if rank <= 2:                                            # hombrera
            s = part_faces(sleeve)
            c.face(s['top'], plate, LIGHT['top'] * 1.1)
            for name in SIDES:
                sx, sy, sw, sh = s[name]
                c.face((sx, sy, sw, 3), plate, LIGHT[name], grad=0.4)
                c.line(sx, sy + 2, sx + sw - 1, sy + 2, trim)
    # Piernas.
    for part in (R_LEG, L_LEG):
        g = limb(c, part, [(0, 5, '#141218'), (5, 7, plate), (7, 9, '#141218'), (9, 12, '#0C0B0F')])
        for name in SIDES:
            gx, gy, gw, gh = g[name]
            c.line(gx, gy + 9, gx + gw - 1, gy + 9, trim_dark)
    # Capa corta sobre los hombros (forro del color del rango).
    if rank > 1:
        j = part_faces(JACKET)
        jx, jy, jw, jh = j['back']
        c.face((jx, jy, jw, 5), '#25222C', 0.95, grad=0.4)
        for k in range(jw):
            c.set(jx + k, jy + 5 - (k % 2), '#25222C')
        c.line(jx, jy, jx + jw - 1, jy, trim_dark)
        for name in ('right', 'left'):
            sx, sy, sw, sh = j[name]
            c.face((sx, sy, sw, 3), '#25222C', LIGHT[name], grad=0.4)
    # Capa del Primero.
    if rank == 1:
        j = part_faces(JACKET)
        for name in ('back',):
            jx, jy, jw, jh = j[name]
            c.face((jx, jy, jw, jh), '#7A0A18', 0.95, grad=0.35)
            for k in (1, 3, 5, 6):                               # pliegues
                c.line(jx + k, jy + 2, jx + k, jy + jh - 1, '#4E0610')
            c.line(jx, jy, jx + jw - 1, jy, trim)
        for name in ('right', 'left'):
            jx, jy, jw, jh = j[name]
            c.face((jx + (2 if name == 'right' else 0), jy, 2, jh), '#6A0814', LIGHT[name], grad=0.35)
        jx, jy, jw, jh = j['front']
        c.line(jx, jy, jx + jw - 1, jy, trim)                    # cuello dorado
        c.set(jx, jy + 1, trim); c.set(jx + jw - 1, jy + 1, trim)
    save(c, f'cult_child_{rank}')


# ------------------------------------------------------------------ Poseído fallido

def possessed():
    c = Canvas(95)
    skin, robe = '#A9A1AE', '#4E4236'
    f = head_base(c, skin)
    x, y, w, h = f['front']
    c.face((x, y + 5, w, 3), '#968D9C', 1.0, noise=0.1)         # mejillas hundidas
    for ex in (1, 5):
        c.rect(x + ex, y + 3, 2, 2, '#1A0E22')                   # cuencas
        c.glow(x + ex + (1 if ex == 1 else 0), y + 4, '#E8B0FF', '#9A40E0', f['front'])
    c.line(x + 2, y + 6, x + 5, y + 6, '#2A1424')                # boca cosida
    c.set(x + 3, y + 7, '#2A1424'); c.set(x + 4, y + 5, '#2A1424')
    for name in ('front', 'right', 'left'):
        c.crack(f[name][0] + 1, f[name][1], 5, '#C060FF', f[name], '#6A20A0')
    # Pelo largo y enmarañado (capa exterior).
    hf = c.box(*HAT, '#1E1A22', noise=0.25)
    hx, hy, hw, hh = hf['front']
    c.clear(hx + 1, hy + 2, 6, 6)
    for k in (1, 6):
        c.clear(hx + k, hy + 4 + (k % 3), 1, 4 - (k % 3))
    for name in ('right', 'left', 'back'):
        rx, ry, rw, rh = hf[name]
        c.streaks(hf[name], '#3A3242', 0.6, (2, 6))
        for k in range(rw):
            if c.rnd.random() < 0.4:
                c.clear(rx + k, ry + rh - c.rnd.randint(1, 3), 1, 3)
    # Túnica rasgada con piel a la vista.
    t = limb(c, BODY, [(0, 12, robe)])
    for name in SIDES:
        x, y, w, h = t[name]
        c.streaks(t[name], '#2E241C', 0.5, (3, 6))
        for _ in range(2):                                       # desgarros
            tx, ty = c.rnd.randrange(x, x + w - 1), c.rnd.randrange(y + 2, y + h - 2)
            c.face((tx, ty, 2, 2), skin, 0.9, noise=0.05)
    x, y, w, h = t['front']
    c.glow(x + 3, y + 3, '#F0C8FF', '#A040FF', t['front'])     # cristal incrustado
    c.set(x + 4, y + 3, '#C070FF'); c.set(x + 3, y + 4, '#8A30E0'); c.set(x + 4, y + 4, '#B060FF')
    c.crack(x + 3, y + 5, 6, '#B050F0', t['front'], '#5A1880')
    c.line(x, y + 8, x + 7, y + 8, '#2A1E14')                   # cuerda
    # Brazos: piel con venas negras y harapos.
    for part, sleeve in ((R_ARM, R_SLEEVE), (L_ARM, L_SLEEVE)):
        a = limb(c, part, [(0, 4, robe), (4, 12, skin)])
        for name in SIDES:
            ax, ay, aw, ah = a[name]
            c.crack(ax + 1, ay + 4, 6, '#3A1048', a[name])
            c.outline_bottom(a[name], '#6E6474')
        s = part_faces(sleeve)
        for name in SIDES:
            sx, sy, sw, sh = s[name]
            for k in range(sw):
                n = c.rnd.randint(3, 6)
                c.face((sx + k, sy, 1, n), robe, LIGHT[name] * 0.95, grad=0.3)
    # Crecimiento de cristal en el hombro izquierdo.
    s = part_faces(L_SLEEVE)
    c.glow(s['top'][0] + 1, s['top'][1] + 1, '#E0A0FF', '#8A30E0')
    c.set(s['front'][0] + 1, s['front'][1], '#B060FF'); c.set(s['left'][0] + 2, s['left'][1], '#8A30E0')
    # Piernas.
    for part in (R_LEG, L_LEG):
        g = limb(c, part, [(0, 9, '#3A3029'), (9, 12, '#857C8A')])
        for name in SIDES:
            c.streaks(g[name], '#2A2018', 0.4, (2, 5))
    save(c, 'possessed')


# ------------------------------------------------------------------ Bandido

def bandit():
    c = Canvas(96)
    skin, hair = '#C8946C', '#3A2618'
    f = head_base(c, skin, hair, 2)
    x, y, w, h = f['front']
    c.set(x, y + 2, hair); c.set(x + 7, y + 2, hair); c.set(x + 2, y + 2, hair)
    eyes(c, x, y, '#4A2E18', row=3)
    c.line(x + 1, y + 2, x + 2, y + 2, '#2A1A10'); c.line(x + 5, y + 2, x + 6, y + 2, '#2A1A10')   # cejas
    c.face((x, y + 5, w, 3), '#A3201E', 1.0, grad=0.3, noise=0.12)   # pañuelo
    c.line(x, y + 5, x + 7, y + 5, '#C8302A')
    for k in (1, 4, 6):
        c.set(x + k, y + 6, '#7A1412')
    for name in ('right', 'left', 'back'):
        rx, ry, rw, rh = f[name]
        c.face((rx, ry + 5, rw, 2), '#A3201E', LIGHT[name], grad=0.2)
    # Capa exterior: el nudo del pañuelo y pelo revuelto.
    hf = part_faces(HAT)
    bx, by, bw, bh = hf['back']
    c.face((bx + 3, by + 5, 2, 3), '#B02822', 0.9)
    c.set(bx + 2, by + 7, '#8A1A18'); c.set(bx + 5, by + 7, '#8A1A18')
    tx, ty, tw, th = hf['top']
    for k in range(10):
        c.set(tx + c.rnd.randrange(tw), ty + c.rnd.randrange(th), scale(hair, 1.25))
    # Torso: camisa clara, chaleco de cuero, correa en diagonal.
    t = limb(c, BODY, [(0, 9, '#CDBB97'), (9, 11, '#3A2414'), (11, 12, '#CDBB97')])
    for name in ('front', 'back', 'right', 'left'):
        x, y, w, h = t[name]
        if name == 'front':
            c.face((x, y, 3, 9), '#6E4A2A', 1.0, grad=0.15); c.face((x + 5, y, 3, 9), '#6E4A2A', 1.0, grad=0.15)
            c.line(x + 2, y, x + 2, y + 8, '#4A2E18'); c.line(x + 5, y, x + 5, y + 8, '#4A2E18')
            for yy in range(y + 1, y + 9, 2):
                c.set(x + 1, yy, '#9A7448'); c.set(x + 6, yy, '#9A7448')   # costuras
            c.rect(x + 5, y + 9, 2, 2, '#C9A030'); c.set(x + 6, y + 10, '#7A5A18')   # hebilla
            c.line(x, y + 1, x + 7, y + 8, '#3A2414')            # correa
        elif name == 'back':
            c.face((x, y, w, 9), '#6E4A2A', 0.85, grad=0.15)
            c.line(x + 7, y + 1, x, y + 8, '#3A2414')
        else:
            c.face((x, y, w, 9), '#6E4A2A', 0.9, grad=0.15)
    j = part_faces(JACKET)                                        # bolsa al costado
    jx, jy, jw, jh = j['right']
    c.face((jx + 1, jy + 8, 3, 3), '#5A3A20', 0.95)
    c.set(jx + 2, jy + 8, '#C9A030')
    # Brazos: mangas arremangadas y guantes.
    for part in (R_ARM, L_ARM):
        a = limb(c, part, [(0, 5, '#CDBB97'), (5, 6, '#B8A47E'), (6, 10, skin), (10, 12, '#4A3020')])
        for name in SIDES:
            ax, ay, aw, ah = a[name]
            c.line(ax, ay + 5, ax + aw - 1, ay + 5, '#A89470')
    # Piernas: pantalón remendado y botas.
    for i, part in enumerate((R_LEG, L_LEG)):
        g = limb(c, part, [(0, 8, '#3C3C46'), (8, 12, '#2E1C10')])
        gx, gy, gw, gh = g['front']
        if i == 0:
            c.face((gx + 1, gy + 3, 2, 2), '#5A4A3A', 1.0)
            c.set(gx + 1, gy + 3, '#8A7A60')
        for name in SIDES:
            bx, by, bw, bh = g[name]
            c.line(bx, by + 8, bx + bw - 1, by + 8, '#5A3A20')
    save(c, 'bandit')


# ------------------------------------------------------------------ Luchador del foso

def fighter():
    c = Canvas(97)
    skin, shadow, tattoo = '#AE7C58', '#8A5C3E', '#2E5A9A'
    f = head_base(c, skin)
    for name in ('top', 'right', 'left', 'back'):
        c.speckle(f[name], [scale(skin, 0.7)], 10)                # cabeza rapada
    tx, ty, tw, th = f['top']
    c.line(tx + 2, ty + 1, tx + 5, ty + 6, tattoo); c.line(tx + 5, ty + 1, tx + 2, ty + 6, tattoo)
    x, y, w, h = f['front']
    c.line(x + 1, y + 2, x + 2, y + 1, tattoo); c.set(x + 3, y + 1, tattoo)
    eyes(c, x, y, '#2A1A10', row=4)
    c.line(x + 1, y + 3, x + 2, y + 3, '#3A2418'); c.line(x + 5, y + 3, x + 6, y + 3, '#3A2418')
    c.line(x + 6, y + 2, x + 6, y + 6, '#C89070')                # cicatriz
    c.set(x + 3, y + 5, shadow); c.set(x + 4, y + 5, shadow)     # nariz
    c.face((x + 1, y + 6, 6, 2), '#5A4030', 1.0, noise=0.3)     # barba de días
    c.line(x + 3, y + 6, x + 4, y + 6, '#6A2A20')
    # Torso desnudo con músculos.
    t = limb(c, BODY, [(0, 9, skin), (9, 12, '#8E1C1A')])
    x, y, w, h = t['front']
    c.line(x + 1, y + 3, x + 3, y + 3, shadow); c.line(x + 4, y + 3, x + 6, y + 3, shadow)   # pectorales
    c.line(x + 3, y + 4, x + 3, y + 8, shadow); c.line(x + 4, y + 4, x + 4, y + 8, scale(skin, 1.08))
    for yy in (5, 7):
        c.line(x + 2, y + yy, x + 5, y + yy, shadow)               # abdominales
    c.line(x + 1, y + 1, x + 2, y + 2, scale(skin, 1.15))
    c.line(x + 5, y + 6, x + 6, y + 1, '#C89070')                # cicatriz del pecho
    c.line(x, y + 9, x + 7, y + 9, '#B83030')
    bx, by, bw, bh = t['back']
    c.line(bx + 1, by + 1, bx + 3, by + 3, tattoo); c.line(bx + 6, by + 1, bx + 4, by + 3, tattoo)
    c.line(bx + 3, by + 4, bx + 4, by + 4, tattoo); c.set(bx + 3, by + 6, tattoo); c.set(bx + 4, by + 6, tattoo)
    j = part_faces(JACKET)                                        # cabos de la faja
    jx, jy, jw, jh = j['left']
    c.face((jx + 1, jy + 9, 2, 3), '#A02420', 0.9, grad=0.3)
    jx, jy, jw, jh = j['front']
    c.face((jx + 5, jy + 10, 2, 2), '#A02420', 1.0)
    # Brazos fuertes con vendas.
    for i, (part, sleeve) in enumerate(((R_ARM, R_SLEEVE), (L_ARM, L_SLEEVE))):
        a = limb(c, part, [(0, 8, skin), (8, 12, '#E6DFD0')])
        for name in SIDES:
            ax, ay, aw, ah = a[name]
            c.line(ax, ay + 3, ax + aw - 1, ay + 3, shadow)
            for yy in (9, 11):
                c.line(ax, ay + yy, ax + aw - 1, ay + yy, '#C2B8A4')
            c.speckle((ax, ay + 8, aw, 4), ['#9A6A5A'], 1)
        if i == 0:
            fx, fy, fw, fh = a['right']
            c.line(fx, fy + 1, fx + 3, fy + 4, tattoo); c.line(fx + 1, fy + 4, fx + 3, fy + 2, tattoo)
    # Pantalón ancho y vendas en los pies.
    for part in (R_LEG, L_LEG):
        g = limb(c, part, [(0, 9, '#332620'), (9, 11, '#E0D8C8'), (11, 12, skin)])
        for name in SIDES:
            c.streaks(rows(g[name], 0, 9), '#241A16', 0.4, (3, 6))
    save(c, 'pit_fighter')


# ------------------------------------------------------------------ bestias (modelos propios)

def quadruped(name, seed, fur, back, belly, eye, eye2, horn, crystal, patches, tail_tip, stitched=False, cracks=None):
    c = Canvas(seed)
    f = c.box(0, 0, 8, 7, 14, fur, top=back, bottom=belly, noise=0.18)     # cuerpo
    for side in ('right', 'left'):
        x, y, w, h = f[side]
        c.streaks(f[side], back, 0.55, (2, 4))
        c.face((x, y + h - 2, w, 2), belly, 0.85, grad=0.1)            # vientre
        if not stitched:
            for k in range(3, w - 3, 2):                                # costillas
                c.line(x + k, y + 2, x + k, y + 4, scale(fur, 0.62))
    x, y, w, h = f['top']
    for yy in range(y, y + h):                                         # espinazo
        c.set(x + 3, yy, scale(back, 0.75)); c.set(x + 4, yy, scale(back, 0.85))
    if stitched:
        for side in ('right', 'left', 'top'):
            x, y, w, h = f[side]
            for _ in range(3):
                px, py = c.rnd.randrange(x, x + w - 4), c.rnd.randrange(y, y + h - 3)
                col = c.rnd.choice(patches)
                c.face((px, py, 4, 3), col, 1.0, noise=0.25)
                c.streaks((px, py, 4, 3), scale(col, 0.7), 0.6, (1, 2))
            c.seam(f[side], c.rnd.randrange(x + 2, x + w - 2))
    if cracks:
        for side in ('right', 'left', 'top'):
            x, y, w, h = f[side]
            for _ in range(2):
                c.crack(c.rnd.randrange(x, x + w), y, h + 2, cracks, f[side], scale(cracks, 0.5))
    # Cabeza.
    hd = c.box(0, 22, 6, 6, 6, fur, top=back, noise=0.15)
    x, y, w, h = hd['front']
    c.face((x, y, w, 2), back, 0.9)                                    # ceño
    c.set(x, y + 2, scale(back, 0.7)); c.set(x + 5, y + 2, scale(back, 0.7))
    c.glow(x + 1, y + 3, eye, scale(eye, 0.55), hd['front'])
    c.glow(x + 4, y + 3, eye2, scale(eye2, 0.55), hd['front'])
    c.set(x + 1, y + 2, scale(back, 0.55)); c.set(x + 4, y + 2, scale(back, 0.55))
    c.face((x + 1, y + 5, 4, 1), scale(fur, 0.6), 1.0)
    for side in ('right', 'left', 'top', 'back'):
        c.streaks(hd[side], back, 0.5, (1, 3))
    s = c.box(24, 22, 3, 2, 3, belly, noise=0.1)                       # hocico
    sx, sy, sw, sh = s['front']
    c.set(sx + 1, sy, '#141010'); c.set(sx, sy + 1, scale(belly, 0.7)); c.set(sx + 2, sy + 1, scale(belly, 0.7))
    tx, ty, tw, th = s['top']
    c.set(tx + 1, ty + th - 1, '#141010')
    j = c.box(44, 22, 3, 1, 3, '#2C0C12', noise=0.1)                   # mandíbula
    jx, jy, jw, jh = j['front']
    c.set(jx, jy, '#F4EEE0'); c.set(jx + 2, jy, '#F4EEE0'); c.set(jx + 1, jy, '#6A1018')
    for side in ('right', 'left'):
        c.set(j[side][0] + 1, j[side][1], '#E8E0D0')
    for u in (36, 40):                                                 # cuernos
        hr = c.box(u, 22, 1, 3, 1, horn, noise=0.08)
        for side in SIDES:
            hx, hy, hw, hh = hr[side]
            c.set(hx, hy + 1, scale(horn, 0.72))
    for u in (36, 42):                                                 # orejas
        e = c.box(u, 26, 2, 2, 1, back, noise=0.1)
        ex, ey, ew, eh = e['front']
        c.set(ex + (1 if u == 36 else 0), ey + 1, mix(back, '#C05060', 0.4))
    # Patas con garras.
    l = c.box(0, 36, 3, 8, 3, patches[0] if stitched else fur, top=fur, noise=0.15)
    for side in SIDES:
        x, y, w, h = l[side]
        c.streaks((x, y, w, h - 2), back, 0.5, (2, 3))
        if stitched and len(patches) > 1:
            c.face((x, y + 2, w, 2), patches[1], LIGHT[side], noise=0.2)
            c.line(x, y + 4, x + w - 1, y + 4, '#1A0E1A')
        c.face((x, y + h - 2, w, 2), scale(fur, 0.55), LIGHT[side], grad=0)
        if side == 'front':
            for k in range(w):
                c.set(x + k, y + h - 1, '#D8D0C0' if k % 2 == 0 else '#3A3030')
    bx, by, bw, bh = l['bottom']
    c.rect(bx, by, bw, bh, '#2A2224')
    # Cola con punta.
    tl = c.box(12, 36, 2, 2, 8, fur, top=back, noise=0.15)
    for side in ('top', 'bottom'):
        x, y, w, h = tl[side]
        c.face((x, y + h - 3, w, 3), tail_tip, LIGHT[side], grad=0)
    for side in ('right', 'left'):
        x, y, w, h = tl[side]
        c.face((x, y, 3, h), tail_tip, LIGHT[side], grad=0)
        c.streaks(tl[side], back, 0.5, (1, 2), vertical=False)
    # Cristales del lomo: facetas claras y oscuras.
    cr = c.box(32, 36, 2, 4, 2, crystal, noise=0.1, grad=0.5)
    for side in SIDES:
        x, y, w, h = cr[side]
        c.line(x, y, x, y + h - 1, mix(crystal, '#FFFFFF', 0.55))
        c.set(x + 1, y + h - 1, scale(crystal, 0.55))
    c.face(cr['top'], mix(crystal, '#FFFFFF', 0.5), 1.0)
    save(c, name)


def bat():
    c = Canvas(201)
    fur, membrane = '#3C0C14', '#6E1426'
    b = c.box(0, 0, 4, 4, 6, fur, top='#2A060C', noise=0.2)
    for side in ('right', 'left', 'top'):
        c.streaks(b[side], '#5A1420', 0.5, (1, 3))
    h = c.box(0, 10, 4, 4, 3, fur, noise=0.15)
    fx, fy, fw, fh = h['front']
    c.glow(fx, fy + 1, '#FF3040', '#801018', h['front']); c.glow(fx + 3, fy + 1, '#FF3040', '#801018', h['front'])
    c.set(fx + 1, fy + 2, '#1A0408'); c.set(fx + 2, fy + 2, '#1A0408')   # hocico
    c.set(fx + 1, fy + 3, '#F4EEE0'); c.set(fx + 2, fy + 3, '#F4EEE0')   # colmillos
    for u in (14, 18):
        e = c.box(u, 10, 1, 2, 1, '#5A1420', noise=0.1)
        c.set(e['front'][0], e['front'][1] + 1, '#A03040')
    for v in (18, 26):
        w = c.box(0, v, 10, 1, 6, membrane, noise=0.12)
        for side in ('top', 'bottom'):
            x, y, ww, hh = w[side]
            c.face(w[side], membrane, LIGHT[side], grad=-0.35, noise=0.12, edge=0)
            for k in (0, 3, 6, 9):                                     # huesos de los dedos
                for yy in range(y, y + hh):
                    c.set(x + k, yy, '#2A060C')
            for k in (1, 4, 7):
                c.set(x + k, y + hh - 1, scale(membrane, 0.6))
            for k in range(ww):                                        # borde festoneado
                if k % 3 != 0:
                    c.set(x + k, y + hh - 1, scale(membrane, 0.5))
            c.line(x, y, x + ww - 1, y, '#2A060C')
            for _ in range(3):
                c.set(x + c.rnd.randrange(ww), y + c.rnd.randrange(1, hh), mix(membrane, '#C03040', 0.4))
    save(c, 'blood_bat')


def slime_golem():
    c = Canvas(202)
    gel = '#56C84A'
    f = c.box(0, 0, 12, 12, 10, gel, alpha=165, noise=0.14, grad=0.35)
    for side, r in f.items():
        x, y, w, h = r
        for _ in range(3 if w > 8 else 1):                             # burbujas
            bx, by = c.rnd.randrange(x + 1, x + w - 2), c.rnd.randrange(y + 1, y + h - 2)
            c.set(bx, by, '#C8FFB8', 200); c.set(bx + 1, by + 1, '#3A8A30', 175)
        c.speckle(r, ['#7EE86E', '#3A9A2E'], 6, a=170)
    x, y, w, h = f['front']
    c.rect(x + 1, y + 1, 3, 1, '#E0FFD8', 210); c.set(x + 1, y + 2, '#E0FFD8', 210)   # reflejo
    c.face((x + 3, y + 4, 6, 6), '#2E8A28', 1.0, alpha=150, noise=0.1, edge=0)        # sombra del núcleo
    core = c.box(0, 38, 4, 4, 4, '#E4FF5A', noise=0.08, grad=0.3)                    # núcleo brillante
    for side in SIDES:
        x, y, w, h = core[side]
        c.set(x + 1, y + 1, '#FFFFE0'); c.set(x + 2, y + 2, '#B8D020')
    hd = c.box(0, 22, 8, 6, 8, gel, alpha=175, noise=0.12, grad=0.3)
    x, y, w, h = hd['front']
    for ex in (1, 5):
        c.rect(x + ex, y + 2, 2, 2, '#0C300C', 255)
        c.set(x + ex, y + 2, '#5A9A4A', 255)
    c.line(x + 2, y + 4, x + 5, y + 4, '#145014', 235)
    c.set(x + 2, y + 5, '#145014', 220); c.set(x + 5, y + 5, '#145014', 220)
    for u, hh in ((32, 12), (48, 8)):
        b = c.box(u, 22, 4, hh, 4, gel, alpha=165, noise=0.14, grad=0.4)
        for side in SIDES:
            c.speckle(b[side], ['#7EE86E', '#3A9A2E'], 2, a=170)
            bx, by, bw, bh = b[side]
            for k in range(bw):                                        # goteo
                if c.rnd.random() < 0.5:
                    c.set(bx + k, by + bh - 1, '#2E8A28', 200)
    save(c, 'slime_golem')


def shadow_beast():
    c = Canvas(203)
    dark, sheen, bone = '#131117', '#2C2440', '#3E3650'
    f = c.box(0, 0, 8, 12, 5, dark, top=sheen, noise=0.22, grad=0.3)
    for side in ('right', 'left', 'back', 'front'):
        c.streaks(f[side], sheen, 0.45, (2, 4))
    x, y, w, h = f['back']
    for yy in range(y, y + h, 2):                                      # vértebras
        c.rect(x + 3, yy, 2, 1, bone); c.set(x + 3, yy, mix(bone, '#FFFFFF', 0.2))
    x, y, w, h = f['front']
    for yy in (2, 4, 6):                                               # costillas
        c.line(x + 1, y + yy, x + 2, y + yy + 1, bone); c.line(x + 6, y + yy, x + 5, y + yy + 1, bone)
    hd = c.box(0, 17, 7, 6, 7, dark, top=sheen, noise=0.2)
    x, y, w, h = hd['front']
    c.face((x, y, w, 2), '#0A090D', 1.0)                               # ceño
    for ex in (0, 5):
        c.rect(x + ex, y + 2, 2, 1, '#FF1428')
        c.glow(x + ex + (1 if ex == 0 else 0), y + 2, '#FFB0B0', '#C00818', hd['front'])
    c.set(x + 3, y + 4, '#06050A')
    for side in ('right', 'left', 'top', 'back'):
        c.streaks(hd[side], sheen, 0.4, (1, 3))
    j = c.box(28, 17, 6, 2, 6, '#1A1620', noise=0.12)
    x, y, w, h = j['front']
    for k in range(w):
        c.set(x + k, y, '#ECE8F4' if k % 2 == 0 else '#3A0A10')       # dientes
    for side in ('right', 'left'):
        jx, jy, jw, jh = j[side]
        for k in range(0, jw, 2):
            c.set(jx + k, jy, '#D8D4E0')
    for u in (52, 56):                                                 # cuernos
        hr = c.box(u, 17, 1, 3, 1, bone, noise=0.1)
        for side in SIDES:
            c.set(hr[side][0], hr[side][1], mix(bone, '#FFFFFF', 0.3))
    a = c.box(0, 30, 3, 18, 3, dark, top=sheen, noise=0.2, grad=0.3)
    for side in SIDES:
        x, y, w, h = a[side]
        c.streaks((x, y, w, h - 3), sheen, 0.5, (2, 4))
        c.line(x, y + 5, x + w - 1, y + 5, bone)                       # codo
        c.face((x, y + h - 3, w, 3), '#0A090D', LIGHT[side], grad=0)
        for k in range(w):
            c.set(x + k, y + h - 1, '#D8D4E0' if k != 1 else '#6A6478')   # garras
    l = c.box(12, 30, 3, 10, 3, dark, top=sheen, noise=0.2)
    for side in SIDES:
        x, y, w, h = l[side]
        c.streaks((x, y, w, h - 2), sheen, 0.4, (2, 3))
        c.set(x, y + h - 1, '#B8B4C4'); c.set(x + 2, y + h - 1, '#B8B4C4')
    save(c, 'shadow_beast')


def mana_wraith():
    c = Canvas(204)
    pale, robe, glow = '#DCCEFF', '#3C1A6E', '#C070FF'
    hd = c.box(0, 0, 8, 8, 8, pale, alpha=215, noise=0.1, grad=0.25)
    x, y, w, h = hd['front']
    c.face((x, y + 6, w, 2), '#B8A6F0', 1.0, alpha=215)               # mandíbula
    for ex in (1, 5):
        c.rect(x + ex, y + 3, 2, 2, '#1A0A30')
        c.glow(x + ex + (1 if ex == 1 else 0), y + 4, '#FFFFFF', glow, hd['front'])
    c.set(x + 3, y + 5, '#2A1448'); c.set(x + 4, y + 5, '#2A1448')    # nariz
    for k in range(1, 7):
        c.set(x + k, y + 7, '#2A1448' if k % 2 else '#EEE6FF')         # dientes
    c.crack(x + 2, y, 4, '#8A50D8', hd['front'])
    hood = c.box(32, 0, 8, 8, 8, robe, alpha=240, noise=0.2, grad=0.35)
    x, y, w, h = hood['front']
    c.clear(x + 1, y + 1, 6, 7)
    c.line(x, y, x + 7, y, mix(robe, glow, 0.5))
    for side in ('right', 'left', 'back'):
        hx, hy, hw, hh = hood[side]
        c.streaks(hood[side], '#5A2AA0', 0.5, (2, 4))
        for k in range(hw):                                            # borde deshilachado
            if c.rnd.random() < 0.5:
                c.clear(hx + k, hy + hh - 1, 1, 1)
    b = c.box(0, 16, 8, 10, 5, '#5A2AA0', alpha=170, noise=0.18, grad=0.3, alpha_grad=0.25)
    x, y, w, h = b['front']
    for dx, dy in ((3, 1), (4, 1), (2, 3), (5, 3), (3, 5), (4, 5), (3, 7), (4, 7), (1, 5), (6, 5)):
        c.glow(x + dx, y + dy, '#F0D8FF', glow, b['front'])           # runas
    for (u, v, w_, h_, d_, a) in ((26, 16, 6, 7, 4, 140), (46, 16, 3, 6, 2, 90)):
        t = c.box(u, v, w_, h_, d_, '#7A4AD0', alpha=a, noise=0.2, alpha_grad=0.5)
        for side in SIDES:
            c.speckle(t[side], ['#C090FF', '#E0C8FF'], 2, a=a)
    a = c.box(0, 31, 3, 11, 3, '#6A3ABE', alpha=160, noise=0.18, grad=0.3)
    for side in SIDES:
        x, y, w, h = a[side]
        c.face((x, y + h - 3, w, 3), pale, LIGHT[side], alpha=225, grad=0)   # manos huesudas
        c.set(x + 1, y + h - 1, '#2A1448', 230)
        c.streaks((x, y, w, h - 3), '#9A70E0', 0.4, (2, 4))
    save(c, 'mana_wraith')


# ------------------------------------------------------------------ ítems

def item(name, draw):
    skins.item(name, draw)


def insignia(p):
    for y in range(2, 14):
        for x in range(3, 13):
            if abs(x - 7.5) + abs(y - 7.5) <= 6.5:
                edge = abs(x - 7.5) + abs(y - 7.5) > 5.0
                p[x, y] = hexc('#D4AF37') if edge else hexc('#1C1A22')
    for y in range(5, 11):
        p[7, y] = hexc('#B0001E'); p[8, y] = hexc('#B0001E')
    p[6, 7] = hexc('#B0001E'); p[9, 7] = hexc('#B0001E')


def fang(p):
    for y in range(2, 15):
        w = max(0, (14 - y) // 3)
        for x in range(8 - w, 9 + w):
            if 0 <= x < 16:
                p[x, y] = hexc('#F0E8D8') if x != 8 + w else hexc('#C8BCA8')
    for x in range(5, 12):
        p[x, 2] = hexc('#8A1A1A'); p[x, 3] = hexc('#6A1010')


def chimera_shard(p):
    for y in range(1, 15):
        w = 3 - abs(y - 8) // 3
        for x in range(8 - w, 8 + w):
            p[x, y] = hexc('#B070FF') if x < 8 else hexc('#7A3BD0')
    for y in range(3, 12):
        p[7, y] = hexc('#F0D8FF')
    p[5, 12] = hexc('#8A3BFF'); p[10, 4] = hexc('#8A3BFF')


def shadow_essence(p):
    rnd = random.Random(5)
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 8.5) ** 2) ** 0.5
            if d < 5.5 + rnd.random():
                p[x, y] = hexc('#141218') if d > 2.5 else hexc('#3A2A52')
    p[6, 8] = hexc('#FF1020'); p[9, 8] = hexc('#FF1020')
    for (x, y) in ((7, 1), (8, 2), (6, 2), (9, 1)):
        p[x, y] = hexc('#2A2238', 180)


def mana_residue(p):
    for y in range(3, 14):
        for x in range(3, 13):
            d = ((x - 7.5) ** 2 + (y - 8.5) ** 2) ** 0.5
            if d < 5:
                p[x, y] = hexc('#8A3BFF', 200) if d > 2 else hexc('#E0C0FF', 230)
    for (x, y) in ((2, 4), (13, 6), (12, 13), (4, 13), (7, 1)):
        p[x, y] = hexc('#C090FF')


def chimera_core(p):
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if d < 6.5:
                p[x, y] = hexc('#3A1A4A') if d > 5.2 else hexc('#7A2BC0') if d > 3 else hexc('#E070FF') if d > 1.5 else hexc('#FFFFFF')
    for (x, y) in ((7, 0), (8, 0), (0, 7), (15, 8), (7, 15)):
        p[x, y] = hexc('#B070FF')


def void_sigil(p):
    for y in range(1, 15):
        for x in range(1, 15):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if 5.0 < d < 6.6:
                p[x, y] = hexc('#2A1040')
            elif d <= 5.0:
                p[x, y] = hexc('#0E0614')
    for k in range(-4, 5):
        p[7 + k // 2, 7 + k] = hexc('#8A3BFF') if 0 <= 7 + k < 16 else p[0, 0]
    for k in range(-3, 4):
        p[7 + k, 7] = hexc('#C060FF')
    p[7, 7] = hexc('#FFFFFF')


# ------------------------------------------------------------------ Caballero del Vacío

def recolor(src, dst, hue, sat=1.0, dark=1.0):
    """El Caballero del Vacío: la armadura del Caballero, teñida de violeta y negro."""
    full_src = os.path.join(OUT, 'diablos_cult', src)
    full_dst = os.path.join(OUT, 'diablos_cult', dst)
    if os.path.exists(full_dst) and not skins.FORCE:
        print('se conserva (ya existe):', dst)
        return
    im = Image.open(full_src).convert('RGBA')
    px = im.load()
    for x in range(im.width):
        for y in range(im.height):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            hh, ll, ss = colorsys.rgb_to_hls(r / 255, g / 255, b / 255)
            if ss > 0.15:
                hh = hue
            ll *= dark
            r2, g2, b2 = colorsys.hls_to_rgb(hh, min(1, ll), min(1, ss * sat))
            px[x, y] = (int(r2 * 255), int(g2 * 255), int(b2 * 255), a)
    im.save(full_dst)
    print('textura', dst)


if __name__ == '__main__':
    skins.FORCE = '--force' in sys.argv
    for r in (3, 2, 1):
        child(r)
    possessed(); bandit(); fighter()
    quadruped('blood_hound', 101, '#5C1219', '#2A0A0E', '#7C2E2C', '#FF3848', '#FF3848', '#E0D8C0', '#B0001E',
              ['#4A0C14'], '#B0001E')
    quadruped('cult_chimera', 102, '#6A5A70', '#463650', '#8C7C7A', '#C870FF', '#FF3040', '#E0D8C0', '#B070FF',
              ['#7A5A3A', '#4E6050', '#8A6A5A', '#5A4A78'], '#4E6050', stitched=True)
    quadruped('chimera_alpha', 103, '#2E2238', '#1A1224', '#4A3A54', '#F080FF', '#F080FF', '#E0B040', '#E070FF',
              ['#3A2A48', '#5A3A2A', '#2A3A3A'], '#7A2BC0', stitched=True, cracks='#D060FF')
    bat(); slime_golem(); shadow_beast(); mana_wraith()
    item('cult_insignia', insignia); item('blood_fang', fang); item('chimera_shard', chimera_shard)
    item('shadow_essence', shadow_essence); item('mana_residue', mana_residue)
    item('chimera_core', chimera_core); item('void_sigil', void_sigil)
    recolor('round_knight.png', 'void_knight.png', 0.76, 1.1, 0.75)
    recolor('round_knight_awakened.png', 'void_knight_awakened.png', 0.78, 1.3, 0.7)
