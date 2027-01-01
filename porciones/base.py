"""Escena común: una mano de 19 cm con la palma hacia arriba, luz de estudio y cámara. Unidades: metros."""
import bpy, math, random, sys
from mathutils import Vector, Matrix, Euler, noise
GLB = 'left.glb'
ESCALA = 1.07   # de la muñeca a la punta del corazón, unos 19 cm

def limpiar():
    bpy.ops.wm.read_factory_settings(use_empty=True)

def nodos(m): m.use_nodes = True; return m.node_tree.nodes, m.node_tree.links
def material(nombre, color=(0.8, 0.8, 0.8), rug=0.5, sss=0.0, radio=(1, 0.4, 0.25), escala=0.004, esp=0.5, trans=0.0, ior=1.45, coat=0.0):
    m = bpy.data.materials.new(nombre); n, l = nodos(m); b = n['Principled BSDF']
    b.inputs['Base Color'].default_value = (*color, 1); b.inputs['Roughness'].default_value = rug; b.inputs['Specular IOR Level'].default_value = esp
    b.inputs['Subsurface Weight'].default_value = sss; b.inputs['Subsurface Radius'].default_value = radio; b.inputs['Subsurface Scale'].default_value = escala
    b.inputs['Transmission Weight'].default_value = trans; b.inputs['IOR'].default_value = ior; b.inputs['Coat Weight'].default_value = coat
    return m

def piel():
    m = material('piel', (0.72, 0.43, 0.32), 0.48, 0.28, (1, 0.35, 0.2), 0.006, 0.45); n, l = nodos(m); b = n['Principled BSDF']
    tc = n.new('ShaderNodeTexCoord')
    # Manchas suaves de color y poro fino
    a = n.new('ShaderNodeTexNoise'); a.inputs['Scale'].default_value = 26; a.inputs['Detail'].default_value = 4; l.new(tc.outputs['Object'], a.inputs['Vector'])
    r = n.new('ShaderNodeValToRGB'); r.color_ramp.elements[0].position = 0.3; r.color_ramp.elements[0].color = (0.60, 0.31, 0.21, 1); r.color_ramp.elements[1].position = 0.72; r.color_ramp.elements[1].color = (0.79, 0.53, 0.39, 1)
    l.new(a.outputs['Fac'], r.inputs['Fac']); l.new(r.outputs['Color'], b.inputs['Base Color'])
    v = n.new('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = 900; l.new(tc.outputs['Object'], v.inputs['Vector'])
    g = n.new('ShaderNodeTexNoise'); g.inputs['Scale'].default_value = 130; g.inputs['Detail'].default_value = 6; l.new(tc.outputs['Object'], g.inputs['Vector'])
    s = n.new('ShaderNodeMath'); s.operation = 'MULTIPLY_ADD'; s.inputs[1].default_value = 0.35; l.new(v.outputs['Distance'], s.inputs[0]); l.new(g.outputs['Fac'], s.inputs[2])
    im = n.new('ShaderNodeTexImage'); im.image = bpy.data.images.load('rayas.png'); im.image.colorspace_settings.name = 'Non-Color'; u = n.new('ShaderNodeUVMap'); u.uv_map = 'plano'; l.new(u.outputs['UV'], im.inputs['Vector'])
    # solo por dentro de la mano
    mx = n.new('ShaderNodeMix'); mx.data_type = 'RGBA'; mx.blend_type = 'MULTIPLY'; mx.inputs['B'].default_value = (0.60, 0.36, 0.33, 1); fa = n.new('ShaderNodeMath'); fa.operation = 'MULTIPLY'; fa.inputs[1].default_value = 0.75; l.new(im.outputs['Color'], fa.inputs[0]); l.new(fa.outputs[0], mx.inputs['Factor']); l.new(r.outputs['Color'], mx.inputs['A']); l.new(mx.outputs['Result'], b.inputs['Base Color'])
    b2 = n.new('ShaderNodeBump'); b2.invert = True; b2.inputs['Strength'].default_value = 0.8; b2.inputs['Distance'].default_value = 0.0011; l.new(im.outputs['Color'], b2.inputs['Height'])
    bu = n.new('ShaderNodeBump'); l.new(b2.outputs['Normal'], bu.inputs['Normal']); bu.inputs['Strength'].default_value = 0.22; bu.inputs['Distance'].default_value = 0.0012; l.new(s.outputs[0], bu.inputs['Height']); l.new(bu.outputs['Normal'], b.inputs['Normal'])
    return m

Y0, Y1, Z0, Z1 = -0.08, 0.09, -0.145, 0.085
def mano(cerrar=(14, 20, 14), pulgar=14, hueco=5):
    """La palma queda mirando a +Z y los dedos a +Y. [cerrar]: grados que dobla cada nudillo. Centro de la palma en el origen."""
    antes = set(bpy.data.objects); bpy.ops.import_scene.gltf(filepath=GLB); nuevos = [o for o in bpy.data.objects if o not in antes]
    arm = next(o for o in nuevos if o.type == 'ARMATURE'); malla = next(o for o in nuevos if o.type == 'MESH' and 'hand' in o.name.lower())
    for o in nuevos:
        if o not in (arm, malla): bpy.data.objects.remove(o)
    bpy.context.view_layer.update()
    # UV de la mano en reposo, para los pliegues
    uv = malla.data.uv_layers.new(name='plano')
    for l in malla.data.loops: c = malla.matrix_world @ malla.data.vertices[l.vertex_index].co; uv.data[l.index].uv = ((c.y - Y0) / (Y1 - Y0), 1 - (c.z - Z0) / (Z1 - Z0))
    import bmesh
    bm = bmesh.new(); bm.from_mesh(malla.data); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=0.00002); bm.to_mesh(malla.data); bm.free()
    def girar(nombre, eje, grados):
        pb = arm.pose.bones[nombre]; h = pb.matrix.translation.copy(); E = arm.matrix_world.to_3x3().inverted() @ Vector(eje)
        pb.matrix = Matrix.Translation(h) @ Matrix.Rotation(math.radians(grados), 4, E) @ Matrix.Translation(-h) @ pb.matrix; bpy.context.view_layer.update()
    k = {'index': 0.9, 'middle': 1.0, 'ring': 1.08, 'pinky': 1.2}
    for f, q in (('ring', 0.5), ('pinky', 1.0)): girar(f'{f}-finger-metacarpal', (0, 0, 1), -hueco * q)
    for f, q in k.items():
        for parte, g in zip(('proximal', 'intermediate', 'distal'), cerrar): girar(f'{f}-finger-phalanx-{parte}', (0, 1, 0), g * q * SENTIDO)
    # los dedos, algo más juntos que en el modelo
    for f, g in (('index', 3), ('ring', -3), ('pinky', -7)): girar(f'{f}-finger-phalanx-proximal', (1, 0, 0), g * JUNTAR)
    girar('thumb-metacarpal', (0, 0, 1), -pulgar); girar('thumb-phalanx-distal', (0, 0, 1), -pulgar * 0.6)
    raiz = bpy.data.objects.new('mano', None); bpy.context.collection.objects.link(raiz); arm.parent = raiz; 
    # palma (+X) hacia +Z, dedos (-Z) hacia +Y
    raiz.matrix_world = Matrix.Scale(ESCALA, 4) @ Matrix(((0, 1, 0, 0.006), (0, 0, -1, 0.0), (1, 0, 0, 0.030), (0, 0, 0, 1)))
    malla.data.materials.clear(); malla.data.materials.append(piel()); m = malla.modifiers.new('s', 'SUBSURF'); m.levels = m.render_levels = 2
    for p in malla.data.polygons: p.use_smooth = True
    bpy.context.view_layer.update(); return arm, malla
SENTIDO, JUNTAR = 1, 1

def luz(nombre, pos, tam, fuerza, color=(1, 1, 1), hacia=(0, 0, 0.02)):
    d = bpy.data.lights.new(nombre, 'AREA'); d.size = tam; d.energy = fuerza; d.color = color; o = bpy.data.objects.new(nombre, d); bpy.context.collection.objects.link(o)
    o.location = pos; o.rotation_euler = (Vector(hacia) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler(); return o

def escena(res=(900, 900), muestras=64, pos=(0.0, -0.30, 0.46), hacia=(0, 0.02, 0.02), lente=62):
    s = bpy.context.scene; s.render.engine = 'CYCLES'; s.cycles.device = 'CPU'; s.cycles.samples = muestras; s.cycles.use_denoising = True; s.cycles.use_adaptive_sampling = True; s.cycles.adaptive_threshold = 0.03
    s.cycles.max_bounces = 8; s.render.resolution_x, s.render.resolution_y = res; s.render.threads_mode = 'AUTO'
    s.view_settings.view_transform = 'AgX'; s.view_settings.look = 'AgX - Punchy'; s.view_settings.exposure = 0.55
    w = bpy.data.worlds.new('m'); s.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (0.93, 0.95, 1, 1); w.node_tree.nodes['Background'].inputs[1].default_value = 0.22
    c = bpy.data.cameras.new('c'); c.lens = lente; o = bpy.data.objects.new('c', c); bpy.context.collection.objects.link(o); o.location = pos; o.rotation_euler = (Vector(hacia) - Vector(pos)).to_track_quat('-Z', 'Y').to_euler(); s.camera = o
    c.dof.use_dof = True; c.dof.focus_distance = (Vector(hacia) - Vector(pos)).length; c.dof.aperture_fstop = 11
    luz('clave', (-0.45, 0.35, 0.75), 0.38, 9.5, (1, 0.95, 0.87)); luz('relleno', (0.6, -0.15, 0.45), 0.7, 1.5, (0.88, 0.94, 1)); luz('contra', (0.2, 0.7, 0.35), 0.4, 2.2)
    return s
def dibujar(ruta): bpy.context.scene.render.filepath = ruta; bpy.ops.render.render(write_still=True)

# ---------- La mesa y las alturas
from mathutils.bvhtree import BVHTree
def arbol(*objs):
    dg = bpy.context.evaluated_depsgraph_get(); V, F = [], []
    for o in objs:
        e = o.evaluated_get(dg); m = e.to_mesh(); b = len(V); V += [o.matrix_world @ v.co for v in m.vertices]; F += [[b + i for i in p.vertices] for p in m.polygons]; e.to_mesh_clear()
    return BVHTree.FromPolygons(V, F), V
def altura(bvh, x, y, otro=None):
    h = bvh.ray_cast(Vector((x, y, 0.5)), Vector((0, 0, -1)))[0]; return h.z if h else otro
def mesa(z, color=(0.155, 0.27, 0.34)):
    bpy.ops.mesh.primitive_plane_add(size=4, location=(0, 0, z)); o = bpy.context.object; o.data.materials.append(material('mesa', color, 0.55, esp=0.3)); return o

def objeto(nombre, V, F, mat=None, liso=True):
    me = bpy.data.meshes.new(nombre); me.from_pydata([tuple(v) for v in V], [], F); me.update(); o = bpy.data.objects.new(nombre, me); bpy.context.collection.objects.link(o)
    if mat: me.materials.append(mat)
    if liso:
        for p in me.polygons: p.use_smooth = True
    return o
def esfera(nombre, mat, sub=4, r=1.0):
    bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=sub, radius=r); o = bpy.context.object; o.name = nombre; o.data.materials.append(mat)
    for p in o.data.polygons: p.use_smooth = True
    return o
def copia(o):
    c = bpy.data.objects.new(o.name, o.data); bpy.context.collection.objects.link(c)
    for m in o.modifiers: pass
    return c
def volumen(o):
    import bmesh
    dg = bpy.context.evaluated_depsgraph_get(); bm = bmesh.new(); bm.from_mesh(o.evaluated_get(dg).data); bm.transform(o.matrix_world); v = abs(bm.calc_volume()) * 1e6; bm.free(); return v   # ml

def soltar(piezas, pasivos, cuadros=110, caja=None, friccion=0.9, libre=25, suelo=None):
    """Deja caer las piezas de verdad sobre la mano y se queda con la postura final."""
    s = bpy.context.scene; bpy.ops.rigidbody.world_add(); w = s.rigidbody_world; w.substeps_per_frame = 20; w.solver_iterations = 30; w.point_cache.frame_end = cuadros + 5; s.gravity = (0, 0, -9.81)
    def poner(o, tipo, forma):
        bpy.context.view_layer.objects.active = o; bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.ops.rigidbody.object_add(type=tipo); r = o.rigid_body; r.collision_shape = forma; r.friction = friccion; r.restitution = 0.0; r.use_margin = True; r.collision_margin = 0.0003; return r
    fijos = []
    for o in pasivos:
        dg = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(o.evaluated_get(dg)); c = bpy.data.objects.new('fijo', me); bpy.context.collection.objects.link(c); c.matrix_world = o.matrix_world.copy()
        bpy.context.view_layer.update(); poner(c, 'PASSIVE', 'MESH'); fijos.append(c)
    if caja:
        cx, cy, a, b, z0, z1 = caja; n = 40; V = []; F = []
        for k in range(n): t = 2 * math.pi * k / n; V += [(cx + a * math.cos(t), cy + b * math.sin(t), z0), (cx + a * 1.12 * math.cos(t), cy + b * 1.12 * math.sin(t), z1)]
        for k in range(n): i, j = 2 * k, 2 * ((k + 1) % n); F.append((i, i + 1, j + 1, j))
        c = objeto('caja', V, F); md = c.modifiers.new('g', 'SOLIDIFY'); md.thickness = 0.01; md.offset = 1 if False else -1; bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); c2 = bpy.data.objects.new('caja2', bpy.data.meshes.new_from_object(c.evaluated_get(dg))); bpy.context.collection.objects.link(c2); bpy.data.objects.remove(c); bpy.context.view_layer.update(); poner(c2, 'PASSIVE', 'MESH'); fijos.append(c2)
    for o in piezas: r = poner(o, 'ACTIVE', 'CONVEX_HULL'); r.mass = 0.01; r.linear_damping = 0.25 if caja else 0.6; r.angular_damping = 0.6 if caja else 0.85
    if suelo is not None:
        bpy.ops.mesh.primitive_plane_add(size=1, location=(0, 0, suelo)); q = bpy.context.object; poner(q, 'PASSIVE', 'MESH'); fijos.append(q)
    for f in range(1, cuadros + 1): s.frame_set(f)
    dg = bpy.context.evaluated_depsgraph_get(); M = [o.evaluated_get(dg).matrix_world.copy() for o in piezas]
    bpy.ops.rigidbody.world_remove()
    for o, m in zip(piezas, M): o.matrix_world = m
    if caja and libre:
        for o in fijos: bpy.data.objects.remove(o)
        s.frame_set(1); bpy.context.view_layer.update(); return soltar(piezas, pasivos, libre, None, friccion, 0, suelo)
    for o in fijos: bpy.data.objects.remove(o)
    s.frame_set(1); bpy.context.view_layer.update()
