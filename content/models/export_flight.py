"""Blender 5.3, background mode. Bake authored loops without modifying the source files."""
from pathlib import Path
import struct
import math
import sys
import bpy
import numpy as np
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'src/main/resources/assets/broom_addon'
MODELS = ASSETS / 'models/entity'
GAME = Matrix(((-1, 0, 0, 0), (0, 0, 1, 0), (0, 1, 0, 0), (0, 0, 0, 1)))
LOOPS = {'ice': (3, 25, 169), 'lightning': (4, 13, 169), 'holy': (8, 76, 176), 'evocation': (3, 26, 151)}
CUTS = [-5, -1.12, -.84, -.61, -.36, .34, .70, .91, 5]
FLASH_COLLECTIONS = ('06  Ember runes', '06  Storm illumination')


def kind(o):
    if o.type not in ('MESH', 'CURVE') or not o.active_material:
        return None
    mat = o.active_material.name
    collection = o.users_collection[0].name
    if mat.startswith(('Study', 'Studio')) or 'Arctic pass' in collection:
        return None
    if mat == 'Broom' or mat.startswith('Gilded'):
        if 'Bookmarks' in collection:
            return 2
        if '07  Wisp' == collection:
            return 3
        if o.parent and o.parent.name != 'Glide' or o.data.shape_keys or o.modifiers.get('Armature') or o.animation_data:
            return 1
        if any(m.type == 'ARMATURE' for m in o.modifiers):
            return 1
        return 0
    return 4 if o.type == 'MESH' else 5


def matrix():
    glide = bpy.data.objects.get('Glide')
    return GAME @ glide.matrix_world.inverted() if glide else GAME


def positions(mesh, transform):
    co = np.empty(len(mesh.vertices) * 3, np.float32)
    mesh.vertices.foreach_get('co', co)
    m = np.array(transform)
    return co.reshape(-1, 3) @ m[:3, :3].T + m[:3, 3]


def pack_xyz(co):
    q = np.rint(co * 8192)
    assert np.abs(q).max() < 32768
    return q.astype('>i2').tobytes()


def rgba(o, mesh, tri, i):
    mat = mesh.materials[tri.material_index]
    r, g, b, alpha = mat.diffuse_color
    if mesh.color_attributes:
        r, g, b, weight = mesh.color_attributes[0].data[i].color
        if mesh.color_attributes[0].name == 'Flash':
            alpha *= weight
        peak = max(r, g, b)
        if 'light veil' in mat.name:
            alpha = min(.75, peak * .66)
        r, g, b = (x / max(.8, peak) for x in (r, g, b))
    if 'Ореол' in mat.name:
        alpha = .12
    if 'Тёплое сияние' in mat.name:
        alpha = .14
    return bytes([round(min(1, x)**(1/2.2)*255) for x in (r, g, b)] + [round(alpha*255)])


def geometry(o, mesh, layer):
    flags = 0
    if o.name.startswith('Living parchment'):
        flags = 0x10  # Thin leaves share the silhouette of the bound volume.
    if o.name in ('04 | amber panes and frost', 'Honey light'):
        flags = 0x20  # Permanent lantern glass and its matching halo.
    if layer == 4 and o.name.startswith(('Veil ', 'Rune ', 'Sheet lightning |', '04 | Лучи', '01 | Обод')):
        flags = 0x40  # Aurora, emerald spells and halo outshine small glints.
    if layer == 4 and o.users_collection[0].name in FLASH_COLLECTIONS:
        flags |= 0x80  # Keep the same peak brightness on every side of a surface.
    data = bytearray(struct.pack('>BHH', layer | flags, len(mesh.vertices), len(mesh.loop_triangles)))
    for tri in mesh.loop_triangles:
        for i, loop in zip(tri.vertices, tri.loops):
            data.extend(struct.pack('>H', i))
            if layer >= 4:
                data.extend(rgba(o, mesh, tri, i))
            else:
                u, v = mesh.uv_layers.active.data[loop].uv
                assert 0 <= u <= 1 and 0 <= v <= 1, o.name
                data.extend(struct.pack('>HH', round(u*65535), round((1-v)*65535)))
    return data


def fit_binding(bodies):
    # Tuck the iced crowns inside the knitted cuff on the in-memory copy only.
    rim = -.5916
    center = np.array([0, .3392])
    for o in bodies:
        if o.users_collection[0].name not in ('03  Winter boughs', '04  Blue ice'):
            continue
        transform = matrix() @ o.matrix_world
        co = positions(o.data, transform)
        if co[:, 2].max() < rim:
            continue
        if o.name.startswith(('08 | crown', '10 | wing')):
            root = co[:, 2] >= rim
            co[root, :2] = center + (co[root, :2]-center)*.48
            inverse = transform.inverted()
            for i in np.flatnonzero(root):
                o.data.vertices[int(i)].co = inverse @ Vector(co[i])
            o.data.update()
        # A long edge can break through the wool even with its endpoint hidden.
        check = list(co[co[:, 2] >= rim])
        for edge in o.data.edges:
            a, b = co[list(edge.vertices)]
            if (a[2]-rim)*(b[2]-rim) < 0:
                check.append(a + (b-a)*((rim-a[2])/(b[2]-a[2])))
        radius = np.linalg.norm(np.array(check)[:, :2]-center, axis=1).max()
        assert radius < .108, (o.name, radius)


def write_obj(name, bodies):
    # Only rigid pieces. The renderer draws movable solids even at zero strength.
    lines = ['mtllib '+name+'.mtl', 'usemtl Broom']
    index = uv_index = normal_index = 1
    for o in bodies:
        mesh = o.data
        verts = positions(mesh, matrix() @ o.matrix_world)
        lines.extend('v %.7f %.7f %.7f' % tuple(v) for v in verts + [.5, 0, .5])
        for loop in mesh.uv_layers.active.data:
            assert all(0 <= x <= 1 for x in loop.uv), o.name
            lines.append('vt %.7f %.7f' % tuple(loop.uv))
        for tri in mesh.loop_triangles:
            a, b, c = verts[list(tri.vertices)]
            n = np.cross(b-a, c-a)
            assert np.linalg.norm(n) > 1e-11, o.name
            lines.append('vn %.7f %.7f %.7f' % tuple(n/np.linalg.norm(n)))
            lines.append('f ' + ' '.join(f'{index+i}/{uv_index+j}/{normal_index}' for i, j in zip(tri.vertices, tri.loops)))
            normal_index += 1
        index += len(verts)
        uv_index += len(mesh.loops)
    (MODELS / (name+'.obj')).write_text('\n'.join(lines)+'\n', encoding='ascii')
    print(name, 'static triangles', normal_index-1)


def bounds(samples):
    points = np.concatenate(samples)
    for lo, hi in zip(CUTS, CUTS[1:]):
        p = points[(points[:, 2] >= lo) & (points[:, 2] <= hi)]
        x, y, z = p.T
        low = lambda v: math.floor(v*100-1)/100
        high = lambda v: math.ceil(v*100+1)/100
        print('new Part(%.2f, %.2f, %.2f, %.2f, %.2f),' % (
            2*high(abs(x).max()), low(y.min()), high(y.max()),
            low(z.min() if lo == -5 else lo), high(z.max() if hi == 5 else hi)))


def sample_solid(samples, mesh, co, origins=()):
    samples.append(co)
    edges = np.empty(len(mesh.edges)*2, np.int32)
    mesh.edges.foreach_get('vertices', edges)
    edges = edges.reshape(-1, 2)
    a, b = co[edges].transpose(1, 0, 2)
    # Bound the swept triangles during both pose interpolation and start/stop blending.
    for origin in origins:
        u, v = origin[edges].transpose(1, 0, 2)
        a = np.concatenate((a, origin, u, v))
        b = np.concatenate((b, co, co[edges[:, 1]], co[edges[:, 0]]))
    for cut in CUTS[1:-1]:
        cross = (a[:, 2]-cut)*(b[:, 2]-cut) < 0
        if cross.any():
            u, v = a[cross], b[cross]
            split = u + (v-u)*((cut-u[:, 2])/(v[:, 2]-u[:, 2]))[:, None]
            for dz in [-.000001, .000001]:
                samples.append(split+[0, 0, dz])


def export(school, version, start, end):
    name = school + '_broom'
    path = ROOT / f'content/models/{name}_flight_v{version}.blend'
    bpy.ops.wm.open_mainfile(filepath=str(path), use_scripts=False)
    scene = bpy.context.scene
    print(name, 'seat', scene['seat_height'], flush=True)
    atlas, = bpy.data.images
    assert tuple(atlas.size) == (128, 128) and atlas.packed_file
    (ASSETS / f'textures/block/{name}.png').write_bytes(atlas.packed_file.data)
    rider = bpy.data.collections['03  Seat check']
    rider.hide_viewport = False
    layers = {o: kind(o) for o in scene.objects if kind(o) is not None}
    for o in layers:
        for m in o.modifiers:
            if m.type in ('BEVEL', 'WEIGHTED_NORMAL'):
                m.show_viewport = False
    static = [o for o in layers if layers[o] == 0]
    scene.frame_set(1)
    if school == 'ice':
        fit_binding(static)
    write_obj(name, static)
    def tree(o):
        return BVHTree.FromPolygons([o.matrix_world @ v.co for v in o.data.vertices],
                                    [tuple(f.vertices) for f in o.data.polygons])
    mannequin = {part.name: tree(part) for part in rider.objects if part.type == 'MESH'}
    for o, layer in layers.items():
        if layer < 4:
            solid = tree(o)
            for part, shape in mannequin.items():
                assert not solid.overlap(shape), (o.name, part)
    if school == 'lightning':
        assert len(bpy.data.collections['06  Storm illumination'].objects) == 3
    bounds(write_animation(name, layers, start, end))


def write_animation(name, layers, start, end):
    scene = bpy.context.scene
    tracks = {o: bytearray() for o in layers if 0 < layers[o] < 5}
    curves = bytearray()
    samples = []
    rest = {}
    folded, previous = {}, {}
    pulses = {o: [] for o in tracks if o.users_collection[0].name in FLASH_COLLECTIONS}
    for frame in [1, *range(start, end+1)]:
        scene.frame_set(frame)
        graph = bpy.context.evaluated_depsgraph_get()
        local = matrix()
        for o, layer in layers.items():
            if layer == 0 and frame != 1:
                continue
            obj = o.evaluated_get(graph)
            if o in pulses and frame >= start:
                pulses[o].append(obj.color[3])
            if layer == 5 and (not start <= frame < end or obj.scale.length < 1e-5):
                continue
            mesh = obj.to_mesh() if layer == 5 else obj.data
            co = positions(mesh, local @ obj.matrix_world)
            if layer == 1:
                origins = (folded[o], previous[o]) if o in folded else ()
                sample_solid(samples, mesh, co, origins)
                folded.setdefault(o, co)
                previous[o] = co
            elif layer < 4:
                sample_solid(samples, mesh, co)
            if frame == start:
                rest[o] = co
            if frame == end:
                if layer < 4:
                    assert abs(rest[o]-co).max() < .001, (o.name, abs(rest[o]-co).max())
                continue
            if layer == 5:
                curves.extend(struct.pack('>H', frame-start))
                curves.extend(geometry(o, mesh, layer))
                curves.extend(pack_xyz(co))
                obj.to_mesh_clear()
            elif layer:
                if not tracks[o]:
                    tracks[o].extend(geometry(o, mesh, layer))
                tracks[o].append(round(255*obj.color[3]))
                tracks[o].extend(pack_xyz(co))
    for o, values in pulses.items():
        assert max(values)-min(values) > .4 and abs(values[0]-values[-1]) < .001, o.name
    fps = scene.render.fps / scene.render.fps_base
    if not math.isfinite(fps) or fps <= 0:
        raise ValueError(f'{name}: invalid frame rate {fps}')
    # Keep the original header for whole frame rates. BRM2 stores fractional fps.
    if fps.is_integer() and fps <= 255:
        data = struct.pack('>4sHBH', b'BRM1', end-start, int(fps), len(tracks))
    else:
        data = struct.pack('>4sHfH', b'BRM2', end-start, fps, len(tracks))
    data += b''.join(tracks.values()) + curves + b'\xff\xff'
    (MODELS / (name+'_flight.bin')).write_bytes(data)
    print('flight tracks, bytes, fps', len(tracks), len(data), fps)
    return samples


if __name__ == '__main__':
    assert bpy.app.background
    schools = sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else LOOPS
    for school in schools:
        export(school, *LOOPS[school])
