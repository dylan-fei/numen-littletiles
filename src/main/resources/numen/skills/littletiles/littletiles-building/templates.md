# 模板与阵列

`littletiles.builder` 通常返回材质规则，交给 workspace.stage 生成草稿。用 ApiSearch 查具体模板，如 `select:littletiles.builder.chinese_roof`。

```lua
local b = littletiles.builder
local rules = b.pavilion(7,6,"red_concrete","warped_planks")
local d = littletiles.workspace.stage(0,80,0,7,6,7,16,rules)
print(d.id,d.folder)
```

- 屋顶和建筑可用 pavilion、roof、dome、wave、chinese_roof、bridge。
- 构件可用 column、window、dougong、roman_column、gothic_arch、stairs、railing、table、truss。
- array(rules,dx,dy,dz) 周期复制规则。按草稿数量复制用 design.array。公式另支持 radial、path、gradient、surface、scatter。
- builder.slope 直接返回原生斜面草稿，不能当规则拼接。
