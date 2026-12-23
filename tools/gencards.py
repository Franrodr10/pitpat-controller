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


# Una arroba entre espacios, barras o guiones es un número («coste @»); pegada a una palabra separa dos textos
NUMBER = re.compile(r'(?:(?<=[\s+/(-])|^)@(?=[\s/)%.,:-]|$)')


def clean(text, tags=None):
    """El texto como se lee en la carta, sin marcas de formato. Los números que cambian, con su valor de partida."""
    text = re.sub(r'<[^>]+>|\[x\]', '', text or '').split('~')[0].replace('_', ' ')
    for k, mark in ((2, '{0}'), (3, '{1}')):
        if tags and tags.get(k):
            text = text.replace(mark + '-Cost', '%d-Cost' % tags[k]).replace('coste ' + mark, 'coste %d' % tags[k])
    if not (tags and tags.get(2)):
        text = re.sub(r'\([^()]*@[^()]*\)', lambda m: '' if NUMBER.search(m[0]) else m[0], text)
    text = NUMBER.sub(str(tags[2]) if tags and tags.get(2) else '', text).split('@')[0]
    text = re.sub(r'\|4\(([^,)]*),([^)]*)\)', r'\2', text)
    text = re.sub(r'\([^()]*\{\d\}[^()]*\)|\{\d\}', '', text)
    return re.sub(r'\s+', ' ', re.sub(r'[_&\n\xa0\t]', ' ', text).replace('$', '').replace('#', '')).strip()


# No se coleccionan, pero salen en sorteos fijos: Compañero animal, cartas de Sueño y las Aterrasemillas
TOKENS = {'DREAM_01', 'DREAM_02', 'DREAM_03', 'DREAM_04', 'DREAM_05', 'NEW1_032', 'NEW1_033', 'NEW1_034', 'EDR_840t', 'EDR_840t1', 'EDR_840t2'}

# ---- Qué ficha mete en el mazo cada carta que baraja algo. Se deduce del código, de la carta relacionada y del nombre
SHUFFLES = re.compile(r"(?:shuffle|put|add)\b[^.]*\b(?:deck|decks)\b", re.I)
FIXED = {'GDB_117': ['GDB_471t'] + ['GDB_471t%d' % i for i in range(2, 9)], 'TLC_518': ['TLC_513t2'], 'JAIL_442': ['JAIL_443t'],
         **{x: ['TTN_450t', 'TTN_450t2', 'TTN_450t3'] for x in ('TTN_450', 'TTN_454', 'TTN_736', 'TTN_850')}, 'RLK_039': [], 'LEG_RLK_039': [], 'YOP_003': ['SCH_307t'], 'LOE_079': ['LOE_019t']}


def single(name):
    return ' '.join(w[:-1] if len(w) > 3 and w.endswith('s') and not w.endswith('ss') else w for w in name.lower().split())


def shuffled():
    """{carta: [fichas]} de las que barajan fichas con nombre propio."""
    names, texts, tags, order = {}, {}, {}, []
    for _, e in etree.iterparse(SRC, tag='Entity', huge_tree=True):
        i, t, g = '', '', {}
        for k in e.findall('Tag'):
            n = int(k.get('enumID'))
            if n == 185: i = k.findtext('enUS') or ''
            elif n == 184: t = k.findtext('enUS') or ''
            elif (k.get('value') or '').lstrip('-').isdigit(): g[n] = int(k.get('value'))
        c = e.get('CardID')
        names[c], texts[c], tags[c] = i, clean(t, g), g
        order.append((c, int(e.get('ID'))))
        e.clear()
    by_dbf = {d: c for c, d in order}
    playable = {c for c, _ in order if tags[c].get(202) in TYPES and tags[c].get(321) != 1 and tags[c].get(183) not in (1453, 1586, 18, 1658)}
    by_name = {}
    for c in sorted(playable):
        by_name.setdefault(single(names[c]), c)
    result = {}
    for c, _ in order:
        t = texts[c]
        if tags[c].get(321) != 1 and tags[c].get(4445) != 1 or tags[c].get(183) in SKIP or not SHUFFLES.search(t): continue
        base = c.replace('CORE_', '').replace('LEG_', '')
        if base in FIXED:
            result[c] = FIXED[base]
            continue
        phrase = ' '.join(m[0] for m in SHUFFLES.finditer(t))
        words = [w.strip("'\u2018\u2019") for w in re.findall(r"[A-Z][\w'\u2019-]*(?: (?:of |the )?[A-Z][\w'\u2019-]*)*", phrase)]
        near = sorted(x for x in playable if re.fullmatch(re.escape(base) + r't\d*', x))
        related = by_dbf.get(tags[c].get(1452))
        # Por orden: ficha propia con ese nombre, carta relacionada, única ficha propia, y una con ese nombre de la misma expansión
        kin = [by_name[single(w)] for w in words if single(w) in by_name and single(w) != single(names[c])]
        found = next((x for w in words for x in near if single(w) == single(names[x])), None) or \
            (related if related in playable else None) or (near[0] if len(near) == 1 else None) or \
            next((x for x in kin if x.split('_')[0] == base.split('_')[0] or x == 'BOT_511t'), None)
        if found: result[c] = [found]
    return result, texts


cards, tokens, heroes, companions, build = [], [], [], [], ''
into, all_texts = shuffled()
TOKENS |= {x for v in into.values() for x in v}
dbf_of = {}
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
    dbf_of[e.get('CardID')] = dbf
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
        # El coste de lo que saca cambia durante la partida
        flags += 'V' if tags.get(2) and re.search(r'(@|\{0\})(</b>)?[-_ ]?-?Cost', texts.get('enUS', '')) else ''
        (tokens if token else cards).append((dbf, e.get('CardID'), tags.get(48, 0), TYPES[kind], RARITY.get(tags.get(203), 0), cl, name,
                      names['esES'], '' if mx == names['esES'] else mx, names['enUS'], flags,
                      tags.get(47, 0) if kind in (4, 7) else '', tags.get(45, tags.get(187, 0)) if kind in (4, 7, 39) else '',
                      ','.join(sorted({r.name for r in Race if r.name not in ('INVALID', 'BLANK') and (tags.get(200) == int(r) or (r.race_tag and tags.get(int(r.race_tag))))})),
                      SpellSchool(tags[1635]).name if tags.get(1635) in SpellSchool._value2member_map_ and tags.get(1635) else '',
                      ','.join(m for i, m in MECHANICS if tags.get(i)), 'B' * tags.get(2196, 0) + 'F' * tags.get(2197, 0) + 'U' * tags.get(2198, 0),
                      clean(texts.get('esES'), tags), clean(texts.get('enUS'), tags)))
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
    # «S carta fichas…»: qué fichas mete en el mazo
    for c, to in sorted(into.items()):
        if to and c in dbf_of:
            f.write('S\t%d\t%s\n' % (dbf_of[c], '\t'.join(str(dbf_of[x]) for x in to)))
    for c in tokens:
        f.write('T\t' + '\t'.join(map(str, c)) + '\n')
print(build, len(cards), 'cartas,', len(heroes), 'héroes')
