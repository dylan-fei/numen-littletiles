---
name: littletiles-building
description: 用 Numen MCP 和 littletiles.formula 规划、预览、建造并核验 LittleTiles 微方块建筑。适用于精细构件、曲面和多材质建筑。
---

# LittleTiles 建造指南

在 Numen MCP 里用 ApiSearch 查询 `select:littletiles,littletiles.formula`。用同一个 companion 的 Lua 工具执行下列步骤，每次都重新定义局部变量。先单独执行 `print(littletiles.formula.grids())`。选择返回列表中的精度，主体通常用 8 或 16，细节可用 32。

## 选址与设计

用 minecraft.scan.block 检查地基和净空，避开玩家、生物和已有建筑。入口对准来路，先确定脚下高度、通行净宽和屋檐外挑。preview 与 build 的参数依次为世界最小角 X、Y、Z，沿正 X、Y、Z 的整格宽、高、深，每格分割数和规则字符串。preview 只统计，不产生投影。

公式中的 x、y、z 是相对整个包围盒中心的微格中心坐标，以方块为单位，Y 向上。r 是到中心的距离。支持 pi、+ - * / % ^、比较、&& || !、abs、sin、cos、sqrt、floor、ceil、exp、min、max、atan2，角度用弧度。用分号分隔“方块ID=条件”，从左到右首个非零命中生效，未命中留空。使用有效的默认方块 ID，先写装饰再写主体。

## 示例：三格见方的四柱亭

以下坐标仅作示范。替换为已检查的空地。地台厚 1/4 格，柱间留空，屋顶沿四边收坡。

```lua
local f = littletiles.formula
local X,Y,Z = 0,80,0
local rules = "polished_andesite=y<-1.25;" ..
  "red_concrete=y<0.875 && abs(abs(x)-1)<0.125 && abs(abs(z)-1)<0.125;" ..
  "dark_oak_planks=y>=0.875 && y<1;" ..
  "deepslate_tiles=y>=1 && max(abs(x),abs(z))<3*(1.5-y)"
local p = f.preview(X,Y,Z,3,3,3,16,rules)
print(p)
-- 确认有建造授权、选址安全、blocked 为 0 且 blocks 大于 0 后再启用下一行
-- print(f.build(X,Y,Z,3,3,3,16,rules))
```

## 分区和验收

单次最多 64 格、262144 个采样点、8 条规则。超限时降低精度或按整格分区。分区内把 x 替换成 (x+分区中心X-整体中心X) 的数值化形式，y、z 同理。不同精度须分开调用。每格所需材质合并到一次调用，无法追加到已有容器。

检查 blocked 为 0、blocks 大于 0 和 boxes 数量合理，再用相同参数 build。它通过 Numen 权限执行 setblock keep。核对 placed 与 blocks，抽查已放置坐标的 `data get block X Y Z content.tiles`。失败可能部分完成，先复查现场，只补空缺，不清除原建筑。
