"""Texturas de los grimorios (16x16): un libro por escuela; los antiguos con cantos dorados y una
gema; el prohibido, negro con runas violeta y una cadena.

Uso: python3 tools/grimoires.py
"""
import os, sys
sys.path.insert(0, os.path.dirname(__file__))
from skins import item
from painter import rgb, scale, mix

SCHOOLS = {'shadow': '#3A1A6A', 'slime': '#2E8A3A', 'mana': '#1E6A9A'}
GLYPH = {'shadow': '#B070FF', 'slime': '#B8FF90', 'mana': '#8AF0FF'}


def book(cover, glyph, rare=False, forbidden=False):
    def draw(p):
        def put(x, y, c, a=255):
            r, g, b = rgb(c)
            p[x, y] = (r, g, b, a)
        # Libro algo inclinado: tapa de 3..12 x 2..13, lomo a la izquierda, hojas abajo y a la derecha.
        for y in range(2, 14):
            for x in range(3, 13):
                t = (y - 2) / 11
                c = scale(cover, 1.15 - 0.35 * t)
                if x == 3 or x == 4:
                    c = scale(cover, 0.6)                         # lomo
                if x == 12 or y == 2:
                    c = scale(cover, 1.3)                         # canto iluminado
                put(x, y, c)
        for x in range(5, 13):
            put(x, 14, '#E8DCC0' if x % 2 else '#CFC2A4')         # hojas
        for y in range(3, 14):
            put(13, y, '#E8DCC0' if y % 2 else '#CFC2A4')
        put(13, 14, '#B8AA8C')
        for x in range(3, 14):
            put(x, 15, scale(cover, 0.45))                        # sombra
        put(3, 14, scale(cover, 0.5)); put(4, 14, scale(cover, 0.5))
        # Glifo de la escuela en la tapa.
        g = glyph
        for (x, y) in ((8, 5), (7, 6), (9, 6), (6, 7), (10, 7), (7, 8), (9, 8), (8, 9), (8, 7)):
            put(x, y, g)
        put(8, 7, mix(g, '#FFFFFF', 0.6))
        put(8, 11, scale(g, 0.7)); put(7, 11, scale(g, 0.5)); put(9, 11, scale(g, 0.5))
        if rare or forbidden:
            gold = '#9A7AC8' if forbidden else '#E0B040'
            for (x, y) in ((5, 2), (12, 2), (5, 13), (12, 13), (6, 2), (12, 3), (6, 13), (12, 12)):
                put(x, y, gold)                                   # cantoneras
            put(3, 7, gold); put(3, 8, gold); put(4, 7, scale(gold, 0.7)); put(4, 8, scale(gold, 0.7))
        if rare and not forbidden:
            put(8, 7, '#FFFFFF')
        if forbidden:
            for x in range(3, 14):                                # cadena
                put(x, 10, '#8A8494' if x % 2 else '#4A4652')
            put(8, 10, '#C060FF'); put(8, 9, '#E0B0FF')           # candado
            put(7, 10, '#6A3AA0'); put(9, 10, '#6A3AA0')
    return draw


# Glifos de 5x5 para los grimorios elementales (1 = pintado).
GLYPHS = {
    'fire': ['00100', '01100', '01110', '11111', '01110'],
    'water': ['00100', '01110', '11111', '11111', '01110'],
    'earth': ['00000', '00100', '01110', '11111', '11111'],
    'wind': ['11110', '00001', '11110', '00001', '11100'],
    'lightning': ['00110', '01100', '11110', '00110', '01100'],
    'shadow': ['01110', '11011', '10001', '11011', '01110'],
    'light': ['10101', '01110', '11111', '01110', '10101'],
    'slime': ['01110', '11111', '10101', '11111', '01110'],
    'poison': ['01110', '11111', '10101', '01110', '01010'],
    'wither': ['10101', '01110', '10101', '01110', '00100'],
    'void': ['11111', '10001', '10101', '10001', '11111'],
    'gravity': ['00100', '00100', '10101', '01110', '00100'],
    'aether': ['01010', '10101', '01110', '10101', '01010'],
}
ELEMENTS = {'fire': '#FF6A1A', 'water': '#2A7AFF', 'earth': '#8A5A2A', 'wind': '#C8F0E8', 'lightning': '#FFE040', 'shadow': '#6A3AA0',
            'light': '#FFF4C0', 'slime': '#5ACB4A', 'poison': '#7ACB2A', 'wither': '#5A5A5A', 'void': '#8A3BFF', 'gravity': '#C050C0', 'aether': '#9FF8FF'}


def element_book(element, color):
    base = book(scale(color, 0.45), color, rare=True)

    def draw(p):
        base(p)
        cover = scale(color, 0.45)
        for y in range(4, 12):
            for x in range(5, 12):
                r, gg, b = rgb(scale(cover, 1.15 - 0.35 * (y - 2) / 11))
                p[x, y] = (r, gg, b, 255)
        g = GLYPHS[element]
        for y, row in enumerate(g):
            for x, c in enumerate(row):
                if c == '1':
                    r, gg, b = rgb(mix(color, '#FFFFFF', 0.25))
                    p[6 + x, 5 + y] = (r, gg, b, 255)
    return draw


def rainbow_book(p):
    book('#2A2030', '#FFFFFF', rare=True)(p)
    cols = list(ELEMENTS.values())
    k = 0
    for (x, y) in ((8, 5), (9, 6), (10, 7), (9, 8), (8, 9), (7, 8), (6, 7), (7, 6), (8, 7), (8, 11), (7, 11), (9, 11)):
        r, g, b = rgb(cols[k % len(cols)])
        p[x, y] = (r, g, b, 255)
        k += 1


if __name__ == '__main__':
    for school, cover in SCHOOLS.items():
        item(f'grimoire_{school}', book(cover, GLYPH[school]))
        item(f'grimoire_{school}_rare', book(scale(cover, 0.8), GLYPH[school], rare=True))
    item('grimoire_forbidden', book('#141018', '#C060FF', forbidden=True))
    for element, color in ELEMENTS.items():
        item(f'grimoire_{element}_element', element_book(element, color))
    item('grimoire_elemental', rainbow_book)
