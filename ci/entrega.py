#!/usr/bin/env python3
"""Recorre el APK que se entrega como lo haría Fran: principio, permiso de avisos y permiso de pasos, con toques de verdad."""
import re, subprocess, sys, time
import xml.etree.ElementTree as ET
SAL, PKG = sys.argv[1], 'io.github.franrodr10.entrenos'
def adb(*a): return subprocess.run(['adb', *a], capture_output=True).stdout
def foto(n): open(f'{SAL}/capturas/{n}.png', 'wb').write(adb('exec-out', 'screencap', '-p'))
def nodos():
    for _ in range(6):
        adb('shell', 'uiautomator', 'dump', '/sdcard/v.xml'); x = adb('shell', 'cat', '/sdcard/v.xml').decode('utf8', 'replace')
        try: return [n.attrib for n in ET.fromstring(x).iter('node')]
        except ET.ParseError: time.sleep(1)
    return []
def buscar(textos, lista=None):
    for t in textos:
        for n in (lista if lista is not None else nodos()):
            if re.fullmatch(t, n.get('text') or n.get('content-desc') or '', re.I): return n
def centro(n): a = list(map(int, re.findall(r'\d+', n['bounds']))); return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2
def tocar(*textos, espera=20, obligado=True):
    fin = time.time() + espera
    while time.time() < fin:
        n = buscar(textos)
        if n: x, y = centro(n); adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(1.5); return n
        time.sleep(1)
    if obligado: foto('fallo-entrega'); print('No encuentro', textos, '| se ve:', [n.get('text') for n in nodos() if n.get('text')][:40]); sys.exit(1)
def bajar(*textos):
    for _ in range(8):
        if buscar(textos): return
        adb('shell', 'input', 'swipe', '540', '1700', '540', '900', '400'); time.sleep(1)
tocar('Tu peso de hoy'); adb('shell', 'input', 'text', '95'); adb('shell', 'input', 'keyevent', '61'); time.sleep(.5); tocar('El peso en el que quieres estar'); adb('shell', 'input', 'text', '90'); adb('shell', 'input', 'keyevent', '66'); time.sleep(1)
tocar('Seguir'); bajar('Está bien así'); tocar('Está bien así'); tocar('Permitir', 'Allow'); time.sleep(2)
bajar('Contar mis pasos'); foto('91-entrega-pasos'); tocar('Contar mis pasos'); time.sleep(4); foto('92-permiso-pasos')
print('Permiso de pasos, se ve:', [n.get('text') for n in nodos() if n.get('text')])
for i in range(6):
    if b'granted=true' in re.search(rb'android.permission.health.READ_STEPS: granted=\w+', adb('shell', 'dumpsys', 'package', PKG) + b'android.permission.health.READ_STEPS: granted=false').group(): break
    lista = nodos(); interruptor = next((n for n in lista if n.get('checkable') == 'true' and n.get('checked') == 'false'), None)
    boton = buscar(['Permitir', 'Allow', 'Empezar', 'Get started', 'Comenzar'], lista)
    if interruptor and not (boton and boton.get('enabled') == 'true' and i > 0): x, y = centro(interruptor); adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(1.5); foto(f'93-permiso-{i}'); lista = nodos(); boton = buscar(['Permitir', 'Allow', 'Empezar', 'Get started', 'Comenzar'], lista)
    if boton: x, y = centro(boton); adb('shell', 'input', 'tap', str(x), str(y))
    time.sleep(3); foto(f'94-permiso-{i}')
time.sleep(3); foto('95-tras-el-permiso'); t = [n.get('text') for n in nodos() if n.get('text')]; print('Después:', t)
ok = any('Todavía no ha llegado ninguno' in x or 'lo que es normal para ti' in x or 'sumo una mano' in x or 'por encima' in x for x in t)
if not ok: print('MAL: el permiso de pasos'); sys.exit(1)
tocar('Dieta'); time.sleep(3); foto('96-entrega-menu'); menu = [n.get('text') for n in nodos() if n.get('text')]; print('Menú:', menu)
tocar('Platos'); time.sleep(2); foto('97-entrega-platos'); platos = [n.get('text') for n in nodos() if n.get('text')]
tocar('Porciones'); time.sleep(2); foto('98-entrega-porciones')
ok = any(x.startswith('Desayuno') for x in menu) and any(' g ' in x for x in menu) and '638 platos' in platos
print('BIEN: el permiso de pasos se da desde la app, y hay menú y platos' if ok else 'MAL: menú o platos'); sys.exit(0 if ok else 1)
