"""Genera assets/cards.tsv a partir de CardDefs.xml (paquete hearthstone-data de PyPI)."""
import re
import sys
from lxml import etree
from hearthstone.enums import CardSet, GameTag, Race, SpellSchool

SRC, DST = sys.argv[1], sys.argv[2]
TYPES = {4: 0, 5: 1, 7: 2, 3: 3, 39: 4}
RARITY = {2: 0, 1: 1, 3: 2, 4: 3, 5: 4}
CLASS = {1: 'K', 2: 'U', 3: 'H', 4: 'M', 5: 'P', 6: 'S', 7: 'R', 8: 'C', 9: 'B', 10: 'W', 12: 'N', 14: 'D'}
SKIP = {17, 1646, 1810}  # aspectos de héroe, Clásico de 2014 y Esencial retirado

MECHANICS = ['TAUNT', 'DEATHRATTLE', 'BATTLECRY', 'RUSH', 'STEALTH', 'OUTCAST', 'COMBO', 'OVERLOAD', 'SECRET', 'CHOOSE_ONE', 'DIVINE_SHIELD',
             'LIFESTEAL', 'WINDFURY', 'COLOSSAL', 'REBORN', 'QUICKDRAW', 'TRADEABLE', 'SPELLPOWER', 'POISONOUS', 'DISCOVER', 'CHARGE', 'CORRUPT', 'FORGE',
             'FINALE', 'INFUSE', 'OVERHEAL', 'QUEST', 'QUESTLINE', 'TITAN', 'PREPARE', 'SHATTER', 'KINDRED', 'REWIND', 'IMBUE']
MECHANICS = [(int(getattr(GameTag, m)), m) for m in MECHANICS if hasattr(GameTag, m)]


def clean(text):
    """El texto como se lee en la carta, sin marcas de formato."""
    text = re.sub(r'<[^>]+>|\[x\]', '', text or '').split('~')[0].split('@')[0]
    text = re.sub(r'\|4\(([^,)]*),([^)]*)\)', r'\2', text)
    text = re.sub(r'\([^()]*\{\d\}[^()]*\)|\{\d\}', '', text)
    return re.sub(r'\s+', ' ', re.sub(r'[_&\n\xa0\t]', ' ', text).replace('$', '').replace('#', '')).strip()


# No se coleccionan, pero salen en sorteos fijos: Compañero animal y las Aterrasemillas
TOKENS = {'NEW1_032', 'NEW1_033', 'NEW1_034', 'EDR_840t', 'EDR_840t1', 'EDR_840t2'}
cards, tokens, heroes, companions, build = [], [], [], [], ''
for ev, e in etree.iterparse(SRC, events=('start', 'end'), huge_tree=True):
    if ev == 'start':
        if e.tag == 'CardDefs':
            build = e.get('build')
        continue
    if e.tag != 'Entity':
        continue
    tags, names, texts = {}, {}, {}
    for t in e.findall('Tag'):
        i = int(t.get('enumID'))
        if i == 185:
            names = {k.tag: (k.text or '').replace('\t', ' ').replace('\n', ' ').strip() for k in t}
        elif i == 184:
            texts = {k.tag: k.text or '' for k in t}
        else:
            try:
                tags[i] = int(t.get('value'))
            except (TypeError, ValueError):
                pass
    kind, cset, dbf = tags.get(202), tags.get(183), int(e.get('ID'))
    if kind == 3 and tags.get(199) in CLASS and tags.get(199) != 12 and e.get('CardID').startswith('HERO_'):
        heroes.append((dbf, CLASS[tags[199]]))
    # 4445: acompañantes de una carta Fabulosa; no se coleccionan sueltas, pero van en el mazo
    token = e.get('CardID') in TOKENS
    if (tags.get(321) == 1 or tags.get(4445) == 1 or token) and kind in TYPES and cset not in SKIP and names.get('esES'):
        mask = tags.get(476, 0)
        cl = ''.join(CLASS[b + 1] for b in range(16) if mask >> b & 1 and b + 1 in CLASS) or CLASS.get(tags.get(199), 'N')
        name = CardSet(cset).name if cset in CardSet._value2member_map_ else str(cset)
        mx = names.get('esMX', '')
        if tags.get(4445) == 1:
            companions.append((dbf, e.get('CardID')))
        # 415 Descubrir (también Dragar, 2332, y Adaptar, 546), 219 Secreto
        flags = ('D' if tags.get(415) or tags.get(2332) or tags.get(546) else '') + ('S' if tags.get(219) else '')
        (tokens if token else cards).append((dbf, e.get('CardID'), tags.get(48, 0), TYPES[kind], RARITY.get(tags.get(203), 0), cl, name,
                      names['esES'], '' if mx == names['esES'] else mx, names['enUS'], flags,
                      tags.get(47, 0) if kind in (4, 7) else '', tags.get(45, tags.get(187, 0)) if kind in (4, 7, 39) else '',
                      ','.join(sorted({r.name for r in Race if r.name not in ('INVALID', 'BLANK') and (tags.get(200) == int(r) or (r.race_tag and tags.get(int(r.race_tag))))})),
                      SpellSchool(tags[1635]).name if tags.get(1635) in SpellSchool._value2member_map_ and tags.get(1635) else '',
                      ','.join(m for i, m in MECHANICS if tags.get(i)), 'B' * tags.get(2196, 0) + 'F' * tags.get(2197, 0) + 'U' * tags.get(2198, 0),
                      clean(texts.get('esES')), clean(texts.get('enUS'))))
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
    for c in tokens:
        f.write('T\t' + '\t'.join(map(str, c)) + '\n')
print(build, len(cards), 'cartas,', len(heroes), 'héroes')
