# 先做原始三维，确认后再转换

用 `littletiles.model`。本地 Y 向上，1 单位为 1 方块。创建和修订会保存 scene.json、双视角 views.png，返回 m- 编号，不能直接施工。

```lua
local m=littletiles.model
local a=m.create([=[{"materials":{"sun":"gold_block#dd9933"},"nodes":{"orb":{"type":"sphere","radius":1,"move":[0,1,0],"material":"sun"}}}]=])
print(a.id,a.folder)
```

- list 找回版本。open 接受 m- ID 或 imports 里的 JSON 文件名。read(id,'nodes.orb',1) 按路径分页。revise(id,'{"nodes":{"orb":{"radius":1.5}}}') 生成新版本，null 删除字段，数组整组替换。
- 组件用 children 名称表嵌套，支持 scale、rotate（XYZ 度）、move 和 array 的 count、step。box 用 size，sphere 用 radius，cylinder 加 height 和可选 top，torus 加 minor。tube 用 radius 和 3n+1 个 XYZ 控制点，patch 用行优先 16 个控制点。steps 控制原模细分。
- render(id,30,20,640) 看透视图，export(id) 导出原始 GLB、OBJ 和 MTL。
- 审阅后独立调用 convert(id,X,Y,Z,0)，XYZ 是局部原点的世界锚点，0 自动选网格。先出现的部件优先，曲面、管线和外部网格只采表面。用 compare(id,draft.id,30,20,640) 核对左右图。检查现场并获准后才按 build.md 提交草稿。
