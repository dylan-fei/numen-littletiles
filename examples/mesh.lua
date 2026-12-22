-- Copy one self-contained mesh to your workspace imports/ folder.
-- OBJ and glTF use Y up. STL uses Z up. Bake transforms before exporting OBJ/STL.
-- Longest side = 8 blocks. Grid = 16. The result is an unfilled surface draft.
local d = littletiles.scene.import_mesh("arch.glb", 0, 80, 0, 8, 16, "quartz_block")
print(d.id, d.folder, d.blocks, d.boxes)
