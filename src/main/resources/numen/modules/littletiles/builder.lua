-- Centered building templates. Pass the returned rules to workspace.stage or project.stage. Only slope creates a draft directly.
local M = {}

local function dimension(n)
  assert(type(n) == "number" and n > 0 and n <= 1000000, "Expected a positive dimension in blocks")
  return n
end

local function block(id, fallback)
  id = id or fallback
  assert(type(id) == "string", "Expected a block ID")
  local key = id:gsub("@%d+$", ""):gsub("#%x%x%x%x%x%x$", "")
  assert(key:match("^[a-z0-9_./%-]+$") or key:match("^[a-z0-9_.%-]+:[a-z0-9_./%-]+$"),
    "Expected a block ID with optional @grid")
  return id
end

---Round pillar with square caps. Allow at least 2.5 times the shaft radius for both horizontal dimensions.
---@param radius number
---@param height number
---@param material? string
---@param trim? string
---@return string
function M.column(radius, height, material, trim)
  local side = 2.5 * dimension(radius)
  local cap = math.min(dimension(height) / 6, radius / 2)
  return block(trim, "smooth_quartz") .. "=box(" .. side .. "," .. height .. "," .. side .. ")&&abs(y)>=" ..
    (height / 2 - cap) .. ";" .. block(material, "quartz_block") .. "=cylinder(" .. radius .. "," .. height .. ")"
end

---Framed window facing Z with a crossbar, a mullion and a recessed pane.
---@param width number
---@param height number
---@param thickness number Frame depth and border width.
---@param frame? string
---@param pane? string
---@return string
function M.window(width, height, thickness, frame, pane)
  assert(math.min(dimension(width), dimension(height)) > 3 * dimension(thickness), "Frame too thick")
  return block(frame, "dark_oak_planks") .. "=box(" .. width .. "," .. height .. "," .. thickness ..
    ")&&(abs(x)>=" .. (width / 2 - thickness) .. "||abs(y)>=" .. (height / 2 - thickness) ..
    "||min(abs(x),abs(y))<" .. thickness / 2 .. ");" .. block(pane, "glass") ..
    "=box(" .. width .. "," .. height .. "," .. thickness / 2 .. ")"
end

---Hipped roof. Rise spans the full Y extent, skin is the vertical thickness.
---@param width number
---@param rise number
---@param depth number
---@param material? string
---@param skin? number
---@return string
function M.roof(width, rise, depth, material, skin)
  local t = dimension(skin or 0.25)
  assert(dimension(rise) > t, "Roof rise must exceed skin")
  local ratio = "max(abs(x)/" .. dimension(width) / 2 .. ",abs(z)/" .. dimension(depth) / 2 .. ")"
  return block(material, "deepslate_tiles") .. "=" .. ratio .. "<=1&&abs(y-(" ..
    (rise - t) .. "*(0.5-" .. ratio .. ")))<=" .. t / 2
end

---Four posts, stone platform, lintel and hipped roof. Stage in a span by height by span volume.
---@param span number At least 3 blocks.
---@param height number At least 4 blocks.
---@param wood? string
---@param roof? string
---@param base? string
---@return string
function M.pavilion(span, height, wood, roof, base)
  assert(dimension(span) >= 3 and dimension(height) >= 4, "Pavilion needs at least 3 x 4 x 3 blocks")
  local edge, top, foot = span / 2, height / 2, -height / 2 + 0.25
  local beam = top - math.min(height / 3, span / 3)
  local post = edge - 0.75
  return block(base, "polished_andesite") .. "=y<" .. foot .. "&&max(abs(x),abs(z))<" .. (edge - 0.25) ..
    ";" .. block(wood, "dark_oak_planks") .. "=y<" .. beam .. "&&(y>=" .. (beam - 0.25) ..
    "||max(abs(abs(x)-" .. post .. "),abs(abs(z)-" .. post .. "))<0.1875)" ..
    ";" .. block(roof, "warped_planks") .. "=y>=" .. beam .. "&&max(abs(x),abs(z))<" ..
    edge .. "*(" .. top .. "-y)/" .. (top - beam)
end

---Hollow hemisphere with its base at local y=0. Allow the outer radius above the volume center.
---@param radius number Outer radius.
---@param skin number
---@param material? string
---@return string
function M.dome(radius, skin, material)
  assert(dimension(radius) > dimension(skin), "Dome skin must be thinner than radius")
  return block(material, "glass") .. "=y>=0&&r<=" .. radius .. "&&r>=" .. (radius - skin)
end

---Doubly curved sinusoidal canopy over the full XZ footprint.
---@param amplitude number
---@param period number
---@param skin number
---@param material? string
---@return string
function M.wave(amplitude, period, skin, material)
  local rate = 2 * math.pi / dimension(period)
  return block(material, "quartz_block") .. "=abs(y-" .. dimension(amplitude) .. "*sin(x*" ..
    rate .. ")*cos(z*" .. rate .. "))<=" .. dimension(skin) / 2
end

---Repeat all clauses at the given periods. Zero disables that axis. Stage bounds clip the array.
---@param rules string
---@param dx number
---@param dy number
---@param dz number
---@return string
function M.array(rules, dx, dy, dz)
  assert(type(rules) == "string" and rules ~= "" and not rules:match("^;") and
    not rules:match(";;") and not rules:match(";$"), "Expected nonempty rules")
  if dx ~= 0 then dimension(dx) end
  if dy ~= 0 then dimension(dy) end
  if dz ~= 0 then dimension(dz) end
  local result = {}
  for clause in rules:gmatch("[^;]+") do
    local name, predicate = clause:match("^([^=]+)=(.+)$")
    assert(name, "Expected material=condition")
    result[#result+1] = name .. "=repeat(" .. dx .. "," .. dy .. "," .. dz .. "," .. predicate .. ")"
  end
  return table.concat(result, ";")
end

local function count(n)
  assert(dimension(n) == math.floor(n), "Expected a whole number of repeats")
  return n
end

local function box(w, h, d)
  return "box(" .. dimension(w) .. "," .. dimension(h) .. "," .. dimension(d) .. ")"
end

---Curved hip roof with lifted corners. Rise includes the thickness of the roof.
---@param width number
---@param rise number
---@param depth number
---@param lift number Upturn at each corner, between zero and half the rise.
---@param material? string
---@param skin? number
---@return string
function M.chinese_roof(width, rise, depth, lift, material, skin)
  local t = dimension(skin or 0.25)
  assert(dimension(rise) > 2 * t and lift >= 0 and lift <= rise / 2, "Check roof rise, lift and skin")
  local u, v = "abs(x)/" .. dimension(width) / 2, "abs(z)/" .. dimension(depth) / 2
  local slope = "(1-max(" .. u .. "," .. v .. "))^2"
  local tip = "(" .. u .. "*" .. v .. ")^4"
  return block(material, "deepslate_tiles") .. "=" .. box(width,rise,depth) ..
    "&&abs(y+" .. (rise-t)/2 .. "-" .. (rise-t) .. "*" .. slope .. "-" .. lift .. "*" .. tip .. ")<=" .. t/2
end

---Stacked interlocking timber brackets. Use a span by height by span volume.
---@param span number
---@param height number
---@param wood? string
---@param trim? string
---@return string
function M.dougong(span, height, wood, trim)
  local unit, step = dimension(span)/8, dimension(height)/5
  local function tier(y, w, d)
    return "move(0," .. y*step .. ",0," .. box(w*unit,step,d*unit) .. ")"
  end
  return block(trim,"warped_planks") .. "=" .. tier(-2,2,2) .. "||" .. tier(0,2,5) .. "||" .. tier(2,2,8) ..
    ";" .. block(wood,"crimson_planks") .. "=" .. tier(-1,4,2) .. "||" .. tier(1,7,2)
end

---Fluted column with square plinths and rounded collars. Allow three radii across.
---@param radius number
---@param height number
---@param flutes integer
---@param stone? string
---@param trim? string
---@return string
function M.roman_column(radius, height, flutes, stone, trim)
  local r, h, n = dimension(radius), dimension(height), count(flutes)
  assert(h > 2*r and n >= 3, "Use height > diameter and at least three flutes")
  return block(trim,"smooth_quartz") .. "=" .. box(3*r,h,3*r) .. "&&abs(y)>=" .. (h/2-r/3) ..
    "||cylinder(" .. 1.25*r .. "," .. h .. ")&&abs(y)>=" .. (h/2-r*0.7) ..
    ";" .. block(stone,"quartz_block") .. "=abs(y)<" .. h/2 ..
    "&&sqrt(x*x+z*z)<=" .. r .. "*(0.92+0.08*cos(" .. n .. "*atan2(z,x)))"
end

---Pointed arch cut from two intersecting circular profiles, with upright jambs. Faces Z.
---@param width number Outer span.
---@param height number Overall height, greater than width divided by sqrt(2).
---@param depth number
---@param thickness number
---@param material? string
---@return string
function M.gothic_arch(width,height,depth,thickness,material)
  local r, t = dimension(width)/2, dimension(thickness)
  local spring = r * math.sqrt(2) - dimension(height)/2
  assert(spring < height/2 and t < r, "Increase height or reduce thickness")
  local distance = "(abs(x)+" .. r/2 .. ")^2+max(0,y+(" .. spring .. "))^2"
  return block(material,"stone_bricks") .. "=" .. box(width,height,depth) .. "&&" ..
    distance .. "<=" .. (1.5*r)^2 .. "&&" .. distance .. ">=" .. (1.5*r-t)^2
end

---Solid stairs ascending towards positive X. Run is the X length and width is the Z span.
---@param run number
---@param rise number
---@param width number
---@param steps integer
---@param material? string
---@return string
function M.stairs(run,rise,width,steps,material)
  local bounds = box(run,rise,width)
  local n = count(steps)
  return block(material,"spruce_planks") .. "=" .. bounds .. "&&y+" .. rise/2 ..
    "<(floor((x+" .. run/2 .. ")*" .. n/run .. ")+1)*" .. rise/n
end

---Railing along X with evenly spaced posts and two horizontal rails.
---@param length number
---@param height number
---@param bays integer
---@param thickness number
---@param material? string
---@return string
function M.railing(length,height,bays,thickness,material)
  local t = dimension(thickness)
  assert(dimension(height) > 3*t and dimension(length) > (count(bays)+1)*t, "Reduce thickness or bay count")
  local pitch = (length-t)/bays
  return block(material,"dark_oak_planks") .. "=" .. box(length,height,t) .. "&&(abs(y)>=" ..
    (height/2-t) .. "||move(" .. (t-length)/2 .. ",0,0,repeat(" .. pitch .. ",0,0,abs(x)<=" .. t/2 .. ")))"
end

---Dining table with a slab top and four inset legs.
---@param width number
---@param height number
---@param depth number
---@param thickness number
---@param top? string
---@param legs? string
---@return string
function M.table(width,height,depth,thickness,top,legs)
  local t = dimension(thickness)
  local bounds = box(width,height,depth)
  assert(math.min(width,depth)>3*t and height>t, "Reduce leg thickness")
  return block(top,"oak_planks") .. "=" .. bounds .. "&&y>=" .. (height/2-t) ..
    ";" .. block(legs,"dark_oak_planks") .. "=abs(y)<" .. height/2 ..
    "&&abs(abs(x)-" .. (width/2-t) .. ")<=" .. t/2 .. "&&abs(abs(z)-" .. (depth/2-t) .. ")<=" .. t/2
end

---Warren truss along X. Each bay has two diagonals.
---@param length number
---@param height number
---@param bays integer
---@param thickness number
---@param material? string
---@return string
function M.truss(length,height,bays,thickness,material)
  local t, pitch = dimension(thickness), dimension(length)/count(bays)
  assert(dimension(height)>3*t and pitch>3*t, "Reduce thickness or bay count")
  local diagonal = "abs(y+" .. (height-t)/2 .. "-abs(x)*" .. (2*(height-t)/pitch) .. ")<=" ..
    t/2 * math.sqrt(1+(2*(height-t)/pitch)^2)
  return block(material,"iron_block") .. "=" .. box(length,height,t) .. "&&(abs(y)>=" ..
    (height/2-t) .. "||move(" .. (pitch-length)/2 .. ",0,0,repeat(" .. pitch .. ",0,0," .. diagonal .. ")))"
end

---Parabolic arch bridge along X with a deck, two ribs and a pair of abutments.
---@param length number
---@param rise number
---@param width number
---@param thickness number
---@param deck? string
---@param stone? string
---@return string
function M.bridge(length,rise,width,thickness,deck,stone)
  local t = dimension(thickness)
  local bounds = box(length,rise,width)
  assert(math.min(length,rise,width)>3*t, "Reduce bridge thickness")
  return block(deck,"spruce_planks") .. "=" .. bounds .. "&&y>=" .. (rise/2-t) ..
    ";" .. block(stone,"stone_bricks") .. "=" .. bounds .. "&&(abs(x)>=" .. (length/2-t) ..
    "||abs(z)>=" .. (width/2-t) .. "&&abs(y-(" .. (rise/2-t) .. ")+" ..
    (rise-1.5*t) .. "*(x/" .. (length/2) .. ")^2)<=" .. t/2 .. ")"
end

---Create a native slope draft. Check the design.slope documentation for supported directions.
---@param x integer
---@param y integer
---@param z integer
---@param grid integer
---@param material string
---@param direction string High edge (east, west, north or south).
---@return littletiles.Report
function M.slope(x, y, z, grid, material, direction)
  return littletiles.design.slope(x, y, z, grid, material, direction)
end

return M
