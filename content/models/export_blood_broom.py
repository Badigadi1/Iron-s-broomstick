"""Run in background Blender on art/blood_scythe/blood_scythe_study_v3.blend."""
import bpy
import bmesh
import re
from math import pi, sin, cos, radians, atan2, ceil
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree
from mathutils.geometry import convex_hull_2d
from pathlib import Path

root = Path(__file__).resolve().parents[2]
assets = root / 'src/main/resources/assets/broom_addon'
stage = root / '.tmp/blood_export'
stage.mkdir(parents=True, exist_ok=True)
assert bpy.app.background and Path(bpy.data.filepath).name == 'blood_scythe_study_v3.blend'
source = bpy.data.collections['Blood scythe']
scene = bpy.data.scenes.new('Blood Broom')
bpy.context.window.scene = scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 1
scene.render.dither_intensity = 0

# Keep the bone's warm grey hue as the palette gets lighter. Retain the
# original blood mask and change its ramp independently of the steel.
def recolor(name, colors, ramp='Color Ramp'):
    stops = bpy.data.materials[name].node_tree.nodes[ramp].color_ramp.elements
    assert len(stops) == len(colors)
    for stop, rgb in zip(stops, colors):
        c = [value / 255 for value in bytes.fromhex(rgb)]
        stop.color = [x/12.92 if x <= .04045 else ((x+.055)/1.055)**2.4 for x in c] + [1]

recolor('Ash bone', ['77776a', '8c8a7a', 'a09c8a', 'afac99', 'bab6a2', 'd0cdba'])
recolor('Polished bone', ['8c8a7a', 'afac99', 'bab6a2', 'd0cdba'])
recolor('Hemp', ['34271f', '49372b', '604735', '775939', '876946'])
recolor('Hemp highlight', ['513e2c', '725439', '906e47', 'a6865b'])
recolor('Bloodsteel - spatter', ['49060c', '740812', '9f101b', 'bc1521', 'd92c34'], 'Color Ramp.001')

# Bake only the materials used by the game. Keep the original spatter UVs on the left.
solid = [ob for ob in source.all_objects if not ob.name.startswith(('Cord', 'Lashing -'))]
materials = sorted({m for ob in solid for m in ob.data.materials} |
                   {bpy.data.materials[n] for n in ('Hemp', 'Hemp highlight')}, key=lambda m: m.name)
steel = bpy.data.materials['Bloodsteel - spatter']
materials.remove(steel)
materials.insert(0, steel)
assert len(materials) == 11
assert materials[1].name == 'Ash bone'
tiles = [(0, 0, 64, 128), (64, 0, 64, 32)] + [
    (64 + 16*(i%4), 32 + 24*(i//4), 16, 24) for i in range(len(materials)-2)]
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
atlas.filepath_raw = str(stage/'blood_broom.png')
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

parts = [add_part(ob.name, ob.data.copy(), ob.matrix_world) for ob in solid]

def rope(points, radius=.2, sides=6, name='Rope', closed=False):
    vs,fs = [],[] if closed else [tuple(reversed(range(sides)))]
    ref = (points[1]-points[0]).orthogonal().normalized()
    for i,pt in enumerate(points):
        if closed:
            tangent = ((pt-points[i-1]).normalized() + (points[(i+1)%len(points)]-pt).normalized()).normalized()
        elif i == 0:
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
    if closed:
        for j in range(sides):
            a,b = len(vs)-sides+j,len(vs)-sides+(j+1)%sides
            fs.append((a,b,(j+1)%sides,j))
    else:
        fs.append(tuple(range(len(vs)-sides,len(vs))))
    tube = bpy.data.meshes.new('Cord')
    tube.from_pydata(vs,[],fs)
    tube.materials.append(bpy.data.materials['Hemp'])
    tube.materials.append(bpy.data.materials['Hemp highlight'])
    for face in tube.polygons:
        face.material_index = int(face.index % (sides+1) == 2)
    return add_part(name,tube,Matrix.Identity(4))

# A taut turn follows the convex section of the actual low-poly parts. Include
# the whole thickness of the cord so sloping corners cannot pierce its sides.
def wrap(name, bodies, center, degrees, offset, radius, bridge=0):
    angle = radians(degrees)
    along = Vector((0,cos(angle),sin(angle)))
    normal = Vector((0,-sin(angle),cos(angle)))
    origin = Vector(center) + offset*normal
    cloud = []
    for ob in bodies:
        pts = [ob.matrix_world @ p.co - origin for p in ob.data.vertices]
        for edge in ob.data.edges:
            a,b = (pts[i] for i in edge.vertices)
            lo,hi = a.dot(normal), b.dot(normal)
            for p,d in [(a,lo),(b,hi)]:
                if abs(d) <= radius:
                    cloud.append(Vector((p.x,p.dot(along))))
            for cut in (-radius,radius):
                if min(lo,hi) < cut < max(lo,hi):
                    p = a.lerp(b,(cut-lo)/(hi-lo))
                    cloud.append(Vector((p.x,p.dot(along))))
    poly = [cloud[i] for i in convex_hull_2d(cloud)]
    assert len(poly) >= 3, name
    # Outward arcs keep the inner edges of each tube clear even at square corners.
    if sum(a.cross(b) for a,b in zip(poly,poly[1:]+poly[:1])) < 0:
        poly.reverse()
    path = []
    for i,p in enumerate(poly):
        a,b = p-poly[i-1], poly[(i+1)%len(poly)]-p
        start = atan2(-a.x,a.y)
        sweep = atan2(a.cross(b),a.dot(b))
        count = max(1,ceil(sweep/radians(32)))
        for j in range(count+1):
            t = start+sweep*j/count
            x,y = p + (radius+.018)*Vector((cos(t),sin(t)))
            v = origin + Vector((x,0,0)) + y*along
            if not path or (path[-1]-v).length > .045:
                path.append(v)
    if (path[0]-path[-1]).length < .045:
        path.pop()
    if bridge:
        # Rise over the other pair at the crossing, then return to the bone at the corners.
        lifted = []
        for a,b in zip(path,path[1:]+path[:1]):
            n = max(1, ceil(abs((b-a).dot(along))/.4))
            for j in range(n):
                p = a.lerp(b, j/n)
                distance = abs((p-origin).dot(along))
                p.x += bridge * max(-1,min(1,p.x/1.1)) * max(0,min(1,(1.8-distance)/.95))
                lifted.append(p)
        path = lifted
    return rope(path, radius, name=name, closed=True)

hock,fore,blade = (bpy.data.objects[n] for n in ('Hock','Forebone','Reaper blade'))
joint = [ob for ob in solid if 'ondyle' in ob.name] + [hock,fore]
assert len(joint) == 10
harness = []
for angle,bridge in [(32,0),(-32,.365)]:
    for side in (-1,1):
        harness.append(wrap('Blade cross', [blade,hock], (0,-18.48,0), angle, side*.189, .17, bridge))
for angle,bridge in [(25,0),(103,.317)]:
    for side in (-1,1):
        harness.append(wrap('Joint cross', joint, (0,-1.62,-4.86), angle, side*.173, .15, bridge))
for offset in (-.19,.19):
    harness.append(wrap('Collar', [fore], (0,11.46,-5.16), 101.5, offset, .17))

# One continuous rear cord from temple to temple. It turns underneath the collar
# and meets the two forward branches at each knot, with no rear forks.
def mirrored(name, path, radius):
    half = [Vector(p) for p in path]
    harness.append(rope(half + [Vector((-x,y,z)) for x,y,z in reversed(half)],radius,name=name))

mirrored('Skull rear', [
    (2.43,13.89,-3.61), (2.385,12.76,-3.92), (2.34,12.59,-4.01),
    (2.19,12.45,-4.12), (1.96,12.43,-4.26), (1.23,12.14,-4.92),
    (1.21,12.19,-5.72), (.79,12.25,-6.19), (.57,12.26,-6.25)], .18)
mirrored('Skull crown', [
    (2.44,13.81,-3.59), (2.39,15.28,-1.73), (2.32,15.42,-1.47),
    (2.09,15.45,-1.385)], .19)
mirrored('Skull base', [
    (2.51,13.81,-3.53), (2.39,14.31,-4.75), (2.39,14.48,-5.49),
    (2.32,14.49,-5.75), (2.08,14.49,-5.84)], .19)
for sign in (-1,1):
    for z in (-3.46,-3.73):
        turn = [Vector((sign*x,y,z)) for x,y in [
            (2.34,13.56), (2.58,13.51), (2.77,13.62), (2.80,13.95),
            (2.69,14.14), (2.49,14.18), (2.34,14.09)]]
        harness.append(rope(turn, .136, name='Temple knot'))

def surface(ob):
    mesh = ob.data
    mesh.calc_loop_triangles()
    return BVHTree.FromPolygons([v.co for v in mesh.vertices],
                                [p.vertices[:] for p in mesh.loop_triangles], all_triangles=True)

surfaces = [(ob.name, surface(ob)) for ob in parts]
hits = []
turns = []
for strand in harness:
    tube = surface(strand)
    hits.extend((strand.name,name) for name,body in surfaces if tube.overlap(body))
    if strand.name.startswith(('Joint cross','Blade cross','Collar','Skull rear')):
        hits.extend((strand.name,name) for name,other in turns if tube.overlap(other))
        turns.append((strand.name,tube))
assert not hits, ('Lashing intersection', hits)
print('Checked', len(harness), 'cords against', len(parts), 'solid parts')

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
atlas.filepath_raw = str(assets/'textures/block/blood_broom.png')
Path(atlas.filepath_raw).write_bytes((stage/'blood_broom.png').read_bytes())
for old in list(bpy.data.scenes):
    if old!=scene:
        bpy.data.scenes.remove(old)
bpy.data.orphans_purge(do_recursive=True)
bpy.context.preferences.filepaths.save_version = 0
bpy.ops.wm.save_as_mainfile(filepath=str(root/'content/models/blood_broom_v3.blend'),compress=True)
