---
name: littletiles-building
description: 在 Numen 工作区离线建造、渲染、编辑 LittleTiles 草稿，检查后再按编号提交，支持追加、填充、续建和撤销。
---

# LittleTiles 建造指南

先用 Numen MCP 的 ApiSearch 查询 `select:littletiles.formula,littletiles.workspace,littletiles.project`。固定同一伙伴和维度。先执行 `print(littletiles.formula.limits())` 查看服务器当前生效的预算和各网格理论最大体积，结合 `print(littletiles.formula.grids())` 选精度。不要沿用上次任务的数值。阶段之间重新定义 Lua 局部变量。一次程序只启动一项长任务，等待它完成。

## 先做草稿，检查后再提交

1. 选址用 minecraft.scan.block 检查地基、出入口、净空和周边玩家。世界最小角是包围盒的最低 X、Y、Z，尺寸沿正轴，以整格计。无需读取现场时用 workspace.stage，参数与 formula.preview 一样。后者还统计非空气及不可用位置。两者都保存草稿，不放置方块。
2. 用 workspace.inspect(id) 看坐标、尺寸、网格、材质、轮廓与 folder。读取该目录的 front.png、back.png、top.png、elevation.png。PNG 表示草稿几何与近似配色，未合成现场；玻璃画成不透明。无文件访问时查看 details 和工作区投影，不声称已查看 PNG。可用 workspace.project(id) 给附近主人显示短暂粒子轮廓。
3. 核对体量、朝向、支撑、通道、屋檐和材质。需要修改就另建草稿，或用 combine、transform。用 workspace.list() 找回最近编号。只在用户授权建造、已检查草稿并满足用户要求的确认条件后，另起程序提交选定的完整编号。仅请求设计或预览时停在这里。

## 示例：三格见方的四柱亭

用已核实的位置替换示例坐标。主体按 1/8 采样，屋檐按 1/16 采样，输出为 1/16。执行后先看草稿，正常应有 22 个非空格。

```lua
local f = littletiles.formula
local X,Y,Z = 0,80,0
local rules = "polished_andesite@8=y<-1.25;" ..
  "red_concrete@8=y<0.875 && abs(abs(x)-1)<0.125 && abs(abs(z)-1)<0.125;" ..
  "dark_oak_planks=y>=0.875 && y<1;" ..
  "deepslate_tiles=y>=1 && max(abs(x),abs(z))<3*(1.5-y)"
local p = f.preview(X,Y,Z,3,3,3,16,rules)
print(p.id, p.folder, p.blocks, p.blocked)
print(p.details)
```

## 公式与组件

x、y、z 是相对整个包围盒中心的微格中心坐标，Y 向上。r 为三维半径。规则用分号分隔，格式为 方块ID@采样精度=条件。@精度 可省略，显式精度必须整除输出网格。首个非零条件决定材质，未命中留空。支持 pi、+ - * / % ^、比较、&& || !、abs sin cos sqrt floor ceil exp min max atan2。角度用弧度。

使用 box(宽,高,深)、sphere(半径)、cylinder(半径,高)、torus(大半径,管半径)、arch(半径,厚,深)、wedge(宽,高,深)。move(偏移X,偏移Y,偏移Z,形状)、turn(弧度,形状)、repeat(周期X,周期Y,周期Z,形状) 支持嵌套；尺寸与偏移用数字字面量。示例 `quartz_block=box(3,2,1) && !cylinder(0.6,3)`。规则数量按条件条数计算，同一材质可重复出现；长方体数量按各格同材质合并后的几何块计算。理论体积包含空气，实际还受内存和模型复杂度影响。

## 省量建模

按需查询 select:littletiles.design 和 select:littletiles.builder。先用 builder.pavilion、column、window、roof、dome、wave 或 array 生成规则再 stage。原生坡面用 design.slope(X,Y,Z,16,'stone','east')，方向指高边。design.corners 用西北、东北、东南、西南四个共面高度，design.profile 按 X 方向的高度列表分段生成。每个坡面独占一个空格，不做同格裁剪。wedge 为微格近似。

design.bind('cap',id) 持久化名称；array('cap',4,3,0,0) 复制组件；compose('base=floor,top=cap') 按保存坐标组装；tree(id) 查看固定编号；revise(id,'top','newcap') 用新组件替换指定节点，原稿保留。以上均在 design 下。先查看 design.focus(id,0,0,0,0,0,0,'front').details 的缩略图路径，有疑问再指定世界最小角和尺寸查看局部。只打印必要字段，完整轮廓和材质用 workspace.inspect 获取。所有新设计重新检查后才能提交。

## 大型项目

需要分区时使用 `littletiles.project.stage(X,Y,Z,W,H,D,grid,rules)`，参数与 workspace.stage 一致。公式始终使用整个项目的中心，不用手动平移。可用 project.assemble('草稿编号一,草稿编号二') 按已有世界坐标组装包围盒互不相交的草稿。使用 project.list() 找回编号，project.inspect(id) 查看整体范围和图片文件夹。项目的四张 PNG 需在提交前核对。项目编号与草稿编号分开使用。

确认选址、尺寸、授权和预览后，单独执行 `print(littletiles.project.commit(id,'keep'))`。分批模式逐区处理，保持施工区加载，失败后核查再用 resume 续建。singleMaxBlocks 对整个项目生效。项目不支持整项撤销。用 workspace.control('status') 查进度。waiting for memory 表示正在等待共享预算，避免重复提交。分批模式写入前逐格复核权限，拒绝后先核实现场。旧草稿首次读取可能需要重建预览和蓝图。分区能缓解体积、采样、合并盒总数和内存超限；规则条数、材质种类和单格复杂度超限需简化公式或拆成独立草稿。

combine(左编号,右编号,操作) 按世界坐标组合。union 保留左侧重叠材质，append 拒绝重叠，overwrite 优先右侧，subtract 挖空，intersect 保留交集，replace 只替换交集材质。transform(编号,X,Y,Z,操作) 指定新最小角，操作可用 move、right、left、mirror_x、mirror_z。它们只产生新草稿。blueprint(文件名,X,Y,Z) 读取工作区 imports 目录中的普通 LittleGroup .snbt。

## 提交与验收

用 `print(littletiles.workspace.commit('已检查的编号','keep'))`。keep 需要指令权限且只写空气；resume 只跳过完全相同的格子并补建空格。append 用原生 LittleTiles 动作追加，碰撞时拒绝。fill 裁掉与已有微块重叠的部分。原生模式可能消耗材料，避开特殊结构、带状态或变形块。blocked=-1 表示未检查，不能当作安全。旧接口 f.build 仅接受已预览的相同参数。

写入方式由服务器配置，默认分批。用 workspace.control('status') 查进度，另有 pause、resume、cancel。中途失败或取消可能已有部分写入，先核查现场。核对 placed 和预期，抽查 data get block X Y Z content.tiles。获得撤销授权后可用 workspace.undo(id) 撤销本会话最近一次仍未被修改的放置。
