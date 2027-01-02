"""El resto del repositorio de porciones: cada alimento, a tamaño real sobre la misma mano. Los gramos son los de alimentos.txt."""
from comida import *
import comida, bmesh
PI = math.pi
# ---------- Herramientas
def pinta(nombre, cols, esc=40, rug=0.5, sss=0.2, radio=(1, .8, .5), prof=0.002, rel=0.3, dist=0.0006, det=4, esp=0.45, coat=0.0, escr=None, estira=None):
    """Material con dos o más tonos mezclados por ruido y un relieve fino."""
    m = material(nombre, cols[-1], rug, sss, radio, prof, esp, coat=coat); n, l = nodos(m); a = ruido(n, l, esc, det)
    if estira: mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = estira; t = n.new('ShaderNodeTexCoord'); l.new(t.outputs['Object'], mp.inputs['Vector']); l.new(mp.outputs['Vector'], a.inputs['Vector'])
    k = len(cols); r = rampa(n, l, a.outputs['Fac'], [(0.32 + 0.38 * i / max(1, k - 1), c) for i, c in enumerate(cols)]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color'])
    if rel: b = ruido(n, l, escr or esc * 5, 4); relieve(m, b.outputs['Fac'], rel, dist)
    return m
def por_atributo(m, nombre, cols, sucio=0.0, esc=60):
    """Colorea según un dato guardado en cada vértice (0 a 1)."""
    n, l = nodos(m); at = n.new('ShaderNodeAttribute'); at.attribute_name = nombre; sal = at.outputs['Fac']
    if sucio: a = ruido(n, l, esc, 4); q = n.new('ShaderNodeMath'); q.operation = 'MULTIPLY_ADD'; q.inputs[1].default_value = sucio; q.inputs[2].default_value = -sucio / 2; l.new(a.outputs['Fac'], q.inputs[0]); s = n.new('ShaderNodeMath'); l.new(sal, s.inputs[0]); l.new(q.outputs[0], s.inputs[1]); sal = s.outputs[0]
    r = rampa(n, l, sal, cols); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); return m
def dato(o, nombre, xs):
    A = o.data.attributes.new(nombre, 'FLOAT', 'POINT')
    for i, x in enumerate(xs): A.data[i].value = x
def bola(nombre, m, rx, ry, rz, sub=4, bulto=0.0, f=2.0, sem=0.0, forma=None):
    o = esfera(nombre, m, sub)
    for v in o.data.vertices:
        c = v.co.copy(); k = 1 + bulto * noise.noise(c * f + Vector((sem, sem * 2, 1)))
        if forma: c = Vector(forma(c))
        v.co = Vector((c.x * rx, c.y * ry, c.z * rz)) * k
    o.location = (0, 0, -1); return o
def tubo_curvo(nombre, m, eje, radio, k=16, n=24, tapa=True, aplana=1.0):
    """Cuerpo que sigue una línea: eje(u) da el punto y radio(u) el grosor."""
    V, F = [], []; P = [Vector(eje(j / n)) for j in range(n + 1)]; up = Vector((0, 0, 1))
    for j, p in enumerate(P):
        d = (P[min(n, j + 1)] - P[max(0, j - 1)]).normalized(); a = d.cross(up); a = a.normalized() if a.length > 1e-4 else Vector((1, 0, 0)); b = a.cross(d).normalized(); r = radio(j / n)
        for i in range(k): t = 2 * PI * i / k; V.append(p + a * r * math.cos(t) + b * r * aplana * math.sin(t))
    for j in range(n):
        for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i))
    if tapa: F += [tuple(range(k))[::-1], tuple(n * k + i for i in range(k))]
    o = objeto(nombre, V, F, m); o.location = (0, 0, -1); return o
def disco(nombre, m, r, h, lado=None, k=64, bisel=0.0008, forma=lambda t: 1.0, onda=0.0, sem=1, anillos=10):
    """Rodaja: dos caras y un canto, con su propio material si hace falta."""
    V, F = [], []
    for s in (1, -1):
        for j in range(anillos + 1):
            q = j / anillos * (1 - bisel / r)
            for i in range(k): t = 2 * PI * i / k; x, y = r * q * forma(t) * math.cos(t), r * q * forma(t) * math.sin(t); V.append((x, y, s * h / 2 + onda * noise.noise(Vector((x * 45, y * 45, sem)))))
    N = (anillos + 1) * k
    for i in range(k): t = 2 * PI * i / k; x, y = r * forma(t) * math.cos(t), r * forma(t) * math.sin(t); z = onda * noise.noise(Vector((x * 45, y * 45, sem))); V += [(x, y, h / 2 - bisel + z), (x, y, -h / 2 + bisel + z)]
    for s in (0, 1):
        for j in range(anillos):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s else q[::-1])
    E = 2 * N
    for i in range(k): i2 = (i + 1) % k; F += [(anillos * k + i, anillos * k + i2, E + 2 * i2, E + 2 * i), (E + 2 * i, E + 2 * i2, E + 2 * i2 + 1, E + 2 * i + 1), (E + 2 * i + 1, E + 2 * i2 + 1, N + anillos * k + i2, N + anillos * k + i)]
    o = objeto(nombre, V, F, m)
    if lado:
        o.data.materials.append(lado)
        for p in o.data.polygons[-3 * k:]: p.material_index = 1
    bm = bmesh.new(); bm.from_mesh(o.data); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(o.data); bm.free()
    o.location = (0, 0, -1); return o
def taco(nombre, m, x, y, z, bisel=0.002, sub=5, bulto=0.0, f=60, sem=0.0, exp=8):
    """Bloque de cantos suaves."""
    bpy.ops.mesh.primitive_cube_add(size=2); o = bpy.context.object; o.name = nombre; o.data.materials.append(m); s = o.modifiers.new('a', 'SUBSURF'); s.levels = sub; s.subdivision_type = 'SIMPLE'; bpy.ops.object.modifier_apply(modifier='a')
    for v in o.data.vertices:
        c = v.co.copy(); q = (abs(c.x) ** exp + abs(c.y) ** exp + abs(c.z) ** exp) ** (1 / exp); c = c / q * max(abs(c.x), abs(c.y), abs(c.z)); p = Vector((c.x * x / 2, c.y * y / 2, c.z * z / 2)); v.co = p * (1 + bulto * noise.noise(p * f + Vector((sem, 1, 2))))
    for p in o.data.polygons: p.use_smooth = True
    o.location = (0, 0, -1); return o
def prisma(nombre, cara, canto, contorno, h, ondas=0.0, k=90, anillos=8):
    """Rebanada: contorno(t) da el punto del borde."""
    V, F = [], []; B = [Vector(contorno(2 * PI * i / k)) for i in range(k)]
    for s in (1, -1):
        for j in range(anillos + 1):
            for b in B: p = b * (j / anillos) * 0.985; V.append((p.x, p.y, s * h / 2 + ondas * noise.noise(Vector((p.x * 60, p.y * 60, 3)))))
    N = (anillos + 1) * k; E = 2 * N
    for b in B: V += [(b.x, b.y, h / 2 - 0.001), (b.x, b.y, -h / 2 + 0.001)]
    for s in (0, 1):
        for j in range(anillos):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s else q[::-1])
    for i in range(k): i2 = (i + 1) % k; F += [(anillos * k + i, anillos * k + i2, E + 2 * i2, E + 2 * i), (E + 2 * i, E + 2 * i2, E + 2 * i2 + 1, E + 2 * i + 1), (E + 2 * i + 1, E + 2 * i2 + 1, N + anillos * k + i2, N + anillos * k + i)]
    o = objeto(nombre, V, F, cara); o.data.materials.append(canto)
    for p in o.data.polygons[-3 * k:]: p.material_index = 1
    bm = bmesh.new(); bm.from_mesh(o.data); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(o.data); bm.free()
    o.location = (0, 0, -1); return o
def hoja(nombre, m, L, W, curva=0.25, onda=0.0015, dientes=0.0, sem=0, punta=1.0, nl=18, nw=8):
    V, F = [], []
    for j in range(nl + 1):
        u = j / nl; w = W / 2 * max(0.02, math.sin(PI * min(1, u ** punta)) ** 0.75) * (1 + dientes * math.sin(u * 60 + sem))
        for i in range(nw + 1): s = i / nw * 2 - 1; x = s * w; y = u * L; V.append((x, y, curva * L * (u - 0.5) ** 2 * 1.4 + 0.10 * W * abs(s) ** 1.5 + onda * noise.noise(Vector((x * 130, y * 130, sem))) * (0.3 + abs(s))))
    for j in range(nl):
        for i in range(nw): a = j * (nw + 1) + i; F.append((a, a + 1, a + nw + 2, a + nw + 1))
    o = objeto(nombre, V, F, m); d = o.modifiers.new('g', 'SOLIDIFY'); d.thickness = 0.0005; bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(o.evaluated_get(dg)); o.modifiers.clear(); o.data = me
    dato(o, 'nervio', [max(0, 1 - abs(v.co.x) / (W * 0.035)) for v in me.vertices]); o.location = (0, 0, -1); return o
def envoltura(o, n=46):
    """Forma convexa con pocas caras, para que la caída no tarde una eternidad."""
    V = [v.co.copy() for v in o.data.vertices]; P = set()
    for i in range(n): z = 1 - 2 * (i + .5) / n; r = math.sqrt(1 - z * z); t = i * 2.39996; d = Vector((r * math.cos(t), r * math.sin(t), z)); P.add(max(range(len(V)), key=lambda k: V[k].dot(d)))
    bm = bmesh.new(); vs = [bm.verts.new(V[i]) for i in P]; bmesh.ops.convex_hull(bm, input=vs); me = bpy.data.meshes.new('basto'); bm.to_mesh(me); bm.free(); q = bpy.data.objects.new('basto', me); bpy.context.collection.objects.link(q); q.location = (0, 0, -1); return q
def pila(H, protos, n, deja, c=(-0.004, 0.010), a=0.053, b=0.060, alto=0.075, paso=0.0065, cuadros=150, giro=None, esc=(0.93, 1.07), fric=0.95, pared=0.3):
    """Deja caer [n] piezas de verdad y se queda con las [deja] que quedan dentro de una cúpula."""
    P = []; cx, cy = c; bastos = [envoltura(o) for o in protos]   # al caer, cada pieza es una forma sencilla; luego se cambia por la buena
    for i in range(n):
        o = copia(bastos[i % len(protos)]); o.location = (cx + R.uniform(-0.6, 0.6) * a, cy + R.uniform(-0.6, 0.6) * b, 0.07 + paso * i); o.rotation_euler = giro() if giro else (R.uniform(0, 6), R.uniform(0, 6), R.uniform(0, 6)); s = R.uniform(*esc); o.scale = (s, s, s); P.append(o)
    k = cuenco(H['bvh'], c, a, b, pared); soltar(P, [k], cuadros, None, fric, 0); bpy.data.objects.remove(k)
    for i, o in enumerate(P): o.data = protos[i % len(protos)].data
    for o in bastos: bpy.data.objects.remove(o)
    cup = lambda q: q.z - alto * math.sqrt(max(0, 1 - ((q.x - cx) / (a * 1.25)) ** 2 - ((q.y - cy) / (b * 1.27)) ** 2))
    orden = sorted(P, key=lambda o: cup(o.matrix_world.translation))
    for o in orden[deja:]: bpy.data.objects.remove(o)
    for o in protos: o.hide_render = True
    return orden[:deja]
def granos(H, protos, ml, n, capas, paso, dentro, c=(-0.004, 0.012), a=0.054, b=0.063, inclina=0.3, sep=0.0, aplastar=0.72):
    """Montón de piezas pequeñas: relleno por dentro y piezas sueltas por fuera, sin pisarse si se pide [sep]."""
    antes = set(bpy.data.objects); p = protos[0]; monton(H['bvh'], c, a, b, ml, p, n, capas, paso, inclina, dentro, aplastar); nuevas = [o for o in bpy.data.objects if o not in antes and o.data == p.data]; puestas = {}
    for i, o in enumerate(nuevas):
        o.data = protos[i % len(protos)].data; t = o.matrix_world.translation if o.matrix_world.translation.length else o.location
        if sep:
            g = tuple(int(math.floor(x / sep)) for x in t)
            if any((q - t).length < sep for d in np.ndindex(3, 3, 3) for q in puestas.get((g[0] + d[0] - 1, g[1] + d[1] - 1, g[2] + d[2] - 1), [])): bpy.data.objects.remove(o); continue
            puestas.setdefault(g, []).append(t.copy())
    for o in protos: o.hide_render = True
def todo_de(o): return [o] + list(o.children)
def a_la_mano(H, o, x, y, rot=(0, 0, 0), dentro=0.0012, sobre=()):
    """Posa una pieza sobre la mano y sobre lo que ya haya."""
    bvh = H['bvh']
    if sobre: bvh, _ = arbol(H['malla'], *[q for s in sobre for q in todo_de(s)])
    o.rotation_euler = rot; o.location = (x, y, 0.3); bpy.context.view_layer.update(); _, V = arbol(*todo_de(o)); h = [(v.z - z) for v in V for z in [altura(bvh, v.x, v.y)] if z is not None]; o.location.z -= min(h) + dentro; bpy.context.view_layer.update(); return o
def a_la_mesa(H, o, x, y, rot=(0, 0, 0)):
    o.rotation_euler = rot; o.location = (x, y, 0); bpy.context.view_layer.update(); _, V = arbol(*todo_de(o)); o.location.z = H['suelo'] - min(v.z for v in V); bpy.context.view_layer.update(); return o
def pesar(o, g, dens):
    k = (g / (volumen(o) * dens)) ** (1 / 3); o.scale = (k, k, k); bpy.context.view_layer.update(); print(o.name, 'escala', round(k, 2), [round(x * 100, 1) for x in o.dimensions], 'cm'); return o
def gemela(o):
    c = copia(o); c.scale = o.scale
    for h in o.children: q = copia(h); q.parent = c; q.matrix_local = h.matrix_local.copy()
    return c
def repartir(H, o, sitios):
    """La primera en la mano y las demás al lado, en la mesa."""
    P = []
    for i, (d, x, y, rot) in enumerate(sitios): q = o if i == 0 else gemela(o); P.append(a_la_mano(H, q, x, y, rot, 0.002, P) if d else a_la_mesa(H, q, x, y, rot))
    return P
def bol(ml, m, r=0.056, h=0.045, colmo=0.0, onda=0.0, color=(0.90, 0.89, 0.86), lleno=None, remolino=0.0):
    """Un bol de loza con [ml] dentro. Devuelve (bol, radio de la superficie, altura de la superficie)."""
    lz = material('loza', color, 0.18, 0.1, esp=0.5, coat=0.4); k, nr = 96, 24; per = lambda q: h * max(0.0, (q - 0.38) / 0.62) ** 1.75 if q > 0.38 else 0.0; V, F = [], []
    for s in (0, 1):
        for j in range(nr + 1):
            q = j / nr
            for i in range(k): t = 2 * PI * i / k; rr = (r - (0.0028 if s == 0 else 0)) * q; V.append((rr * math.cos(t), rr * math.sin(t), per(q) + (0.0035 if s == 0 else 0) * (1 - q ** 8)))
    N = (nr + 1) * k
    for s in (0, 1):
        for j in range(nr):
            for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s == 0 else q[::-1])
    for i in range(k): F.append((nr * k + i, nr * k + (i + 1) % k, N + nr * k + (i + 1) % k, N + nr * k + i))
    o = objeto('bol', V, F, lz); ri = r - 0.0028
    def vol(z): return sum(2 * PI * (ri * q) * max(0, z - per(q) - 0.0035) * (ri / 200) for q in np.linspace(0.0025, 0.9975, 200)) * 1e6
    lo, hi = 0.0, h
    for _ in range(30): z = (lo + hi) / 2; lo, hi = (z, hi) if vol(z) < ml else (lo, z)
    q1 = next((q for q in np.linspace(0, 1, 400) if per(q) + 0.0035 * (1 - q ** 8) > z), 1.0); rs = ri * q1 + 0.0004; V, F = [(0, 0, z + colmo)], []; nj = 40
    for j in range(1, nj + 1):
        u = j / nj
        for i in range(k): t = 2 * PI * i / k; x, y = rs * u * math.cos(t), rs * u * math.sin(t); V.append((x, y, z + colmo * (1 - u * u) + onda * noise.noise(Vector((x * 55, y * 55, 7))) * (1 - u ** 6) + remolino * math.sin(u * 15 - t * 2) * (1 - u ** 3) * min(1, u * 4)))
    F += [(0, 1 + i, 1 + (i + 1) % k) for i in range(k)] + [(1 + j * k + i, 1 + (j + 1) * k + i, 1 + (j + 1) * k + (i + 1) % k, 1 + j * k + (i + 1) % k) for j in range(nj - 1) for i in range(k)]
    if m: s = objeto('dentro', V, F, m); s.parent = o
    print('bol hasta', round(z * 100, 1), 'de', round(h * 100, 1), 'cm; radio', round(rs * 100, 1)); o.location = (0, 0, -1); return o, rs, z
def cucharada(H, m, colmo, onda=0.0006, rot=-0.55):
    """La misma cuchara sopera del aceite, llena de otra cosa y colmada."""
    o = cuchara(H); liq = next(c for c in o.children if c.name.startswith('aceite')); liq.data.materials.clear(); liq.data.materials.append(m); A, B = 0.0245, 0.0365; k, nr = 64, 16
    for j in range(nr + 1):
        for i in range(k): v = liq.data.vertices[j * k + i]; r = j / nr; v.co.z = -0.0008 + colmo * (1 - r ** 2.6) + onda * 2 * noise.noise(Vector((v.co.x * 90, v.co.y * 90, 2))) * (1 - r ** 4)
    liq.data.update(); bpy.context.view_layer.update(); print('cucharada de', round(volumen(liq), 1), 'ml'); a_la_mano(H, o, -0.012, 0.012, (0, 0, rot), -0.001); return o
def girada(nombre, m, perfil, k=72, n=48, lob=None):
    """Cuerpo de revolución: perfil(u) da (radio, altura)."""
    V, F = [], []
    for j in range(n + 1):
        r, z = perfil(j / n)
        for i in range(k): t = 2 * PI * i / k; q = r * (lob(t, j / n) if lob else 1); V.append((q * math.cos(t), q * math.sin(t), z))
    for j in range(n):
        for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i))
    F += [tuple(range(k))[::-1], tuple(n * k + i for i in range(k))]; o = objeto(nombre, V, F, m); o.location = (0, 0, -1); return o
def redonda(nombre, m, R0, chata=0.92, hoyo=0.0, hoyo2=0.0, sigma=0.3, bulto=0.01, sem=1, lob=None, forma=None):
    """Fruta redonda con su hoyuelo arriba y abajo."""
    o = esfera(nombre, m, 6)
    for v in o.data.vertices:
        c = v.co.copy(); ro = math.hypot(c.x, c.y); t = math.atan2(c.y, c.x); k = 1 + bulto * noise.noise(c * 1.6 + Vector((sem, 0, 0))) + (lob(t, c.z) if lob else 0); z = c.z * chata
        if c.z > 0: z -= hoyo * math.exp(-(ro / sigma) ** 2)
        else: z += hoyo2 * math.exp(-(ro / sigma) ** 2)
        q = forma(c.z) if forma else 1.0; v.co = Vector((c.x * q * k, c.y * q * k, z * k)) * R0
    dato(o, 'alto', [(v.co.z / R0 / chata + 1) / 2 for v in o.data.vertices]); o.location = (0, 0, -1); return o
def rabo(padre, z, L=0.016, r=0.0012, col=(0.20, 0.12, 0.05), dobla=0.005):
    m = pinta('rabo', [tuple(x * 0.6 for x in col), col], 300, 0.7, 0, rel=0.4); t = tubo_curvo('rabo', m, lambda u: (dobla * u * u, 0, u * L), lambda u: r * (1 + 0.5 * u ** 3), 10, 10); t.location = (0, 0, z); t.parent = padre; return t
LISA = dict(cerrar=(6, 13, 9), pulgar=16, hueco=4)

# ---------- Hidratos
def arroz_integral(H):
    m = pinta('integral', [(0.50, 0.33, 0.17), (0.66, 0.47, 0.27), (0.76, 0.60, 0.38)], 300, 0.42, 0.25, (1, .8, .5), 0.0015, 0.2, 0.0002); o = bola('grano', m, 0.0036, 0.00122, 0.00116, 3); granos(H, [o], 235, 1700, 3, 0.0019, material('d', (0.42, 0.29, 0.16), 0.7), inclina=0.24)
def hebras(H, m, r, n, ml, a=0.052, b=0.058, aplana=1.0, c=(-0.004, 0.010)):
    """Nido de pasta larga: cada hebra da vueltas y se apoya en una cúpula."""
    cx, cy = c; borde = np.mean([altura(H['bvh'], cx + a * .9 * math.cos(t), cy + b * .9 * math.sin(t), 0) for t in np.linspace(0, 6.28, 24)]); h = ml * 1e-6 / (a * b * PI * 0.62)
    def Z(x, y): q = min(1, math.hypot((x - cx) / a, (y - cy) / b)); return max(borde + h * max(0, 1 - q ** 2.4) ** 0.62, altura(H['bvh'], x, y, 0) + r)
    for s in range(n):
        capa = (s % 4) * r * 1.5; ox, oy = R.gauss(0, 0.30), R.gauss(0, 0.30); rr = R.uniform(0.28, 0.95); f0, g1, g2 = R.uniform(0, 6.28), R.uniform(0, 9), R.uniform(0, 9); ar = R.uniform(3.2, 7.5); ex = R.uniform(0.65, 1.0); gi = R.uniform(0, 3.14)
        def eje(u):
            t = f0 + ar * u; q = rr * (1 + 0.22 * math.sin(2.3 * t + g1) + 0.10 * math.sin(5.1 * t + g2)); X, Y = q * math.cos(t), q * ex * math.sin(t); X, Y = X * math.cos(gi) - Y * math.sin(gi) + ox, X * math.sin(gi) + Y * math.cos(gi) + oy; e = math.hypot(X, Y)
            if e > 1.0: X, Y = X / e * (1 - 0.04 * (e - 1)), Y / e * (1 - 0.04 * (e - 1))
            x, y = cx + a * X, cy + b * Y; return (x, y, Z(x, y) - capa + r * (0.9 * math.sin(3.7 * t + g2)))
        o = tubo_curvo('hebra', m, eje, lambda u: r, 10, 110, aplana=aplana); o.location = (0, 0, 0)
    V, F = [], []; g = np.linspace(-1, 1, 50); V = [(cx + a * u * .93, cy + b * v * .93, Z(cx + a * u * .93, cy + b * v * .93) - r * 5.5) for v in g for u in g]; F = [(j * 50 + i, j * 50 + i + 1, (j + 1) * 50 + i + 1, (j + 1) * 50 + i) for j in range(49) for i in range(49) if all(g[p] ** 2 + g[q] ** 2 < 1 for p, q in ((i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1)))]; objeto('dentro', V, F, m)
def espaguetis(H): hebras(H, pinta('espagueti', [(0.84, 0.60, 0.25), (0.93, 0.74, 0.38)], 25, 0.33, 0.35, (1, .75, .35), 0.002, 0.05), 0.00115, 230, 190)
def fideos_arroz(H): hebras(H, pinta('fideo', [(0.86, 0.83, 0.76), (0.94, 0.92, 0.86)], 25, 0.28, 0.45, (1, .95, .85), 0.002, 0.03), 0.0009, 300, 215, aplana=0.7)
def cuscus(H):
    m = pinta('cuscus', [(0.72, 0.50, 0.20), (0.88, 0.68, 0.34), (0.94, 0.78, 0.46)], 260, 0.55, 0.3, (1, .8, .4), 0.001, 0.2, 0.0002); P = [bola(f'g{i}', m, 0.0011 * k, 0.0009 * k, 0.0009 * k, 2, 0.35, 2, i) for i, k in enumerate((1, 0.8, 1.25, 1.1))]; granos(H, P, 285, 4200, 3, 0.0013, material('d', (0.66, 0.46, 0.20), 0.8), inclina=1.0)
def quinoa(H):
    m = pinta('quinoa', [(0.70, 0.50, 0.24), (0.86, 0.68, 0.38)], 320, 0.42, 0.25, (1, .9, .6), 0.0015, 0.1, 0.0001); cola = material('cola', (0.95, 0.91, 0.80), 0.5, 0.2)
    o = bola('g', m, 0.00112, 0.00112, 0.00085, 3); an = tubo_curvo('a', cola, lambda u: (0.00118 * math.cos(5.3 * u), 0.00118 * math.sin(5.3 * u), 0.0003 * u), lambda u: 0.00022, 6, 20); an.location = (0, 0, -1); bpy.ops.object.select_all(action='DESELECT'); an.select_set(True); o.select_set(True); bpy.context.view_layer.objects.active = o; bpy.ops.object.join(); granos(H, [o], 290, 4200, 3, 0.0013, material('d', (0.68, 0.55, 0.34), 0.8), inclina=0.9)
def bulgur(H):
    m = pinta('bulgur', [(0.46, 0.27, 0.10), (0.66, 0.44, 0.20), (0.78, 0.58, 0.32)], 240, 0.5, 0.25, (1, .7, .4), 0.001, 0.2, 0.0002); P = [bola(f'g{i}', m, 0.0019 * k, 0.0013, 0.0011, 2, 0.5, 1.6, i * 3) for i, k in enumerate((1, 0.75, 1.2, 0.9))]; granos(H, P, 300, 2700, 3, 0.0017, material('d', (0.48, 0.31, 0.14), 0.8), inclina=0.7)
def gnocchi(H):
    m = pinta('gnocchi', [(0.80, 0.63, 0.36), (0.90, 0.77, 0.52)], 60, 0.55, 0.35, (1, .85, .5), 0.003, 0.25, 0.0004); o = esfera('g', m, 5)
    for v in o.data.vertices: c = v.co.copy(); q = (abs(c.x) ** 2.6 + abs(c.y) ** 3.2 + abs(c.z) ** 2.4) ** (1 / 2.7); c /= q; v.co = Vector((c.x * 0.0088, c.y * 0.0145, c.z * 0.0078)) * (1 + 0.045 * math.cos(c.y * 15) * (1 if c.z > -0.2 else 0.2)) * (1 + 0.04 * noise.noise(c * 2))
    o.location = (0, 0, -1); print('ñoqui', round(volumen(o) * 1.12, 1), 'g'); pila(H, [o], 36, 22, a=0.043, b=0.048, alto=0.065, paso=0.008)
def boniato(H):
    m = pinta('boniato', [(0.20, 0.045, 0.022), (0.34, 0.090, 0.040), (0.46, 0.160, 0.070)], 42, 0.65, 0.04, (1, .5, .3), 0.002, 0.45, 0.0008, 6, escr=220); o = esfera('boniato', m, 6)
    for v in o.data.vertices: c = v.co.copy(); af = 1 - 0.42 * abs(c.y) ** 2.6; v.co = Vector((c.x * 0.0285 * af + 0.006 * (c.y ** 2 - 0.4), c.y * 0.078, c.z * 0.0265 * af)) * (1 + 0.09 * noise.noise(c * 1.5 + Vector((8, 1, 2))) + 0.02 * noise.noise(c * 7))
    pesar(o, 225, 1.05); a_la_mano(H, o, 0.000, 0.022, (0.03, 0, 0.5))
def rebanada_molde(t, l=0.052):
    x, y = math.cos(t), math.sin(t); q = (abs(x) ** 7 + abs(y) ** 7) ** (1 / 7); x, y = x / q * l, y / q * l; return Vector((x * (1 + 0.07 * max(0, y / l) ** 3), y + (0.006 * (1 - (x / l) ** 2) if y > 0 else 0), 0))
def pan_integral(H):
    mi = pinta('miga', [(0.34, 0.20, 0.10), (0.56, 0.37, 0.20), (0.66, 0.47, 0.28)], 420, 0.85, 0.1, rel=0.9, dist=0.0014, escr=520); co = pinta('corteza', [(0.16, 0.07, 0.025), (0.30, 0.14, 0.055)], 50, 0.6, 0.05, rel=0.3); o = prisma('rebanada', mi, co, rebanada_molde, 0.0098, 0.0006); P = []
    for i, (x, y, g) in enumerate([(0.000, 0.016, 0.30), (-0.003, 0.018, 0.16), (-0.005, 0.021, 0.02), (-0.006, 0.025, -0.14)]): q = o if i == 0 else copia(o); P.append(a_la_mano(H, q, x, y, (0, 0, g), 0.0008 if i == 0 else 0.0002, P))
def cuarto(nombre, m, r, sem=1):
    """Una tortilla doblada en cuatro."""
    P = None; V, F = [], []; n, k = 20, 30
    for c in range(4):
        for j in range(n + 1):
            for i in range(k + 1): t = (PI / 2) * i / k; q = r * j / n * (1 - 0.012 * c); x, y = q * math.cos(t), q * math.sin(t); d = min(x, y) if c in (1, 2) else x; V.append((x, y, 0.0021 * c + 0.0015 * min(1, math.hypot(x, y) / 0.03) * (c % 2) + 0.0016 * noise.noise(Vector((x * 30, y * 30, sem + c * 0.25)))))
    N = (n + 1) * (k + 1)
    for c in range(4):
        for j in range(n):
            for i in range(k): a = c * N + j * (k + 1) + i; F.append((a, a + 1, a + k + 2, a + k + 1))
    o = objeto(nombre, V, F, m); d = o.modifiers.new('g', 'SOLIDIFY'); d.thickness = 0.0016; bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); o.data = bpy.data.meshes.new_from_object(o.evaluated_get(dg)); o.modifiers.clear(); return o
def torta(nombre, base, tueste, esc):
    """Masa clara con manchas de plancha."""
    m = pinta(nombre, [base, tuple(x * 0.93 for x in base)], 30, 0.7, 0.2, rel=0.3, dist=0.0006, escr=300); n, l = nodos(m); a = ruido(n, l, esc, 5, dist=0.4); r = rampa(n, l, a.outputs['Fac'], [(0.56, (0, 0, 0)), (0.70, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; b = n['Principled BSDF'].inputs['Base Color']; l.new(b.links[0].from_socket, mx.inputs['A']); mx.inputs['B'].default_value = (*tueste, 1); l.new(r.outputs['Color'], mx.inputs['Factor']); l.new(mx.outputs['Result'], b); return m
def tortilla_trigo(H):
    m = torta('tortilla', (0.88, 0.76, 0.56), (0.46, 0.25, 0.10), 75); a = cuarto('t', m, 0.096); b = cuarto('t2', m, 0.096, 4); a_la_mano(H, a, -0.046, -0.035, (0, 0, 0.12)); a_la_mano(H, b, -0.040, -0.030, (0, 0, -0.10), 0.0004, [a])
def tortilla_maiz(H):
    m = torta('maiz', (0.86, 0.62, 0.24), (0.42, 0.22, 0.07), 90); P = []
    for i, (x, y) in enumerate([(0.004, 0.012), (-0.003, 0.018), (-0.008, 0.012), (-0.003, 0.022)]): P.append(a_la_mano(H, disco(f't{i}', m, 0.060, 0.0021, onda=0.0035, sem=i * 0.6, forma=lambda t: 1 + 0.008 * math.sin(3 * t)), x, y, (0, 0, i * 1.3), 0.0006, P))
def tortitas_arroz(H):
    m = material('inflado', (0.86, 0.78, 0.62), 0.7, 0.35, (1, .9, .7), 0.002); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 210; l.new(t.outputs['Object'], v.inputs['Vector']); r = rampa(n, l, v.outputs['Distance'], [(0.0, (0.92, 0.86, 0.72)), (0.55, (0.80, 0.69, 0.50)), (0.8, (0.56, 0.42, 0.25))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); iv = n.new('ShaderNodeMath'); iv.operation = 'SUBTRACT'; iv.inputs[0].default_value = 1; l.new(v.outputs['Distance'], iv.inputs[1]); relieve(m, iv.outputs[0], 1.0, 0.0022)
    P = []
    for i in range(7): P.append(a_la_mano(H, disco(f't{i}', m, 0.045, 0.0082, bisel=0.0025, onda=0.001, sem=i, forma=lambda t: 1 + 0.02 * math.sin(5 * t)), -0.003 + R.gauss(0, 0.0022) + (0.018 if i == 6 else 0), 0.014 + R.gauss(0, 0.0022), (0.0 if i < 6 else 0.10, 0.0, i), 0.0005, P))
def copo(nombre, m, sem):
    V, F = [], []; k = 22; n = 5; f = lambda t: 0.0085 * (1 + 0.28 * noise.noise(Vector((math.cos(t) * 1.5, math.sin(t) * 1.5, sem))) + 0.10 * math.sin(5 * t + sem))
    for j in range(n + 1):
        for i in range(k): t = 2 * PI * i / k; q = f(t) * j / n; x, y = q * math.cos(t), q * math.sin(t) * 0.8; V.append((x, y, 26 * (x * x - 0.5 * y * y) + 0.0016 * noise.noise(Vector((x * 300, y * 300, sem)))))
    for j in range(n):
        for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i))
    o = objeto(nombre, V, F, m); d = o.modifiers.new('g', 'SOLIDIFY'); d.thickness = 0.0009; bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); o.data = bpy.data.meshes.new_from_object(o.evaluated_get(dg)); o.modifiers.clear(); o.location = (0, 0, -1); return o
def en_bol(H, o, rs, z, protos, n, h, paso, capas=3, incl=0.7, sep=0.0):
    """Copos u hojas que asoman de un bol ya puesto en la mano."""
    bpy.context.view_layer.update(); c = o.matrix_world.translation; P = []
    for k in range(capas):
        for _ in range(n):
            t, q = R.uniform(0, 6.283), math.sqrt(R.random()); x, y = rs * q * math.cos(t), rs * q * math.sin(t)
            if sep and any(math.hypot(x - a, y - b) < sep for a, b, kk in P if kk == k): continue
            P.append((x, y, k)); p = copia(R.choice(protos)); p.location = (c.x + x, c.y + y, c.z + z + h * (1 - q * q) - k * paso + R.uniform(-.3, .3) * paso); p.rotation_euler = (R.gauss(0, incl), R.gauss(0, incl), R.uniform(0, 6.28))
    for p in protos: p.hide_render = True
def copos_maiz(H):
    m = pinta('copo', [(0.60, 0.25, 0.04), (0.86, 0.50, 0.11), (0.93, 0.64, 0.21)], 110, 0.55, 0.25, (1, .6, .2), 0.001, 0.5, 0.0007, escr=420); P = [copo(f'c{i}', m, i * 2.3) for i in range(5)]; o, rs, z = bol(330, material('d', (0.50, 0.25, 0.06), 0.9), 0.062, 0.050); a_la_mano(H, o, -0.002, 0.014); en_bol(H, o, rs * 0.95, z + 0.004, P, 190, 0.020, 0.0045)
def granola(H):
    av = pinta('avena', [(0.52, 0.30, 0.12), (0.76, 0.54, 0.28)], 300, 0.6, 0.15, rel=0.5); gr = bola('grumo', av, 0.0068, 0.0055, 0.0048, 4, 0.5, 2.5, 3); g2 = bola('grumo2', av, 0.0050, 0.0062, 0.0042, 4, 0.55, 3, 8); cp = disco('copo', av, 0.0042, 0.0011, k=20, anillos=3, onda=0.001); al = almendra_malla(); al.location = (0, 0, -1); pa = bola('pasa', pinta('pasa', [(0.055, 0.020, 0.018), (0.15, 0.055, 0.035)], 200, 0.45, 0.1, rel=0.8, dist=0.0012, escr=260), 0.0058, 0.0042, 0.0035, 4, 0.5, 3.5, 2)
    granos(H, [gr, cp, g2, cp, gr, cp, pa, g2, cp, al, cp, g2], 190, 420, 3, 0.0035, material('d', (0.48, 0.30, 0.14), 0.9), a=0.050, b=0.056, inclina=0.6, sep=0.0052)
def lentejas(H):
    m = pinta('lenteja', [(0.18, 0.085, 0.030), (0.33, 0.175, 0.065), (0.46, 0.275, 0.115)], 150, 0.4, 0.15, (1, .6, .3), 0.001, 0.15, 0.0003); o = bola('l', m, 0.0033, 0.0033, 0.0014, 4); granos(H, [o], 265, 1150, 3, 0.0022, material('d', (0.20, 0.11, 0.045), 0.8), inclina=0.45, sep=0.0036)
def garbanzos(H):
    m = pinta('garbanzo', [(0.72, 0.47, 0.19), (0.86, 0.64, 0.33)], 120, 0.42, 0.35, (1, .8, .4), 0.002, 0.2, 0.0004)
    def f(c): a = math.atan2(c.y, c.x); q = 1 - 0.07 * math.exp(-((abs(c.y)) / 0.16) ** 2) * (1 if c.x < 0.3 else 0) ; k = 0.26 * max(0, c.x) ** 9; return (c.x * (1 + k), c.y * q, c.z * q)
    P = [bola(f'g{i}', m, 0.0061, 0.0056, 0.0055, 4, 0.10, 2.2, i * 4, f) for i in range(3)]; print('garbanzo', round(volumen(P[0]) * 1.08, 2), 'g'); pila(H, P, 235, 185, a=0.050, b=0.056, alto=0.070, paso=0.0028, cuadros=170)
def alubias(H):
    m = pinta('alubia', [(0.80, 0.72, 0.56), (0.90, 0.85, 0.72)], 90, 0.35, 0.4, (1, .9, .7), 0.002, 0.08, 0.0003); f = lambda c: (c.x + 0.34 * c.y * c.y - 0.12, c.y, c.z); P = [bola(f'a{i}', m, 0.0046, 0.0080, 0.0042, 4, 0.06, 2, i * 3, f) for i in range(3)]; print('alubia', round(volumen(P[0]) * 1.1, 2), 'g'); pila(H, P, 300, 252, a=0.052, b=0.059, alto=0.075, paso=0.0026, cuadros=170)
def maiz(H):
    m = pinta('maiz', [(0.86, 0.50, 0.03), (0.97, 0.69, 0.08)], 130, 0.28, 0.35, (1, .7, .2), 0.002, 0.08, 0.0003)
    def f(c): q = (abs(c.x) ** 3 + abs(c.y) ** 3 + abs(c.z) ** 3) ** (1 / 3); c = c / q; return (c.x * (1 + 0.25 * c.y), c.y, c.z * (1 + 0.15 * c.y))
    P = [bola(f'm{i}', m, 0.0040, 0.0046, 0.0028, 3, 0.10, 2, i * 3, f) for i in range(3)]; granos(H, P, 205, 900, 3, 0.0038, material('d', (0.66, 0.40, 0.04), 0.7), a=0.050, b=0.056, inclina=0.8, sep=0.0066)
def guisantes(H):
    m = pinta('guisante', [(0.16, 0.34, 0.045), (0.28, 0.50, 0.085)], 110, 0.36, 0.35, (.6, 1, .3), 0.002, 0.15, 0.0005); P = [bola(f'g{i}', m, 0.0044, 0.0042, 0.0042, 4, 0.08, 2.5, i * 3) for i in range(3)]; granos(H, P, 200, 1000, 3, 0.0042, material('d', (0.12, 0.25, 0.04), 0.7), a=0.050, b=0.056, inclina=1.5, sep=0.0078)
def manzana(H):
    m = material('manzana', rug=0.28, sss=0.12, radio=(1, .4, .2), escala=0.003, coat=0.25); n, l = nodos(m); a = ruido(n, l, 1, 5); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (90, 90, 14); t = n.new('ShaderNodeTexCoord'); l.new(t.outputs['Object'], mp.inputs['Vector']); l.new(mp.outputs['Vector'], a.inputs['Vector']); r = rampa(n, l, a.outputs['Fac'], [(0.30, (0.34, 0.012, 0.016)), (0.55, (0.52, 0.030, 0.026)), (0.74, (0.74, 0.30, 0.09))]); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'alto'; q = rampa(n, l, at.outputs['Fac'], [(0.80, (0, 0, 0)), (0.98, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(q.outputs['Color'], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); mx.inputs['B'].default_value = (0.66, 0.52, 0.12, 1); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color'])
    o = redonda('manzana', m, 0.036, 0.88, 0.34, 0.24, 0.30, 0.03, 3, lambda t, z: 0.018 * math.cos(5 * t) * max(0, -z), lambda z: 1 + 0.07 * z); pesar(o, 185, 0.85); rabo(o, 0.036 * 0.52, 0.020); repartir(H, o, [(1, -0.002, 0.014, (-0.25, 0.1, 0)), (0, 0.100, 0.120, (-0.35, 0.3, 2))])
def naranja_m(nombre, c1, c2, poro=420):
    m = pinta(nombre, [c1, c2], 22, 0.38, 0.2, (1, .5, .15), 0.003, 0); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = poro; l.new(t.outputs['Object'], v.inputs['Vector']); relieve(m, v.outputs['Distance'], 0.45, 0.0009); return m
def ombligo(o, z, r=0.0035, col=(0.22, 0.26, 0.08)):
    d = disco('ombligo', pinta('omb', [tuple(x * .6 for x in col), col], 400, 0.8, 0, rel=0.6), r, 0.0012, k=20, anillos=3, forma=lambda t: 1 + 0.2 * math.cos(5 * t)); d.location = (0, 0, z); d.parent = o
def naranja(H):
    o = redonda('naranja', naranja_m('naranja', (0.90, 0.30, 0.012), (0.96, 0.40, 0.025)), 0.037, 0.95, 0.05, 0.03, 0.14, 0.02, 4); pesar(o, 185, 0.92); ombligo(o, 0.037 * 0.905); repartir(H, o, [(1, -0.002, 0.014, (-0.3, 0.2, 0)), (0, 0.108, 0.128, (-0.5, 0.3, 2)), (0, 0.112, -0.020, (0.3, 0.6, 1))])
def mandarina(H):
    o = redonda('mandarina', naranja_m('mandarina', (0.90, 0.26, 0.012), (0.97, 0.38, 0.02), 520), 0.029, 0.78, 0.10, 0.09, 0.22, 0.03, 4, lambda t, z: 0.008 * math.cos(9 * t) * z * z); pesar(o, 92, 0.86); ombligo(o, 0.029 * 0.685, 0.003); repartir(H, o, [(1, -0.026, 0.010, (-0.2, 0.1, 0)), (1, 0.026, 0.006, (-0.3, 0.2, 1)), (1, 0.000, 0.054, (-0.1, 0.1, 2)), (0, 0.100, 0.122, (-0.4, 0.2, 3)), (0, 0.104, -0.026, (-0.2, 0.4, 4))])
def pera(H):
    m = pinta('pera', [(0.42, 0.40, 0.06), (0.60, 0.58, 0.13), (0.72, 0.68, 0.22)], 30, 0.42, 0.2, (.9, 1, .3), 0.003, 0.15, 0.0003, escr=300); n, l = nodos(m); b = n['Principled BSDF'].inputs['Base Color']; v = ruido(n, l, 380, 2); r = rampa(n, l, v.outputs['Fac'], [(0.66, (1, 1, 1)), (0.72, (0.50, 0.34, 0.16))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; mx.blend_type = 'MULTIPLY'; mx.inputs['Factor'].default_value = 0.8; l.new(b.links[0].from_socket, mx.inputs['A']); l.new(r.outputs['Color'], mx.inputs['B']); l.new(mx.outputs['Result'], b)
    o = esfera('pera', m, 6)
    for v in o.data.vertices: c = v.co.copy(); q = 1 - 0.50 / (1 + math.exp(-(c.z - 0.42) * 7)); v.co = Vector((c.x * 0.0335 * q, c.y * 0.0335 * q, (c.z * 1.34 - 0.10 * math.exp(-(math.hypot(c.x, c.y) / 0.25) ** 2) * (1 if c.z > 0 else -1)) * 0.0335 + 0.003)) * (1 + 0.03 * noise.noise(c * 1.5))
    pesar(o, 165, 0.98); rabo(o, 0.0445, 0.020, 0.0014, (0.24, 0.15, 0.06), 0.006); repartir(H, o, [(1, -0.002, 0.012, (-1.25, 0.15, 0.45)), (0, 0.108, 0.105, (-1.35, 0.2, -0.3))])
def melocoton(H):
    m = material('melocoton', rug=0.75, sss=0.25, radio=(1, .5, .3), escala=0.003, esp=0.2); n, l = nodos(m); a = ruido(n, l, 26, 4); r = rampa(n, l, a.outputs['Fac'], [(0.36, (0.60, 0.07, 0.035)), (0.52, (0.86, 0.32, 0.10)), (0.68, (0.95, 0.62, 0.24))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); n['Principled BSDF'].inputs['Sheen Weight'].default_value = 0.35
    o = redonda('melocoton', m, 0.034, 0.95, 0.20, 0.06, 0.24, 0.03, 7, lambda t, z: -0.055 * math.exp(-(t / 0.10) ** 2) * max(0, z + 0.5)); pesar(o, 170, 0.97); repartir(H, o, [(1, -0.002, 0.012, (0.5, 0.0, -1.5)), (0, 0.104, 0.124, (0.5, 0.2, 0.2)), (0, 0.108, -0.020, (0.3, 0.6, 2.6))])
def uvas(H):
    m = pinta('uva', [(0.42, 0.50, 0.11), (0.58, 0.64, 0.20)], 60, 0.20, 0.55, (.8, 1, .4), 0.006, 0.04, 0.0003, coat=0.2); P = [bola(f'u{i}', m, 0.0092, 0.0112, 0.0092, 4, 0.04, 2, i * 3) for i in range(3)]; print('uva', round(volumen(P[0]) * 1.06, 1), 'g'); pila(H, P, 78, 60, a=0.052, b=0.060, alto=0.082, paso=0.006)
def fresas(H):
    m = pinta('fresa', [(0.50, 0.008, 0.010), (0.68, 0.030, 0.022)], 45, 0.25, 0.25, (1, .2, .1), 0.003, 0, coat=0.3); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 230; l.new(t.outputs['Object'], v.inputs['Vector']); q = rampa(n, l, v.outputs['Distance'], [(0.13, (1, 1, 1)), (0.24, (0, 0, 0))]); b = n['Principled BSDF'].inputs['Base Color']; mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(q.outputs['Color'], mx.inputs['Factor']); l.new(b.links[0].from_socket, mx.inputs['A']); mx.inputs['B'].default_value = (0.82, 0.55, 0.16, 1); l.new(mx.outputs['Result'], b); q2 = rampa(n, l, v.outputs['Distance'], [(0.10, (0.1, 0.1, 0.1)), (0.42, (1, 1, 1))]); relieve(m, q2.outputs['Color'], 0.8, 0.0012)
    f = lambda c: (c.x * (1 - 0.34 * max(0, -c.z) ** 1.3 - 0.12 * max(0, c.z) ** 3), c.y * (1 - 0.34 * max(0, -c.z) ** 1.3 - 0.12 * max(0, c.z) ** 3), c.z); ve = pinta('caliz', [(0.10, 0.22, 0.03), (0.20, 0.36, 0.06)], 80, 0.6, 0.2, rel=0.2); P = []
    for i in range(3):
        o = bola(f'f{i}', m, 0.0148, 0.0140, 0.0182, 5, 0.08, 1.6, i * 3, f); hj = []
        for k in range(8): h = hoja('h', ve, 0.0115, 0.0052, 0.5, 0.0005, sem=k, nl=8, nw=4); h.location = (0, 0, 0.0172); h.rotation_euler = (0.10 - 0.35, 0, k * PI / 4); hj.append(h)
        ra = tubo_curvo('r', ve, lambda u: (0.002 * u, 0, 0.0165 + 0.006 * u), lambda u: 0.0009, 8, 6); ra.location = (0, 0, 0); bpy.context.view_layer.update(); o.location = (0, 0, 0); bpy.context.view_layer.update(); bpy.ops.object.select_all(action='DESELECT')
        for h in hj + [ra, o]: h.select_set(True)
        bpy.context.view_layer.objects.active = o; bpy.ops.object.join(); o.location = (0, 0, -1); P.append(o)
    print('fresa', round(volumen(P[0]) * 0.95, 1), 'g'); pila(H, P, 27, 20, a=0.050, b=0.058, alto=0.085, paso=0.013)
def kiwi(H):
    pi = pinta('piel_k', [(0.15, 0.085, 0.030), (0.27, 0.165, 0.065)], 160, 0.9, 0.05, rel=0.9, dist=0.0010, escr=700); ca = material('carne_k', rug=0.25, sss=0.3, radio=(.7, 1, .3), escala=0.003, coat=0.2); n, l = nodos(ca); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'ro'; r = rampa(n, l, at.outputs['Fac'], [(0.16, (0.84, 0.82, 0.55)), (0.24, (0.42, 0.56, 0.10)), (0.60, (0.27, 0.46, 0.035)), (0.95, (0.36, 0.52, 0.09))]); sm = n.new('ShaderNodeAttribute'); sm.attribute_name = 'pepita'; mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(sm.outputs['Fac'], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); mx.inputs['B'].default_value = (0.010, 0.008, 0.006, 1); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color'])
    def medio():
        k, nr = 240, 60; V, F, Ro, Pe = [], [], [], []
        for j in range(25):
            q = j / 24
            for i in range(k): t = 2 * PI * i / k; V.append((0.0232 * math.sin(q * PI / 2) * math.cos(t), 0.0225 * math.sin(q * PI / 2) * math.sin(t), -0.0300 * math.cos(q * PI / 2))); Ro.append(1); Pe.append(0)
        N = 25 * k
        for j in range(nr + 1):
            q = j / nr
            for i in range(k): t = 2 * PI * i / k; V.append((0.0231 * q * math.cos(t), 0.0224 * q * math.sin(t), 0.0005 * (1 - q ** 8))); Ro.append(q + 0.05 * math.cos(t * 30) * (1 if .2 < q < .8 else 0)); fa = (t * 30 / (2 * PI)) % 1; Pe.append(1.0 if abs(fa - .5) < 0.30 and abs(q - (0.36 + 0.07 * ((int(t * 30 / (2 * PI)) * 7) % 3 - 1))) < 0.042 * math.sqrt(max(0, 1 - ((fa - .5) / .3) ** 2)) else 0)
        for j in range(24):
            for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i)[::-1])
        for j in range(nr):
            for i in range(k): F.append((N + j * k + i, N + j * k + (i + 1) % k, N + (j + 1) * k + (i + 1) % k, N + (j + 1) * k + i)[::-1])
        o = objeto('kiwi', V, F, pi); o.data.materials.append(ca); dato(o, 'ro', Ro); dato(o, 'pepita', Pe)
        for p in o.data.polygons[24 * k:]: p.material_index = 1
        o.location = (0, 0, -1); return o
    o = medio(); en = redonda('entero', pi, 0.0232, 0.97, 0.03, 0.03, 0.2, 0.03, 2); 
    for v in en.data.vertices: v.co.y *= 1.28
    for q in (o, en): q.data.transform(Matrix.Scale(1.07, 4))
    ent = [en, copia(en)]; print('kiwi entero', round(volumen(en) * 1.03), 'g con piel'); P = []
    P.append(a_la_mano(H, o, -0.024, 0.006, (0.25, 0.25, 0))); P.append(a_la_mano(H, gemela(o), 0.026, 0.006, (0.3, -0.15, 1.2), sobre=P)); P.append(a_la_mano(H, ent[0], 0.000, 0.056, (0, 0, 1.3), sobre=P)); a_la_mesa(H, ent[1], 0.100, 0.122, (0, 0, 0.6)); a_la_mesa(H, copia(en), 0.102, -0.028, (0, 0, -0.5))
def arandanos(H):
    m = pinta('arandano', [(0.016, 0.022, 0.060), (0.045, 0.058, 0.125), (0.105, 0.125, 0.215)], 75, 0.62, 0.05, rel=0.1, dist=0.0002); f = lambda c: (c.x, c.y, c.z * 0.90 - (0.20 * math.exp(-((math.hypot(c.x, c.y) - 0.10) / 0.16) ** 2) - 0.16 * math.exp(-((math.hypot(c.x, c.y) - 0.34) / 0.07) ** 2)) * (1 if c.z > 0 else 0)); P = [bola(f'a{i}', m, 0.0070, 0.0070, 0.0070, 5, 0.04, 2, i * 2, f) for i in range(3)]; print('arándano', round(volumen(P[0]), 2), 'g'); pila(H, P, 150, 110, a=0.050, b=0.057, alto=0.066, paso=0.004)
def datiles(H):
    m = pinta('datil', [(0.10, 0.028, 0.010), (0.24, 0.085, 0.025), (0.36, 0.15, 0.05)], 42, 0.40, 0.15, (1, .4, .15), 0.002, 0.55, 0.0012, 5, coat=0.08, escr=95, estira=(1.4, 0.35, 1.4)); o = bola('datil', m, 0.0125, 0.0225, 0.0118, 6, 0.10, 2, 3)
    for v in o.data.vertices: c = v.co; t = math.atan2(c.z, c.x); w = noise.noise(Vector((math.cos(t) * 3.4, math.sin(t) * 3.4, c.y * 42))); v.co = Vector((c.x * (1 - 0.11 * math.exp(-(w / 0.10) ** 2)), c.y, c.z * (1 - 0.11 * math.exp(-(w / 0.10) ** 2))))
    pesar(o, 21, 1.15); P = []
    for i, (x, y, g) in enumerate([(-0.024, 0.004, 0.25), (0.002, 0.008, 0.10), (0.027, 0.006, -0.15)]): P.append(a_la_mano(H, o if i == 0 else gemela(o), x, y, (0, i * 1.1, g), sobre=P))
def mango(H):
    m = material('mango_p', rug=0.33, sss=0.2, radio=(1, .6, .2), escala=0.003, coat=0.15); n, l = nodos(m); a = ruido(n, l, 14, 4); r = rampa(n, l, a.outputs['Fac'], [(0.34, (0.58, 0.055, 0.025)), (0.48, (0.82, 0.24, 0.035)), (0.60, (0.90, 0.48, 0.05)), (0.74, (0.42, 0.46, 0.07))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); b = ruido(n, l, 420, 2); relieve(m, b.outputs['Fac'], 0.12, 0.0003)
    o = bola('mango', m, 0.039, 0.053, 0.034, 6, 0.05, 1.3, 2, lambda c: (c.x + 0.16 * c.y * c.y - 0.05, c.y, c.z)); pesar(o, 430, 1.03); rabo(o, 0, 0.004, 0.002).location = (0.004, 0.0528, 0); a_la_mano(H, o, 0.000, 0.022, (0, 0.1, 0.5))
def pina(H):
    ca = material('pina', rug=0.3, sss=0.35, radio=(1, .8, .3), escala=0.003, coat=0.15); n, l = nodos(ca); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'fib'; r = rampa(n, l, at.outputs['Fac'], [(0.1, (0.84, 0.47, 0.035)), (0.5, (0.92, 0.62, 0.09)), (0.95, (0.96, 0.74, 0.20))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color'])
    def aro(sem):
        V, F, Q = [], [], []; k, n_ = 160, 16; r1, r2, h = 0.0125, 0.0455, 0.0145
        P = [(r1 + (r2 - r1) * j / n_, h / 2) for j in range(n_ + 1)] + [(r2 - (r2 - r1) * j / n_, -h / 2) for j in range(n_ + 1)]
        for (q, z) in P:
            for i in range(k): t = 2 * PI * i / k; e = 1 + (0.030 * abs(math.cos(7 * t + sem)) if q > 0.03 else 0); f = 0.5 + 0.32 * math.sin(26 * t + 5 * noise.noise(Vector((math.cos(t) * 3, math.sin(t) * 3, q * 90 + sem)))); V.append((q * e * math.cos(t), q * e * math.sin(t), z + 0.0003 * f * (1 if z > 0 else -1))); Q.append(f)
        m = len(P)
        for j in range(m):
            for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, ((j + 1) % m) * k + (i + 1) % k, ((j + 1) % m) * k + i)[::-1])
        o = objeto('aro', V, F, ca); dato(o, 'fib', Q); o.location = (0, 0, -1); return o
    a, b = aro(0), aro(2); print('rodaja', round(volumen(a) * 0.98), 'g'); a_la_mano(H, a, -0.004, 0.006, (0, 0, 0)); a_la_mano(H, b, 0.004, 0.034, (0.14, 0.03, 1), sobre=[a])
def tajada(nombre, carne, corteza, r, e, ang, piel_g):
    """Tajada en media luna: gajo de un círculo con su corteza."""
    V, F, Ro = [], [], []; n, k = 30, 60
    for s in (1, -1):
        for j in range(n + 1):
            for i in range(k + 1): t = ang * (i / k - 0.5); q = r * (j / n); V.append((q * math.sin(t), q * math.cos(t), s * e / 2 * (0.10 + 0.90 * j / n if piel_g else 1))); Ro.append(j / n)
    N = (n + 1) * (k + 1)
    for s in (0, 1):
        for j in range(n):
            for i in range(k): a = s * N + j * (k + 1) + i; q = (a, a + 1, a + k + 2, a + k + 1); F.append(q if s else q[::-1])
    nc = len(F)
    for i in range(k): a = n * (k + 1) + i; F.append((a, a + 1, N + a + 1, N + a)[::-1])
    nb = len(F)
    for j in range(n):
        for i in (0, k): a = j * (k + 1) + i; F.append((a, a + k + 1, N + a + k + 1, N + a) if i else (a, N + a, N + a + k + 1, a + k + 1))
    o = objeto(nombre, V, F, carne, False); o.data.materials.append(corteza); dato(o, 'ro', Ro)
    for p in o.data.polygons: p.use_smooth = p.index < nc
    for p in o.data.polygons[nc:nb]: p.material_index = 1
    b = o.modifiers.new('b', 'BEVEL'); b.width = 0.0012; b.segments = 2; b.limit_method = 'ANGLE'; o.location = (0, 0, -1); return o
def sandia(H):
    ca = material('sandia', rug=0.35, sss=0.35, radio=(1, .3, .2), escala=0.003, coat=0.1); por_atributo(ca, 'ro', [(0.0, (0.66, 0.035, 0.030)), (0.80, (0.74, 0.070, 0.055)), (0.875, (0.86, 0.62, 0.48)), (0.92, (0.70, 0.78, 0.50)), (0.975, (0.20, 0.34, 0.08))], 0.05, 90); co = pinta('corteza_s', [(0.018, 0.060, 0.012), (0.045, 0.13, 0.025), (0.22, 0.36, 0.10)], 30, 0.35, 0.05, rel=0.05); n, l = nodos(ca); b = ruido(n, l, 260, 4); relieve(ca, b.outputs['Fac'], 0.35, 0.0007)
    o = tajada('sandia', ca, co, 0.118, 0.030, 2.05, False); pe = bola('pepita', material('pep', (0.012, 0.008, 0.006), 0.3), 0.0022, 0.0038, 0.0009, 3); print('tajada', round(volumen(o) * 0.95 * 0.80), 'g de carne')
    for s in (1, -1):
        for i in range(16):
            t = 1.7 * ((i + 0.5) / 16 - 0.5) + R.gauss(0, 0.03); q = 0.118 * (0.52 + 0.20 * (i % 2) + R.gauss(0, 0.03)); p = copia(pe); p.parent = o; p.matrix_local = Matrix.LocRotScale(Vector((q * math.sin(t), q * math.cos(t), s * 0.0149)), Euler((0, 0, -t)), None)
    a_la_mano(H, o, 0.010, -0.040, (0, 0, -0.10))
def melon(H):
    ca = material('melon', rug=0.4, sss=0.4, radio=(.9, 1, .5), escala=0.004, coat=0.1); por_atributo(ca, 'z', [(0.0, (0.92, 0.72, 0.34)), (0.50, (0.90, 0.80, 0.44)), (0.82, (0.68, 0.72, 0.26)), (1.0, (0.28, 0.42, 0.08))], 0.08, 70); co = pinta('piel_m', [(0.05, 0.11, 0.022), (0.15, 0.25, 0.06), (0.42, 0.42, 0.14)], 55, 0.5, 0.05, rel=0.5, dist=0.001, escr=170, estira=(1, .35, 1))
    V, F, Z = [], [], []; n, k = 50, 24; L, W, Hh = 0.093, 0.0265, 0.044   # media luna con la piel abajo
    for j in range(n + 1):
        u = (j / n - 0.5) * 2; a = math.sqrt(max(0.0008, 1 - u * u))
        for i in range(k + 1):
            t = PI * i / k; V.append((-W * a * math.cos(t), u * L, 0.022 * u * u - Hh * a * math.sin(t) * 0.9)); Z.append(1)
        for i in range(k + 1):
            s = 1 - 2 * i / k; p = 1 - abs(s); V.append((W * a * 0.985 * s, u * L * 0.99, 0.022 * u * u + 0.0002 - 0.010 * a * p ** 0.8)); Z.append(abs(s) ** 1.5)
    M = 2 * (k + 1)
    for j in range(n):
        for i in range(k): F.append((j * M + i, j * M + i + 1, (j + 1) * M + i + 1, (j + 1) * M + i))
        for i in range(k): q = j * M + k + 1 + i; F.append((q, q + 1, q + M + 1, q + M))
    o = objeto('melon', V, F, co); o.data.materials.append(ca); dato(o, 'z', Z)
    for p in o.data.polygons: p.material_index = 1 if p.vertices[0] % M > k else 0
    bm = bmesh.new(); bm.from_mesh(o.data); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(o.data); bm.free(); o.location = (0, 0, -1); print('tajada de melón', round(volumen(o) * .97), 'ml'); a_la_mano(H, o, -0.014, 0.022, (0, 0.15, 0.25)); a_la_mano(H, gemela(o), 0.030, 0.020, (0, -0.1, 0.10), sobre=[o])
def miel(H):
    m = material('miel', (0.90, 0.42, 0.03), 0.03, trans=1.0, ior=1.49); n, l = nodos(m); va = n.new('ShaderNodeVolumeAbsorption'); va.inputs['Color'].default_value = (0.90, 0.42, 0.02, 1); va.inputs['Density'].default_value = 130; l.new(va.outputs['Volume'], n['Material Output'].inputs['Volume']); cucharada(H, m, 0.0035, 0.0)

# ---------- Proteína
def carne(H, nombre, cols, contorno, grosor, bulto, sem, g, dentro=None, borde=None, marcas=12, esc=40, rot=0.3, x=-0.003, y=0.008, cortes=(0.22, 0.36), rug=0.5, sss=0.1, aplana=None):
    m = tostada(material(nombre, rug=rug, sss=sss, radio=(1, .6, .3), escala=0.002), *cols, marcas, esc); o = filete(nombre, m, contorno, grosor, bulto, sem)
    if aplana:
        for v in o.data.vertices: v.co.z *= aplana(v.co)
    pesar(o, g, 1.06)
    if dentro: lonchear(o, lambda a, b: [a + (b - a) * q for q in cortes], carne_cortada(nombre + '_d', dentro, borde), 0.25)
    return a_la_mano(H, o, x, y, (0, 0, rot), 0.0015)
ASADO = ((0.13, 0.045, 0.015), (0.52, 0.26, 0.085), (0.84, 0.60, 0.33))
def pavo(H): carne(H, 'pavo', ((0.20, 0.085, 0.030), (0.66, 0.42, 0.19), (0.88, 0.70, 0.45)), lambda t: 0.042 * (1 + 0.20 * math.cos(2 * (t - 1.5)) + 0.07 * math.cos(3 * t + 2)), 0.0165, 0.35, 9, 115, (0.88, 0.75, 0.58), (0.74, 0.52, 0.28), 15, 30, 0.25)
def muslo(H):
    c = ((0.11, 0.030, 0.010), (0.44, 0.16, 0.040), (0.72, 0.38, 0.13)); P = []
    for i, (x, y, g, s) in enumerate([(-0.018, 0.004, 0.5, 5), (0.014, 0.030, -0.25, 12)]):
        m = tostada(material(f'muslo{i}', rug=0.36, sss=0.12, radio=(1, .5, .25), escala=0.002), *c, 0, 60); o = filete(f'muslo{i}', m, lambda t: 0.030 * (1 + 0.28 * math.cos(2 * (t - 1.3)) + 0.13 * math.cos(3 * t + s) + 0.07 * math.cos(5 * t + s * 2)), 0.021, 1.0, s); n, l = nodos(m); pesar(o, 67, 1.05); P.append(a_la_mano(H, o, x, y, (0, 0, g), 0.0015, P))
def picada(H):
    m = tostada(material('burger', rug=0.55, sss=0.05, esp=0.5), (0.040, 0.014, 0.007), (0.16, 0.060, 0.025), (0.30, 0.13, 0.06), 15, 70); n, l = nodos(m); o = filete('burger', m, lambda t: 0.046 * (1 + 0.018 * math.cos(5 * t) + 0.012 * math.cos(9 * t + 1)), 0.021, 0.10, 3, 7)
    for v in o.data.vertices: c = v.co; d = noise.multi_fractal(c * 130, 1.0, 2.1, 3, noise_basis='CELL') if False else noise.noise(c * 190) + 0.6 * noise.noise(c * 420); v.co = c * (1 + 0.030 * d) + Vector((0, 0, 0.0008 * d * (1 if c.z > 0 else -1)))
    pesar(o, 130, 1.05); a_la_mano(H, o, -0.003, 0.012, (0, 0, 0.3))
def medallones(H, nombre, cara, canto, r, h, sitios, forma=lambda t: 1.0, onda=0.0006):
    P = []
    for i, (x, y, g) in enumerate(sitios): P.append(a_la_mano(H, disco(f'{nombre}{i}', cara, r * R.uniform(0.95, 1.05), h, canto, 72, 0.0022, forma, onda, i), x, y, (R.gauss(0, 0.05), R.gauss(0, 0.05), g), 0.001, P))
    print(nombre, round(sum(volumen(p) for p in P) * 1.05), 'g'); return P
def solomillo(H):
    ca = pinta('sol', [(0.54, 0.24, 0.14), (0.70, 0.40, 0.25), (0.78, 0.52, 0.34)], 45, 0.42, 0.15, (1, .6, .5), 0.002, 0.5, 0.0009, escr=330); ct = tostada(material('cs', rug=0.5), (0.045, 0.014, 0.005), (0.17, 0.060, 0.018), (0.36, 0.15, 0.05), 0, 60); medallones(H, 'medallón', ca, ct, 0.0245, 0.0165, [(-0.024, -0.008, 0), (0.024, -0.006, 1), (-0.020, 0.040, 2), (0.022, 0.038, 3)], lambda t: 1 + 0.05 * math.cos(2 * t + 1) + 0.02 * math.cos(3 * t))
def lomo(H):
    c = ((0.15, 0.055, 0.018), (0.58, 0.32, 0.13), (0.85, 0.64, 0.40)); gr = tostada(material('grasa', rug=0.4, sss=0.3), (0.50, 0.28, 0.10), (0.82, 0.62, 0.36), (0.92, 0.80, 0.58), 0, 50); P = []
    f = lambda t: 0.0375 * (1 + 0.16 * math.cos(2 * (t - 1.45)) + 0.07 * math.cos(3 * t - 1.1))
    for i, (x, y, g) in enumerate([(0.006, 0.000, 0.25), (-0.008, 0.030, -0.10)]):
        m = tostada(material(f'lomo{i}', rug=0.48, sss=0.12, radio=(1, .6, .3), escala=0.002), *c, 14, 34); o = filete(f'lomo{i}', m, f, 0.0105, 0.35, 6 + i); o.data.materials.append(gr)
        for p in o.data.polygons: q = p.center; t = math.atan2(q.y, q.x); p.material_index = 1 if math.hypot(q.x, q.y) > f(t) * 0.90 and -0.6 < t < 1.9 else 0
        pesar(o, 60, 1.06); P.append(a_la_mano(H, o, x, y, (0, 0, g), 0.0012, P))
def conejo(H):
    c = ((0.045, 0.012, 0.004), (0.24, 0.078, 0.018), (0.50, 0.22, 0.060)); P = []
    for i, (x, y, g, s, pe, al) in enumerate([(-0.024, 0.012, 0.25, 21, 50, 1.35), (0.020, 0.008, -0.35, 14, 40, 1.0), (0.002, 0.050, 1.35, 30, 25, 0.8)]):
        m = tostada(material(f'con{i}', rug=0.30, sss=0.03, radio=(1, .6, .3), escala=0.002, coat=0.35), *c, 0, 48); o = filete(f'conejo{i}', m, lambda t: 0.021 * (1 + al * max(0, math.sin(t)) ** 2 + 0.25 * max(0, -math.sin(t)) ** 3 + 0.06 * math.cos(3 * t + s)), 0.024, 0.7, s); pesar(o, pe, 1.06); P.append(a_la_mano(H, o, x, y, (0, 0.1 * (i - 1), g), 0.0015, P))
def pescado(H, nombre, cols, g, medidas, ondas, hundir, rot=0.32, punta=0.42, tueste=None, x=-0.005, y=0.012, rug=0.42, sss=0.4):
    """Lomo de pescado con sus lascas."""
    m = material(nombre, cols[1], rug, sss, (1, .85, .7), 0.004, 0.45); n, l = nodos(m); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'veta'; a = ruido(n, l, 45, 5); ad = n.new('ShaderNodeMath'); ad.operation = 'MULTIPLY_ADD'; ad.inputs[1].default_value = 0.16; l.new(a.outputs['Fac'], ad.inputs[0]); l.new(at.outputs['Fac'], ad.inputs[2]); r = rampa(n, l, ad.outputs[0], [(0.10, cols[0]), (0.72, cols[1]), (0.95, cols[2])]); sal = r.outputs['Color']
    if tueste: t = ruido(n, l, 32, 5); q = rampa(n, l, t.outputs['Fac'], [(0.50, (0, 0, 0)), (0.72, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(q.outputs['Color'], mx.inputs['Factor']); l.new(sal, mx.inputs['A']); mx.inputs['B'].default_value = (*tueste, 1); sal = mx.outputs['Result']
    l.new(sal, n['Principled BSDF'].inputs['Base Color']); b = ruido(n, l, 240, 4); relieve(m, b.outputs['Fac'], 0.25, 0.0008); W, L, E = medidas
    o = taco(nombre, m, 2, 2, 2, sub=7, exp=5); A = []
    for v in o.data.vertices:
        c = v.co.copy(); x_, y_ = c.x * W / 2, c.y * L / 2; lo = 1 - punta * max(0, min(1, 0.5 + 0.5 * c.x)) ** 1.6; z = c.z * E / 2 * (lo if c.z > 0 else 1) + 0.0005 * noise.noise(Vector((x_ * 90, y_ * 90, 3))); f = (y_ * ondas + 0.55 * math.sin(abs(c.x) * 2.2) + 0.77 * abs(c.x + 0.15) + 0.35 * noise.noise(Vector((x_ * 50, y_ * 50, z * 50)))) % 1.0; q = max(0, 1 - abs(f - 0.5) / 0.17) ** 0.8; A.append(q); v.co = Vector((x_, y_, z - hundir * q * (1 if c.z > 0.4 else 0)))
    dato(o, 'veta', A); pesar(o, g, 1.05); return a_la_mano(H, o, x, y, (0, 0, rot), 0.0015)
def merluza(H): pescado(H, 'merluza', ((0.90, 0.87, 0.80), (0.86, 0.81, 0.72), (0.66, 0.58, 0.47)), 145, (0.058, 0.100, 0.026), 62, 0.0016, tueste=(0.78, 0.56, 0.28))
def bacalao(H): pescado(H, 'bacalao', ((0.94, 0.92, 0.87), (0.88, 0.84, 0.76), (0.60, 0.53, 0.43)), 150, (0.060, 0.080, 0.034), 48, 0.0026, rot=0.15, punta=0.25)
def lubina(H):
    m = material('piel_l', rug=0.38, sss=0.05, esp=0.5, coat=0.1); por_atributo(m, 'lado', [(0.05, (0.66, 0.54, 0.38)), (0.35, (0.46, 0.37, 0.24)), (0.62, (0.24, 0.19, 0.12)), (0.92, (0.070, 0.055, 0.035))], 0.55, 34); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 430; l.new(t.outputs['Object'], v.inputs['Vector']); relieve(m, v.outputs['Distance'], 0.7, 0.0007); cn = pinta('carne_l', [(0.84, 0.72, 0.55), (0.93, 0.85, 0.70)], 70, 0.45, 0.2, rel=0.4); P = []
    for i, (x, y, g) in enumerate([(-0.022, 0.024, 0.20), (0.019, 0.020, 0.06)]):
        # filete de pescado: ancho arriba y en punta hacia la cola
        o = taco(f'lubina{i}', m, 2, 2, 2, sub=7, exp=5); o.data.materials.append(cn); La = []
        for v_ in o.data.vertices:
            c = v_.co.copy(); u = max(0.0, 0.5 - 0.5 * c.y); an = 0.0205 * (1 - 0.62 * u ** 1.9) * (1 - 0.16 * max(0, 0.18 - u) / 0.18); x_, y_ = c.x * an + 0.004 * u * u * (1 if i else -1), c.y * 0.060; z = c.z * 0.0068 * (1 - 0.35 * u) + 0.0006 * noise.noise(Vector((x_ * 90, y_ * 90, i))); d = abs(((y_ + x_ * 0.45) * 66 + 0.5) % 1 - 0.5); co = math.exp(-(d / 0.07) ** 2) if c.z > 0.4 and abs(c.x) < 0.72 and abs(c.y) < 0.62 else 0; v_.co = Vector((x_, y_, z - 0.0024 * co)); La.append(0.5 + 0.45 * c.x * (1 if i else -1) - 0.5 * co)
        dato(o, 'lado', La)
        for p in o.data.polygons: q = p.center; p.material_index = 1 if q.z < 0.0015 else 0
        pesar(o, 72, 1.05); P.append(a_la_mano(H, o, x, y, (0, 0, g), 0.0015, P))
def atun_fresco(H): carne(H, 'atun', ((0.10, 0.045, 0.028), (0.34, 0.17, 0.115), (0.52, 0.31, 0.22)), lambda t: 0.040 * (1 + 0.10 * math.cos(2 * (t - 1.5)) + 0.06 * math.cos(3 * t + 0.4)), 0.0225, 0.16, 11, 115, (0.46, 0.085, 0.070), (0.48, 0.28, 0.20), 14, 40)
def trozos(nombre, m, n, tam, bulto=0.55): return [bola(f'{nombre}{i}', m, tam * R.uniform(.8, 1.2), tam * R.uniform(.6, 1.0), tam * R.uniform(.38, .6), 4, bulto, 1.7, i * 5) for i in range(n)]
def atun_lata(H):
    m = pinta('atun_l', [(0.42, 0.22, 0.13), (0.66, 0.41, 0.26), (0.78, 0.55, 0.38)], 70, 0.5, 0.15, (1, .6, .4), 0.002, 0.8, 0.0012, escr=200, estira=(.35, 2.2, 2.2)); P = [taco(f't{i}', m, 0.026 * k, 0.015 * (2 - k), 0.0075, sub=5, exp=4, bulto=0.55, f=75, sem=i * 3) for i, k in enumerate((1.15, 0.9, 1.0, 0.75, 1.25, 0.85))]
    for p in P:
        for w in p.data.vertices: c = w.co.copy(); w.co = c * (1 + 0.16 * noise.noise(Vector((c.x * 70, c.y * 480, c.z * 480)))) + Vector((0, 0, 0.0016 * noise.noise(Vector((c.x * 130, c.y * 130, 4)))))
    v = sum(volumen(p) for p in P) / 6 * 1.05; k = round(135 / v); print('lasca', round(v, 1), k); pila(H, P, int(k * 1.3), k, a=0.046, b=0.052, alto=0.055, paso=0.009, giro=lambda: (R.gauss(0, 0.5), R.gauss(0, 0.5), R.uniform(0, 6.28)))
def sardinas(H):
    m = material('sardina', rug=0.34, sss=0.05, esp=0.6, coat=0.25); por_atributo(m, 'lado', [(0.10, (0.62, 0.38, 0.20)), (0.34, (0.66, 0.50, 0.32)), (0.56, (0.56, 0.47, 0.33)), (0.70, (0.17, 0.155, 0.12)), (0.9, (0.055, 0.055, 0.050))], 0.55, 70); n, l = nodos(m); b = ruido(n, l, 260, 3); relieve(m, b.outputs['Fac'], 0.4, 0.0006); P = []
    for i in range(7):
        o = tubo_curvo('s', m, lambda u: (0.004 * math.sin(u * 3), (u - 0.5) * 0.096, 0), lambda u: 0.0116 * max(0.22, math.sin(PI * min(1, 0.20 + u * 0.76)) ** 0.8) * min(1, 0.55 + u * 9), 28, 40, aplana=0.72); dato(o, 'lado', [0.5 + 0.5 * v.co.x / 0.0112 for v in o.data.vertices]); 
        for s in (-0.35, 0.35): h = hoja('cola', m, 0.0125, 0.0055, 0.1, 0.0003, nl=8, nw=4); dato(h, 'lado', [0.62] * len(h.data.vertices)); h.parent = o; h.matrix_local = Matrix.Translation(Vector((0.004 * math.sin(3) , 0.0455, 0))) @ Matrix.Rotation(s, 4, 'Z')
        fila = i // 4; P.append(a_la_mano(H, o, -0.036 + 0.0228 * (i % 4) + 0.010 * fila, 0.020 + R.gauss(0, 0.003), (0.0, R.gauss(0, 0.1), 0.12 + R.gauss(0, 0.05)), 0.0008, P))
    print('sardina', round(volumen(P[0]) * 1.05, 1), 'g')
def gambas(H):
    m = material('gamba', rug=0.32, sss=0.4, radio=(1, .5, .35), escala=0.003, coat=0.15); por_atributo(m, 'banda', [(0.10, (0.90, 0.60, 0.44)), (0.60, (0.88, 0.48, 0.31)), (0.95, (0.80, 0.30, 0.15))], 0.45, 90); co = pinta('cola', [(0.62, 0.10, 0.04), (0.80, 0.22, 0.09)], 90, 0.35, 0.2)
    rr = lambda u: 0.0074 * (1 - 0.66 * u ** 1.5) * (1 if u > 0.04 else 0.75); an = lambda u: 4.1 * u; eje = lambda u: (0.0155 * (1 - 0.15 * u) * math.cos(an(u)), 0.0155 * (1 - 0.15 * u) * math.sin(an(u)), 0); o = tubo_curvo('gamba', m, eje, lambda u: rr(u) * (1 + 0.07 * math.sin(u * 7 * 2 * PI)), 20, 84)
    dato(o, 'banda', [max(0, min(1, 0.45 + 0.45 * math.sin(j / 84 * 7 * 2 * PI - 1.3) * (0.4 + 0.6 * math.hypot(o.data.vertices[j * 20 + i].co.x, o.data.vertices[j * 20 + i].co.y) / 0.02))) for j in range(85) for i in range(20)]); pf = Vector(eje(1)); d = (pf - Vector(eje(0.97))).normalized(); ab = []
    for s in (-0.5, 0, 0.5): h = hoja('c', co, 0.0115, 0.0055, 0.15, 0.0003, nl=8, nw=4); q = Matrix.Rotation(math.atan2(d.y, d.x) - PI / 2 + s, 4, 'Z'); h.matrix_world = Matrix.Translation(pf - d * 0.002) @ q; ab.append(h)
    o.location = (0, 0, 0); bpy.context.view_layer.update(); bpy.ops.object.select_all(action='DESELECT')
    for h in ab + [o]: h.select_set(True)
    bpy.context.view_layer.objects.active = o; bpy.ops.object.join(); o.data.transform(Matrix.Scale(1.06, 4)); o.location = (0, 0, -1); print('gamba', round(volumen(o) * 1.05, 1), 'g'); pila(H, [o], 30, 20, a=0.046, b=0.053, alto=0.062, paso=0.010, giro=lambda: (R.gauss(0, 0.5) + (PI if R.random() < .5 else 0), R.gauss(0, 0.5), R.uniform(0, 6.28)))
def calamar(H):
    m = pinta('calamar', [(0.80, 0.68, 0.54), (0.92, 0.86, 0.76)], 70, 0.30, 0.45, (1, .9, .8), 0.003, 0.2, 0.0005, coat=0.15); P = [tubo(f'a{i}', 0.0115, q, q - 0.0042, m, 48) for i, q in enumerate((0.0215, 0.0180, 0.0150, 0.0195))]
    for p in P:
        p.location = (0, 0, -1)
        for v in p.data.vertices: v.co *= 1 + 0.05 * noise.noise(v.co * 90)
    md = sum(volumen(p) for p in P) / 4 * 1.05; k = round(105 / md); print('aro', round(md, 1), 'g;', k); pila(H, P, int(k * 1.5), k, a=0.046, b=0.052, alto=0.058, paso=0.013)
def mejillones(H):
    m = material('mejillon', rug=0.34, sss=0.25, radio=(1, .5, .2), escala=0.002, coat=0.15); por_atributo(m, 'borde', [(0.20, (0.86, 0.38, 0.075)), (0.55, (0.80, 0.30, 0.050)), (0.80, (0.34, 0.12, 0.04)), (1.0, (0.030, 0.018, 0.014))], 0.30, 110); n, l = nodos(m); b = ruido(n, l, 170, 4); relieve(m, b.outputs['Fac'], 0.5, 0.0009); P = []
    f = lambda c: (c.x * (1 - 0.34 * c.y) * (1 + 0.10 * math.sin(c.y * 11) * abs(c.x)), c.y, c.z * (1 - 0.15 * c.y) + 0.30 * c.y * c.y)
    for i in range(3): o = bola(f'm{i}', m, 0.0102, 0.0165, 0.0064, 5, 0.22, 2.2, i * 4, f); dato(o, 'borde', [max(0, 1 - abs(v.co.z / 0.0064 - 0.30 * (v.co.y / 0.0165) ** 2) / 0.42) * (1 if v.co.y < 0.010 else 0.3) for v in o.data.vertices]); P.append(o)
    fu = pinta('concha', [(0.006, 0.007, 0.012), (0.020, 0.022, 0.034), (0.055, 0.050, 0.060)], 60, 0.22, 0, rel=0.3, dist=0.0006, escr=200, coat=0.3, estira=(1, .4, 1)); de = pinta('nacar', [(0.20, 0.22, 0.30), (0.62, 0.62, 0.66), (0.78, 0.76, 0.74)], 24, 0.18, 0, rel=0, coat=0.4)
    def concha():
        V, F = [], []; k, nr = 64, 18
        for s in (0, 1):
            for j in range(nr + 1):
                q = j / nr
                for i in range(k): t = 2 * PI * i / k; y = math.sin(t); an = 0.0165 * (1 - 0.42 * max(0, y) ** 1.3); V.append((an * q * math.cos(t) + 0.003 * y * q, 0.031 * q * y, -0.0125 * (1 - q ** 2.2) ** 0.8 - (0.0011 if s else 0)))
        N = (nr + 1) * k
        for s in (0, 1):
            for j in range(nr):
                for i in range(k): q = [s * N + j * k + i, s * N + j * k + (i + 1) % k, s * N + (j + 1) * k + (i + 1) % k, s * N + (j + 1) * k + i]; F.append(q if s == 0 else q[::-1])
        for i in range(k): F.append((nr * k + i, nr * k + (i + 1) % k, N + nr * k + (i + 1) % k, N + nr * k + i))
        o = objeto('concha', V, F, fu); o.data.materials.append(de)
        for p in o.data.polygons[:nr * k]: p.material_index = 1
        c = copia(P[0]); c.parent = o; c.matrix_local = Matrix.Translation((0, 0.001, -0.0045)) @ Matrix.Diagonal((1.15, 1.25, 1.1, 1)); o.location = (0, 0, -1); return o
    md = volumen(P[0]) * 1.05; k = round(145 / md); print('mejillón', round(md, 1), k); Q = pila(H, P, int(k * 1.3), k - 3, a=0.047, b=0.053, alto=0.062, paso=0.009); bpy.context.view_layer.update(); S = []
    for x, y, r in [(-0.026, -0.006, (0.15, -0.25, 0.7)), (0.016, 0.000, (0.2, 0.25, -0.5)), (-0.008, 0.046, (-0.1, 0.0, 1.9))]: S.append(a_la_mano(H, concha(), x, y, r, 0.006, Q + S))
def pulpo(H):
    ca = pinta('pulpo', [(0.86, 0.74, 0.66), (0.94, 0.88, 0.82)], 60, 0.35, 0.4, (1, .8, .7), 0.003, 0.2, 0.0005); n, l = nodos(ca); pm = ruido(n, l, 340, 3); r = rampa(n, l, pm.outputs['Fac'], [(0.60, (0, 0, 0)), (0.68, (1, 1, 1))]); b = n['Principled BSDF'].inputs['Base Color']; mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(r.outputs['Color'], mx.inputs['Factor']); l.new(b.links[0].from_socket, mx.inputs['A']); mx.inputs['B'].default_value = (0.62, 0.10, 0.03, 1); l.new(mx.outputs['Result'], b); pi = pinta('piel_pu', [(0.24, 0.05, 0.07), (0.46, 0.15, 0.16)], 90, 0.35, 0.2, rel=0.5, dist=0.001, escr=300); ve = material('ventosa', (0.80, 0.52, 0.48), 0.4, 0.3); P = []
    for i, q in enumerate((0.0150, 0.0128, 0.0108)):
        o = disco(f'r{i}', ca, q, 0.0092, pi, 48, 0.0008, lambda t: 1 - 0.07 * max(0, math.sin(t)), 0.0004, i); vs = []
        for s in (-1, 1): d = tubo('v', 0.0024, 0.0030, 0.0016, ve, 20); d.matrix_world = Matrix.Translation((s * 0.0036, q * 0.95, 0)) @ Matrix.Rotation(PI / 2, 4, 'Z'); vs.append(d)
        o.location = (0, 0, 0); bpy.context.view_layer.update(); bpy.ops.object.select_all(action='DESELECT')
        for h in vs + [o]: h.select_set(True)
        bpy.context.view_layer.objects.active = o; bpy.ops.object.join(); o.location = (0, 0, -1); P.append(o)
    md = sum(volumen(p) for p in P) / 3 * 1.05; k = round(115 / md); print('rodaja', round(md, 1), k); pila(H, P, int(k * 1.4), k, a=0.044, b=0.050, alto=0.052, paso=0.011)
def claras(H):
    m = material('clara', (0.99, 0.94, 0.72), 0.03, trans=0.96, ior=1.36); n, l = nodos(m); o, rs, z = bol(310, m, 0.064, 0.050, 0.0, 0.0006); es = material('espuma', (0.97, 0.96, 0.92), 0.1, trans=0.6, ior=1.2); a_la_mano(H, o, -0.002, 0.014); bpy.context.view_layer.update(); c = o.matrix_world.translation
    for i in range(70): t = R.uniform(0, 6.28); q = rs * (0.97 - abs(R.gauss(0, 0.05))) if i < 50 else rs * R.random(); r = R.uniform(0.0006, 0.0022); b = bola('b', es, r, r, r * 0.6, 3); b.location = (c.x + q * math.cos(t), c.y + q * math.sin(t), c.z + z)
def loncha(nombre, m, W, L, alto, ondas, sem, redondo=False, grosor=0.0009):
    """Loncha fina que cae formando pliegues."""
    V, F, D = [], [], []; n, k = 90, 30
    for j in range(n + 1):
        u = j / n * 2 - 1
        for i in range(k + 1):
            s = i / k * 2 - 1; w = math.sqrt(max(0, 1 - u * u * 0.97)) if redondo else 1 - 0.18 * abs(u) ** 4 + 0.05 * noise.noise(Vector((u * 3, sem, 0))); x, y = s * w * W / 2, u * L / 2; V.append((x, y + 0.0035 * math.sin(s * 2 + sem), alto * (0.5 + 0.5 * math.sin(ondas * u * PI + 0.9 * s + sem)) * (0.75 + 0.35 * noise.noise(Vector((u * 2, s, sem)))) + 0.0014 * noise.noise(Vector((x * 70, y * 70, sem))))); D.append(abs(s))
    for j in range(n):
        for i in range(k): a = j * (k + 1) + i; F.append((a, a + 1, a + k + 2, a + k + 1))
    o = objeto(nombre, V, F, m); dato(o, 'canto', D); d = o.modifiers.new('g', 'SOLIDIFY'); d.thickness = grosor; o.location = (0, 0, -1); return o
def lonchas(H, mats, n, W, L, alto, ondas, sitios, redondo=False, grosor=0.0009):
    P = []
    for i in range(n): x, y, g = sitios[i % len(sitios)]; P.append(a_la_mano(H, loncha(f'l{i}', mats, W, L, alto, ondas, i * 1.7, redondo, grosor), x + R.gauss(0, 0.002), y + R.gauss(0, 0.002), (R.gauss(0, 0.06), R.gauss(0, 0.06), g + R.gauss(0, 0.12)), 0.0035, P[-5:]))
def jamon_serrano(H):
    m = material('jamon', rug=0.30, sss=0.3, radio=(1, .25, .15), escala=0.002, coat=0.2); n, l = nodos(m); a = ruido(n, l, 1, 5, dist=1.2); mp = n.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (75, 26, 40); t = n.new('ShaderNodeTexCoord'); l.new(t.outputs['Object'], mp.inputs['Vector']); l.new(mp.outputs['Vector'], a.inputs['Vector']); r = rampa(n, l, a.outputs['Fac'], [(0.36, (0.25, 0.018, 0.016)), (0.56, (0.42, 0.045, 0.035)), (0.67, (0.80, 0.46, 0.36))]); at = n.new('ShaderNodeAttribute'); at.attribute_name = 'canto'; q = rampa(n, l, at.outputs['Fac'], [(0.80, (0, 0, 0)), (0.90, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(q.outputs['Color'], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); mx.inputs['B'].default_value = (0.93, 0.80, 0.62, 1); l.new(mx.outputs['Result'], n['Principled BSDF'].inputs['Base Color']); lonchas(H, m, 9, 0.040, 0.066, 0.0125, 2.6, [(-0.022, -0.004, 0.3), (0.018, 0.000, -0.4), (-0.004, 0.036, 1.3)])
def lomo_embuchado(H):
    m = pinta('lomo_e', [(0.34, 0.035, 0.020), (0.50, 0.085, 0.040), (0.78, 0.44, 0.28)], 70, 0.34, 0.25, (1, .3, .15), 0.002, 0.2, 0.0005, 5); c = pinta('ce', [(0.30, 0.05, 0.02), (0.55, 0.15, 0.05)], 90, 0.5, 0.05); P = [disco(f'd{i}', m, 0.0232, 0.0029, c, 48, 0.0004, lambda t: 1 + 0.05 * math.cos(2 * t + i) + 0.02 * math.cos(3 * t), 0.0008, i) for i in range(3)]; md = volumen(P[0]) * 1.1; k = round(90 / md); print('rodaja', round(md, 1), k); Q = []
    for i in range(k): f, j = i // 3, i % 3; Q.append(a_la_mano(H, copia(P[i % 3]), -0.030 + 0.027 * j + 0.006 * (f % 2) + R.gauss(0, 0.001), 0.060 - 0.088 / max(1, (k - 1) // 3) * f + 0.003 * j, (R.gauss(0, 0.03), R.gauss(0, 0.03), R.uniform(0, 6)), 0.0004, Q))
def fiambre(H, c1, c2, c3, redondo):
    m = pinta('fiambre', [c1, c2], 55, 0.36, 0.18, (1, .6, .5), 0.002, 0.12, 0.0003, coat=0.1); n, l = nodos(m); b = n['Principled BSDF'].inputs['Base Color']; at = n.new('ShaderNodeAttribute'); at.attribute_name = 'canto'; q = rampa(n, l, at.outputs['Fac'], [(0.94, (0, 0, 0)), (0.98, (1, 1, 1))]); mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; l.new(q.outputs['Color'], mx.inputs['Factor']); l.new(b.links[0].from_socket, mx.inputs['A']); mx.inputs['B'].default_value = (*c3, 1); l.new(mx.outputs['Result'], b); lonchas(H, m, 9, 0.062, 0.064, 0.0105, 1.9, [(-0.026, -0.004, 0.3), (0.022, 0.000, -0.5), (-0.004, 0.038, 1.4)], redondo, 0.0012)
def fiambre_pavo(H): fiambre(H, (0.76, 0.44, 0.29), (0.84, 0.55, 0.38), (0.42, 0.17, 0.06), True)
def jamon_cocido(H): fiambre(H, (0.74, 0.26, 0.20), (0.84, 0.38, 0.31), (0.93, 0.76, 0.66), False)
def tofu(H):
    m = pinta('tofu', [(0.88, 0.82, 0.69), (0.94, 0.90, 0.80)], 60, 0.5, 0.45, (1, .95, .8), 0.004, 0.45, 0.0009, escr=330); P = []
    for i in range(3): P.append(a_la_mano(H, taco(f't{i}', m, 0.072, 0.0285, 0.037, sub=6, bulto=0.02, sem=i, exp=16), -0.003 + 0.002 * i, -0.014 + 0.0295 * i, (0, 0, 0.10 + R.gauss(0, 0.02)), 0.001, []))
    z = max(p.location.z for p in P)
    for p in P: p.location.z = z
    print('tofu', round(sum(volumen(p) for p in P) * 1.05), 'g')
def tempeh(H):
    m = material('tempeh', rug=0.65, sss=0.2, radio=(1, .8, .5), escala=0.002); n, l = nodos(m); t = n.new('ShaderNodeTexCoord'); v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 135; l.new(t.outputs['Object'], v.inputs['Vector']); r = rampa(n, l, v.outputs['Distance'], [(0.0, (0.74, 0.50, 0.24)), (0.50, (0.66, 0.42, 0.18)), (0.66, (0.84, 0.70, 0.48))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); iv = n.new('ShaderNodeMath'); iv.operation = 'SUBTRACT'; iv.inputs[0].default_value = 1; l.new(v.outputs['Distance'], iv.inputs[1]); relieve(m, iv.outputs[0], 0.7, 0.0011); P = []
    for i in range(4): P.append(a_la_mano(H, taco(f't{i}', m, 0.068, 0.0205, 0.030, sub=6, bulto=0.03, sem=i, exp=12), -0.003, -0.018 + 0.0215 * i, (0, 0, 0.12 + R.gauss(0, 0.02)), 0.001, []))
    z = max(p.location.z for p in P)
    for p in P: p.location.z = z
    print('tempeh', round(sum(volumen(p) for p in P) * 1.05), 'g')
def seitan(H): carne(H, 'seitan', ((0.085, 0.040, 0.018), (0.26, 0.13, 0.060), (0.42, 0.25, 0.125)), lambda t: 0.043 * (1 + 0.14 * math.cos(2 * (t - 1.5)) + 0.05 * math.cos(3 * t)), 0.022, 0.6, 17, 145, (0.50, 0.33, 0.18), (0.30, 0.16, 0.08), 0, 70, cortes=(0.20, 0.34, 0.48), rug=0.4)
def soja_texturizada(H):
    m = pinta('soja', [(0.34, 0.20, 0.085), (0.54, 0.35, 0.17), (0.66, 0.47, 0.26)], 130, 0.6, 0.15, rel=0.9, dist=0.0016, escr=280); P = trozos('s', m, 6, 0.0095, 0.9); md = sum(volumen(p) for p in P) / 6 * 0.95; k = round(195 / md); print('trozo', round(md, 1), k); pila(H, P, int(k * 1.3), k, a=0.053, b=0.060, alto=0.080, paso=0.0045)
CREMA = ((0.91, 0.88, 0.80), (0.96, 0.94, 0.89))
def skyr(H): o, rs, z = bol(325, pinta('skyr', CREMA, 30, 0.32, 0.5, (1, .95, .85), 0.005, 0.05), 0.065, 0.050, 0.008, 0.004, remolino=0.0016, color=(0.20, 0.30, 0.38)); a_la_mano(H, o, -0.002, 0.014)
def queso_batido(H): o, rs, z = bol(410, pinta('batido', CREMA, 30, 0.22, 0.5, (1, .95, .85), 0.005, 0.03), 0.071, 0.052, 0.002, 0.0016, remolino=0.0006, color=(0.55, 0.22, 0.14)); a_la_mano(H, o, -0.002, 0.014)
def requeson(H):
    m = pinta('cottage', ((0.88, 0.84, 0.74), (0.95, 0.92, 0.85)), 90, 0.35, 0.5, (1, .95, .85), 0.003, 0.15); P = [bola(f'g{i}', m, 0.0040 * k, 0.0034 * k, 0.0032 * k, 3, 0.4, 2, i * 3) for i, k in enumerate((1, 0.75, 1.25, 0.9))]; o, rs, z = bol(255, m, 0.060, 0.047, 0.004, 0.002, color=(0.20, 0.30, 0.38)); a_la_mano(H, o, -0.002, 0.014); en_bol(H, o, rs * 0.93, z + 0.001, P, 700, 0.009, 0.0024, 2, 1.0, 0.0034)
def proteina(H):
    pl = material('cacito', (0.055, 0.06, 0.07), 0.4, esp=0.5); po = pinta('polvo', [(0.80, 0.65, 0.45), (0.88, 0.76, 0.58)], 160, 0.95, 0.15, rel=0.7, dist=0.0012, escr=520, esp=0.1); r, h = 0.0255, 0.034
    per = [(0.0, -h), (r * 0.86, -h), (r * 0.90, -h + 0.002), (r, 0.0), (r + 0.0016, 0.0005), (r + 0.0016, -0.001), (r * 0.90 + 0.0016, -h), (r * 0.86, -h - 0.0016), (0.0, -h - 0.0016)]; k = 72; V = [(q * math.cos(2 * PI * i / k), q * math.sin(2 * PI * i / k), z) for q, z in per for i in range(k)]; F = [(j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i) for j in range(len(per) - 1) for i in range(k)]; o = objeto('cacito', V, F, pl); mg = taco('mango', pl, 0.0105, 0.082, 0.0035, sub=4); mg.location = (0, -0.067, -0.0015); mg.parent = o
    V, F = [(0, 0, 0.019)], []; n = 40
    for j in range(1, n + 1):
        u = j / n
        for i in range(k): t = 2 * PI * i / k; x, y = r * 1.0 * u * math.cos(t), r * u * math.sin(t); V.append((x, y, 0.019 * (1 - u ** 1.55) + 0.0016 * noise.noise(Vector((x * 120, y * 120, 1))) * (1 - u ** 4) - 0.0002))
    F = [(0, 1 + i, 1 + (i + 1) % k) for i in range(k)] + [(1 + j * k + i, 1 + (j + 1) * k + i, 1 + (j + 1) * k + (i + 1) % k, 1 + j * k + (i + 1) % k) for j in range(n - 1) for i in range(k)]; p = objeto('polvo', V, F, po); p.parent = o; a_la_mano(H, o, -0.006, 0.014, (0, 0, -0.5))

# ---------- Grasa
def nueces(H):
    m = pinta('nuez', [(0.20, 0.080, 0.025), (0.44, 0.22, 0.075), (0.62, 0.37, 0.15)], 90, 0.55, 0.15, (1, .7, .4), 0.001, 0.4, 0.0006); P = []
    for i in range(3):
        o = esfera(f'n{i}', m, 6)
        for v in o.data.vertices: c = v.co.copy(); z = c.z * (0.66 if c.z > 0 else 0.25); q = noise.noise(Vector((c.x * 2.7, c.y * 2.3, c.z * 2.4)) + Vector((i * 7, 1, 0))) + 0.35 * noise.noise(c * 5 + Vector((0, i * 3, 2))); k = 1 - 0.24 * math.exp(-(q / 0.055) ** 2) + 0.05 * noise.noise(c * 1.4) - 0.34 * math.exp(-(c.x / 0.085) ** 2) * (1 if c.z > -0.2 else 0.2); v.co = Vector((c.x * 0.0104, c.y * 0.0120, z * 0.0104)) * k
        o.location = (0, 0, -1); P.append(o)
    print('media nuez', round(volumen(P[0]) * 0.95, 1), 'g'); pila(H, P, 12, 10, c=(-0.006, 0.006), a=0.037, b=0.041, alto=0.05, paso=0.012, esc=(0.95, 1.04))
def secos(H, P, n, a=0.033, b=0.037, paso=0.007, c=(-0.008, 0.004), g=None): print(P[0].name, round(volumen(P[0]) * 1.0, 2), 'g'); pila(H, P, n, n, c=c, a=a, b=b, alto=0.05, paso=paso, cuadros=130)
def cacahuetes(H): m = pinta('cacahuete', [(0.66, 0.42, 0.19), (0.83, 0.62, 0.36)], 80, 0.45, 0.25, (1, .8, .5), 0.001, 0.25, 0.0005); secos(H, [bola(f'c{i}', m, 0.0044, 0.0076, 0.0043, 4, 0.10, 2, i * 3, lambda c: (c.x * (1 - 0.14 * c.y), c.y, c.z * (1 - 0.14 * c.y))) for i in range(3)], 38)
def anacardos(H):
    m = pinta('anacardo', [(0.74, 0.54, 0.31), (0.88, 0.73, 0.50)], 60, 0.42, 0.3, (1, .85, .6), 0.002, 0.12, 0.0004); o = tubo_curvo('anacardo', m, lambda u: (0.0088 * math.cos(3.3 * u), 0.0098 * math.sin(3.3 * u), 0), lambda u: 0.0049 * max(0.08, math.sin(PI * (0.05 + 0.90 * u))) ** 0.5 * (1.12 - 0.30 * u), 20, 30, aplana=0.85); secos(H, [o], 20, paso=0.010)
def pistachos(H): m = pinta('pistacho', [(0.24, 0.085, 0.075), (0.40, 0.42, 0.12), (0.56, 0.58, 0.20)], 120, 0.5, 0.2, (.8, 1, .4), 0.001, 0.4, 0.0006); secos(H, [bola(f'p{i}', m, 0.0039, 0.0084, 0.0041, 4, 0.10, 2, i * 3, lambda c: (c.x * (1 - 0.15 * c.y), c.y, c.z)) for i in range(3)], 40)
def avellanas(H): m = pinta('avellana', [(0.20, 0.070, 0.022), (0.36, 0.15, 0.050), (0.58, 0.34, 0.15)], 130, 0.5, 0.12, (1, .6, .3), 0.001, 0.4, 0.0006, estira=(1, 1, .25)); secos(H, [bola(f'a{i}', m, 0.0067, 0.0064, 0.0072, 5, 0.05, 2, i * 3, lambda c: (c.x, c.y, c.z + 0.18 * max(0, c.z) ** 8)) for i in range(3)], 16, paso=0.010)
def pipas(H): m = pinta('pipa', [(0.40, 0.31, 0.19), (0.66, 0.55, 0.38)], 200, 0.5, 0.1, rel=0.3, dist=0.0003); granos(H, [bola('p', m, 0.0022, 0.0049, 0.0011, 4, 0.05, 2, 1, lambda c: (c.x * (1 - 0.35 * max(0, c.y) ** 1.5), c.y, c.z))], 42, 640, 3, 0.0015, material('d', (0.38, 0.33, 0.24), 0.8), c=(-0.006, 0.004), a=0.034, b=0.038, inclina=0.35)
def aceitunas(H):
    m = pinta('aceituna', [(0.24, 0.27, 0.045), (0.38, 0.40, 0.085), (0.48, 0.48, 0.14)], 40, 0.24, 0.3, (.8, 1, .3), 0.003, 0.08, 0.0003, coat=0.2); P = []
    for i in range(3):
        o = esfera(f'o{i}', m, 5)
        for v in o.data.vertices: c = v.co.copy(); d = math.hypot(c.x, c.y); z = c.z - (0.55 * math.exp(-(d / 0.20) ** 4) if c.z > 0 else 0) ; v.co = Vector((c.x * 0.0091, c.y * 0.0091, z * 0.0118)) * (1 + 0.04 * noise.noise(c * 2 + Vector((i, 0, 0))))
        o.location = (0, 0, -1); P.append(o)
    md = volumen(P[0]) * 1.02; k = round(90 / md); print('aceituna', round(md, 1), k); pila(H, P, int(k * 1.15), k, a=0.042, b=0.047, alto=0.06, paso=0.009)
def queso_cabra(H):
    ca = pinta('cabra', [(0.88, 0.83, 0.71), (0.95, 0.92, 0.84)], 90, 0.6, 0.35, (1, .95, .8), 0.003, 0.5, 0.0009, escr=300); co = pinta('cort_c', [(0.80, 0.76, 0.66), (0.93, 0.91, 0.85)], 120, 0.85, 0.2, rel=0.6, escr=260); medallones(H, 'rodaja de cabra', ca, co, 0.0222, 0.0112, [(-0.022, -0.004, 0), (0.022, -0.002, 1), (-0.001, 0.034, 2)], lambda t: 1 + 0.015 * math.cos(3 * t))
def feta(H):
    m = pinta('feta', [(0.90, 0.87, 0.79), (0.96, 0.95, 0.90)], 70, 0.55, 0.4, (1, .95, .85), 0.003, 0.9, 0.0016, escr=190); o = taco('feta', m, 0.050, 0.046, 0.0235, sub=7, bulto=0.07, f=95, exp=14); pesar(o, 50, 1.06); P = [a_la_mano(H, o, -0.004, 0.002, (0, 0, 0.3))]
    for i, (x, y) in enumerate([(0.030, 0.026), (0.022, 0.036), (-0.030, 0.036)]): P.append(a_la_mano(H, taco(f'm{i}', m, 0.011, 0.009, 0.008, sub=5, bulto=0.3, f=200, sem=i, exp=6), x, y, (0, 0, i), 0.001, P))
def mozzarella(H):
    m = pinta('mozza', [(0.92, 0.90, 0.84), (0.96, 0.95, 0.91)], 40, 0.16, 0.5, (1, .97, .9), 0.005, 0.05, 0.0005, coat=0.4); ct = pinta('corte', [(0.90, 0.87, 0.79), (0.96, 0.94, 0.89)], 60, 0.30, 0.5, (1, .97, .9), 0.005, 0.5, 0.0012, escr=150, coat=0.15); o = redonda('mozza', m, 0.0305, 0.90, 0, 0, 0.3, 0.03, 5); bm = bmesh.new(); bm.from_mesh(o.data); r = bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=(0, 0, 0.001), plane_no=(0, 0, 1), clear_outer=True); f = bmesh.ops.triangle_fill(bm, use_beauty=True, edges=[e for e in r['geom_cut'] if isinstance(e, bmesh.types.BMEdge)])
    for g in f['geom']:
        if isinstance(g, bmesh.types.BMFace): g.material_index = 1
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(o.data); bm.free(); o.data.materials.append(ct); pesar(o, 65, 1.05); a_la_mano(H, o, -0.004, 0.006, (PI - 0.55, 0.25, 0))
def crema_cacahuete(H): cucharada(H, pinta('crema_c', [(0.44, 0.22, 0.07), (0.58, 0.33, 0.13)], 45, 0.38, 0.25, (1, .7, .3), 0.003, 0.4, 0.0008, escr=180), 0.0125, 0.0014)
def tahini(H): cucharada(H, pinta('tahini', [(0.66, 0.48, 0.27), (0.76, 0.60, 0.38)], 30, 0.22, 0.3, (1, .8, .5), 0.003, 0.05), 0.0125, 0.0007)
def mayonesa(H): cucharada(H, pinta('mayo', [(0.93, 0.85, 0.62), (0.96, 0.90, 0.72)], 30, 0.24, 0.45, (1, .95, .7), 0.004, 0.05), 0.0070, 0.0012)
def pesto(H): cucharada(H, pinta('pesto', [(0.050, 0.095, 0.012), (0.14, 0.22, 0.03), (0.42, 0.40, 0.14)], 220, 0.30, 0.1, (.6, 1, .3), 0.002, 0.9, 0.0016, escr=260, coat=0.3), 0.0170, 0.0016)
def mantequilla(H): m = pinta('mantequilla', [(0.93, 0.76, 0.34), (0.96, 0.83, 0.46)], 30, 0.32, 0.45, (1, .9, .5), 0.004, 0.06, 0.0004); o = taco('m', m, 0.040, 0.034, 0.0118, sub=6, exp=14, bulto=0.01); pesar(o, 15, 0.94); a_la_mano(H, o, -0.004, 0.004, (0, 0, 0.35))
def hummus(H):
    m = pinta('hummus', [(0.72, 0.52, 0.28), (0.82, 0.65, 0.40)], 120, 0.5, 0.3, (1, .8, .5), 0.003, 0.35, 0.0006, escr=330); o, rs, z = bol(100, m, 0.045, 0.032, 0.004, 0.002, remolino=0.0022, color=(0.25, 0.33, 0.30)); g = bola('garb', pinta('g', [(0.72, 0.47, 0.19), (0.86, 0.64, 0.33)], 120, 0.42, 0.3), 0.0055, 0.0052, 0.0050, 4, 0.1); a_la_mano(H, o, -0.004, 0.012); bpy.context.view_layer.update(); c = o.matrix_world.translation; pm = material('pim', (0.50, 0.06, 0.02), 0.9)
    for i, (x, y) in enumerate([(0.004, 0.003), (-0.006, 0.000), (0.001, -0.008)]): q = copia(g); q.location = (c.x + x, c.y + y, c.z + z + 0.008); q.rotation_euler = (i, i * 2, i)
    g.hide_render = True
    for _ in range(160): t, q = R.uniform(0, 6.28), rs * abs(R.gauss(0, 0.35)); p = bola('p', pm, 0.0004, 0.0004, 0.0003, 1); p.location = (c.x + q * math.cos(t), c.y + q * math.sin(t), c.z + z + 0.0055 * (1 - (q / rs) ** 2) + 0.0012)
def chocolate(H):
    m = pinta('choco', [(0.040, 0.016, 0.009), (0.065, 0.027, 0.014)], 25, 0.26, 0.08, (1, .5, .3), 0.001, 0.05, 0.0002, coat=0.15); bs = taco('base', m, 0.028, 0.0975, 0.0035, sub=6, exp=26)
    for i in range(3):
        V = [(-0.0128, -0.0148, 0), (0.0128, -0.0148, 0), (0.0128, 0.0148, 0), (-0.0128, 0.0148, 0), (-0.0104, -0.0124, 0.0042), (0.0104, -0.0124, 0.0042), (0.0104, 0.0124, 0.0042), (-0.0104, 0.0124, 0.0042)]; q = objeto('onza', V, [(0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7), (4, 5, 6, 7)], m, False); q.parent = bs; q.location = (0, (i - 1) * 0.0325, 0.0012); b = q.modifiers.new('b', 'BEVEL'); b.width = 0.0008; b.segments = 3
    a_la_mano(H, bs, -0.006, 0.014, (0, 0, 0.35))
def chia(H): m = pinta('chia', [(0.020, 0.018, 0.018), (0.085, 0.075, 0.068), (0.34, 0.31, 0.27)], 260, 0.45, 0.02, rel=0.1); P = [bola(f'c{i}', m, 0.00068, 0.00104, 0.0005, 2) for i in range(2)]; granos(H, P, 52, 3400, 2, 0.0007, material('d', (0.06, 0.05, 0.045), 0.9), c=(-0.006, 0.004), a=0.036, b=0.040, inclina=0.5)

# ---------- Verdura
def ramos(H, ta, f1, f2, Z, gr=1.0, n=230):
    fl = material('flor', f1, 0.6, 0.2, (1, .95, .8), 0.001, 0.35); nn, l = nodos(fl); a = ruido(nn, l, 260, 4); r = rampa(nn, l, a.outputs['Fac'], [(0.35, f1), (0.65, f2)]); l.new(r.outputs['Color'], nn['Principled BSDF'].inputs['Base Color']); relieve(fl, a.outputs['Fac'], 0.8, 0.0012); bo = esfera('b', fl, 2, 1.0); bo.location = (0, 0, -9)
    for (x, y), s, (rx, ry) in Z:
        o = tubo_curvo('tallo', ta, lambda u: (0, 0, s * (-0.030 + 0.030 * u)), lambda u: s * (0.0070 + 0.008 * u ** 3), 14, 8)
        for _ in range(n): d = Vector((R.gauss(0, 1), R.gauss(0, 1), abs(R.gauss(0, 1)) + 0.05)).normalized(); rr = s * (0.0195 + 0.0045 * noise.noise(d * 2.6 + Vector((s * 90, 0, 0)))); b = copia(bo); b.parent = o; q = s * R.uniform(0.0030, 0.0052) * gr; b.matrix_local = Matrix.LocRotScale(Vector((d.x * rr, d.y * rr, d.z * rr * 0.85)), None, Vector((q, q, q * 0.9)))
        o.location = (x, y, altura(H['bvh'], x, y, 0) + 0.022 * s); o.rotation_euler = (rx, ry, R.uniform(0, 6))
def coliflor(H): ramos(H, material('tallo', (0.84, 0.85, 0.66), 0.5, 0.3, (1, 1, .7), 0.003), (0.84, 0.68, 0.40), (0.95, 0.85, 0.60), [((-0.030, 0.018), 1.18, (0.35, -0.3)), ((0.010, 0.036), 1.05, (-0.5, 0.2)), ((-0.002, -0.014), 1.2, (0.5, 0.35)), ((0.026, 0.002), 0.95, (0.2, 0.7))], 1.1, 260)
def hojas(H, m, L, W, n, r, h, alto, hh, curva, onda, dientes, punta=1.0, capas=4, cae=0.55, color=(0.90, 0.89, 0.86)):
    P = [hoja(f'h{i}', m, L * k, W * k, curva * c, onda, dientes, i * 3, punta) for i, (k, c) in enumerate(((1, 1), (0.85, -0.7), (1.1, 0.6), (0.75, 1.5), (0.95, -0.3)))]; o, rs, z = bol(170, material('d', (0.03, 0.06, 0.012), 0.9), r, h, color=color); a_la_mano(H, o, -0.002, 0.014); bpy.context.view_layer.update(); c = o.matrix_world.translation
    for k in range(capas):
        for i in range(n): t, q = R.uniform(0, 6.28), rs * 1.05 * math.sqrt(R.random()); p = copia(P[(i + k) % 5]); g = R.uniform(0, 6.28); dx, dy = -math.sin(g) * L / 2, math.cos(g) * L / 2; fu = q / rs; p.location = (c.x + q * math.cos(t) - dx, c.y + q * math.sin(t) - dy, c.z + z + (hh * (1 - 0.75 * fu * fu)) * (k + 1) / capas + R.uniform(0, 0.006)); p.rotation_euler = (R.gauss(0, cae * 0.5), R.gauss(0, cae), g)
    for p in P: p.hide_render = True
def espinacas(H):
    m = material('espinaca', rug=0.38, sss=0.15, radio=(.5, 1, .2), escala=0.001); por_atributo(m, 'nervio', [(0.0, (0.022, 0.095, 0.012)), (0.35, (0.040, 0.14, 0.020)), (0.95, (0.26, 0.42, 0.10))], 0.25, 90); hojas(H, m, 0.056, 0.036, 20, 0.066, 0.046, 1, 0.030, 0.5, 0.005, 0.0, 0.85)
def lechuga(H):
    m = material('lechuga', rug=0.36, sss=0.3, radio=(.7, 1, .3), escala=0.001); por_atributo(m, 'nervio', [(0.0, (0.17, 0.36, 0.035)), (0.30, (0.30, 0.50, 0.075)), (0.95, (0.66, 0.74, 0.36))], 0.35, 60); hojas(H, m, 0.058, 0.046, 18, 0.066, 0.046, 1, 0.034, 0.6, 0.016, 0.05, 1.25)
def tomate_m(): return pinta('tomate', [(0.56, 0.022, 0.012), (0.68, 0.045, 0.018)], 18, 0.16, 0.25, (1, .25, .1), 0.004, 0.02, 0.0002, coat=0.5)
def caliz(o, z, L, n=5, W=0.0055):
    ve = pinta('verde', [(0.065, 0.16, 0.025), (0.14, 0.27, 0.05)], 90, 0.6, 0.1, rel=0.2)
    for k in range(n): h = hoja('h', ve, L, W, 0.5, 0.0008, sem=k, nl=12, nw=4); h.parent = o; h.location = (0, 0, z); h.rotation_euler = (0.06, 0, k * 2 * PI / n + 0.2)
    rabo(o, z - 0.001, 0.009, 0.0016, (0.16, 0.28, 0.06), 0.002)
def tomate(H): o = redonda('tomate', tomate_m(), 0.0345, 0.84, 0.13, 0.05, 0.28, 0.03, 3, lambda t, z: 0.022 * math.cos(6 * t + 0.5) * max(0, z) ** 1.5); pesar(o, 150, 1.0); caliz(o, 0.0345 * 0.72, 0.021); a_la_mano(H, o, -0.002, 0.012, (-0.25, 0.1, 0))
def cherry(H):
    m = tomate_m(); o = redonda('cherry', m, 0.0152, 0.96, 0.05, 0.02, 0.2, 0.02, 2); print('cherry', round(volumen(o), 1), 'g'); caliz(o, 0.0152 * 0.90, 0.0085, 5, 0.0028); bpy.context.view_layer.update(); P = []
    for i, (x, y) in enumerate([(-0.030, -0.004), (0.001, -0.014), (0.030, 0.000), (-0.016, 0.024), (0.015, 0.022), (-0.038, 0.030), (-0.001, 0.050), (0.033, 0.034), (-0.008, 0.006), (0.006, 0.030)]): P.append(a_la_mano(H, o if i == 0 else gemela(o), x, y, (R.gauss(0, 0.5), R.gauss(0, 0.5), R.uniform(0, 6)), 0.0008, P))
def cilindro(nombre, piel, L, r, corte=None, n=70, k=72, bulto=0.02, punta=1.0, estria=None, sem=1):
    """Hortaliza alargada: una punta redonda y la otra cortada, para que se vea por dentro."""
    V, F = [], []
    for j in range(n + 1):
        u = j / n; f = math.sqrt(max(0.0004, 1 - max(0, (u - (1 - r * punta / L)) / (r * punta / L)) ** 2))
        for i in range(k): t = 2 * PI * i / k; q = r * f * (1 + bulto * noise.noise(Vector((math.cos(t), math.sin(t), u * 5 + sem))) + (estria(t, u) if estria else 0)); V.append((q * math.cos(t), (u - 0.5) * L, q * math.sin(t)))
    for j in range(n):
        for i in range(k): F.append((j * k + i, j * k + (i + 1) % k, (j + 1) * k + (i + 1) % k, (j + 1) * k + i))
    F.append(tuple(n * k + i for i in range(k))); o = objeto(nombre, V, F, piel); o.location = (0, 0, -1)
    if corte:
        V, F, Ro = [(0, 0, 0)], [], [0]; m = 24
        for j in range(1, m + 1):
            for i in range(k): p = o.data.vertices[i].co; V.append((p.x * j / m, 0, p.z * j / m)); Ro.append(j / m)
        F = [(0, 1 + i, 1 + (i + 1) % k) for i in range(k)] + [(1 + j * k + i, 1 + (j + 1) * k + i, 1 + (j + 1) * k + (i + 1) % k, 1 + j * k + (i + 1) % k) for j in range(m - 1) for i in range(k)]; c = objeto('corte', V, F, corte); dato(c, 'ro', Ro); c.parent = o; c.location = (0, -L / 2 - 0.0002, 0)
    return o
def rodajas(H, o, n, r, e, cara, piel, sitios, P):
    for i, (x, y, rot) in enumerate(sitios): q = disco(f'rod{i}', cara, r, e, piel, 64, 0.0005); dato(q, 'ro', [min(1, math.hypot(v.co.x, v.co.y) / r) for v in q.data.vertices]); P.append(a_la_mano(H, q, x, y, rot, 0.0006, P))
def pepino(H):
    pi = pinta('pepino', [(0.018, 0.055, 0.010), (0.045, 0.12, 0.020), (0.16, 0.26, 0.05)], 60, 0.38, 0.05, rel=0.5, dist=0.0011, escr=130, estira=(1, .18, 1)); ca = material('carne_p', rug=0.25, sss=0.4, radio=(.8, 1, .5), escala=0.003, coat=0.2); por_atributo(ca, 'ro', [(0.0, (0.66, 0.74, 0.42)), (0.45, (0.72, 0.79, 0.48)), (0.58, (0.80, 0.86, 0.62)), (0.92, (0.58, 0.70, 0.30)), (0.99, (0.07, 0.16, 0.03))], 0.10, 200)
    o = cilindro('pepino', pi, 0.118, 0.0205, ca, punta=1.1, estria=lambda t, u: 0.012 * math.cos(9 * t)); print('pepino', round(volumen(o) * 0.97), 'g'); P = [a_la_mano(H, o, 0.000, 0.044, (0, 0, 0.50))]; rodajas(H, o, 3, 0.0205, 0.0055, ca, pi, [(-0.018, -0.026, (0.2, 0, 0)), (-0.030, -0.010, (0.25, 0.1, 1)), (0.006, -0.034, (0.1, 0.15, 2))], P)
def calabacin(H):
    pi = pinta('calabacin', [(0.016, 0.060, 0.010), (0.040, 0.115, 0.018), (0.17, 0.29, 0.07)], 190, 0.30, 0.05, rel=0.08, coat=0.15, estira=(1, .45, 1)); ca = material('carne_cb', rug=0.4, sss=0.4, radio=(.9, 1, .6), escala=0.003); por_atributo(ca, 'ro', [(0.0, (0.82, 0.83, 0.56)), (0.55, (0.86, 0.87, 0.64)), (0.93, (0.76, 0.81, 0.46)), (0.99, (0.06, 0.14, 0.02))], 0.10, 120)
    o = cilindro('calabacin', pi, 0.118, 0.0215, ca, punta=0.35, estria=lambda t, u: 0.012 * math.cos(6 * t)); print('calabacín', round(volumen(o) * 0.95), 'g'); tl = tubo_curvo('t', pinta('tl', [(0.16, 0.24, 0.07), (0.30, 0.38, 0.14)], 90, 0.6), lambda u: (0, 0.058 + 0.012 * u, 0), lambda u: 0.0085 * (1 - 0.25 * u), 6, 6); tl.location = (0, 0, 0); tl.parent = o; P = [a_la_mano(H, o, 0.000, 0.046, (0, 0, 0.50))]; rodajas(H, o, 3, 0.0215, 0.0065, ca, pi, [(-0.018, -0.026, (0.2, 0, 0)), (-0.031, -0.008, (0.25, 0.1, 1))], P)
def berenjena(H):
    pi = pinta('berenjena', [(0.014, 0.006, 0.020), (0.035, 0.012, 0.045)], 20, 0.13, 0.03, rel=0.0, coat=0.6); ca = material('carne_be', rug=0.6, sss=0.3, radio=(1, .95, .7), escala=0.003); por_atributo(ca, 'ro', [(0.0, (0.84, 0.80, 0.60)), (0.90, (0.88, 0.85, 0.68)), (0.97, (0.44, 0.42, 0.22)), (1.0, (0.03, 0.01, 0.04))], 0.16, 130); ve = pinta('verde_b', [(0.10, 0.17, 0.05), (0.22, 0.30, 0.10)], 80, 0.6, 0.1)
    o = cilindro('berenjena', pi, 0.092, 0.0285, ca, punta=1.3, estria=lambda t, u: -0.34 * u ** 1.6); print('berenjena', round(volumen(o) * 0.85), 'g')
    for k in range(5): h = hoja('h', ve, 0.026, 0.017, -0.5, 0.0004, sem=k, nl=12, nw=6); h.parent = o; a = k * 2 * PI / 5; h.matrix_local = Matrix.Translation((0.0035 * math.cos(a), 0.0462, 0.0035 * math.sin(a))) @ Matrix.Rotation(-a, 4, 'Y') @ Matrix.Rotation(PI / 2, 4, 'Y') @ Matrix.Rotation(PI + 0.50, 4, 'X')
    tl = tubo_curvo('t', ve, lambda u: (0.004 * u * u, 0.044 + 0.020 * u, 0), lambda u: 0.0048 * (1 - 0.15 * u), 12, 8); tl.location = (0, 0, 0); tl.parent = o; o.scale = (1.14, 1.14, 1.14); a_la_mano(H, o, 0.000, 0.024, (0.05, 0, 0.5))
def pimiento(H):
    m = pinta('pimiento', [(0.50, 0.012, 0.010), (0.64, 0.030, 0.015)], 14, 0.13, 0.2, (1, .2, .1), 0.003, 0.03, 0.0003, coat=0.6); o = esfera('pimiento', m, 6)
    for v in o.data.vertices: c = v.co.copy(); t = math.atan2(c.y, c.x); ro = math.hypot(c.x, c.y); q = (ro ** 3.2 + abs(c.z) ** 3.2) ** (1 / 3.2); c /= q; lb = 1 + 0.085 * (abs(math.cos(2 * t)) ** 0.6 - 0.5) * 1.6; af = 1 - 0.13 * max(0, -c.z); z = c.z * 1.08 - (0.30 * math.exp(-(ro / 0.34) ** 2) if c.z > 0 else -0.22 * math.exp(-(ro / 0.3) ** 2)); v.co = Vector((c.x * lb * af, c.y * lb * af, z)) * 0.034 * (1 + 0.04 * noise.noise(c * 1.5))
    pesar(o, 175, 0.62); ve = pinta('tallo_p', [(0.08, 0.20, 0.03), (0.18, 0.33, 0.07)], 70, 0.45, 0.1); tl = tubo_curvo('t', ve, lambda u: (0.008 * u * u, 0, 0.025 + 0.024 * u), lambda u: 0.0095 * (1 - u) ** 3 + 0.0040 + 0.0012 * u, 12, 14); tl.location = (0, 0, 0); tl.parent = o; a_la_mano(H, o, 0.000, 0.016, (-0.55, 0.15, 0.2))
def zanahoria(H):
    m = pinta('zanahoria', [(0.72, 0.20, 0.020), (0.88, 0.32, 0.035)], 35, 0.45, 0.25, (1, .5, .15), 0.003, 0.5, 0.0011, escr=70, estira=(.5, 2.2, .5)); ve = pinta('tz', [(0.16, 0.26, 0.05), (0.28, 0.40, 0.09)], 90, 0.6, 0.1); P = []
    for i, (x, y, g) in enumerate([(-0.016, 0.020, 0.55), (0.014, 0.034, 0.42)]):
        o = tubo_curvo('zanahoria', m, lambda u: (0.003 * math.sin(u * 3 + i), (u - 0.5) * 0.145, 0.002 * math.sin(4 * u + i)), lambda u: 0.0152 * (1 - 0.72 * u ** 1.25) * math.sqrt(min(1, u * 16 + 0.05)) * (1 if u < 0.97 else 0.5), 28, 60); pesar(o, 60, 1.03)
        for k in range(5): t = tubo_curvo('t', ve, lambda u: (0.004 * math.cos(k * 1.3) * (0.4 + u), -0.0720 - 0.012 * u, 0.004 * math.sin(k * 1.3) * (0.4 + u)), lambda u: 0.0016 * (1 - 0.3 * u), 8, 5); t.location = (0, 0, 0); t.parent = o
        P.append(a_la_mano(H, o, x, y, (0, 0, g + PI), 0.0015, P))
def judias_verdes(H):
    m = pinta('judia', [(0.10, 0.24, 0.025), (0.19, 0.37, 0.05)], 45, 0.38, 0.25, (.6, 1, .3), 0.002, 0.12, 0.0005); P = []
    for i in range(20):
        a, b = R.gauss(0, 0.004), R.uniform(0, 6); o = tubo_curvo('judia', m, lambda u: (a * 4 * (u - .5) ** 2 + 0.0015 * math.sin(7 * u + b), (u - 0.5) * 0.118, 0.0012 * math.sin(5 * u + b)), lambda u: 0.0053 * min(1, (math.sin(PI * min(1, u + 0.02)) * 5) ** 0.6) * (1 + 0.06 * math.sin(u * 42 + b)), 14, 50, aplana=0.72); f = 0 if i < 8 else 1 if i < 15 else 2; j = i - (0, 8, 15)[f]; P.append(a_la_mano(H, o, -0.036 + 0.0105 * j + 0.005 * f, 0.022 + R.gauss(0, 0.006), (0, R.uniform(-.3, .3), 0.35 + R.gauss(0, 0.05)), 0.0006, P[-12:]))
    print('judía', round(volumen(P[0]), 1), 'g')
def esparragos(H):
    m = material('esparrago', rug=0.42, sss=0.25, radio=(.6, 1, .3), escala=0.002); por_atributo(m, 'largo', [(0.0, (0.62, 0.66, 0.36)), (0.22, (0.27, 0.42, 0.09)), (0.72, (0.13, 0.27, 0.045)), (0.92, (0.085, 0.13, 0.055))], 0.12, 60); es = pinta('escama', [(0.10, 0.17, 0.05), (0.16, 0.13, 0.10)], 60, 0.5, 0.1); P = []; L = 0.158
    for i in range(8):
        b = R.uniform(0, 6); rr = lambda u: 0.0056 * (1 - 0.14 * u) if u < 0.80 else 0.0056 * 0.89 * (1 + 0.22 * math.sin(PI * (u - .80) / .20 * 0.9)) * math.sqrt(max(0.01, 1 - ((u - 0.80) / 0.20) ** 2.4)); eje = lambda u: (0.003 * math.sin(2.6 * u + b), (u - 0.5) * L, 0.002 * math.sin(3 * u + b)); o = tubo_curvo('esparrago', m, eje, rr, 16, 60); dato(o, 'largo', [v.co.y / L + 0.5 for v in o.data.vertices]); e = hoja('esc', es, 0.011, 0.0068, -0.35, 0.0002, nl=8, nw=4, punta=0.8); e.location = (0, 0, -1); e.hide_render = True
        for k in range(26):
            u = (0.14 + 0.13 * k) if k < 5 else 0.78 + 0.009 * (k - 5); a = k * 2.4 + b; p = Vector(eje(min(u, 0.99))); r = rr(min(u, 0.985)); q = bpy.data.objects.new('e', e.data); bpy.context.collection.objects.link(q); q.parent = o; s = 1.0 if k < 5 else 0.85 - 0.018 * (k - 5); q.matrix_local = Matrix.Translation(p + Vector((math.sin(a) * r * 0.92, 0, math.cos(a) * r * 0.92))) @ Matrix.Rotation(a, 4, 'Y') @ Matrix.Rotation(0.06, 4, 'X') @ Matrix.Diagonal((s, s, s, 1))
        f = 0 if i < 5 else 1; P.append(a_la_mano(H, o, -0.030 + 0.0140 * (i - 5 * f) + 0.007 * f + R.gauss(0, 0.001), 0.028 + R.gauss(0, 0.005), (0, R.uniform(0, 6), 0.30 + R.gauss(0, 0.03)), 0.0006, P))
    print('espárrago', round(volumen(P[0]), 1), 'g')
def champinones(H):
    so = pinta('seta', [(0.78, 0.68, 0.54), (0.90, 0.84, 0.74)], 40, 0.6, 0.35, (1, .9, .7), 0.003, 0.25, 0.0006); la = pinta('laminas', [(0.26, 0.15, 0.10), (0.42, 0.28, 0.20)], 200, 0.8, 0.1); pr = [(0.0065, -0.0185), (0.0072, -0.0165), (0.0062, -0.010), (0.0066, -0.003), (0.0150, -0.0015), (0.0165, -0.0030), (0.0178, 0.0005), (0.0180, 0.0045), (0.0165, 0.0095), (0.0125, 0.0138), (0.0070, 0.0160), (0.0005, 0.0168)]
    def per(u): x = u * (len(pr) - 1); i = min(len(pr) - 2, int(x)); f = x - i; return tuple(pr[i][j] * (1 - f) + pr[i + 1][j] * f for j in (0, 1))
    o = girada('seta', so, per, 48, 66); o.data.materials.append(la)
    for p in o.data.polygons: q = p.center; p.material_index = 1 if -0.0032 < q.z < -0.0014 and 0.0075 < math.hypot(q.x, q.y) < 0.0150 else 0
    for v in o.data.vertices: v.co *= 1 + 0.05 * noise.noise(v.co * 60)
    md = volumen(o) * 0.95; print('champiñón', round(md, 1), 'g'); pesar(o, 18.5, 0.95); o.data.transform(Matrix.Diagonal((*o.scale, 1))); o.scale = (1, 1, 1); pila(H, [o], 9, 8, a=0.048, b=0.054, alto=0.07, paso=0.016, giro=lambda: (R.gauss(0, 0.7), R.gauss(0, 0.7), R.uniform(0, 6)))
def cebolla(H):
    m = pinta('cebolla', [(0.40, 0.16, 0.035), (0.62, 0.30, 0.085), (0.76, 0.46, 0.17)], 60, 0.27, 0.15, (1, .6, .2), 0.002, 0.25, 0.0005, coat=0.3, estira=(1, 1, .12)); o = redonda('cebolla', m, 0.0315, 0.93, 0, 0, 0.3, 0.02, 2, lambda t, z: 0.006 * math.cos(11 * t))
    for v in o.data.vertices: q = v.co; u = q.z / 0.0315; ro = math.hypot(q.x, q.y) / 0.0315; q.z += 0.0315 * (0.34 * math.exp(-(ro / 0.17) ** 2) if u > 0 else -0.06 * math.exp(-(ro / 0.15) ** 2))
    pesar(o, 125, 0.95); ra = pinta('raiz', [(0.50, 0.38, 0.20), (0.70, 0.58, 0.36)], 200, 0.8); 
    for k in range(7): t = tubo_curvo('p', m, lambda u: (0.0022 * math.cos(k) * (1 + 1.6 * u), 0.0022 * math.sin(k) * (1 + 1.6 * u), 0.036 + 0.013 * u), lambda u: 0.0016 * (1 - 0.6 * u), 6, 6); t.location = (0, 0, 0); t.parent = o
    a_la_mano(H, o, -0.002, 0.012, (-0.45, 0.25, 0))
def alcachofas(H):
    m = material('alcachofa', rug=0.55, sss=0.2, radio=(.8, 1, .4), escala=0.002); n, l = nodos(m); por_atributo(m, 'punta', [(0.0, (0.66, 0.68, 0.36)), (0.45, (0.38, 0.46, 0.15)), (0.95, (0.22, 0.28, 0.10))], 0.2, 80); hj = hoja('b', m, 0.030, 0.021, 0.55, 0.0006, punta=0.72, nl=16, nw=8); dato(hj, 'punta', [v.co.y / 0.030 for v in hj.data.vertices]); hj.hide_render = True; co = bola('base', m, 0.0125, 0.0125, 0.0165, 4)
    def una():
        o = copia(co); o.hide_render = False
        for k in range(46):
            a = k * 2.39996; f = k / 46; h = bpy.data.objects.new('h', hj.data); bpy.context.collection.objects.link(h); h.parent = o; s = 1.0 - 0.30 * f; r = 0.0125 * (1 - 0.72 * f); h.matrix_local = Matrix.Rotation(a, 4, 'Z') @ Matrix.Translation((0, -r, -0.0125 + 0.016 * f)) @ Matrix.Rotation(PI / 2 + 0.34 - 0.62 * f, 4, 'X') @ Matrix.Rotation(PI, 4, 'Y') @ Matrix.Diagonal((s, s, s, 1))
        t = tubo_curvo('t', m, lambda u: (0, 0, -0.014 - 0.012 * u), lambda u: 0.0062, 14, 6); t.location = (0, 0, 0); t.parent = o; return o
    co.hide_render = True; P = []
    for x, y, r in [(-0.026, -0.006, (1.15, 0, 0.3)), (0.024, -0.008, (1.1, 0, -0.5)), (-0.022, 0.044, (0.9, 0, 0.6)), (0.022, 0.040, (1.0, 0, -0.2))]: P.append(a_la_mano(H, una(), x, y, r, 0.003, P))
def calabaza(H):
    m = pinta('calabaza', [(0.80, 0.30, 0.025), (0.92, 0.45, 0.055)], 45, 0.5, 0.35, (1, .6, .2), 0.003, 0.35, 0.0008, escr=300); pi = pinta('pc', [(0.36, 0.24, 0.07), (0.52, 0.36, 0.13)], 60, 0.6, 0.05); P = []
    for i in range(4):
        o = taco(f'd{i}', m, 0.0245 * R.uniform(.9, 1.1), 0.0235 * R.uniform(.9, 1.1), 0.0235, sub=5, exp=14, bulto=0.05, sem=i * 2)
        if i < 2:
            o.data.materials.append(pi)
            for p in o.data.polygons: p.material_index = 1 if p.normal.z > 0.9 else 0
        P.append(o)
    md = sum(volumen(p) for p in P) / 4; k = round(160 / md); print('dado', round(md, 1), k); pila(H, P, int(k * 1.3), k, a=0.046, b=0.052, alto=0.066, paso=0.016)
def repollo(H):
    m = material('repollo', rug=0.4, sss=0.35, radio=(.9, 1, .6), escala=0.002); n, l = nodos(m); oi = n.new('ShaderNodeObjectInfo'); r = rampa(n, l, oi.outputs['Random'], [(0.0, (0.88, 0.89, 0.66)), (0.5, (0.70, 0.78, 0.38)), (0.95, (0.42, 0.58, 0.16))]); l.new(r.outputs['Color'], n['Principled BSDF'].inputs['Base Color']); P = []
    for i in range(6): a, b = R.uniform(0.003, 0.009), R.uniform(0, 6); o = tubo_curvo(f't{i}', m, lambda u: ((u - 0.5) * 0.046 , a * math.sin(2.2 * u + b), 0.004 * math.sin(5 * u + b)), lambda u: 0.0033, 6, 24, aplana=0.28); P.append(o)
    granos(H, P, 230, 250, 4, 0.0036, material('d', (0.50, 0.58, 0.26), 0.8), a=0.052, b=0.060, inclina=0.35)

HONDA = AHUECADA
MAS = {**{n: (globals()[n], HONDA, 78) for n in 'arroz_integral espaguetis fideos_arroz cuscus quinoa bulgur gnocchi granola lentejas garbanzos alubias maiz guisantes uvas fresas arandanos atun_lata gambas calamar mejillones pulpo soja_texturizada nueces cacahuetes anacardos pistachos avellanas pipas aceitunas coliflor cherry champinones alcachofas calabaza repollo chia datiles jamon_serrano fiambre_pavo jamon_cocido'.split()},
       **{n: (globals()[n], LISA, 78) for n in 'boniato pan_integral tortilla_trigo tortilla_maiz tortitas_arroz mango pina melon miel pavo muslo picada solomillo lomo conejo merluza bacalao lubina atun_fresco sardinas lomo_embuchado tofu tempeh seitan proteina queso_cabra feta mozzarella crema_cacahuete mantequilla tahini chocolate mayonesa pesto tomate pepino pimiento calabacin berenjena zanahoria judias_verdes esparragos cebolla'.split()},
       **{n: (globals()[n], LISA, 72) for n in 'copos_maiz claras skyr queso_batido requeson hummus espinacas lechuga'.split()},
       **{n: (globals()[n], LISA, 64) for n in 'manzana naranja mandarina pera melocoton kiwi sandia'.split()}}
def foto_mas(cual, res, mu, ruta=None):
    R.seed(5); limpiar(); f, pose, lente = MAS[cual]; arm, malla = mano(**pose); bvh, V = arbol(malla); suelo = min(v.z for v in V if v.y < 0.08); mesa(suelo + 0.001); f(dict(bvh=bvh, malla=malla, suelo=suelo + 0.001)); bpy.context.view_layer.update()
    k = 0.018 if lente < 70 else 0; escena((res, res), mu, pos=(0.03, -0.220 + k, 0.405), hacia=(0.006 + (78 - lente) * 0.0012, 0.047 + k, 0.016), lente=lente); dibujar(ruta or f'f_{cual}.png')
if __name__ == '__main__':
    import time, traceback; a = sys.argv[1:]; res, mu = int(a[0]), int(a[1]); mal = []
    for c in a[2:]:
        t = time.time()
        try: (foto_mas if c in MAS else foto)(c, res, mu); print('LISTO', c, round(time.time() - t), 's', flush=True)
        except Exception: mal.append(c); print('FALLO', c); traceback.print_exc()
    if mal: print('FALLAN', *mal); sys.exit(1)
