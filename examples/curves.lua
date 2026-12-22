-- Save a draft only. Replace origin and grid after inspecting the site and available grids.
local rules = "gold_block=bezier(0.1,-3,0,0,-1,3,0,1,3,0,3,0,0);" ..
  "dark_oak_planks=sweep(0.14,-3,-2,0,-3,0,0,3,0,0,3,-2,0);" ..
  "quartz_block=path(7,-3,0,0,3,0,0,sphere(0.2))"
local d = littletiles.workspace.stage(0,80,0,7,5,1,16,rules)
print(d.id,d.folder,d.blocks)

-- Alternative rules. Arrays use a count of 1..128. With count 1 only the first copy is drawn.
-- 5 x 5 x 5   copper_block=loft(-2,2,1,0,1,2,2,0.5,0.5)
-- 5 x 5 x 5   gold_block=rings(6,2,1,-2,2,0.12)
-- 5 x 3 x 5   stone=radial(12,2,box(0.4,2,0.25))
-- 7 x 3 x 1   stone=move(-3,0,0,gradient(7,1,0,0,0.5,1.5,box(0.5,2,0.5)))
