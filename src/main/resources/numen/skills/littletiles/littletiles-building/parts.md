# 斜面、变形与组件

`littletiles.design.slope` 的方向指定高边。corners 控制四个共面顶角，profile 沿 X 设高度并沿正 Z 挤出。deform 传八个 XYZ 微格顶点，先下后上，每层从西北顺时针。相交裁剪可能转为微格近似。

```lua
local d = littletiles.design
local p = d.slope(0,80,0,16,'stone','east')
print(p.id,p.folder)
```

design.bind 将别名指向草稿，catalog 列出组件库。用 array 按整格位移复制，数量含原件。compose('roof=roof_a,base=base_a') 保留各组件原坐标和版本。tree 查看直接子节点，design.revise 替换直接子节点。用 scene.find 查嵌套路径，scene.revise 仅替换指定路径下的实例。
