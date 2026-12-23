"""Genera assets/cards.tsv a partir de CardDefs.xml (paquete hearthstone-data de PyPI)."""
import sys
from lxml import etree
from hearthstone.enums import CardSet

SRC, DST = sys.argv[1], sys.argv[2]
TYPES = {4: 0, 5: 1, 7: 2, 3: 3, 39: 4}
RARITY = {2: 0, 1: 1, 3: 2, 4: 3, 5: 4}
CLASS = {1: 'K', 2: 'U', 3: 'H', 4: 'M', 5: 'P', 6: 'S', 7: 'R', 8: 'C', 9: 'B', 10: 'W', 12: 'N', 14: 'D'}
SKIP = {17, 1646, 1810}  # aspectos de héroe, Clásico de 2014 y Esencial retirado

cards, heroes, companions, build = [], [], [], ''
for ev, e in etree.iterparse(SRC, events=('start', 'end'), huge_tree=True):
    if ev == 'start':
        if e.tag == 'CardDefs':
            build = e.get('build')
        continue
    if e.tag != 'Entity':
        continue
    tags, names = {}, {}
    for t in e.findall('Tag'):
        i = int(t.get('enumID'))
        if i == 185:
            names = {k.tag: (k.text or '').replace('\t', ' ').replace('\n', ' ').strip() for k in t}
        else:
            try:
                tags[i] = int(t.get('value'))
            except (TypeError, ValueError):
                pass
    kind, cset, dbf = tags.get(202), tags.get(183), int(e.get('ID'))
    if kind == 3 and tags.get(199) in CLASS and tags.get(199) != 12 and e.get('CardID').startswith('HERO_'):
        heroes.append((dbf, CLASS[tags[199]]))
    # 4445: acompañantes de una carta Fabulosa; no se coleccionan sueltas, pero van en el mazo
    if (tags.get(321) == 1 or tags.get(4445) == 1) and kind in TYPES and cset not in SKIP and names.get('esES'):
        mask = tags.get(476, 0)
        cl = ''.join(CLASS[b + 1] for b in range(16) if mask >> b & 1 and b + 1 in CLASS) or CLASS.get(tags.get(199), 'N')
        name = CardSet(cset).name if cset in CardSet._value2member_map_ else str(cset)
        mx = names.get('esMX', '')
        if tags.get(4445) == 1:
            companions.append((dbf, e.get('CardID')))
        # 415 Descubrir (también Dragar, 2332, y Adaptar, 546), 219 Secreto
        flags = ('D' if tags.get(415) or tags.get(2332) or tags.get(546) else '') + ('S' if tags.get(219) else '')
        cards.append((dbf, e.get('CardID'), tags.get(48, 0), TYPES[kind], RARITY.get(tags.get(203), 0), cl, name,
                      names['esES'], '' if mx == names['esES'] else mx, names['enUS'], flags))
    e.clear()
    while e.getprevious() is not None:
        del e.getparent()[0]
cards.sort()
with open(DST, 'w', encoding='utf-8') as f:
    f.write(build + '\n')
    for h in sorted(heroes):
        f.write('H\t%d\t%s\n' % h)
    for c in cards:
        mine = [d for d, i in companions if i.startswith(c[1] + 't')]
        if mine:
            f.write('B\t%d\t%s\n' % (c[0], '\t'.join(map(str, mine))))
        f.write('C\t' + '\t'.join(map(str, c)) + '\n')
print(build, len(cards), 'cartas,', len(heroes), 'héroes')
