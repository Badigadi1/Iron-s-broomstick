"""Run in background Blender on nature_broom_v4.blend. Never save the staging scenes."""
from pathlib import Path
import re
import struct
import bmesh
import bpy
from mathutils.bvhtree import BVHTree

root = Path(__file__).resolve().parents[2]
assets = root / 'src/main/resources/assets/broom_addon'
stage = root / '.tmp/nature_export'
stage.mkdir(parents=True, exist_ok=True)
assert bpy.app.background and Path(bpy.data.filepath).name == 'nature_broom_v4.blend'
assert bpy.context.scene['seat_height'] == .364
atlas = bpy.data.images['nature_broom.png']
assert tuple(atlas.size) == (128, 128) and atlas.packed_file
body = bpy.data.collections['01  Nature broom']
rider = bpy.data.collections['03  Seat check']
rider.hide_viewport = False
bpy.context.view_layer.update()


def tree(obj):
    return BVHTree.FromPolygons([obj.matrix_world @ v.co for v in obj.data.vertices],
                                [tuple(f.vertices) for f in obj.data.polygons])


rider_parts = {part.name: tree(part) for part in rider.objects}
bpy.ops.object.select_all(action='DESELECT')
for obj in body.all_objects:
    assert obj.type == 'MESH' and obj.active_material.name == 'Broom'
    solid = tree(obj)
    for name, part in rider_parts.items():
        assert not solid.overlap(part), (obj.name, name)
    mesh = bmesh.new()
    mesh.from_mesh(obj.data)
    assert all(e.is_contiguous for e in mesh.edges) and mesh.calc_volume(signed=True) > 0, obj.name
    mesh.free()
    uv = obj.data.uv_layers.active.data
    for tri in obj.data.loop_triangles:
        a, b, c = [uv[i].uv for i in tri.loops]
        assert tri.area > 1e-11 and abs((b-a).cross(c-a)) > 1e-11, obj.name
    obj.select_set(True)
    obj.location.x -= .5
    obj.location.y += .5

bpy.context.view_layer.update()
path = stage / 'nature_broom.obj'
bpy.ops.wm.obj_export(filepath=str(path), forward_axis='Z', up_axis='Y',
                      export_selected_objects=True, apply_modifiers=False, export_uv=True, export_normals=True,
                      export_triangulated_mesh=True, export_materials=True)
lines = path.read_text(encoding='utf8').splitlines()
assert {s for s in lines if s.startswith('usemtl ')} == {'usemtl Broom'}
assert 'mtllib nature_broom.mtl' in lines
assert all(0 <= float(value) <= 1 for s in lines if s.startswith('vt ') for value in s.split()[1:])
vertices = [list(map(float, s.split()[1:])) for s in lines if s.startswith('v ')]
points = [(x-.5, y, z-.5) for x, y, z in vertices]
faces = [[points[int(v.split('/')[0])-1] for v in s.split()[1:]] for s in lines if s.startswith('f ')]
assert len(faces) == sum(len(o.data.loop_triangles) for o in body.all_objects)
print('Solids, vertices, triangles:', len(body.all_objects), len(points), len(faces))

# Each convex slice must contain every vertex and edge crossing within its length.
code = (root / 'src/main/java/local/broomaddon/BroomVariant.java').read_text(encoding='utf8')
definition = code.split('NATURE("nature_broom"')[1].split(')))')[0] + ')'
parts = re.findall(r'new Part\(([^)]+)\)', definition)
parts = [tuple(map(float, p.split(','))) for p in parts]
assert len(parts) == 8
cuts = [parts[0][3]] + [(a[4]+b[3])/2 for a, b in zip(parts, parts[1:])] + [parts[-1][4]]
assert all(cuts[0] <= z <= cuts[-1] for x, y, z in points)
errors = []
for i, (width, bottom, top, back, front) in enumerate(parts):
    lo, hi = cuts[i:i+2]
    assert back <= lo < hi <= front
    sample = [p for p in points if lo <= p[2] <= hi]
    for tri in faces:
        for a, b in zip(tri, tri[1:]+tri[:1]):
            for z in (lo, hi):
                if min(a[2], b[2]) < z < max(a[2], b[2]):
                    k = (z-a[2]) / (b[2]-a[2])
                    sample.append(tuple(x+k*(y-x) for x, y in zip(a, b)))
    bounds = 2*max(abs(p[0]) for p in sample), min(p[1] for p in sample), max(p[1] for p in sample)
    print('Slice', i, lo, hi, bounds)
    if bounds[0] > width or bounds[1] < bottom or bounds[2] > top:
        errors.append(i)
assert not errors, f'Outside nature_broom hitboxes: {errors}'
(assets / 'models/entity/nature_broom.obj').write_bytes(path.read_bytes())
(assets / 'textures/block/nature_broom.png').write_bytes(atlas.packed_file.data)

# Keep the flight scene's animated meshes separate from the pickable OBJ.
# Per object: glow color, colored triangles, then 240 local affine transforms.
from mathutils import Matrix

bpy.ops.wm.open_mainfile(filepath=str(root / 'content/models/nature_broom_flight.blend'), use_scripts=False)
scene = bpy.context.scene
assert (scene.frame_start, scene.frame_end, scene.render.fps) == (1, 240, 30)
rig = bpy.data.objects['Метла | подъём и крен']
objects = list(bpy.data.collections['02  Вихрь листьев'].objects)
objects += list(bpy.data.collections['03  Светлячки'].objects)
halos = {o.parent: o for o in bpy.data.collections['04  Свечение'].objects}
assert len(objects) == 66 and len(halos) == 14
to_game = Matrix(((-1, 0, 0, 0), (0, 0, 1, .25), (0, 1, 0, 0), (0, 0, 0, 1)))
tracks = {o: bytearray() for o in objects}
for frame in range(1, 241):
    scene.frame_set(frame)
    local = to_game @ rig.matrix_world.inverted()
    for obj in objects:
        matrix = local @ obj.matrix_world
        radius = halos[obj].scale.x if obj in halos else 0
        values = [v for row in matrix[:3] for v in row] + [radius]
        tracks[obj].extend(struct.pack('>13h', *(round(v*8192) for v in values)))


def color(material):
    return bytes(round(255*c**(1/2.2)) for c in material.diffuse_color[:3])


data = bytearray()
for obj in objects:
    data.extend(color(halos[obj].active_material) if obj in halos else bytes(3))
    data.extend(struct.pack('>H', len(obj.data.loop_triangles)))
    for tri in obj.data.loop_triangles:
        data.extend(color(obj.data.materials[tri.material_index]))
        for i in tri.vertices:
            data.extend(struct.pack('>3h', *(round(v*131072) for v in obj.data.vertices[i].co)))
    data.extend(tracks[obj])
print('Flight:', len(objects), 'objects,', len(data), 'bytes')
(assets / 'models/entity/nature_broom_flight.bin').write_bytes(data)
