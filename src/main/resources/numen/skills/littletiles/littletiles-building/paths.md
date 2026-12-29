# LittleTiles 路径

`littletiles.design` 下三个函数均只生成草稿。前三个参数是世界整格锚点，随后给 grid、材质和相对锚点的 XYZ 微格整数平铺列表。厚度为 1 到 grid 微格。

- curve 接着给插值 linear、cubic 或 hermite 和厚度。
- curve_wall 在插值前加挤出轴 x、y 或 z。该轴最小到最大偏移含两端。
- catenary 只给两个端点，随后给下垂微格数 0–128、between 或 beyond、厚度。求解失败时可能退回直线。

```lua
local d = littletiles.design.catenary(0,80,0,16,'iron_block',{0,48,0,128,48,0},32,'between',2)
print(d.id,d.folder)
```

1.21.1 使用 LittleTiles 原生路径工具。1.20.1 Forge 使用 CreativeCore 插值和桥接悬链线求解器，等高端点的 beyond 生成直线。跨版本时重新预览边缘微格。

用 `littletiles.workspace.inspect(d.id)` 核对边界。弯曲和加厚可能越过控制点。超出单稿预算时分段。
