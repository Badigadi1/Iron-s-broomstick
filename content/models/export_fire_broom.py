"""Blender 5.3 background export for fire_broom_v3.blend. Never save the staging scene."""
from pathlib import Path
import shutil
import sys

import bpy
import OpenImageIO as oiio
from mathutils.bvhtree import BVHTree

root = Path(__file__).resolve().parents[2]
assets = root / 'src/main/resources/assets/broom_addon'
stage = root / '.tmp/fire_addon/export'
stage.mkdir(parents=True, exist_ok=True)
scene = bpy.context.scene
assert bpy.app.background and Path(bpy.data.filepath).name == 'fire_broom_v3.blend'
assert (scene.frame_start, scene.frame_end, scene.render.fps) == (1, 96, 24)
texture = bpy.data.images['fire_broom.png']
assert tuple(texture.size) == (128, 128)
assert texture.packed_file.data == (root / 'content/models/fire_broom_128.png').read_bytes()

# The live glow uses the same timing and vertex format as the other flight effects.
sys.path.insert(0, str(Path(__file__).resolve().parent))
from export_flight import write_animation
runes = bpy.data.collections['06  Ember runes'].objects
assert len(runes) == 2 and all(o.animation_data for o in runes)
# The tips wrap onto adjacent facets. Check edge midpoints as well as vertices.
hoop = bpy.data.objects['Cast brass hoop']
surface = BVHTree.FromPolygons([hoop.matrix_world @ v.co for v in hoop.data.vertices],
                               [p.vertices[:] for p in hoop.data.polygons])
for part in [bpy.data.objects['Inlay | Brass hoop'], *runes]:
    points = [part.matrix_world @ v.co for v in part.data.vertices]
    samples = points + [(points[i]+points[j])*.5 for i, j in (edge.vertices for edge in part.data.edges)]
    gaps = [surface.find_nearest(point)[3] for point in samples]
    assert .001 < min(gaps) <= max(gaps) < .004, (part.name, min(gaps), max(gaps))
write_animation('fire_broom', {o: 4 for o in runes}, 1, 97)
scene.frame_set(1)

# Only solid parts belong to the pick outline. No studio objects or effect cards.
bpy.ops.object.select_all(action='DESELECT')
for ob in bpy.data.collections['01  Fire broom'].all_objects:
    assert ob.type == 'MESH' and ob.data.materials[0].name == 'Broom'
    ob.select_set(True)
    ob.location.x -= .5
    ob.location.y += .5
bpy.context.view_layer.update()
path = stage / 'fire_broom.obj'
bpy.ops.wm.obj_export(filepath=str(path), forward_axis='Z', up_axis='Y',
                      export_selected_objects=True, export_uv=True, export_normals=True,
                      export_triangulated_mesh=True, export_materials=True)
obj = path.read_text().splitlines()
assert {s for s in obj if s.startswith('usemtl ')} == {'usemtl Broom'}
assert 'mtllib fire_broom.mtl' in obj
assert all(0 <= float(value) <= 1 for s in obj if s.startswith('vt ') for value in s.split()[1:])
vertices = [list(map(float, s.split()[1:])) for s in obj if s.startswith('v ')]
points = [(x-.5, y, z-.5) for x,y,z in vertices]
assert min(z for x,y,z in points) > -1.32 and max(z for x,y,z in points) < 1.15
triangles = [[int(v.split('/')[0])-1 for v in s.split()[1:]] for s in obj if s.startswith('f ')]
assert all(len(t) == 3 for t in triangles)
print('Mesh:', len(vertices), len(triangles), flush=True)
cuts = [-1.32, -1.12, -.87, -.61, -.381, .355, .65, .96, 1.15]
for left,right in zip(cuts,cuts[1:]):
    pts = [v for v in points if left <= v[2] <= right]
    for tri in triangles:
        for i,j in zip(tri,tri[1:]+tri[:1]):
            a,b = points[i], points[j]
            for z in [left,right]:
                if min(a[2],b[2]) < z < max(a[2],b[2]):
                    k = (z-a[2]) / (b[2]-a[2])
                    pts.append(tuple(x+k*(y-x) for x,y in zip(a,b)))
    print('Bounds:', left, right, [round(v,5) for v in (
        2*max(abs(p[0]) for p in pts), min(p[1] for p in pts), max(p[1] for p in pts))],flush=True)

# Render the original animated shader groups in UV space. Each frame has
# eight 64x32 wake tiles, three 28x28 cores and four 14x9 candle tiles.
for ob in list(scene.objects):
    ob.hide_render = True
scene.render.use_compositing = False
scene.render.engine = 'BLENDER_EEVEE'
scene.render.film_transparent = True
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGBA'
scene.render.image_settings.color_depth = '8'
scene.render.resolution_percentage = 100
scene.render.resolution_x = 128
scene.render.resolution_y = 160
scene.render.dither_intensity = 0
scene.eevee.taa_render_samples = 1
camera = bpy.data.cameras.new('Bake')
camera.type = 'ORTHO'
camera.ortho_scale = 160
camera.clip_end = 500
scene.camera = bpy.data.objects.new('Bake',camera)
scene.collection.objects.link(scene.camera)
scene.camera.location = (64,80,40)
tiles = [(64*(i%2),32*(i//2),64,32) for i in range(8)]
tiles += [(28*i,128,28,28) for i in range(3)]
tiles += [(84+14*(i%2),128+9*(i//2),14,9) for i in range(4)]
i = 0
for name in ['Bonfire | -Y','Bonfire | core','Wick light 01 | +Z','Wick light 02 | +Z']:
    source = bpy.data.objects[name]
    for face in source.data.polygons:
        x,y,w,h = tiles[i]
        m = bpy.data.meshes.new('Bake')
        m.from_pydata([(x,160-y-h,0),(x+w,160-y-h,0),(x+w,160-y,0),(x,160-y,0)],[],[(0,1,2,3)])
        m.uv_layers.new(name='Fire UV')
        for d,uv in zip(m.uv_layers.active.data,[(0,0),(1,0),(1,1),(0,1)]):
            d.uv = uv
        m.attributes.new('flame_seed','FLOAT','FACE').data[0].value = source.data.attributes['flame_seed'].data[face.index].value
        m.materials.append(source.data.materials[0])
        scene.collection.objects.link(bpy.data.objects.new('Tile',m))
        i += 1
assert i == len(tiles)
scene.render.filepath = str(stage / 'fx_')
bpy.ops.render.render(animation=True)
sheet = oiio.ImageBuf(oiio.ImageSpec(12*128,8*160,4,oiio.UINT8))
for i in range(96):
    frame = oiio.ImageBuf(str(stage / f'fx_{i+1:04d}.png'))
    assert frame.spec().nchannels == 4
    assert oiio.ImageBufAlgo.paste(sheet,(i%12)*128,(i//12)*160,0,0,frame)
assert sheet.write(str(stage / 'fire_broom_fx.png'))
(assets / 'textures/entity').mkdir(exist_ok=True)
shutil.copyfile(stage / 'fire_broom_fx.png', assets / 'textures/entity/fire_broom_fx.png')
shutil.copyfile(path, assets / 'models/entity/fire_broom.obj')
(assets / 'textures/block/fire_broom.png').write_bytes(texture.packed_file.data)
