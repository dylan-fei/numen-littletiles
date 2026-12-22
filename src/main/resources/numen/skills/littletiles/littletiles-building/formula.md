# 公式和坐标

先用 `littletiles.formula.grids()` 查询可用精度。世界起点是最小整格角，宽高深沿正 XYZ 延伸。公式 x,y,z 以全模型中心为原点，单位为方块，Y 向上。分号分隔规则，首个非零条件命中。stone#c78151@8 表示不透明 RGB 染色并按 8 采样，采样精度须整除输出网格。

四柱亭只生成预览并检查现场，预期 22 个非空格。按选址替换坐标。

```lua
local f = littletiles.formula
local rules = "polished_andesite@8=y<-1.25;" ..
  "red_concrete@8=y<0.875 && abs(abs(x)-1)<0.125 && abs(abs(z)-1)<0.125;" ..
  "dark_oak_planks=y>=0.875 && y<1;" ..
  "deepslate_tiles=y>=1 && max(abs(x),abs(z))<3*(1.5-y)"
local d = f.preview(0,80,0,3,3,3,16,rules)
print(d.id,d.folder,d.blocks,d.blocked)
```

可用 box、sphere、torus、cylinder、shell、move、turn、mirror 组合几何。曲线与放样可用 bezier、bspline、sweep、loft、rings、hyperboloid。放大模型优先用同参数的 `littletiles.workspace.stage`，可自动分区。
