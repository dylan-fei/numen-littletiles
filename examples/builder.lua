-- Draft only. Run one example per Lua program. Adjust coordinates and grid to the target site.
local b = littletiles.builder
local x, y, z, grid = 0, 80, 0, 16
local rules = b.pavilion(7, 6, "red_concrete", "warped_planks")
local d = littletiles.workspace.stage(x, y, z, 7, 6, 7, grid, rules)
print(d.id, d.folder, d.blocks, d.boxes)

-- Alternative draft rules and dimensions:
-- 9 x 4 x 1   b.array(b.window(2, 3, 0.25), 3, 0, 0)
-- 9 x 5 x 9   b.array(b.column(0.375, 5), 3, 0, 3)
-- 7 x 2 x 5   b.roof(7, 2, 5)
-- 6 x 6 x 6   b.dome(3, 0.25)
-- 12 x 3 x 8  b.wave(1, 6, 0.25)
