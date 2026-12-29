-- A self-contained Numen Lua draft, no external software or world actions.
local m = littletiles.model
local a = m.create([=[
{
  "schema": 1,
  "materials": {"brass": "gold_block#ebba65", "post": "smooth_quartz"},
  "nodes": {
    "arch": {
      "material": "brass",
      "children": {
        "rib": {"type": "tube", "radius": 0.18,
                "points": [[-2,3,0],[-2,5,0],[2,5,0],[2,3,0]]},
        "legs": {"type": "cylinder", "height": 3, "radius": 0.24,
                 "material": "post", "move": [-2,1.5,0],
                 "array": {"count": 2, "step": [4,0,0]}}
      }
    }
  }
}
]=])
print(a.id, a.folder, a.details)

-- Review views.png first. Run the following operations separately with saved IDs.
-- local m = littletiles.model
-- local b = m.revise("SOURCE_ID", [=[{"nodes":{"arch":{"rotate":[0,30,0]}}}]=])
-- print(b.id, b.folder)
-- print(m.render("REVISED_ID", 22, 18, 800).details)
-- print(m.export("REVISED_ID").folder)
-- local d = m.convert("REVISED_ID", 0, 80, 0, 16)
-- print(d.id, d.details, d.folder)
-- print(m.compare("REVISED_ID", "DRAFT_ID", 22, 18, 640).details)
