# 外部网格和蓝图

把文件放到该伙伴工作区的 imports 子目录。传入文件名。OBJ 和 glTF 使用 Y 向上，STL 使用 Z 向上，glTF 和 GLB 须自包含。最长边按 span 整格统一缩放，生成单材质的表面微格。按对象分别导入会各自缩放。保留原始工程以便修订。

```lua
local d = littletiles.scene.import_mesh("arch.glb",0,80,0,8,16,"quartz_block")
print(d.id,d.folder,d.boxes)
```

scene.export_obj 的 details 返回 OBJ 路径，同目录有近似调色板 MTL。草稿目录另有 blueprint.snbt。使用 `littletiles.workspace.blueprint` 导入兼容的静态 LittleGroup 蓝图。
