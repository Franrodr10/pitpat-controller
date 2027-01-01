import sys; from base import *
import numpy as np
R = random.Random(5)
def rampa(n, l, entrada, puntos):
    r = n.new('ShaderNodeValToRGB'); e = r.color_ramp.elements
    while len(e) < len(puntos): e.new(0.5)
    for x, (p, c) in zip(e, puntos): x.position = p; x.color = (*c, 1)
    l.new(entrada, r.inputs['Fac']); return r
def ruido(n, l, esc, det=4, coord='Object', dist=0.0):
    t = n.new('ShaderNodeTexCoord'); x = n.new('ShaderNodeTexNoise'); x.inputs['Scale'].default_value = esc; x.inputs['Detail'].default_value = det; x.inputs['Distortion'].default_value = dist; l.new(t.outputs[coord], x.inputs['Vector']); return x
def relieve(m, h, fuerza=0.4, dist=0.001):
    n, l = nodos(m); b = n.new('ShaderNodeBump'); b.inputs['Strength'].default_value = fuerza; b.inputs['Distance'].default_value = dist; l.new(h, b.inputs['Height']); l.new(b.outputs['Normal'], n['Principled BSDF'].inputs['Normal'])

def monton(bvh, c, a, b, ml, pieza, n, capas, paso, inclina=0.5, nucleo=None, aplastar=0.72):
    """Un montón de [ml] mililitros sobre la mano: piezas sueltas por fuera y relleno por dentro."""
    cx, cy = c; g = np.linspace(-1, 1, 60); base = {}
    def suelo(x, y): k = (round(x, 4), round(y, 4)); base[k] = base.get(k) or altura(bvh, x, y, 0.0); return base[k]
    borde = np.mean([suelo(cx + a * 0.96 * math.cos(t), cy + b * 0.96 * math.sin(t)) for t in np.linspace(0, 6.28, 24)])
    forma = lambda r: max(0, 1 - r ** 2.3) ** aplastar
    def vol(h): return sum(max(0, borde + h * forma(math.hypot(u, v)) - suelo(cx + a * u, cy + b * v)) for u in g for v in g if u * u + v * v < 1) * (2 / 59) ** 2 * a * b * 1e6
    lo, hi = 0.0, 0.12
    for _ in range(30): h = (lo + hi) / 2; lo, hi = (h, hi) if vol(h) < ml else (lo, h)
    print('altura del montón: %.1f cm sobre el borde' % (h * 100))
    Z = lambda x, y: max(borde + h * forma(min(1, math.hypot((x - cx) / a, (y - cy) / b))) * (1 + 0.16 * noise.noise(Vector((x * 34, y * 34, 1.7)))), suelo(x, y) + 0.0008)
    if nucleo:
        V = [(cx + a * u * 0.97, cy + b * v * 0.97, Z(cx + a * u * 0.97, cy + b * v * 0.97) - paso * (capas - 0.3)) for v in g for u in g]; F = [(j * 60 + i, j * 60 + i + 1, (j + 1) * 60 + i + 1, (j + 1) * 60 + i) for j in range(59) for i in range(59) if all(g[p] ** 2 + g[q] ** 2 < 1 for p, q in ((i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1)))]
        objeto('nucleo', V, F, nucleo)
    for k in range(capas):
        for _ in range(n):
            t = R.uniform(0, 6.283); r = math.sqrt(R.random()); x, y = cx + a * r * math.cos(t), cy + b * r * math.sin(t); e = 0.002
            nn = Vector((-(Z(x + e, y) - Z(x - e, y)) / (2 * e), -(Z(x, y + e) - Z(x, y - e)) / (2 * e), 1)).normalized()
            o = copia(pieza); q = nn.to_track_quat('Z', 'X') @ Euler((R.gauss(0, inclina), R.gauss(0, inclina), R.uniform(0, 6.283))).to_quaternion()
            o.matrix_world = Matrix.LocRotScale(Vector((x, y, Z(x, y) - paso * k + R.uniform(-0.3, 0.5) * paso)), q, Vector([R.uniform(0.88, 1.1)] * 3))
    return Z

def arroz(H):
    m = material('arroz', (0.93, 0.89, 0.79), 0.35, 0.4, (1, 0.9, 0.7), 0.0018, 0.5); o = esfera('grano', m, 3); 
    for v in o.data.vertices: x = v.co.x; v.co = Vector((x * 0.0037, v.co.y * 0.00118 * (1 - x * x) ** -0.22 if abs(x) < 0.98 else v.co.y * 0.0019, (v.co.z * 0.00112 * (1 - x * x) ** -0.22 if abs(x) < 0.98 else v.co.z * 0.0018) + 0.00022 * (x * x)))
    o.location = (0, 0, -1)
    monton(H['bvh'], (-0.004, 0.012), 0.054, 0.063, 205, o, 1750, 3, 0.0019, 0.24, material('dentro', (0.74, 0.69, 0.58), 0.6, 0.4, (1, .9, .7), 0.002))
    for _ in range(9):
        g = copia(o); x, y = R.choice([(-0.04, 0.09), (0.0, 0.095), (0.055, 0.02), (-0.06, -0.01), (0.02, 0.085)]); x += R.gauss(0, 0.007); y += R.gauss(0, 0.007); g.location = (x, y, altura(H['bvh'], x, y, 0) + 0.0012); g.rotation_euler = (0, 0, R.uniform(0, 6))

def avena(H):
    m = material('avena', (0.80, 0.66, 0.46), 0.7, 0.25, (1, .8, .5), 0.001, 0.25); n, l = nodos(m); x = ruido(n, l, 420, 5); r = rampa(n, l, x.outputs['Fac'], [(0.35, (0.62, 0.45, 0.27)), (0.6, (0.88, 0.76, 0.58))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(m, x.outputs['Fac'], 0.5, 0.0004)
    V, F = [], []; k = 18
    for s in (1, -1):
        V.append((0, 0, s * 0.00035))
        for i in range(k): t = 6.283 * i / k; rr = 1 + 0.12 * math.sin(3 * t + 1); V.append((0.0046 * rr * math.cos(t), 0.0034 * rr * math.sin(t), s * 0.0002 + 0.0007 * math.cos(2 * t)))
    for i in range(k): F += [(0, 1 + i, 1 + (i + 1) % k), (k + 1, k + 2 + (i + 1) % k, k + 2 + i), (1 + i, k + 2 + i, k + 2 + (i + 1) % k, 1 + (i + 1) % k)]
    o = objeto('copo', V, F, m); o.location = (0, 0, -1)
    monton(H['bvh'], (-0.004, 0.004), 0.050, 0.052, 155, o, 900, 3, 0.0022, 0.5, material('dentro', (0.62, 0.47, 0.30), 0.8))

def tubo(nombre, L, r1, r2, mat, k=20, corte=0.0, curva=0.0, estrias=0.0):
    V, F = [], []; n = 10
    for j in range(n + 1):
        u = j / n - 0.5
        for cara in (r1, r2):
            for i in range(k): t = 6.283 * i / k; rr = cara * (1 + (estrias * math.cos(t * k / 2) if cara == r1 else 0)); y, z = rr * math.cos(t), rr * math.sin(t); V.append((u * L + corte * y * (1 if j in (0, n) else 1), y, z + curva * (u * u * 4)))
    A = lambda j, c, i: (j * 2 + c) * k + i % k
    for j in range(n):
        for i in range(k): F += [(A(j, 0, i), A(j, 0, i + 1), A(j + 1, 0, i + 1), A(j + 1, 0, i)), (A(j, 1, i), A(j + 1, 1, i), A(j + 1, 1, i + 1), A(j, 1, i + 1))]
    for i in range(k): F += [(A(0, 0, i), A(0, 1, i), A(0, 1, i + 1), A(0, 0, i + 1)), (A(n, 0, i), A(n, 0, i + 1), A(n, 1, i + 1), A(n, 1, i))]
    return objeto(nombre, V, F, mat)
def cuenco(bvh, c, a, b, alto=0.3, baja=0.004):
    """Un recipiente que no se ve: por abajo la mano, y una pared alrededor para que nada se escape al caer."""
    cx, cy = c; borde = np.mean([altura(bvh, cx + a * .96 * math.cos(t), cy + b * .96 * math.sin(t), 0) for t in np.linspace(0, 6.28, 24)]); n = 70; L = 1.25; V, F = [], []
    for j in range(n):
        for i in range(n):
            u, v = (i / (n - 1) * 2 - 1) * L, (j / (n - 1) * 2 - 1) * L; x, y = cx + a * u, cy + b * v; r = math.hypot(u, v); z = max(altura(bvh, x, y, -1), borde - baja); V.append((x, y, z + (min(alto, (r - 1) * alto * 6) if r > 1 else 0)))
    for j in range(n - 1):
        for i in range(n - 1): F.append((j * n + i, j * n + i + 1, (j + 1) * n + i + 1, (j + 1) * n + i))
    return objeto('cuenco_inv', V, F)
def pasta(H):
    m = material('pasta', (0.90, 0.70, 0.36), 0.32, 0.4, (1, .75, .35), 0.003, 0.5); o = tubo('macarron', 0.040, 0.0056, 0.0040, m, 36, 0.55, 0.0, 0.05); o.location = (0, 0, -1); P = []
    for i in range(78): c = copia(o); c.location = (-0.004 + R.uniform(-0.03, 0.03), 0.008 + R.uniform(-0.034, 0.034), 0.07 + 0.0065 * i); c.rotation_euler = (R.uniform(0, 6), R.uniform(-0.5, 0.5), R.uniform(0, 6)); P.append(c)
    k = cuenco(H['bvh'], (-0.004, 0.010), 0.053, 0.060); soltar(P, [k], 170, None, 0.95, 0); bpy.data.objects.remove(k)
    # Se quedan los 48 de dentro de una cúpula: 145 g. Los demás solo servían para apretar.
    cup = lambda q: q.z - 0.075 * math.sqrt(max(0, 1 - ((q.x + 0.004) / 0.066) ** 2 - ((q.y - 0.010) / 0.076) ** 2))
    for c in sorted(P, key=lambda c: cup(c.matrix_world.translation))[48:]: bpy.data.objects.remove(c)

def patata(H):
    m = material('patata', (0.78, 0.62, 0.36), 0.55, 0.2, (1, .8, .4), 0.003, 0.35); n, l = nodos(m); a = ruido(n, l, 38, 6); b = ruido(n, l, 260, 4); r = rampa(n, l, a.outputs['Fac'], [(0.32, (0.52, 0.34, 0.16)), (0.5, (0.74, 0.56, 0.30)), (0.7, (0.86, 0.71, 0.44))]); p = rampa(n, l, b.outputs['Fac'], [(0.66, (1, 1, 1)), (0.73, (0.45, 0.28, 0.16))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; mx.blend_type = 'MULTIPLY'; mx.inputs['Factor'].default_value = 0.8; l.new(r.outputs['Color'], mx.inputs['A']); l.new(p.outputs['Color'], mx.inputs['B']); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color']); relieve(m, b.outputs['Fac'], 0.35, 0.0006)
    o = esfera('patata', m, 6)
    for v in o.data.vertices:
        c = v.co.copy(); k = 1 + 0.10 * noise.noise(c * 1.3 + Vector((3, 1, 2))) + 0.02 * noise.noise(c * 5); 
        for q in (Vector((0.5, 0.6, 0.62)), Vector((-0.55, -0.3, 0.78)), Vector((0.1, -0.85, 0.5)), Vector((-0.75, 0.55, 0.35))): k -= 0.035 * math.exp(-((c - q).length / 0.10) ** 2)
        v.co = Vector((c.x * 0.033, c.y * 0.054 * (1 + 0.05 * c.x), c.z * 0.0295)) * k
    o.rotation_euler = (0.05, 0.1, 0.25); return [(o, 1.08, 230)]

def pan(H):
    m = material('corteza', (0.7, 0.4, 0.15), 0.55, 0.05, esp=0.4); n, l = nodos(m); a = ruido(n, l, 24, 8, dist=0.6); b = ruido(n, l, 210, 6); r = rampa(n, l, a.outputs['Fac'], [(0.28, (0.25, 0.085, 0.018)), (0.50, (0.52, 0.22, 0.050)), (0.74, (0.78, 0.46, 0.16))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(m, b.outputs['Fac'], 0.5, 0.0012)
    mi = material('miga', (0.93, 0.86, 0.70), 0.85, 0.3, (1, .85, .6), 0.003, 0.1); n, l = nodos(mi); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 190; v.inputs['Randomness'].default_value = 1; l.new(t.outputs['Object'], v.inputs['Vector']); q = ruido(n, l, 90, 4); ad = n.new('ShaderNodeMath'); ad.operation = 'MULTIPLY'; l.new(v.outputs['Distance'], ad.inputs[0]); l.new(q.outputs['Fac'], ad.inputs[1]); r = rampa(n, l, ad.outputs[0], [(0.06, (0.66, 0.50, 0.30)), (0.20, (0.95, 0.89, 0.74))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(mi, ad.outputs[0], 1.0, 0.004)
    L, a, b = 0.118, 0.033, 0.0265; V, F, k, nn = [], [], 64, 90; M = []
    for j in range(nn + 1):
        u = j / nn - 0.5
        for i in range(k):
            gre = 0; t = 6.283 * i / k; x, z = math.cos(t), math.sin(t); rr = 1 + 0.03 * noise.noise(Vector((x * 2, z * 2, u * 7)))
            if z > 0:   # greñas en diagonal
                f = (u * 2.3 + x * 0.62 + 0.10) % 1.0; z1 = min(1, max(0, z - 0.25) * 2.2); gre = math.exp(-((f - 0.5) / 0.13) ** 4) * z1; rr -= 0.055 * gre; rr += 0.10 * math.exp(-((f - 0.70) / 0.05) ** 2) * z1
            if z < -0.55: z = -0.55 + (z + 0.55) * 0.25
            V.append((a * x * rr, u * L, b * z * rr)); M.append(gre)
    for j in range(nn):
        for i in range(k): F.append((j * k + i, (j + 1) * k + i, (j + 1) * k + (i + 1) % k, j * k + (i + 1) % k))
    o = objeto('pan', V, F, m); o.data.materials.append(mi); me = o.data; A = me.attributes.new('corte', 'FLOAT', 'POINT')
    for i, q in enumerate(M): A.data[i].value = q
    n, l = nodos(m); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'corte'; mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; viejo = n['Principled BSDF'].inputs['Base Color'].links[0].from_socket; l.new(at.outputs['Fac'], mx.inputs['Factor']); l.new(viejo, mx.inputs['A']); cl = rampa(n, l, n['Noise Texture.001'].outputs['Fac'], [(0.35, (0.66, 0.38, 0.14)), (0.62, (0.90, 0.69, 0.40))]); l.new(cl.outputs['Color'], mx.inputs['B']); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color'])
    import bmesh
    bm = bmesh.new(); bm.from_mesh(me); bm.verts.ensure_lookup_table()
    puntas = [(1, [bm.verts[i] for i in range(k)]), (-1, [bm.verts[nn * k + i] for i in range(k)])]
    for s, ani in puntas:
        prev = ani; c = sum((v.co for v in ani), Vector()) / k
        for q in (0.93, 0.7, 0.45, 0.2):
            act = [bm.verts.new(c + (v.co - c) * q + Vector((0, -s * 0.0012 * (1 - q) * 0 + 0.0009 * noise.noise(v.co * 200 * q), 0))) for v in ani]
            for i in range(k): f = bm.faces.new((prev[i], prev[(i + 1) % k], act[(i + 1) % k], act[i])); f.material_index = 1 if q < 0.9 else 0; f.smooth = True
            prev = act
        f = bm.faces.new(prev); f.material_index = 1
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free(); o.rotation_euler = (0, 0, 0.95); return [(o, 0.30, 80)]

def platano(H):
    m = material('platano', (0.93, 0.72, 0.10), 0.42, 0.18, (1, .8, .2), 0.002, 0.4); n, l = nodos(m); a = ruido(n, l, 60, 5); r = rampa(n, l, a.outputs['Fac'], [(0.30, (0.42, 0.25, 0.05)), (0.36, (0.88, 0.66, 0.10)), (0.7, (0.97, 0.79, 0.17))]); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'punta'; mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(at.outputs['Fac'], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); mx.inputs['B'].default_value = (0.16, 0.10, 0.03, 1); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color'])
    V, F, Pn, k, nn = [], [], [], 40, 60; RR, ang = 0.120, 1.45
    for j in range(nn + 1):
        u = j / nn; th = (u - 0.5) * ang; c = Vector((RR * (1 - math.cos(th)), RR * math.sin(th), 0)); ex = Vector((math.cos(th), -math.sin(th), 0)) ; g = 0.0180 * min(1, (math.sin(min(1, u * 5 + 0.02) * 1.57)) ** 0.8, (math.sin(min(1, (1 - u) * 4.2 + 0.10) * 1.57)) ** 0.9)
        if u > 0.93: g = max(g * 0.5, 0.0052)
        for i in range(k): t = 6.283 * i / k; q = g * (1 + 0.045 * math.cos(5 * t)); V.append(c + ex * q * math.cos(t) + Vector((0, 0, q * math.sin(t)))); Pn.append(max(0, 1 - u * 28, (u - 0.955) * 22))
    for j in range(nn):
        for i in range(k): F.append((j * k + i, (j + 1) * k + i, (j + 1) * k + (i + 1) % k, j * k + (i + 1) % k))
    F += [tuple(range(k)), tuple(nn * k + i for i in range(k))]
    o = objeto('platano', V, F, m); A = o.data.attributes.new('punta', 'FLOAT', 'POINT')
    for i, x in enumerate(Pn): A.data[i].value = min(1, x)
    c = copia(o); return [o, c]

def tostada(m, oscuro=(0.20, 0.07, 0.02), medio=(0.60, 0.30, 0.10), claro=(0.86, 0.62, 0.34), marcas=0.0, escala=30):
    """Dorado de sartén, con marcas de plancha si hace falta."""
    n, l = nodos(m); a = ruido(n, l, escala, 7, dist=0.4); b = ruido(n, l, 330, 5); r = rampa(n, l, a.outputs['Fac'], [(0.30, medio), (0.55, claro), (0.75, medio)]); ult = r.outputs['Color']
    if marcas:
        t = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Rotation'].default_value = (0, 0, 0.6); l.new(t.outputs['Object'], mp.inputs['Vector']); w = n.new('ShaderNodeTexWave'); w.inputs['Scale'].default_value = marcas; w.inputs['Distortion'].default_value = 1.9; w.inputs['Detail'].default_value = 2; w.inputs['Detail Scale'].default_value = 2; l.new(mp.outputs['Vector'], w.inputs['Vector']); q = rampa(n, l, w.outputs['Fac'], [(0.86, (0, 0, 0)), (0.95, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; f = n.new('ShaderNodeMath'); f.operation = 'MULTIPLY'; l.new(q.outputs['Color'], f.inputs[0]); ro = ruido(n, l, 75, 5); rr = rampa(n, l, ro.outputs['Fac'], [(0.36, (0.05, 0.05, 0.05)), (0.56, (0.95, 0.95, 0.95))]); l.new(rr.outputs['Color'], f.inputs[1]); l.new(f.outputs[0], mx.inputs['Factor']); l.new(ult, mx.inputs['A']); mx.inputs['B'].default_value = (*oscuro, 1); ult = mx.outputs['Result']
    l.new(ult, n['Principled BSDF'].inputs['Base Color']); 
    fi = n.new('ShaderNodeTexNoise'); tt = n.new('ShaderNodeTexCoord'); mm = n.new('ShaderNodeMapping'); mm.inputs['Scale'].default_value = (420, 60, 200); mm.inputs['Rotation'].default_value = (0, 0, -0.5); l.new(tt.outputs['Object'], mm.inputs['Vector']); l.new(mm.outputs['Vector'], fi.inputs['Vector']); fi.inputs['Scale'].default_value = 1; fi.inputs['Detail'].default_value = 5
    su = n.new('ShaderNodeMath'); su.operation = 'ADD'; l.new(b.outputs['Fac'], su.inputs[0]); l.new(fi.outputs['Fac'], su.inputs[1]); relieve(m, su.outputs[0], 0.65, 0.0014); return m
def filete(nombre, m, contorno, grosor, bulto=0.35, semilla=1, sub=6):
    o = esfera(nombre, m, sub); s = Vector((semilla * 7.1, semilla * 3.3, 1))
    for v in o.data.vertices:
        c = v.co.copy(); t = math.atan2(c.y, c.x); pl = math.hypot(c.x, c.y); rr = contorno(t) * (1 + 0.035 * noise.noise(Vector((math.cos(t) * 2, math.sin(t) * 2, 0)) + s)); pl2 = pl ** 0.72; x, y = rr * pl2 * math.cos(t), rr * pl2 * math.sin(t); alt = (1 - pl ** 3.2) ** 0.5 if pl < 1 else 0
        z = math.copysign(1, c.z) * grosor / 2 * alt * (1 + bulto * noise.noise(Vector((x * 22, y * 22, 0)) + s)) if abs(c.z) > 1e-6 else 0
        v.co = Vector((x, y, z)) + Vector((0, 0, 0.0007 * noise.noise(Vector((x * 160, y * 160, z * 160)) + s)))
    return o
def lonchear(o, cortes, dentro, giro=0.30, abre=0.0125, tumba=0.30):
    """Corta la pieza en lonchas al bies y las separa un poco, para que se vea por dentro."""
    import bmesh
    o.data.materials.append(dentro); base = bmesh.new(); base.from_mesh(o.data); n = Vector((math.sin(giro), math.cos(giro), -1.0)).normalized(); ys = [v.co.dot(n) for v in base.verts]; lo, hi = min(ys), max(ys); marcas = [lo - 1] + list(cortes(lo, hi)) + [hi + 1]; partes = []
    for i, (a, b) in enumerate(zip(marcas[:-1], marcas[1:])):
        bm = base.copy()
        for d, s in ((a, 1), (b, -1)):
            r = bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=n * d, plane_no=n * s, clear_inner=True); bordes = [e for e in r['geom_cut'] if isinstance(e, bmesh.types.BMEdge)]
            if bordes:
                f = bmesh.ops.triangle_fill(bm, use_beauty=True, edges=bordes)
                caras = [g for g in f['geom'] if isinstance(g, bmesh.types.BMFace)]
                for g in caras: g.material_index = 1; g.smooth = False
        if not bm.verts: bm.free(); continue
        me = bpy.data.meshes.new(f'{o.name}{i}'); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
        for m in o.data.materials: me.materials.append(m)
        q = bpy.data.objects.new(me.name, me); bpy.context.collection.objects.link(q); q.parent = o; k = i - (len(marcas) - 2) / 2; cen = sum((v.co for v in me.vertices), Vector()) / len(me.vertices)
        q.matrix_local = Matrix.Translation(Vector((math.sin(giro), math.cos(giro), 0)) * abre * k) @ Matrix.Translation(cen) @ Matrix.Rotation(-tumba * (1 if i else 0), 4, Vector((math.cos(giro), -math.sin(giro), 0))) @ Matrix.Translation(-cen); partes.append(q)
    base.free(); o.data.clear_geometry(); return partes
def carne_cortada(nombre, centro, borde, rug=0.45):
    m = material(nombre, centro, rug, 0.3, (1, .6, .5), 0.002, 0.45); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (260, 90, 90); l.new(t.outputs['Object'], mp.inputs['Vector']); x = n.new('ShaderNodeTexNoise'); x.inputs['Scale'].default_value = 1; x.inputs['Detail'].default_value = 5; l.new(mp.outputs['Vector'], x.inputs['Vector']); r = rampa(n, l, x.outputs['Fac'], [(0.30, tuple(q * 0.80 for q in centro)), (0.65, centro)])
    # del centro al borde se va haciendo
    sp = n.new('ShaderNodeSeparateXYZ'); l.new(t.outputs['Object'], sp.inputs['Vector']); ab = n.new('ShaderNodeMath'); ab.operation = 'ABSOLUTE'; l.new(sp.outputs['Z'], ab.inputs[0]); mr = n.new('ShaderNodeMapRange'); mr.inputs['From Min'].default_value = 0.0040; mr.inputs['From Max'].default_value = 0.0085; l.new(ab.outputs[0], mr.inputs['Value']); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(mr.outputs['Result'], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); mx.inputs['B'].default_value = (*borde, 1); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color']); relieve(m, x.outputs['Fac'], 0.5, 0.0008); return m
def pollo(H):
    m = tostada(material('pollo', rug=0.5, sss=0.12, radio=(1, .6, .3), escala=0.002, esp=0.45), (0.13, 0.045, 0.015), (0.50, 0.23, 0.065), (0.80, 0.53, 0.25), 15, 34)
    f = lambda t: 0.036 * (1 + 0.95 * max(0, math.sin(t)) ** 2.6 + 0.22 * max(0, -math.sin(t)) ** 2) * (1 + 0.10 * math.cos(t) * max(0, math.sin(t)))
    o = filete('pollo', m, f, 0.0235, 0.42, 2); 
    for v in o.data.vertices: v.co.z *= max(0.45, 1.15 - 9 * max(0, v.co.y))
    k = (110 / (volumen(o) * 1.06)) ** (1 / 3); o.scale = (k, k, k); print('pollo', [round(x * 100 * k, 1) for x in o.dimensions]); lonchear(o, lambda a, b: [a + (b - a) * q for q in (0.22, 0.36)], carne_cortada('pechuga', (0.86, 0.70, 0.50), (0.72, 0.46, 0.22)), 0.25); o.rotation_euler = (0, 0, 0.35); return [(o, None, None)]
def ternera(H):
    m = tostada(material('ternera', rug=0.52, sss=0.05, radio=(1, .3, .2), escala=0.0015, esp=0.5), (0.022, 0.009, 0.005), (0.095, 0.034, 0.014), (0.23, 0.095, 0.042), 15, 55)
    f = lambda t: 0.041 * (1 + 0.24 * math.cos(2 * (t - 1.4)) + 0.10 * math.cos(3 * t + 0.5) + 0.03 * math.cos(5 * t + 2)); o = filete('ternera', m, f, 0.0165, 0.45, 4); k = (105 / (volumen(o) * 1.06)) ** (1 / 3); o.scale = (k, k, k); print('ternera', [round(x * 100 * k, 1) for x in o.dimensions]); lonchear(o, lambda a, b: [a + (b - a) * q for q in (0.22, 0.36)], carne_cortada('rosada', (0.38, 0.105, 0.075), (0.17, 0.075, 0.04)), 0.25); o.rotation_euler = (0, 0, 0.3); return [(o, None, None)]
def salmon(H):
    m = material('salmon', (0.9, 0.4, 0.2), 0.34, 0.35, (1, .45, .25), 0.004, 0.5); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Rotation'].default_value = (0, 0, 0.0); l.new(t.outputs['Object'], mp.inputs['Vector']); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'veta'; a = ruido(n, l, 45, 5); ad = n.new('ShaderNodeMath'); ad.operation = 'MULTIPLY_ADD'; ad.inputs[1].default_value = 1.0; l.new(at.outputs['Fac'], ad.inputs[0]); su = n.new('ShaderNodeMath'); su.operation = 'MULTIPLY'; su.inputs[1].default_value = 0.16; l.new(a.outputs['Fac'], su.inputs[0]); l.new(su.outputs[0], ad.inputs[2]); r = rampa(n, l, ad.outputs[0], [(0.10, (0.90, 0.34, 0.16)), (0.72, (0.95, 0.47, 0.26)), (0.95, (0.99, 0.80, 0.66))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); b = ruido(n, l, 240, 4); relieve(m, b.outputs['Fac'], 0.25, 0.0008)
    bpy.ops.mesh.primitive_cube_add(size=2); o = bpy.context.object; o.name = 'salmon'; o.data.materials.append(m); sd = o.modifiers.new('a', 'SUBSURF'); sd.levels = 7; sd.subdivision_type = 'SIMPLE'; bpy.ops.object.modifier_apply(modifier='a'); A = o.data.attributes.new('veta', 'FLOAT', 'POINT')
    for i, v in enumerate(o.data.vertices):
        c = v.co.copy(); q = (abs(c.x) ** 5 + abs(c.y) ** 7 + abs(c.z) ** 4) ** 0.2; c = c / max(q, 1e-6) * max(abs(c.x), abs(c.y), abs(c.z)); x, y = c.x * 0.031, c.y * 0.055; lomo = 1 - 0.42 * max(0, min(1, 0.5 + 0.5 * c.x)) ** 1.6; z = c.z * 0.0125 * (lomo if c.z > 0 else 1) + 0.0005 * noise.noise(Vector((x * 90, y * 90, 3)))
        f = (y * 78 + 0.55 * math.sin(abs(c.x) * 2.2) * 1.0 + 0.35 * abs(c.x + 0.15) * 2.2 + 0.18 * noise.noise(Vector((x * 50, y * 50, z * 50)))) % 1.0; A.data[i].value = max(0, 1 - abs(f - 0.5) / 0.17) ** 0.8; v.co = Vector((x, y, z - 0.0009 * A.data[i].value * (1 if c.z > 0.5 else 0)))
    for p in o.data.polygons: p.use_smooth = True
    o.rotation_euler = (0, 0, 0.32); return [(o, 1.05, 160)]
def huevo_malla(m, sub=5):
    o = esfera('huevo', m, sub)
    for v in o.data.vertices: c = v.co; v.co = Vector((c.x * 0.0222 * (1 - 0.13 * c.y), c.y * 0.0290, c.z * 0.0222 * (1 - 0.13 * c.y)))
    return o
def huevos(H):
    m = material('cascara', (0.78, 0.50, 0.33), 0.5, 0.25, (1, .6, .4), 0.002, 0.35); n, l = nodos(m); a = ruido(n, l, 500, 3); b = ruido(n, l, 30, 3); r = rampa(n, l, b.outputs['Fac'], [(0.3, (0.70, 0.41, 0.25)), (0.7, (0.84, 0.58, 0.40))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(m, a.outputs['Fac'], 0.15, 0.0003); o = huevo_malla(m); return [o] + [copia(o) for _ in range(4)]

def cuchara(H):
    m = material('acero', (0.80, 0.81, 0.83), 0.16); nodos(m)[0]['Principled BSDF'].inputs['Metallic'].default_value = 1.0
    k, nr = 64, 16; V, F = [], []; A, B, P = 0.0245, 0.0365, 0.0142
    cara = lambda r: -P * (1 - r ** 2.0) ** 0.75
    for s in (0, 1):
        for j in range(nr + 1):
            r = j / nr
            for i in range(k): t = 6.283 * i / k; e = 1 - 0.13 * max(0, math.sin(t)) ** 2; V.append((A * r * math.cos(t) * e, B * r * math.sin(t), cara(r) - (0.0011 if s else 0)))
    N = (nr + 1) * k
    for s in (0, 1):
        for j in range(nr):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s == 0 else q[::-1])
    for i in range(k): F.append((nr * k + i, nr * k + (i + 1) % k, N + nr * k + (i + 1) % k, N + nr * k + i))
    o = objeto('cuenco', V, F, m)
    V, F = [], []; nn = 50
    for j in range(nn + 1):
        u = j / nn; y = -B + 0.002 - u * 0.135; w = 0.0055 - 0.0022 * math.sin(min(1, u * 2.2) * 3.14) * 0.9 + 0.0062 * max(0, u - 0.45) ** 1.1 * 1.6; z = 0.012 * math.sin(min(1, u * 1.15) * 3.14 * 0.62) - 0.0006
        if u > 0.96: w *= math.sqrt(max(0.02, 1 - ((u - 0.96) / 0.04) ** 2))
        V += [(-w, y, z), (-w * 0.5, y, z + 0.0011), (w * 0.5, y, z + 0.0011), (w, y, z), (w * 0.5, y, z - 0.0011), (-w * 0.5, y, z - 0.0011)]
    for j in range(nn):
        for i in range(6): F.append((j * 6 + i, j * 6 + (i + 1) % 6, (j + 1) * 6 + (i + 1) % 6, (j + 1) * 6 + i))
    F += [tuple(range(5, -1, -1)), tuple(nn * 6 + i for i in range(6))]; g = objeto('mango', V, F, m); g.parent = o
    ac = material('aceite', (0.95, 0.72, 0.06), 0.02, trans=1.0, ior=1.47); n, l = nodos(ac); va = n.new('ShaderNodeVolumeAbsorption'); va.inputs['Color'].default_value = (0.95, 0.70, 0.05, 1); va.inputs['Density'].default_value = 120; l.new(va.outputs['Volume'], n['Material Output'].inputs['Volume'])
    V, F = [], []; lleno = 0.96
    for s in (0, 1):
        for j in range(nr + 1):
            r = j / nr * lleno
            for i in range(k): t = 6.283 * i / k; e = 1 - 0.13 * max(0, math.sin(t)) ** 2; V.append((A * r * math.cos(t) * e, B * r * math.sin(t), (cara(r) + 0.0001) if s else -0.0011 + 0.0007 * (j / nr) ** 6))
    for s in (0, 1):
        for j in range(nr):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s == 0 else q[::-1])
    for i in range(k): F.append((nr * k + i, N + nr * k + i, N + nr * k + (i + 1) % k, nr * k + (i + 1) % k))
    x = objeto('aceite', V, F, ac); x.parent = o; bpy.context.view_layer.update(); print('aceite', round(volumen(x), 1), 'ml'); return o
def almendra_malla():
    m = material('almendra', (0.5, 0.25, 0.1), 0.6, 0.05, esp=0.3); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (420, 420, 60) if False else (420, 50, 420); l.new(t.outputs['Object'], mp.inputs['Vector']); x = n.new('ShaderNodeTexNoise'); x.inputs['Scale'].default_value = 1; x.inputs['Detail'].default_value = 4; l.new(mp.outputs['Vector'], x.inputs['Vector']); r = rampa(n, l, x.outputs['Fac'], [(0.3, (0.27, 0.10, 0.03)), (0.55, (0.50, 0.24, 0.09)), (0.75, (0.66, 0.38, 0.17))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(m, x.outputs['Fac'], 0.6, 0.0007); o = esfera('almendra', m, 4)
    for v in o.data.vertices: c = v.co; an = 0.0066 * (1 - 0.42 * c.y - 0.15 * c.y ** 2); v.co = Vector((c.x * an, c.y * 0.0122, c.z * an * 0.62))
    return o
def almendras(H):
    o = almendra_malla(); print('una almendra', round(volumen(o) * 1.03, 2), 'g'); o.location = (0, 0, -1); P = []
    for i in range(18): c = copia(o); c.location = (-0.008 + R.uniform(-0.018, 0.018), 0.000 + R.uniform(-0.02, 0.02), 0.06 + 0.008 * i); c.rotation_euler = (R.uniform(0, 6), R.uniform(0, 6), R.uniform(0, 6)); P.append(c)
    k = cuenco(H['bvh'], (-0.008, 0.004), 0.034, 0.038); soltar(P, [k], 130, None, 0.95, 0); bpy.data.objects.remove(k)
def aguacate(H):
    pi = material('piel_ag', (0.07, 0.10, 0.035), 0.5, esp=0.5); n, l = nodos(pi); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 330; t = n.new('ShaderNodeTexCoord'); l.new(t.outputs['Object'], v.inputs['Vector']); relieve(pi, v.outputs['Distance'], 0.9, 0.0016); a = ruido(n, l, 40, 4); r = rampa(n, l, a.outputs['Fac'], [(0.35, (0.030, 0.045, 0.018)), (0.7, (0.12, 0.17, 0.05))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color'])
    ca = material('carne_ag', (0.8, 0.8, 0.4), 0.38, 0.3, (.8, 1, .4), 0.003, 0.45); n, l = nodos(ca); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'borde'; r = rampa(n, l, at.outputs['Fac'], [(0.0, (0.86, 0.80, 0.42)), (0.62, (0.80, 0.80, 0.36)), (0.86, (0.52, 0.66, 0.17)), (0.985, (0.20, 0.33, 0.06))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); b = ruido(n, l, 220, 3); relieve(ca, b.outputs['Fac'], 0.15, 0.0005)
    perfil = lambda t: 0.0335 * (1 + 0.40 * max(0, math.sin(t)) ** 2.4 + 0.07 * max(0, -math.sin(t))) * (1 - 0.13 * max(0, math.sin(t)) * abs(math.cos(t)) * 2)
    k, nr = 96, 24; V, F, Bo = [], [], []
    for j in range(nr + 1):
        r = j / nr
        for i in range(k): t = 6.283 * i / k; V.append((perfil(t) * r * math.cos(t), perfil(t) * r * math.sin(t), -0.0325 * (1 - r ** 2.2) ** 0.55)); Bo.append(1)
    for j in range(nr + 1):
        r = j / nr
        for i in range(k): t = 6.283 * i / k; x, y = perfil(t) * r * math.cos(t), perfil(t) * r * math.sin(t); d = math.hypot(x, y + 0.006) / 0.0165; V.append((x, y, -0.0155 * math.sqrt(1 - d * d) if d < 1 else -0.0006 * math.exp(-(d - 1) * 9) * 0)); Bo.append(r)
    N = (nr + 1) * k
    for s in (0, 1):
        for j in range(nr):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s else q[::-1])
    o = objeto('aguacate', V, F, pi); o.data.materials.append(ca); A = o.data.attributes.new('borde', 'FLOAT', 'POINT')
    for i, x in enumerate(Bo): A.data[i].value = x
    for p in o.data.polygons: p.material_index = 1 if p.vertices[0] >= N else 0
    print('medio aguacate, carne', round(volumen(o) * 0.95, 0), 'g'); return [(o, None, None)]
def queso(H):
    m = material('queso', (0.90, 0.70, 0.32), 0.42, 0.4, (1, .8, .4), 0.004, 0.4); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 130; l.new(t.outputs['Object'], v.inputs['Vector']); q = rampa(n, l, v.outputs['Distance'], [(0.05, (0, 0, 0)), (0.13, (1, 1, 1))]); relieve(m, q.outputs['Color'], 0.5, 0.0012); a = ruido(n, l, 35, 5); r = rampa(n, l, a.outputs['Fac'], [(0.3, (0.84, 0.60, 0.24)), (0.7, (0.95, 0.79, 0.43))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color'])
    co = tostada(material('corteza_q', rug=0.7, esp=0.2), (0.10, 0.05, 0.02), (0.075, 0.045, 0.022), (0.17, 0.10, 0.045), 0, 60)
    L, e, h = 0.074, 0.0165, 0.024; V = [(0, L / 2, 0), (-e, -L / 2, 0), (e, -L / 2, 0), (0, L / 2, h), (-e, -L / 2, h), (e, -L / 2, h)]; F = [(0, 2, 1), (3, 4, 5), (0, 1, 4, 3), (0, 3, 5, 2), (1, 2, 5, 4)]; o = objeto('queso', V, F, m, False); o.data.materials.append(co); o.data.polygons[4].material_index = 1; o.data.polygons[0].material_index = 0
    b = o.modifiers.new('b', 'BEVEL'); b.width = 0.0012; b.segments = 3; o.rotation_euler = (0, 0, 0.5); return [(o, 1.08, 40)]
def brocoli(H):
    ta = material('tallo', (0.55, 0.70, 0.30), 0.5, 0.3, (.7, 1, .4), 0.003); fl = material('flor', (0.09, 0.22, 0.05), 0.6, 0.1, (.6, 1, .3), 0.001, 0.35); n, l = nodos(fl); a = ruido(n, l, 260, 4); r = rampa(n, l, a.outputs['Fac'], [(0.35, (0.045, 0.13, 0.03)), (0.65, (0.16, 0.34, 0.08))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); relieve(fl, a.outputs['Fac'], 0.8, 0.0012)
    bolita = esfera('b', fl, 2, 1.0); bolita.location = (0, 0, -9); P = []
    def ramo(s):
        V, F = [], []; k = 14
        for j in range(8):
            u = j / 7
            for i in range(k): t = 6.283 * i / k; w = s * (0.0062 + 0.006 * u ** 3); V.append((w * math.cos(t), w * math.sin(t), s * (-0.030 + 0.030 * u)))
        for j in range(7):
            for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i))
        F.append(tuple(range(k))[::-1]); o = objeto('tallo', V, F, ta)
        for _ in range(230):
            d = Vector((R.gauss(0, 1), R.gauss(0, 1), abs(R.gauss(0, 1)) + 0.05)).normalized(); rr = s * (0.0185 + 0.0035 * noise.noise(d * 3.2 + Vector((s * 90, 0, 0)))); b = copia(bolita); b.parent = o; q = s * R.uniform(0.0026, 0.0042); b.matrix_local = Matrix.LocRotScale(Vector((d.x * rr, d.y * rr, d.z * rr * 0.85)), None, Vector((q, q, q)))
        return o
    Z = [((-0.030, 0.018), 1.05, (0.35, -0.3)), ((0.008, 0.032), 0.95, (-0.5, 0.2)), ((-0.002, -0.014), 1.1, (0.5, 0.35)), ((0.022, 0.002), 0.85, (0.2, 0.7))]
    for (x, y), s, (rx, ry) in Z: o = ramo(s); o.location = (x, y, altura(H['bvh'], x, y, 0) + 0.022 * s); o.rotation_euler = (rx, ry, R.uniform(0, 6))

# ---------- Montaje de cada foto
ABIERTA, AHUECADA = dict(cerrar=(3, 9, 7), pulgar=10, hueco=2), dict(cerrar=(20, 24, 16), pulgar=26, hueco=9)
LLANA = dict(cerrar=(6, 13, 9), pulgar=16, hueco=4)
FOTOS = {'arroz': (arroz, AHUECADA), 'pasta': (pasta, AHUECADA), 'patata': (patata, AHUECADA), 'pan': (pan, LLANA), 'avena': (avena, AHUECADA), 'platano': (platano, LLANA), 'pollo': (pollo, LLANA), 'ternera': (ternera, LLANA), 'salmon': (salmon, LLANA), 'huevos': (huevos, LLANA),
         'aceite': (cuchara, LLANA), 'almendras': (almendras, AHUECADA), 'aguacate': (aguacate, AHUECADA), 'queso': (queso, LLANA), 'brocoli': (brocoli, AHUECADA)}
def posar(o, bvh, x, y, dentro=0.0015):
    """Baja la pieza hasta que toca la mano."""
    o.location = (x, y, 0.3); bpy.context.view_layer.update(); _, V = arbol(*([o] + list(o.children))); hueco = min((v.z - z) for v in V for z in [altura(bvh, v.x, v.y)] if z is not None); o.location.z -= hueco + dentro; bpy.context.view_layer.update()
def foto(cual, res=900, muestras=72, ruta=None):
    R.seed(5); limpiar(); f, pose = FOTOS[cual]; arm, malla = mano(**pose); bvh, V = arbol(malla); suelo = min(v.z for v in V if v.y < 0.08); mesa(suelo + 0.001); H = dict(bvh=bvh, malla=malla, suelo=suelo + 0.001); piezas = f(H); bpy.context.view_layer.update()
    if cual == 'platano':
        a, b = piezas; a.rotation_euler = (0.0, 0.0, 1.95); posar(a, bvh, 0.0, 0.0, 0.003); bv, _ = arbol(malla, a); b.rotation_euler = (0.0, 0.0, 1.70); posar(b, bv, 0.012, 0.043, 0.002); print('plátano', round(volumen(a) * 0.95), 'g con piel')
    elif cual == 'huevos':
        todo = [malla]
        for o, (x, y, g) in zip(piezas, [(-0.022, 0.002, 0.3), (0.020, 0.012, -0.5), (-0.004, 0.050, 1.4)]): bv, _ = arbol(*todo); o.rotation_euler = (0.1, 0.15, g); posar(o, bv, x, y, 0.001); todo.append(o)
        for o, (x, y, g) in zip(piezas[3:], [(0.082, -0.034, 0.8), (0.078, 0.122, -0.9)]): o.rotation_euler = (0, 0, g); o.location = (x, y, H['suelo'] + 0.0222)
        print('huevo', round(volumen(piezas[0]) * 1.03), 'g con cáscara')
    elif cual == 'aceite': o = piezas; o.rotation_euler = (0.0, 0.0, -0.55); posar(o, bvh, -0.012, 0.012, -0.001); o.location.z += 0.001
    elif piezas:
        for o, dens, g in piezas:
            if dens:
                v = volumen(o) * dens; k = (g / v) ** (1 / 3); o.scale = (k, k, k); bpy.context.view_layer.update(); print(cual, 'salía', round(v), 'g; escala', round(k, 3), 'medidas', [round(x * 100, 1) for x in o.dimensions], 'cm')
            posar(o, bvh, *{'pan': (0.0, 0.016), 'pollo': (-0.003, 0.004), 'ternera': (-0.004, 0.010), 'salmon': (-0.005, 0.010), 'patata': (-0.004, 0.006), 'aguacate': (-0.004, 0.004), 'queso': (-0.006, 0.004)}.get(cual, (0, 0)))
    escena((res, res), muestras, pos=(0.03, -0.220, 0.405), hacia=(0.006, 0.047, 0.016), lente=78); dibujar(ruta or f'f_{cual}.png')
if __name__ == '__main__':
    a = sys.argv[1:]; res = int(a[0]); mu = int(a[1])
    for c in a[2:]:
        try: foto(c, res, mu)
        except Exception as e:
            import traceback; print('FALLO', c); traceback.print_exc()
