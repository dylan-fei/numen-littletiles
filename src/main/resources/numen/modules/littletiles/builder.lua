-- Centered building templates. Pass the returned rules to workspace.stage or project.stage. Only slope creates a draft directly.
local M = {}

local function dimension(n)
  assert(type(n) == "number" and n > 0 and n <= 1000000, "Expected a positive dimension in blocks")
  return n
end

local function block(id, fallback)
  id = id or fallback
  assert(type(id) == "string", "Expected a block ID")
  local key = id:gsub("@%d+$", "")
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

---Create a native slope draft. Check the design.slope documentation for supported directions.
---@param x integer
---@param y integer
---@param z integer
---@param grid integer
---@param material string
---@param direction string
---@return littletiles.Report
function M.slope(x, y, z, grid, material, direction)
  return littletiles.design.slope(x, y, z, grid, material, direction)
end

return M
