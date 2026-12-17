"""Run in background Blender on art/blood_scythe/blood_scythe_study_v3.blend."""
import bpy
import bmesh
import re
from math import pi, sin, cos, radians
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree
from pathlib import Path

root = Path(__file__).resolve().parents[2]
assets = root / 'src/main/resources/assets/broom_addon'
stage = root / '.tmp/blood_addon'
stage.mkdir(parents=True, exist_ok=True)
assert bpy.app.background and Path(bpy.data.filepath).name == 'blood_scythe_study_v3.blend'
source = bpy.data.collections['Blood scythe']
scene = bpy.data.scenes.new('Blood Broom')
bpy.context.window.scene = scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 1
scene.render.dither_intensity = 0

# Bake the source shaders onto swatches. Keep the original spatter UVs on the left.
materials = sorted({m for ob in source.all_objects for m in ob.data.materials}, key=lambda m: m.name)
steel = bpy.data.materials['Bloodsteel - spatter']
materials.remove(steel)
materials.insert(0, steel)
assert len(materials) == 15
assert materials[1].name == 'Ash bone'
tiles = [(0, 0, 64, 128), (64, 0, 64, 32)] + [
    (64 + 16*(i%4), 32 + 24*(i//4), 16, 24) for i in range(13)]
atlas = bpy.data.images.new('blood_broom.png', width=128, height=128, alpha=False)
verts = []
for m, (x, y, w, h) in zip(materials, tiles):
    verts.extend([(0, a*.24, b*.24) for a,b in [(x,y),(x+w,y),(x+w,y+h),(x,y+h)]])
    tree = m.node_tree
    target = tree.nodes.new('ShaderNodeTexImage')
    target.image = atlas
    tree.nodes.active = target
    base = tree.nodes['Principled BSDF'].inputs['Base Color']
    emit = tree.nodes.new('ShaderNodeEmission')
    if base.is_linked:
        tree.links.new(base.links[0].from_socket, emit.inputs[0])
    else:
        emit.inputs[0].default_value = base.default_value
    tree.links.new(emit.outputs[0], tree.nodes['Material Output'].inputs[0])
swatches = bpy.data.meshes.new('Swatches')
swatches.from_pydata(verts, [], [tuple(range(i,i+4)) for i in range(0,len(verts),4)])
spatter = swatches.uv_layers.new(name='Spatter')
bake = swatches.uv_layers.new(name='Bake')
swatches.uv_layers.active = bake
bake.active_render = True
for i, m in enumerate(materials):
    swatches.materials.append(m)
    swatches.polygons[i].material_index = i
    x,y,w,h = tiles[i]
    for j,(a,b) in enumerate([(0,0),(1,0),(1,1),(0,1)]):
        spatter.data[4*i+j].uv = a,b
        bake.data[4*i+j].uv = (x+w*a)/128,(y+h*b)/128
panel = bpy.data.objects.new('Bake', swatches)
scene.collection.objects.link(panel)
bpy.context.view_layer.objects.active = panel
panel.select_set(True)
bpy.ops.object.bake(type='EMIT', margin=1, uv_layer='Bake')
atlas.filepath_raw = str(assets/'textures/block/blood_broom.png')
atlas.file_format = 'PNG'
atlas.save()
atlas.pack()
bpy.data.objects.remove(panel, do_unlink=True)

material = bpy.data.materials.new('Broom')
material.use_nodes = True
tree = material.node_tree
tex = tree.nodes.new('ShaderNodeTexImage')
tex.image, tex.interpolation, tex.location = atlas,'Closest',(-480,240)
tree.links.new(tex.outputs['Color'],tree.nodes['Principled BSDF'].inputs['Base Color'])
group = bpy.data.collections.new('Blood Broom')
scene.collection.children.link(group)
# One source pixel per 1/16 block. Raise the heel so the tip clears the floor.
transform = Matrix.Translation((0,-1.45/16,13.3/16)) @ Matrix.Scale(1/16,4) @ Matrix.Rotation(-.18+radians(10),4,'X')

def add_part(name, mesh, matrix):
    mesh.update()
    uv = mesh.uv_layers.active or mesh.uv_layers.new()
    bounds = [(min(axis), max(axis)) for axis in zip(*(v.co for v in mesh.vertices))]
    center = [(lo+hi)/2 for lo,hi in bounds]
    for face in mesh.polygons:
        mat = mesh.materials[face.material_index]
        x,y,w,h = tiles[materials.index(mat)]
        # Drop the dominant normal axis. Keep the two remaining axes linear and
        # consistently ordered across the whole bone, including its long sides.
        normal = max(range(3), key=lambda k: abs(face.normal[k]))
        u, v = [k for k in (1, 0, 2) if k != normal]
        density = min(3.0, (w-2)/max(.01, bounds[u][1]-bounds[u][0]),
                      (h-2)/max(.01, bounds[v][1]-bounds[v][0]))
        for i in face.loop_indices:
            p = mesh.vertices[mesh.loops[i].vertex_index].co
            if mat == steel:
                a,b = uv.data[i].uv
            else:
                a = .5 + (p[u]-center[u])*density/w
                b = .5 + (p[v]-center[v])*density/h
            uv.data[i].uv = (x+a*w)/128,(y+b*h)/128
        if name in ('Hock', 'Forebone'):
            # A flattened UV island can stretch a single texel across a whole side.
            area = abs(sum(uv.data[i].uv.x * uv.data[j].uv.y - uv.data[j].uv.x * uv.data[i].uv.y
                           for i,j in zip(face.loop_indices, list(face.loop_indices)[1:]+[face.loop_start])))
            assert area * 128**2 / 2 >= 4 * face.area, ('Low UV density', name, face.index)
    mesh.materials.clear()
    mesh.materials.append(material)
    mesh.transform(transform @ matrix)
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    mesh.update()
    part = bpy.data.objects.new(name, mesh)
    group.objects.link(part)
    return part

skull = []
for ob in source.all_objects:
    if not ob.name.startswith('Cord'):
        part = add_part(ob.name, ob.data.copy(), ob.matrix_world)
        if ob.name in bpy.data.collections['05 - Skull'].objects:
            skull.append(part)

def rope(points, radius=.2, sides=6, name='Rope'):
    vs,fs = [],[tuple(reversed(range(sides)))]
    ref = (points[1]-points[0]).orthogonal().normalized()
    for i,pt in enumerate(points):
        if i == 0:
            tangent = (points[1]-pt).normalized()
        elif i == len(points)-1:
            tangent = (pt-points[i-1]).normalized()
        else:
            tangent = ((pt-points[i-1]).normalized() + (points[i+1]-pt).normalized()).normalized()
        if i:
            ref = last.rotation_difference(tangent) @ ref
        last = tangent
        axis = tangent.cross(ref).normalized()
        ref = axis.cross(tangent)
        for j in range(sides):
            angle = j*2*pi/sides
            vs.append(pt+radius*(cos(angle)*ref + sin(angle)*axis))
            if i:
                a,b = sides*i+j,sides*i+(j+1)%sides
                fs.append((a-sides,b-sides,b,a))
    fs.append(tuple(range(len(vs)-sides,len(vs))))
    tube = bpy.data.meshes.new('Cord')
    tube.from_pydata(vs,[],fs)
    tube.materials.append(bpy.data.materials['Hemp'])
    tube.materials.append(bpy.data.materials['Hemp highlight'])
    for face in tube.polygons:
        face.material_index = int(face.index % (sides+1) == 2)
    return add_part(name,tube,Matrix.Identity(4))

# Preserve the original joint and collar. The study's remaining strands follow
# a bevel modifier which is absent on the in-game, square-sided cranium.
cords = sorted([ob for ob in source.all_objects if ob.name.startswith('Cord')], key=lambda ob: ob.name)
assert cords[27].name == 'Cord.027'
for k in range(0,27,3):
    strands = cords[k:k+3]
    n = len(strands[0].data.vertices)//6
    assert all(len(s.data.vertices)==6*n for s in strands)
    centers = [sum((s.matrix_world @ s.data.vertices[i*6+j].co for s in strands for j in range(6)), Vector())/18 for i in range(n)]
    rope(centers[:-1:8]+[centers[-1]], sides=4)

# Mirror the two continuous ties across the crown and underside. The second
# strand passes over the first at each temple, held together by two turns.
harness = []
for path in [
    [(1.02,12.25,-5.1), (2.03,12.43,-5.1), (2.30,12.49,-5.02),
     (2.39,12.72,-4.85), (2.39,13.84,-3.49), (2.39,15.28,-1.73),
     (2.32,15.42,-1.47), (2.09,15.45,-1.385)],
    [(1.02,12.3,-4.63), (1.45,12.36,-3.16), (1.98,12.43,-2.36),
     (2.28,12.49,-2.23), (2.39,12.8,-2.36), (2.43,13.22,-2.82),
     (2.77,13.74,-3.45), (2.77,13.95,-3.81), (2.39,14.31,-4.75),
     (2.39,14.48,-5.49), (2.32,14.49,-5.75), (2.08,14.49,-5.84)]
]:
    half = [Vector(p) for p in path]
    harness.append(rope(half + [Vector((-x,y,z)) for x,y,z in reversed(half)], .19, name='Skull tie'))
for sign in (-1,1):
    for z in (-3.38,-3.68):
        turn = [Vector((sign*x,y,z)) for x,y in [
            (2.36,13.58), (2.53,13.41), (2.84,13.44), (2.99,13.65),
            (2.99,14.06), (2.84,14.25), (2.53,14.26), (2.36,14.08)]]
        harness.append(rope(turn, .135, name='Knot'))

def surface(ob):
    return BVHTree.FromPolygons([v.co for v in ob.data.vertices], [p.vertices[:] for p in ob.data.polygons])

for bone in skull:
    for strand in harness:
        assert not surface(bone).overlap(surface(strand)), (bone.name, strand.name)

bpy.context.view_layer.update()
for ob in group.objects:
    ob.select_set(True)
bpy.context.view_layer.objects.active = group.objects[0]
path = stage / 'blood_broom.obj'
for ob in group.objects:
    ob.location = (-.5,.5,0)
bpy.context.view_layer.update()
bpy.ops.wm.obj_export(filepath=str(path), forward_axis='Z', up_axis='Y',
                      export_selected_objects=True, export_uv=True, export_normals=True,
                      export_triangulated_mesh=True, export_materials=True)
for ob in group.objects:
    ob.location = (0,0,0)
obj = path.read_text().splitlines()
assert {s for s in obj if s.startswith('usemtl ')} == {'usemtl Broom'}
assert all(0 <= float(value) <= 1 for s in obj if s.startswith('vt ') for value in s.split()[1:])
points = [(x-.5,y,z-.5) for x,y,z in [list(map(float, s.split()[1:])) for s in obj if s.startswith('v ')]]
triangles = [[int(v.split('/')[0])-1 for v in s.split()[1:]] for s in obj if s.startswith('f ')]
print('Mesh:',len(points),len(triangles),[(min(c),max(c)) for c in zip(*points)])
# Check the actual eight picking volumes, including both tips of the curved blade.
variants = (root/'src/main/java/local/broomaddon/BroomVariant.java').read_text(encoding='utf-8')
definition = variants.split('BLOOD("blood_broom"')[1].split(')))')[0] + ')'
parts = [tuple(map(float, s.split(','))) for s in re.findall(r'new Part\(([^)]+)\)', definition)]
assert len(parts) == 8
for i, j, k in triangles:
    a, b, c = points[i], points[j], points[k]
    for v in range(11):
        for u in range(11-v):
            x, y, z = (p+(q-p)*u/10+(r-p)*v/10 for p,q,r in zip(a,b,c))
            assert any(2*abs(x) <= w and low <= y <= high and back <= z <= front
                       for w,low,high,back,front in parts), ('Outside blood_broom hitboxes', x, y, z)
(assets/'models/entity/blood_broom.obj').write_bytes(path.read_bytes())
for old in list(bpy.data.scenes):
    if old!=scene:
        bpy.data.scenes.remove(old)
bpy.data.orphans_purge(do_recursive=True)
bpy.context.preferences.filepaths.save_version = 0
bpy.ops.wm.save_as_mainfile(filepath=str(root/'content/models/blood_broom_v2.blend'))
