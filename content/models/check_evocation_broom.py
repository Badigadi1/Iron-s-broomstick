"""Check the grimoire joint in the open Blender scene, with and without bevels."""
import bpy
from mathutils.bvhtree import BVHTree


def check_joint(evaluated):
    collections = bpy.data.collections
    shaft = collections['01  Walnut and ferrules']
    pages = collections['03  Parchment']
    book = [obj for group in (collections['02  Leather and brass'], pages,
                              collections['04  Bookmarks']) for obj in group.all_objects]
    joint = [obj for obj in shaft.all_objects
             if obj.name.startswith(('01 |', '02 |', '03 |', '04 |', '05 |',
                                     'L |', 'R |', 'Top |'))]
    assert len(joint) == 14, [obj.name for obj in joint]
    graph = bpy.context.evaluated_depsgraph_get()

    def tree(obj):
        source = obj.evaluated_get(graph) if evaluated else obj
        return BVHTree.FromPolygons(
            [source.matrix_world @ v.co for v in source.data.vertices],
            [tuple(f.vertices) for f in source.data.polygons])

    meshes = {obj: tree(obj) for obj in joint + book}
    contacts = {(a.name, b.name) for a in joint for b in book
                if meshes[a].overlap(meshes[b])}
    expected = {('02 | Spine socket', 'Spine | rounded leather keel')}
    assert contacts == expected, (evaluated, 'Unexpected or missing contacts', sorted(contacts ^ expected))
    for side in ('Left', 'Right'):
        pages.objects[side + ' | Illuminated vellum']
    assert not any('Turned page' in obj.name for obj in pages.all_objects)
    print('Grimoire joint OK, bevels:', evaluated)


for use_modifiers in (False, True):
    check_joint(use_modifiers)
