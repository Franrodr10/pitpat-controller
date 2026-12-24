#!/usr/bin/env python3
"""Aplica los cambios sobre el APK oficial de HS Deck Tracker 1.5.0 ya desmontado con apktool. Cada cambio comprueba que encuentra
exactamente lo que espera: con otra versión de la app se para en vez de estropearla."""
import re, sys, xml.etree.ElementTree as ET
from pathlib import Path

root, here = Path(sys.argv[1]), Path(__file__).resolve().parent.parent
VERSION, CODE = sys.argv[2], sys.argv[3]
APP = 'com.tabernatracker.app'
OLD = 'com.stroexd.hsdecktracker'
PLUS = 'Lcom/tabernatracker/app/Plus;'

def change(name, old, new, count=1):
    p = root / name
    s = p.read_text(encoding='utf-8')
    n = s.count(old)
    assert n == count, f'{name}: esperaba {count} y hay {n}: {old[:90]!r}'
    p.write_text(s.replace(old, new), encoding='utf-8')

# 1. Al arrancar, antes de que lea sus datos
change('smali/com/stroexd/hsdecktracker/HsApp.smali',
       '    invoke-super {p0}, Landroid/app/Application;->onCreate()V\n',
       f'    invoke-super {{p0}}, Landroid/app/Application;->onCreate()V\n\n    invoke-static {{p0}}, {PLUS}->start(Landroid/app/Application;)V\n')

# 2. Cada captura leída (ScreenRecognizer.onFrame)
FRAME = 'Lcom/stroexd/hsdecktracker/core/vision/OcrFrame;'
change('smali/I3/t.smali', f'    check-cast v12, {FRAME}\n',
       f'    check-cast v12, {FRAME}\n\n    invoke-static {{v12}}, {PLUS}->onFrame({FRAME}){FRAME}\n\n    move-result-object v12\n')

# 3. Tocar una pestaña (navigateTopLevel)
change('smali/x3/m.smali',
       '    const-string v0, "<this>"\n\n    invoke-static {p0, v0}, La4/j;->f(Ljava/lang/Object;Ljava/lang/String;)V\n\n    new-instance v0, LD3/x;\n',
       f'    const-string v0, "<this>"\n\n    invoke-static {{p0, v0}}, La4/j;->f(Ljava/lang/Object;Ljava/lang/String;)V\n\n    invoke-static {{p0, p1}}, {PLUS}->onTab(Ljava/lang/Object;Ljava/lang/String;)Z\n\n    move-result v0\n\n    if-eqz v0, :cond_seguir\n\n    return-void\n\n    :cond_seguir\n    new-instance v0, LD3/x;\n')

# 4. Sin servicio de accesibilidad: solo compartir pantalla (BackgroundTracker.isSupported)
change('smali/w3/d.smali', '    const/16 v1, 0x1e\n\n    if-lt v0, v1, :cond_0\n\n    const/4 v0, 0x1\n\n    return v0\n',
       '    const/16 v1, 0x1e\n\n    if-lt v0, v1, :cond_0\n\n    const/4 v0, 0x0\n\n    return v0\n')

# 5. La original se actualiza sola con sus propias versiones, que aquí no valen
p = root / 'smali/H3/d.smali'
s = p.read_text(encoding='utf-8')
head = '.method public static c(Landroid/content/Context;)V\n    .locals 5\n'
assert s.count(head) == 1
i = s.index('.method public static final a(Landroid/content/Context;ZLQ3/c;)Ljava/lang/Enum;')
j = s.index('.end method', i) + len('.end method')
s = s[:i] + f'''.method public static final a(Landroid/content/Context;ZLQ3/c;)Ljava/lang/Enum;
    .locals 1

    if-eqz p1, :cond_0

    invoke-static {{p0}}, {PLUS}->openReleases(Landroid/content/Context;)V

    :cond_0
    sget-object v0, LH3/a;->UP_TO_DATE:LH3/a;

    return-object v0
.end method''' + s[j:]
k = s.index(head[:60]); e = s.index('.end method', k)
s = s[:k] + '.method public static c(Landroid/content/Context;)V\n    .locals 0\n\n    return-void\n' + s[e:]
p.write_text(s, encoding='utf-8')

# Preguntar si puede instalar apps sin declarar ese permiso cierra la app (pantalla de ajustes)
ASK = 'Landroid/content/pm/PackageManager;->canRequestPackageInstalls()Z'
for name, reg in (('smali/B3/F0.smali', 'v2'), ('smali/K2/G.smali', 'v5')):
    change(name, f'    invoke-virtual {{{reg}}}, {ASK}\n', f'    invoke-static {{{reg}}}, {PLUS}->canInstall(Landroid/content/pm/PackageManager;)Z\n')

# El perfil de arranque es del código sin cambiar
for f in ('baseline.prof', 'baseline.profm'):
    (root / 'assets/dexopt' / f).unlink()

# 6. Manifiesto: nombre de paquete propio (se instala encima de Taberna Tracker), sin accesibilidad y con lo añadido
m = root / 'AndroidManifest.xml'
s = m.read_text(encoding='utf-8')
s, n = re.subn(r'\s*<service [^>]*android:name="com\.stroexd\.hsdecktracker\.overlay\.BackgroundTracker".*?</service>', '', s, flags=re.S); assert n == 1
s, n = re.subn(r'\s*<service [^>]*android:name="com\.stroexd\.hsdecktracker\.update\.UpdateJob"[^>]*/>', '', s); assert n == 1
s, n = re.subn(r'\s*<receiver [^>]*android:name="com\.stroexd\.hsdecktracker\.update\.InstallResultReceiver"[^>]*/>', '', s); assert n == 1
for name in ('REQUEST_INSTALL_PACKAGES', 'UPDATE_PACKAGES_WITHOUT_USER_ACTION'):
    s, n = re.subn(rf'\s*<uses-permission android:name="android\.permission\.{name}"/>', '', s); assert n == 1
assert s.count(f' package="{OLD}"') == 1
s = s.replace(f' package="{OLD}"', f' package="{APP}"')
s = s.replace(f'{OLD}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION', f'{APP}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION')
s, n = re.subn(rf'android:authorities="{re.escape(OLD)}\.', f'android:authorities="{APP}.', s); assert n == 4, n
s = s.replace('<application ', '''<uses-permission android:name="android.permission.PACKAGE_USAGE_STATS"/>
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED"/>
    <application ''', 1)
s = s.replace('    </application>', (here / 'manifiesto-extra.xml').read_text(encoding='utf-8') + '    </application>')
m.write_text(s, encoding='utf-8')
y = root / 'apktool.yml'
t = y.read_text()
t, a = re.subn(r'versionCode: .*', f'versionCode: {CODE}', t); t, b = re.subn(r'versionName: .*', f'versionName: {VERSION}', t); assert a == b == 1
y.write_text(t)

# 7. Español. Los textos que la original ya no usa se quitan, porque no tienen identificador
known = {e.get('name') for f in ('strings', 'plurals') for e in ET.parse(root / f'res/values/{f}.xml').getroot()}
tree = ET.parse(here / 'res/values-es/plus_strings.xml')
r = tree.getroot()
for e in list(r):
    if e.get('name') not in known:
        r.remove(e)
tree.write(root / 'res/values-es/plus_strings.xml', encoding='utf-8', xml_declaration=True)
print(len(r), 'textos en español')
# Lo de las actualizaciones y de quién es la app, también en inglés y alemán
for lang, texts in {'': {'auto_updates': 'App updates', 'auto_updates_hint': 'This version does not update itself: new ones are on GitHub', 'check_for_updates': 'See versions on GitHub', 'app_up_to_date': 'Opening GitHub…', 'report_problem': 'Report a problem with the original app', 'suggest_idea': 'Ideas for the original app'},
                    '-de': {'auto_updates': 'App-Updates', 'auto_updates_hint': 'Diese Version aktualisiert sich nicht selbst: neue gibt es auf GitHub', 'check_for_updates': 'Versionen auf GitHub ansehen', 'app_up_to_date': 'GitHub wird geöffnet…', 'report_problem': 'Problem mit der Original-App melden', 'suggest_idea': 'Ideen für die Original-App'}}.items():
    p = root / f'res/values{lang}/strings.xml'
    s = p.read_text(encoding='utf-8')
    for k, v in texts.items():
        s, n = re.subn(rf'(<string name="{k}">)[^<]*', lambda m: m.group(1) + v, s); assert n == 1, k
    s, n = re.subn(r'(<string name="about_text">)', r'\1' + ('Modified version of HS Deck Tracker for Android by stroexd (GPL-3.0), with a mulligan guide and dashboards added. ' if not lang else 'Veränderte Version von HS Deck Tracker for Android von stroexd (GPL-3.0), mit Mulligan-Hilfe und Auswertungen. '), s); assert n == 1
    p.write_text(s, encoding='utf-8')
for f in ('data_extraction_rules', 'backup_rules'):
    p = root / f'res/xml/{f}.xml'
    s = p.read_text(encoding='utf-8')
    if f == 'data_extraction_rules':
        assert s.count('<include domain="file" path="data" />') == 2
        s = s.replace('<include domain="file" path="data" />', '<include domain="file" path="data" />\n        <include domain="file" path="tt/matches.json" />\n        <include domain="file" path="tt/settings.json" />')
        p.write_text(s, encoding='utf-8')
assert '<public type="drawable" name="ic_stat_tracker" id="0x7f070074" />' in (root / 'res/values/public.xml').read_text()
