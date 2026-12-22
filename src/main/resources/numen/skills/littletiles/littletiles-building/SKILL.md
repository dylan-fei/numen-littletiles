---
name: littletiles-building
description: 用 Numen Lua 设计、检查、修改和建造 LittleTiles 模型，支持大型工作区、组件、原生变形、着色与 Blender 网格交换。
---

# LittleTiles 建造指南

同一伙伴、世界和维度下操作。用 ApiSearch 按需查询 select:littletiles.scene、design、formula、workspace、project、builder（各组须带 littletiles. 前缀）。先读 littletiles.formula.limits() 和 grids()，一次只启动一个长任务。独立 Lua 程序重新定义局部变量。仅打印本次需要的字段。

## 先设计、再检查，获准后写入

选址用 minecraft.scan.block 确认地面、净空和出入口，避开玩家和生物。原点取最小世界角，宽高深是沿正 XYZ 的整格数。公式 x,y,z 是相对全模型中心的方块单位，Y 向上。规则用分号分隔，首个非零条件命中。材质可写 stone#c78151@8，表示不透明 RGB 及采样精度，须整除输出网格。以下四柱亭示例只预览，使用前替换坐标，预期 22 个非空格。

```lua
local f = littletiles.formula
local rules = "polished_andesite@8=y<-1.25;" ..
  "red_concrete@8=y<0.875 && abs(abs(x)-1)<0.125 && abs(abs(z)-1)<0.125;" ..
  "dark_oak_planks=y>=0.875 && y<1;" ..
  "deepslate_tiles=y>=1 && max(abs(x),abs(z))<3*(1.5-y)"
local d = f.preview(0,80,0,3,3,3,16,rules)
print(d.id,d.folder,d.blocks,d.blocked)
```

大型模型优先用同参数 workspace.stage，统一原点和规则，超预算自动返回 p- 开头的流式编号，原样传给 workspace.inspect、workspace.commit、scene.camera、scene.patch、scene.export_obj 和 design.focus。blocked=-1 表示未检查现场。单格过密或规则太多需简化。project.stage 返回裸项目编号，用 project.commit。workspace.control 支持 status、pause、resume、cancel。

## 原生路径工具

用 ApiSearch 查询 select:littletiles.design.curve,littletiles.design.curve_wall,littletiles.design.catenary。均先创建草稿。前三个参数为世界整格锚点，随后给 grid、材质和相对锚点的 XYZ 微格整数平铺列表。曲线再给 linear、cubic 或 hermite 和厚度。曲线墙在插值前加挤出轴 x/y/z，沿该轴的最小到最大偏移都算入墙高。悬链线只给两个端点，再给下垂微格数 0–128、between 或 beyond、厚度 1–grid。例如 design.catenary(0,80,0,16,'iron_block',{0,48,0,128,48,0},32,'between',2)。检查实际边界，弯曲和加厚可能越过控制点。超出单稿预算时分段。

## 快速建模

- builder 提供 pavilion、column、roof、window、dome、wave、chinese_roof、dougong、roman_column、gothic_arch、stairs、railing、table、truss、bridge 和周期 array。返回规则字符串交给 stage。几何函数支持 box、sphere、torus、cylinder、shell、move、turn、mirror、bezier、bspline、sweep、loft、rings、hyperboloid、radial、path、gradient、surface、scatter。
- design.slope 的方向为高边。profile 是连续坡面，deform 使用八个 XYZ 顶点，先下后上，每层从西北顺时针。互不相交时可同格追加。交叠裁剪可能转为微格近似。设计组件可 bind、array、compose，scene.find 查路径，scene.revise 只替换一个分支。
- scene.import_mesh 从工作区 imports 读取自包含 OBJ、STL、glTF 或 GLB，生成单材质表面。scene.export_obj 返回 OBJ 与同目录 MTL。
- 先用 scene.camera(id,35,25,640) 看整体。局部用 design.focus(id,X,Y,Z,W,H,D,'front')。从 details 取图片路径。scene.audit 检查普通草稿的悬空和密度，scene.project 给附近主人临时投影。投影会裁剪，不能代替完整检查。看不到图片时如实说明。
- scene.patch 局部替换，坐标参数为世界整格，规则沿用原模型中心，未命中会清空选区。先 scene.diff 检查旧稿和新稿，重新预览再写入。

## 施工和验收

只在用户授权且已复核目标后，单独运行 littletiles.workspace.commit(id,'keep')。keep 需要指令权限，只写空气。resume 跳过相同格。append 和 fill 用原生放置，可能消耗材料。核对 placed，并抽查 content.tiles。取消或失败可能留下部分结果。scene.update 可删除方块，需明确授权。scene.history 查询进度，scene.undo 和 redo 用最近完成的 keep 或 update 的目标 ID，原生草稿可用 workspace.undo 尝试会话内撤销。
