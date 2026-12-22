-- Select one shape per Numen Lua program. These calls only create drafts.
-- x,y,z are whole-block world coordinates. Points, thickness and drop use microcells.
local kind = 'curve'  -- 'curve', 'curve_wall' or 'catenary'
local x,y,z,g = 0,80,0,16
local d = littletiles.design
local draft
if kind == 'curve' then
    draft = d.curve(x,y,z,g,'quartz_block#5bd9db',
        {0,8,0, 32,52,8, 64,24,24, 96,52,8, 128,8,0}, 'hermite', 3)
elseif kind == 'curve_wall' then
    draft = d.curve_wall(x,y,z,g,'sandstone#efb468',
        {0,0,0, 24,0,28, 64,0,40, 104,0,28, 128,46,0}, 'y', 'cubic', 2)
elseif kind == 'catenary' then
    draft = d.catenary(x,y,z,g,'iron_block#ffad42',
        {0,48,0, 128,48,0}, 32, 'between', 2)
else
    error('Unknown shape')
end
print(draft.id, draft.folder, draft.blocks, draft.boxes)
-- Inspect the PNGs. Only after approval, call workspace.commit with the exact ID separately.
