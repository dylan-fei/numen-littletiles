# 预览与检查

用 `littletiles.workspace.inspect(id)` 查边界、材质和轮廓，folder 中有 front.png、back.png、top.png、elevation.png。需要其他角度时仅打印目标路径。

```lua
local id = "DRAFT_ID"
print(littletiles.scene.camera(id,35,25,640).details)
```

- 局部使用 design.focus(id,X,Y,Z,W,H,D,'front')，取世界整格框。尺寸全为 0 时看缩略图。
- scene.audit 估算普通草稿的连通性、地基接触和密度。不能保证结构承重。
- scene.project 给附近主人短暂显示贴图投影，workspace.project 显示稀疏粒子。投影会裁剪，不能代替完整检查。看不到图片时如实说明。
