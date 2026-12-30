# Numen × LittleTiles

English · [简体中文](README.zh-CN.md) · [MIT License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

see on modrinth:https://modrinth.com/mod/numen-littletiles

see on curseforge:https://www.curseforge.com/minecraft/mc-mods/numen-littletiles-unofficial

Watch the sample video:https://www.bilibili.com/video/BV1im2rz5EfR?vd_source=b48f41b3851c2ce6f399fcb1592052ec

> Note this project was developed by AI

Build mathematical solids in Minecraft with a Numen companion. The bridge adds Lua APIs to Numen MCP for drafting, reviewing and placing LittleTiles models. Each saved design has four rendered views and a content-based ID. Large projects use a shared coordinate system across partitions.

This independent community project is distributed under the [MIT License](LICENSE). You may use, modify and redistribute the original bridge code. Keep the copyright and permission notices in copies or substantial portions. The [third-party terms](THIRD_PARTY_NOTICES.md) still apply to the game, dependencies and external assets.

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

## Install

Choose the JAR whose target matches both the game and the loader. Install one bridge JAR and the three matching dependencies in `mods`, then restart Minecraft. Multiplayer requires compatible installations on both sides.

| Build target | Loader baseline | Java | LittleTiles | CreativeCore tested | Numen tested |
|---|---|---|---|---|---|
| `forge-1.20.1` | Forge 47.4.10 | 17 | [1.6.0-pre161](https://modrinth.com/mod/littletiles/version/sBbUjEhq) | [2.12.30](https://modrinth.com/mod/creativecore/version/QH9hVcPi) | 0.1.8-beta |
| `neoforge-1.21.1` | NeoForge 21.1.267 | 21 | 1.6.0-pre245 | 2.13.58 | 0.1.5 and 0.1.6-beta |

Numen and its embedded numen_minecraft plugin must both be at least 0.1.5. Use the tested Numen build for each target when possible. The standalone camera needs the picture API introduced in 0.1.6. Obtain dependencies separately under their respective licenses. Keep each game's saves and workspaces separate.

## Photograph a placed building

`LittleTilesCamera` is a standalone Numen MCP tool on the owner's connected client. Use Numen **0.1.6 or later with picture support**. The bridge still works with 0.1.5, whose MCP transport cannot deliver this image. Give the companion's name and the camera's floating-point world coordinates. See [camera instructions](src/main/resources/numen/skills/littletiles/littletiles-building/camera.md).

```json
{"companion":"astra","x":12.5,"y":86.75,"z":19.25,"targetX":3,"targetY":82,"targetZ":4,"roll":0,"fov":56,"width":960,"height":540,"chunks":4}
```

Use the full target triple or provide `yaw` and `pitch`. All angles are degrees. Yaw 0 points south, 90 west. Pitch is positive down and ranges from −90 to 90. Roll tilts the frame. Angles default to zero. Vertical FOV defaults to 70 and accepts 20–120. Width accepts 160–1920, height 90–1920, with a 2,073,600 pixel cap.

The server checks that the caller owns the live companion in the same dimension and is the integrated host or has operator permission level 2. Server properties `cameraChunks` (default 6) and `cameraMaxChunks` (default 16) use horizontal chunk radii of 1–32. A chunk spans 16 blocks. The optional per-shot `chunks` overrides the default. The reply reports requested, server-allowed and actual chunks. The smallest of the approved radius, client view distance and complete loaded rings is used. A missing camera chunk, unavailable first ring, world change or reload aborts the request. No new chunks are requested.

The MCP result includes a JPEG image block. Minecraft renders a separate terrain pass into a private color and depth target using loaded block models, fluids, native LittleTiles quads, client textures and lightmaps. The camera uses its own projection, frustum and chunk buffers. It never rotates or moves players or companions. Work is sliced over frames with a 60-second capture timeout. Moving geometry can change during a shot. The static terrain pass uses a sky-color background and distance fog. It omits entities, special block entity renderers, animated structures, weather, HUD and shader-pack post-processing. Use `scene.camera` for saved drafts, or `model.render` for source geometry.

## Model before voxelization

[Lua example](examples/model.lua) · [Editable sail pavilion](examples/sail.json) · [Model skill](src/main/resources/numen/skills/littletiles/littletiles-building/model.md)

The `littletiles.model` group uses the bridge's own CPU renderer and Java geometry engine. Blender and Python are optional. Numen exposes each function through an exact search such as `select:littletiles.model.create`. Keep the same companion, owner, world and dimension. Each modeling operation runs on background workers and has no world write action.

1. Run the Lua example, or place the pavilion JSON in the workspace `imports/` directory and call `model.open("sail.json")`. The result has an immutable `m-` ID and a folder containing `scene.json` and two perspective views in `views.png`. Review the actual image. Light, shadows and geometry are calculated before conversion.
2. Reopen by ID or list recent revisions with `model.list()`. Read a field with `model.read(id,"nodes.crown.children.sail.points",1)`. Pages start at 1 and contain up to 1200 characters. Inspect `materials` or `importNotes` separately.
3. Use `model.revise(id,patch)` to create a new revision. A JSON merge patch replaces arrays as a unit and deletes a key with null. To edit on disk, copy scene.json to imports under a simple filename and open the copy. Saved originals are integrity checked.
4. After review, call `model.convert(id,x,y,z,grid)` separately. This makes a normal tiled draft and four previews. Check `missingMaterials` and compare the left source and right draft with the same perspective camera. Check the site and get approval before a separate `workspace.commit` using the **draft** ID.

```lua
local m = littletiles.model
local b = m.revise("SOURCE_ID", [=[{"materials":{"jade":"dark_prismarine#167b87"}}]=])
print(b.id,b.folder)
print(m.render(b.id,24,18,800).details)
print(m.export(b.id).folder)
```

```lua
-- In a new Lua program after reviewing the source.
local m = littletiles.model
local d = m.convert("REVISED_ID",0,80,0,0)
print(d.id,d.folder,d.details)
print(m.compare("REVISED_ID",d.id,24,18,640).details)
```

Render angles are degrees from +Z, elevation 0–90, width 320–1200 per view. Export writes original.glb and original.obj plus original.mtl with baked transforms and approximate colors. Keep scene.json for true parameters, hierarchy and control points. The legacy `scene.export_obj` and blueprint.snbt describe the converted draft.

### Scene format

Schema 1 uses Y up and one block per unit. `nodes` maps unique names to objects. A group has `children` in the same format. Scale, XYZ rotation in degrees and translation use `scale`, `rotate`, `move` triples in that order. `array` takes `count` and a parent-space `step` triple. Nodes inherit their parent's material or specify a block, a tinted block, or a key in `materials`. First matching part wins. Preserve node order when editing.

| Type | Parameters | Conversion |
|---|---|---|
| box | size [x,y,z] | Solid |
| sphere | radius, scale for an ellipsoid | Solid |
| cylinder | radius, height, optional top radius (0 for cone) | Solid |
| torus | radius and minor radius around Y | Solid |
| tube | radius and 3n+1 cubic Bézier points | Surface |
| patch | 16 bicubic Bézier control points in row order | Surface |
| mesh | Imported triangle positions stored in data | Surface |

Each point is an XYZ triple. Local solids are centered. The optional steps setting controls tessellation (4–128, default 32). The world anchor locates local zero. Negative offsets are preserved. Grid 0 picks the highest enabled resolution fitting bounding volume and sample limits. Aligned boxes can sample at a coarser exact grid. Solids use adaptive subdivision at boundaries. Converted models must fit one draft, expanded parts count against maxRules and actual memory and box budgets still apply. Reduce steps or grid if needed. The editable JSON budget is the smallest of maxImportMiB, maxModelMiB and one thirty-second of the effective plan memory.

### Material search and mesh palettes

Use the [material skill](src/main/resources/numen/skills/littletiles/littletiles-building/material.md) on demand. The registry is filtered by LittleTiles default-state support. Search or match returns five suggestions per page in details. Combine names with wood, metal, glass, stone, light, smooth, rough, opaque or transparent. Tags and color estimates are heuristics.

```lua
local p = littletiles.material
print(p.search("stone",1).details)
print(p.match("#38af9f","smooth",1).details)
print(p.detail("smooth_quartz").details)
print(p.sample("smooth_quartz#38af9f").details)
```

Use `model.import_mesh("arch.glb",12)` for OBJ with a sibling MTL or self-contained GLB/glTF. The entire scene is scaled once to the requested longest side, with its minimum corner at zero. Static triangle groups use MTL Kd or glTF baseColorFactor. Inspect `materials` and `importNotes` before conversion. Unspecified materials default to gray. External glTF resources and unsafe MTL paths are rejected. Mesh UV textures, vertex colors and transparency are ignored with warnings. Use `{"materials":{"m0":"iron_block","m1":{"color":"#ad814c","filter":"wood"}}}` as a revision patch. Matching estimates per-channel multiplication by the base texture and saves the selected block and RGB. Reapply an automatic request to match again after a pack change.

On the integrated client, a time-sliced sampler reads the active baked atlas after loading or resource reload. Each face is sampled at up to 32 × 32 pixels. Biome color uses the player location at capture time. Animation uses a still frame and transparency uses dithering. Previews use block-space projections. Complex models, custom shaders and the exact tint pipeline can differ in game. During capture, on dedicated servers and for missing faces, previews fall back to approximate colors. The image label identifies the source. Reopen or render again to refresh after switching packs. No pack assets ship in the bridge.

## Start with a preview

Use the same companion, world and dimension throughout. With Numen ApiSearch, start with `select:littletiles.workspace.stage` for the exact signature. The first bridge API call for each companion and owner login sends a short introduction and key limits. Subsequent events report changed settings only. An explicit `formula.limits()` query already returns full settings, so its event skips those values. Reconnecting MCP alone does not reset delivery.

| Need | Request |
|---|---|
| A single function | ApiSearch `select:littletiles.design.curve` |
| Examples by task | Skill `{"skill":"littletiles-building"}` for the [topic index](src/main/resources/numen/skills/littletiles/littletiles-building/SKILL.md) |
| One topic directly | Skill `{"skill":"littletiles-building","file":"paths.md"}` for [curve tools](src/main/resources/numen/skills/littletiles/littletiles-building/paths.md) |
| A whole group | ApiSearch `select:littletiles.design` |
| All group and function names | ApiSearch `select:littletiles` |

Pass your companion as usual when using MCP. Numen generates group and namespace listings. Exact function queries work even if the companion has no mounted skill. For grid choices alone, use `print(littletiles.formula.grids())`. For all limits and effective grid capacities, run `print(littletiles.formula.limits())`.

Choose an empty site and an enabled grid. The following example saves a draft without modifying the world.

```lua
local w = littletiles.workspace
local d = w.stage(0,80,0,3,3,3,16,"gold_block@8=sphere(.6);glass=shell(.15,sphere(1.3))")
print(d.id, d.folder, d.details)
```

Review front.png, back.png, top.png and elevation.png in the returned folder relative to the game directory. Check the source label on each CPU preview. Inspect the actual site for obstructions, players and entities. After review and authorization, run a separate Lua program with the exact ID.

```lua
print(littletiles.workspace.commit("REVIEWED_DRAFT_ID","keep"))
```

## Scene workbench

For a camera view, query `select:littletiles.scene.camera` in ApiSearch. Work on saved IDs. Inspect a change before issuing another world operation. The [128-cube observatory](examples/observatory.lua) is one Lua design in one coordinate frame. Its 128-block width, height and depth are independent of the microcell grid.

| Call under littletiles.scene | Behavior |
|---|---|
| `camera(id,azimuth,elevation,width)` | Orthographic orbit PNG, degrees from +Z, elevation 0–90, width 320–1920. Widths up to 960 use 2× supersampling. Read details for the path. |
| `project(id)` | A temporary textured overlay for the owner, up to 2048 nearby pieces within 48 blocks, for about 20 seconds. Both sides need the same bridge. |
| `audit(id)` | Flag isolated components, ground contact and dense cells by six-connected occupancy. This cannot certify structural support. |
| `find(id,query,limit)` | Search dotted component paths or ID prefixes with a limit of 1–100 |
| `revise(id,path,replacement)` | Rebuild ancestors of the selected component with a new draft or alias |
| `patch(id,x,y,z,w,h,d,rules)` | Resample a world-space region in the original model frame. Unmatched cells in that region are cleared. Saves a new version. |
| `diff(before,after)` | Compare two drafts or two streamed handles. No block changes. |
| `update(before,after)` | Write changed cells only. Can remove blocks. Existing geometry, material and tint must match the source after exact grid normalization. Replacements must fit the live grid without rounding. |
| `history()`, `undo(id)`, `redo(id)` | Read progress or traverse persisted keep and update operations using the target ID reported by history |
| `import_mesh(file,x,y,z,span,grid,material)` | Import a static OBJ, STL, self-contained glTF or GLB from imports/. Longest side in blocks. Conservative surface voxels, one material. |
| `export_obj(id)` | Write draft-local model.obj and model.mtl with an approximate palette. Read the path in details. |

Large formula drafts automatically retry with bounded partitions and return one `p-` handle. Use it unchanged for workspace inspection and placement, close-ups, camera views, overlays, region patches, diff, update and OBJ export. Find streamed IDs with workspace.list(). Component trees, audit and ordinary draft booleans use unprefixed drafts. Edits reuse unchanged parts. The diff scans changed partitions in coordinate order and counts differences without retaining the models. Updates and undo retain the changed cells and read buffers within the revision budget. Ordinary patches redraw their affected screen rectangle with occluders. Streamed edits regenerate the unified views.

### Mesh exchange

[Mesh import example](examples/mesh.lua) · [Curve examples](examples/curves.lua)

The bridge builds and runs without Blender or Python. To edit a model externally, keep `model.obj` and `model.mtl` together and open the OBJ in Blender or another mesh editor. Export a Y-up OBJ into the workspace `imports/` folder and call `scene.import_mesh`. STL is interpreted as Z-up. The importer normalizes glTF rotations and snaps near-integer microcell coordinates within three float32 spacings of the scaled extent, capped at 0.001 microcell. Embedded textures, rigging, animation and external glTF buffers are not imported.

### Curves and materials

Use `stone#bc7545@8` for an opaque RGB tint sampled at grid 8. Curve tubes accept bezier(radius, four XYZ triples), bspline(radius, four or more XYZ triples) and sweep(radius, two or more XYZ triples). Use loft(y,rx,rz,...) with increasing heights, hyperboloid(waist,rim,height) or rings(count,r0,r1,y0,y1,tube). Arrays include radial(count,r,solid), path(count,XYZ triples...,solid), gradient(count,dx,dy,dz,s0,s1,solid), surface(count,r,solid) and scatter(count,seed,w,h,d,solid). Count is 1–128. The array input must be a distance solid.

## Curves, walls and hanging cables

The [three examples](examples/native-curves.lua) use `littletiles.design` to stage a single draft with four previews. These calls sample geometry on a worker. They do not place blocks. Use `workspace.inspect(id)` to check the computed bounds, then review the images before a separate `workspace.commit` call.

```lua
local d = littletiles.design
local draft = d.catenary(0,80,0,16,'iron_block',{0,48,0,128,48,0},32,'between',2)
print(draft.id, draft.folder)
```

The first three integers specify a **world block anchor**. Points are a flat sequence of signed integer XYZ offsets in **microcells**. At grid 16, an offset of 128 is eight blocks. The cable above has equal-height anchors three blocks above the origin and a drop of two blocks. Thickness is 1 through grid in microcells. Native centering, interpolation and sag may extend the draft outside the control point bounds.

| Function under design | Meaning |
|---|---|
| `curve(x,y,z,grid,material,points,interpolation,thickness)` | At least two points. Choose linear, cubic or hermite interpolation through microcell centers. |
| `curve_wall(x,y,z,grid,material,points,axis,interpolation,thickness)` | Use x, y or z as the extrusion axis. Its smallest and largest offsets are inclusive. With y, the other coordinates trace the XZ path. Thickness expands the wall on all axes. |
| `catenary(x,y,z,grid,material,points,drop,mode,thickness)` | Exactly two endpoints. Drop is 0–128 microcells below the lower endpoint. Modes between and beyond select whether the lowest point lies inside or outside the span. |

Use distinct adjacent points in the drawing plane. Native output is stored as static microboxes. A failed native catenary solve can give a straight line. Vertical cables use a column covering both endpoints. These tools follow single-draft limits, so split oversized paths or reduce the grid. For curves defined by an equation or a radius, the existing formula functions remain available.

Forge 1.20.1 uses CreativeCore interpolation and an independent arc-length catenary solver. LittleTiles pre161 lacks the later native cable tool. Equal-height endpoints in `beyond` mode produce a straight segment. Inspect boundary microcells again when regenerating a design across versions. Forge camera lighting uses face shading and adjacent packed light for tiles.

NeoForge 1.21.1 uses native LittleTiles shapes. Dedicated servers lack a client-only selection method. The wall adapter there samples the native curve in the drawing plane and extrudes it to the same bounds. Offline tests compare both paths against the original LittleTiles generator. The standalone test fixture supplies only the bootstrap logger and is excluded from the mod JAR.

## Native slopes and reusable designs

The `littletiles.design` functions below work in the persistent workspace. They never place blocks. Use a separate reviewed `workspace.commit` call with a full draft ID. Keep one long-running job per program.

```lua
local d = littletiles.design
local ramp = d.slope(0,80,0,16,"stone","east")
print(ramp.id, ramp.folder)
```

| Call under design | Result |
|---|---|
| `slope(x,y,z,grid,material,direction)` | Single native LittleTransformableBox with the high edge east, west, north or south |
| `corners(x,y,z,grid,material,nw,ne,se,sw)` | Full footprint with four coplanar top heights from zero through grid. NW + SE must equal NE + SW |
| `profile(x,y,z,grid,material,{0,8,16,8,0},3)` | Four connected planar spans along +X repeated three blocks along +Z at grid 16 |
| `bind("cap",id)` and `catalog()` | Set a name and list up to 100 references. Names start with a lowercase ASCII letter and may include digits, underscores and hyphens |
| `array("cap",4,3,0,0)` | Four copies including the original, spaced three blocks along X |
| `compose("base=foundation,top=cap")` | Combine disjoint components at saved coordinates. Values may be names or IDs |
| `tree(id)` and `revise(id,"top","newcap")` | Read pinned children, or replace a direct child using its saved coordinates. Existing drafts stay unchanged |
| `focus(id,x,y,z,w,h,d,"front")` | Crop in world coordinates, or use three zero dimensions for an overview. Read the relative PNG path from details |

A component can itself be a composed design. Revision reuses saved geometry, then merges and renders the new parent. It does not re-evaluate the original formulas. Rebinding a name does not change earlier designs. Inspect and catalog queries return details, while normal staging and placement omit the silhouette and material table. Focus automatically chooses widths of 480, 720 or 960 pixels.

Use `design.deform(x,y,z,grid,material,xyz)` with 24 integer coordinates. Supply bottom then top, each NW, NE, SE, SW. Keep vertices within the grid and preserve corner ordering. Degenerate and unsupported shapes are rejected. Disjoint native pieces retain their geometry when appended in one cell. Overlapping boolean results use microgrid approximation. Intersecting arbitrary deformations are not exact CAD cuts. Check the result before placement.

Use [builder.lua examples](examples/builder.lua) for columns, windows, roofs, pavilions, domes, waves and periodic arrays. The bundled `littletiles.builder` functions return formula strings except for slope, which creates a draft. Use `select:littletiles.design` and `select:littletiles.builder` to discover these interfaces.

## Large projects

Use a single formula with world-space origin and total dimensions. The bridge splits the longest axis when a partition exceeds a size, sample, merged-box or estimated memory budget. All parts use the center of the full project. Each part contributes to the same four depth-buffered images.

```lua
local p = littletiles.project
local d = p.stage(0,80,0,100,8,100,8,"stone=y < -3")
print(d.id, d.folder, d.details)
```

| Project call | Purpose |
|---|---|
| `stage(x,y,z,width,height,depth,grid,rules)` | Partition, save and render a single design |
| `assemble("id1,id2")` | Group existing drafts with disjoint bounding boxes at their world coordinates |
| `list()` and `inspect(id)` | Find recent project IDs, totals, bounds and image folders |
| `commit(id,mode)` | Place the reviewed project in one Numen task |

Use `littletiles.project.commit("REVIEWED_PROJECT_ID","keep")` only after reviewing the project. Batched mode validates the saved parts and streams them in order. World checks and permissions run per partition. Keep target chunks loaded. Single mode requires the entire project to fit the single-write and memory budgets. A later failure can leave earlier placements in place. Use resume after an interrupted keep operation. Completed keep projects support scene.undo.

## Draft API

All names below are under `littletiles`. Start one long job per companion at a time.

| Call | Purpose |
|---|---|
| `formula.limits()` and `formula.grids()` | Read effective settings, grid choices and theoretical volumes |
| `workspace.stage(x,y,z,width,height,depth,grid,rules)` | Save and render without checking the site |
| `formula.preview(...)` | Save the same draft and count unavailable cells |
| `formula.build(...)` | Place an identical previously previewed draft using keep |
| `workspace.list()` and `workspace.inspect(id)` | List recent drafts or get a saved design's report |
| `workspace.combine(a,b,op)` | Combine two drafts in world coordinates |
| `workspace.transform(id,x,y,z,op)` | Copy to a new minimum corner with move, right, left, mirror_x or mirror_z |
| `workspace.blueprint(file,x,y,z)` | Import a plain LittleGroup SNBT file from the workspace imports folder |
| `workspace.project(id)` | Show temporary particle markers to the nearby owner |
| `workspace.commit(id,mode)` | Place a reviewed draft |
| `workspace.control(op)` | Request status, pause, resume or cancel for the current job |
| `workspace.undo(id)` | Attempt to undo the latest unchanged draft placement in this session with fresh permissions |

Reports include blocks, voxels, boxes, blocked, placed, id, folder and details. A blocked count of -1 means the site was not checked. Verify placement using the changed count and the actual world. Completed keep and update history persists in the workspace. Native append/fill undo is session-only. Checkpoints are progress records, not atomic rollback. Partial changes require site inspection.

Drafts live under `numen-littletiles-workspaces/`, scoped by owner, companion, world directory and dimension. Projects use projects/ for manifests and parts/ for geometry. Keep these files together. Moving the world directory changes its workspace location. IDs use the first 128 bits of a SHA-256 digest, checked again on load.

## Geometry

The origin is the minimum world corner. Dimensions are whole blocks. Local x, y and z are microcell centers in blocks relative to the center of the full volume, with Y up. The variable r is the 3D distance to the center. Use semicolon-separated `material[@grid]=condition` clauses. The first nonzero match wins. Unmatched space stays empty. Each rule grid must divide the output grid.

- Expressions support arithmetic, comparisons, short-circuit logic, pi, abs, sin, cos, sqrt, floor, ceil, exp, min, max and atan2. Angles are radians and ^ means exponentiation.
- Solids include sphere(radius), box(width,height,depth), cylinder(radius,height), cone(radius,height), ellipsoid(rx,ry,rz), torus(major,minor), arch(radius,thickness,depth), wedge(width,height,depth), polygon(sides,apothem,height) and spiral(radius,pitch,tubeRadius).
- Nest shapes with move(dx,dy,dz,shape), turn(yaw,shape), mirror(axis,shape), repeat(dx,dy,dz,shape), extrude(height,profile) and shell(thickness,solid). Use numeric literals for dimensions. Shell supports spheres, boxes, cylinders and tori.
- Draft operations include union (left wins), append (reject overlap), overwrite (right wins), subtract, intersect and replace (recolor the intersection only).
- Ordinary drafts export blueprint.snbt with geometry and opaque tints. The bridge can read its own static transforms. Dynamic structures, arbitrary external corner encodings and custom block states are unsupported.

## Settings

Copy the [annotated configuration](numen-littletiles.properties) to `config/numen-littletiles.properties` or use the installer. Each job reads a new snapshot. The shared worker ceiling applies across companions. Missing keys use defaults. Invalid values stop the operation. Lowering limits can prevent older models from loading.

| Keys | Defaults | Meaning |
|---|---|---|
| writeMode | batched | batched spreads placement over ticks, single writes in one tick after preflight |
| blocksPerTick / microsPerTick | 4 / 1800 | Per-task block cap and soft time budget in microseconds |
| singleMaxBlocks | 512 | Total nonempty cells for a single write |
| maxAxis / maxBlocks / maxSamples | 1024 / 65536 / 536870912 | Per-draft or per-part axis length, bounding volume including air, and sample count |
| maxGrid / maxWorkers | 64 / 12 | Grid ceiling and shared worker ceiling |
| maxRules / maxMaterials | 128 / 128 | Ordered clauses and distinct block IDs |
| maxRuleChars / maxExpressionTokens | 16384 / 128 | Rule string length and counted operators or delimiters in each expression |
| maxBoxes / maxBoxesPerBlock | 262144 / 1024 | Merged cuboids per draft or part, and per world block |
| maxExistingBoxes | 2048 | Existing cuboids inspected in a target block |
| maxPlanMiB / maxModelMiB / maxImportMiB | 64 / 64 / 16 | Estimated plan memory, persisted model size and SNBT import size |
| maxProjectParts | 0 | Nonempty partitions per project, with zero imposing no explicit count cap |

A grid of 32 costs 32³ samples per block, giving a theoretical 16384 blocks per partition at the default sample limit. The effective grid list also depends on LittleTiles. The heap guard caps estimated plan memory at one sixteenth of the maximum JVM heap. Rule count, palette size and single-block complexity require changes to the formula when over budget. Available memory, storage, time and world boundaries still apply.

## Scheduling

| Setting | Default | Effect |
|---|---:|---|
| globalMemoryMiB | 1024 | Shared admission budget for active geometry tasks, capped at half of the JVM maximum heap |
| agentMemoryMiB | 384 | Per-companion share, capped by the shared budget |
| maxConcurrentParts | 3 | Maximum concurrent partitions per formula project |
| commandWindow | 32 | Lookahead in cells for batched setblock commands |

Reservations estimate 32 MiB of overhead plus a plan budget per concurrent partition. Combining drafts reserves three plans. A busy scheduler queues new builds. A synchronous preview or inspection can return a busy error to avoid blocking the job it interrupted. Heap use by other mods and retained history is outside this estimate. High tick times reduce new partition concurrency. Part IDs and rendering follow the same deterministic order even when a part splits again.

Preview and blueprint checksums are saved in previews.sha256. Opening an older draft rebuilds its derived assets once. Damaged images or blueprints are regenerated from verified geometry. Corrupt geometry is rejected. Back up workspaces before upgrading.

## Placement and performance

- keep uses Numen command permissions and setblock keep on air without consuming inventory. resume skips identical cells and fills empty cells.
- append requires free space. fill clips overlapping regions. Both use Numen placement permissions and native LittleTiles actions and can consume materials in survival. Unsupported structures and states are refused.
- Neither write mode provides transactional rollback. Single mode can cause a long tick. Batched writes slow down as tick duration rises.
- Background workers handle sampling, merging, draft edits, persistence and rendering. Worker counts adapt to CPU load, heap headroom and tick time.
- Formula evaluation applies constant folding and conservative 3-valued spatial pruning (octree subdivision with leaf flat loops) across solids, `move`/`turn`/`mirror` transforms, CSG logic (`&&`, `||`, `!`), axis/radius comparisons and shape bounding boxes. Rules with coarser `@grid` evaluate at their own grid resolution and rescale merged boxes instead of re-evaluating every fine microcell.
- Geometry merging, edits and volume clipping use reusable compact `short[]` voxel buffers. Background workers prepare bounded windows of full `setblock` commands, `blueprint.snbt` streams directly to disk in parallel with direct pixel-buffer four-view PNG rendering, and content-addressed cache hits skip redundant re-renders.
- `workspace.combine` reuses or rescales non-overlapping cells without voxel unpacking, and batched `project.commit` preflight streams part validation without loading every partition into memory.
- World access, game registries, permissions and block updates remain on the server thread, using cached block IDs, live material validation, lightweight `/setblock` permission probes for `keep` and a soft tick budget. Batched placement checks permissions immediately before each write. Single mode prepares all commands and authorizes the entire set before writing. A refusal can leave earlier batches in place.

## Build and test

The Gradle Wrapper builds both JARs on Windows, Linux and macOS. Use JDK 21 to launch Gradle and install JDK 17 as a toolchain for Forge. Start in the repository root. The first build needs network access. ModDevGradle prepares Minecraft and the loaders. The build downloads the pinned releases of Numen, LittleTiles and CreativeCore and checks their SHA-256 digests. No local game instance, PowerShell or system Gradle installation is required.

| Target | Windows (Command Prompt or PowerShell) | Linux / macOS |
|---|---|---|
| Forge 1.20.1 | `.\gradlew.bat :forge-1.20.1:build` | `./gradlew :forge-1.20.1:build` |
| NeoForge 1.21.1 | `.\gradlew.bat :neoforge-1.21.1:build` | `./gradlew :neoforge-1.21.1:build` |
| Both | `.\gradlew.bat build` | `./gradlew build` |

Use the verified JARs in `build/libs/`. The Forge artifact uses SRG runtime names. Each build runs the assertion suite, checks the loader descriptor, Java version, Lua and Skill resources and rejects bundled dependencies. Builds leave game installations untouched. See [development and stress tests](versions/README.md) and the [six-job CI matrix](.github/workflows/build.yml).

Offline tests cover Numen registration, skill delivery, geometry, grid conversion, configuration validation, project partitions, four-view image comparisons, blueprint round trips and digest checks. Verify permissions, materials, particles and world changes in a running game. Keep build output, third-party libraries, configuration and workspaces out of source releases.

Upstream projects include [Numen](https://github.com/Dwinovo/minecraft-numen) and [LittleTiles](https://github.com/CreativeMD/LittleTiles/tree/1.21).
