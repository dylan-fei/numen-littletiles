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
-- 9 x 3 x 7   b.chinese_roof(9, 3, 7, 0.75)
-- 3 x 2 x 3   b.dougong(3, 2)
-- 3 x 6 x 3   b.roman_column(0.75, 6, 12)
-- 4 x 6 x 1   b.gothic_arch(4, 6, 1, 0.375)
-- 5 x 3 x 2   b.stairs(5, 3, 2, 10)
-- 7 x 1 x 1   b.railing(7, 1, 6, 0.125)
-- 3 x 1 x 2   b.table(3, 1, 2, 0.125)
-- 8 x 2 x 1   b.truss(8, 2, 3, 0.1875)
-- 9 x 3 x 3   b.bridge(9, 3, 3, 0.25)

-- A native slope creates a separate draft directly. The high edge faces east.
-- local slope = b.slope(x, y, z, grid, "stone", "east")
-- print(slope.id)
