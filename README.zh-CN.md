# Numen × LittleTiles

[English](README.md) · 简体中文 · [MIT 许可证](LICENSE) · [第三方授权声明](THIRD_PARTY_NOTICES.md)

支持 Forge 和 NeoForge。Agent 通过 Numen MCP 使用数学公式生成微方块建筑，在持久化工作区检查四视图、组合草稿，再按版本编号提交到世界。无需额外的 MCP 服务。

modrinth：https://modrinth.com/mod/numen-littletiles

curseforge:https://www.curseforge.com/minecraft/mc-mods/numen-littletiles-unofficial

演示视频：https://www.bilibili.com/video/BV1im2rz5EfR?vd_source=b48f41b3851c2ce6f399fcb1592052ec

> 注意：这个项目完全是由ai开发的

本项目由社区独立开发，原创部分采用 [MIT 许可证](LICENSE)。你可以使用、修改和再分发桥接代码，复制全部或实质性部分时须保留版权及许可声明。游戏、依赖和外部素材仍适用各自的[第三方授权条款](THIRD_PARTY_NOTICES.md)。

**本项目并非 Minecraft 官方产品，未经 Mojang 或 Microsoft 批准，与两家公司均无关联。**

## 兼容版本与安装

按游戏版本和加载器选择同一行的依赖。将对应的桥接 JAR 和三个依赖放入 `mods`，完整重启游戏。每个实例只装一个桥接版本。多人环境的服务端和客户端都要安装兼容版本。

| 构建目标 | 加载器基线 | Java | LittleTiles | 测试用 CreativeCore | 测试用 Numen |
|---|---|---|---|---|---|
| `forge-1.20.1` | Forge 47.4.10 | 17 | [1.6.0-pre161](https://modrinth.com/mod/littletiles/version/sBbUjEhq) | [2.12.30](https://modrinth.com/mod/creativecore/version/QH9hVcPi) | 0.1.8-beta |
| `neoforge-1.21.1` | NeoForge 21.1.267 | 21 | 1.6.0-pre245 | 2.13.58 | 0.1.5、0.1.6-beta |

Numen 和内嵌的 numen_minecraft 最低版本均为 0.1.5，建议使用表中已验证的组合。自由相机需要 0.1.6 起提供的图片接口。第三方依赖请按上游许可获取。不同游戏版本请分开存放存档和工作区。

## 拍摄已放置的建筑

`LittleTilesCamera` 是伙伴主人客户端上的独立 Numen MCP 工具。图片返回需要**支持图片的 Numen 0.1.6 或更高版本**。0.1.5 仍可使用其他桥接功能，截图调用会明确报告缺少图片接口。[相机技能](src/main/resources/numen/skills/littletiles/littletiles-building/camera.md)按需读取。

```json
{"companion":"astra","x":12.5,"y":86.75,"z":19.25,"targetX":3,"targetY":82,"targetZ":4,"roll":0,"fov":56,"width":960,"height":540,"chunks":4}
```

相机位置使用浮点世界坐标。可给出全部三个目标坐标自动对准，或指定 yaw 与 pitch。角度单位为度，yaw 0 朝南、90 朝西，pitch 向下为正，范围 −90 到 90。roll 可倾斜画面。朝向参数默认 0。竖直 FOV 默认 70，范围 20–120。宽度 160–1920，高度 90–1920，默认 960×540，总像素不超过 2,073,600。

服务端核验在线伙伴、主人及维度，要求单人房主或至少二级管理员权限。服务端配置 cameraChunks 默认 6，cameraMaxChunks 默认 16，范围均为 1–32，单位是水平区块半径，每区块 16 格。单次 chunks 覆盖默认值。返回 requested、allowed 和实际 chunks，分别表示请求、服务端允许和实际半径。实际取服务端允许值、客户端视距和完整加载的区块圈数中最小的值。机位或周围第一圈未加载、换世界或重载资源时会拒绝或停止截图，不会强制加载远处区块。

MCP 结果包含 JPEG 图片内容。客户端直接使用已加载方块模型、流体、LittleTiles 原生渲染面、当前纹理和光照贴图，独立执行游戏地形渲染，使用专用投影、视锥、区块缓冲、颜色和深度目标。不会移动或旋转玩家、伙伴或主相机，不修改全局视距。任务分帧执行，拍摄超时为 60 秒。场景在此期间发生变化会影响结果。背景使用天空颜色和距离雾。静态地形通道不包含实体、特殊方块实体渲染器、动态结构、天气、界面和光影包后处理。看草稿请使用 scene.camera，看原始模型请使用 model.render。

## 先做三维模型，再转 LittleTiles

[Lua 示例](examples/model.lua) · [可编辑帆亭工程](examples/sail.json) · [三维建模技能](src/main/resources/numen/skills/littletiles/littletiles-building/model.md)

`littletiles.model` 使用模组内置的 Java 几何引擎和 CPU 透视渲染器。无需 Blender、Python 或外部进程。用 ApiSearch 精确查询 `select:littletiles.model.create` 等单个函数。建模、渲染和转换任务都不写入世界。

1. 运行 Lua 示例，或将帆亭 JSON 放进当前工作区 imports 目录后调用 `littletiles.model.open("sail.json")`。返回 m- 开头的版本号和目录，内含原始 scene.json 与双视角 views.png。预览有灯光和投影，使用原始三角面。
2. 用 model.list 找回最近的版本，model.open 也接受版本号。通过 model.read(id,"nodes.crown.children.sail.points",1) 按路径读取控制点，每页最多 1200 个字符。从第 1 页开始，单独读取 materials 查映射、importNotes 查导入说明。
3. model.revise 通过 JSON 合并补丁保存新版本。数组整组替换，null 删除字段。也可将 scene.json 复制到 imports，用简单文件名保存修改后重新打开。原版本有内容校验，不能手改覆盖。
4. 确认造型后，单独调用 model.convert 生成普通小方块草稿与四视图。检查 missingMaterials，并通过 model.compare 在相同视角下对照左侧原模和右侧微格。核对现场且获准后，才用**转换后的草稿编号**单独调用 workspace.commit。

```lua
local m = littletiles.model
local b = m.revise("SOURCE_ID", [=[{"materials":{"jade":"dark_prismarine#167b87"}}]=])
print(b.id,b.folder)
print(m.render(b.id,24,18,800).details)
print(m.export(b.id).folder)
```

```lua
-- 审阅原始模型后，另开 Lua 程序。
local m = littletiles.model
local d = m.convert("REVISED_ID",0,80,0,0)
print(d.id,d.folder,d.details)
print(m.compare("REVISED_ID",d.id,24,18,640).details)
```

相机方位角从 +Z 起算，仰角 0–90 度，单视图宽度 320–1200。原始导出包含 original.glb、original.obj、original.mtl，已应用组件变换，颜色按近似值表达。参数、层级和曲面控制点完整保存在 scene.json。原有 scene.export_obj 和 blueprint.snbt 仍然用于转换后的微格。

### 工程格式

schema 1 使用 Y 向上，1 单位等于 1 方块。nodes 以唯一英文名称组织对象。分组使用相同结构的 children。依次应用 scale、rotate（XYZ 角度）和 move 三元组。array 指定 count 和父坐标系中的 step 三元组。材质可继承，也可指定方块、带染色的方块或 materials 表里的名称。重叠处先出现的部件优先，编辑时请保留节点顺序。

| 类型 | 参数 | 转换方式 |
|---|---|---|
| box | size 三元组 | 实心 |
| sphere | radius，可用 scale 拉伸为椭球 | 实心 |
| cylinder | radius、height、可选顶面半径 top，0 为圆锥 | 实心 |
| torus | 主半径 radius 与管半径 minor，沿 Y 轴 | 实心 |
| tube | radius 和 3n+1 个三次贝塞尔控制点 | 表面 |
| patch | 按行排列的 16 个双三次贝塞尔控制点 | 表面 |
| mesh | 导入的三角形位置保存在 data 中 | 表面 |

每个点是 XYZ 三元组。基本实体以自身中心定位。steps 控制原模细分，范围 4–128，默认 32。转换锚点对应局部原点，允许负偏移。grid=0 根据包围体积和采样预算选取可用的最高网格。对齐的长方体可按无损的较粗网格采样，实体内部和边界使用自适应细分。转换结果须容纳于单稿。展开后的部件数受 maxRules 限制，仍需满足内存和几何盒预算。必要时降低 steps 或 grid。工程 JSON 上限取 maxImportMiB、maxModelMiB、有效计划内存的 1/32 三者中的最小值。

### 智能材质与多材质模型

[材质技能](src/main/resources/numen/skills/littletiles/littletiles-building/material.md) 按需读取。系统分批枚举当前游戏注册表，按 LittleTiles 对默认状态的支持情况过滤。搜索与匹配结果每页五项，通过 details 获取。可用名称、命名空间或 stone、wood、metal、glass、light、smooth、rough、opaque、transparent 组合筛选。分类和颜色是估算值。

```lua
local p = littletiles.material
print(p.search("stone",1).details)
print(p.match("#38af9f","smooth",1).details)
print(p.detail("smooth_quartz").details)
print(p.sample("smooth_quartz#38af9f").details)
```

用 `model.import_mesh("arch.glb",12)` 导入带同目录 MTL 的 OBJ 或自包含 GLB/glTF。全部对象按最长边一次缩放，最小角对齐零点。按 MTL Kd 或 glTF baseColorFactor 匹配各材质分区。检查 materials 和 importNotes 后再转换。缺失材质按灰色处理，拒绝外部 glTF 资源和越界 MTL。模型贴图、顶点色和透明度不参与转换，导入会提示。可用补丁 `{"materials":{"m0":"iron_block","m1":{"color":"#ad814c","filter":"wood"}}}` 手动指定或重新匹配。匹配会估算底图与染色逐通道相乘后的颜色，并保存具体方块与 RGB。换包后需要重新匹配时，再传自动匹配条件。

单人客户端在加载和换包后分帧采集当前烘焙图集，每面最多 32 × 32 像素。生物群系乘色使用开始采集时的玩家位置，动画取静态帧，透明度用抖动近似。预览用方块坐标投影。特殊模型、光影和不同渲染管线的染色表现可能与游戏不同。采集中、独立服没有客户端资源、缺失面的情况会用近似色回退，图上标注来源。换包后重开工程或重新渲染即可刷新。模组不分发任何资源包贴图。

## 快速开始

全程使用同一伙伴、世界和维度。先在 Numen ApiSearch 精确查询 `select:littletiles.workspace.stage`。每个伙伴在主人本次登录后首次调用桥接接口时收到简短提示和关键限制，后续事件只推送设置差异。主动调用 `formula.limits()` 时，事件不重复发送已返回的配置。仅重连 MCP 不会重置推送状态。

| 需要的信息 | 查询方式 |
|---|---|
| 单个函数的参数 | ApiSearch `select:littletiles.design.curve` |
| 按任务找示例 | Skill `{"skill":"littletiles-building"}` 查看[主题索引](src/main/resources/numen/skills/littletiles/littletiles-building/SKILL.md) |
| 直接读一个主题 | Skill `{"skill":"littletiles-building","file":"paths.md"}` 查看[曲线工具](src/main/resources/numen/skills/littletiles/littletiles-building/paths.md) |
| 一整组函数签名 | ApiSearch `select:littletiles.design` |
| 所有组名与函数名 | ApiSearch `select:littletiles` |

通过 MCP 调用时照常传入伙伴参数。组和插件目录由 Numen 自动生成。伙伴未挂载技能时，仍可按函数名查参数。只查网格用 `print(littletiles.formula.grids())`，查完整配置和各精度实际容量用 `print(littletiles.formula.limits())`。

下面的例子只生成草稿。选择目标最小角和受支持的精度。

```lua
local w = littletiles.workspace
local d = w.stage(0,80,0,3,3,3,16,"gold_block@8=sphere(.6);glass=shell(.15,sphere(1.3))")
print(d.id, d.folder, d.details)
```

查看返回目录里的 front.png、back.png、top.png 和 elevation.png。图上会标注当前纹理来源。使用 `w.inspect(id)` 获取文字轮廓和材料分布，或用 `w.project(id)` 向附近主人短暂显示粒子采样点。检查现场和设计，通过后再单独执行以下程序。将占位符换成完整的草稿编号。

```lua
local w = littletiles.workspace
local id = "REVIEWED_DRAFT_ID"
print(w.commit(id, "keep"))
```

草稿保存在游戏目录的 `numen-littletiles-workspaces/`，按拥有者、伙伴、世界目录和维度隔离。目录名称使用摘要。模型编号取模型 SHA-256 的前 128 位，提交时重新验证。草稿长期保留，移动世界目录会改变工作区定位。模型文件和图片不要手工覆盖，外部蓝图放在工作区的 imports 子目录内。

## 场景工作台

需要自定义视角时用 ApiSearch 查询 `select:littletiles.scene.camera`。从[天文台示例](examples/observatory.lua)开始，128×128×128 指世界整格数，微格精度另选。一次创建统一坐标系的完整草稿，检查后再提交。

| littletiles.scene 接口 | 用途 |
|---|---|
| `camera(id,azimuth,elevation,width)` | 自选正交视角，方位角从 +Z 算起，仰角 0–90 度，宽度 320–1920。宽度不超过 960 时双倍采样。图片路径在 details 中。 |
| `project(id)` | 给附近主人显示约 20 秒的临时贴图投影。最多 48 格范围内 2048 个几何体。客户端和服务端需安装一致版本。 |
| `audit(id)` | 按六面连通估算孤岛、地基接触和密度。不能保证实际承重。 |
| `find(id,query,limit)` | 搜索组件路径或编号前缀，最多返回 100 项 |
| `revise(id,path,replacement)` | 使用点分路径替换嵌套组件，保留其他分支 |
| `patch(id,x,y,z,w,h,d,rules)` | 局部重采样，选区用世界坐标，公式仍以整体为中心，未命中会清空选区对应位置。生成新草稿。 |
| `diff(before,after)` | 只读对比两份草稿或两个流式模型 |
| `update(before,after)` | 仅写入变化的位置，可能移除方块。现场几何、材质和颜色须在无损换算网格后匹配。替换几何必须能在现场网格精确表示。 |
| `history()`、`undo(id)`、`redo(id)` | 查询施工进度及历史。撤销和重做使用对应记录的目标编号。 |
| `import_mesh(file,x,y,z,span,grid,material)` | 从 imports/ 读取静态 OBJ、STL、自包含 glTF 或 GLB。span 指最长边整格数。按单一材质生成表面微格。 |
| `export_obj(id)` | 导出局部坐标 model.obj 与近似调色板 model.mtl，details 返回路径 |

workspace.stage 超出单稿预算后自动按块处理，返回一个带 p- 的编号。用该编号检查、聚焦、投影、渲染、局部替换、对比、更新、导出 OBJ 或提交。workspace.list 可以找回编号。组件树、质量检查和普通草稿布尔运算需要无前缀草稿。普通补丁只重绘受影响区域及遮挡物，分区补丁复用未修改几何并重新生成整体预览。差异查询按坐标顺序读取分区，只统计实际变化。更新和撤销的内存预算用于实际变化的格子和读取缓冲。

### 网格模型交换

[导入示例](examples/mesh.lua) · [曲线示例](examples/curves.lua)

构建和运行模组无需安装 Blender 或 Python。如需外部编辑，请将 `model.obj` 和 `model.mtl` 放在同一目录，用 Blender 或其他建模软件打开 OBJ。将编辑后的 OBJ 导出到工作区 `imports/` 目录，再调用 `scene.import_mesh`。OBJ、glTF 使用 Y 向上，STL 使用 Z 向上。导入时会归一化 glTF 旋转，并按缩放后跨度的单精度浮点间距对近整数坐标进行吸附，容差最多为 0.001 微格。暂不导入外部缓冲、动画、绑定或贴图。

### 曲线与材质

stone#bc7545@8 指不透明 RGB 染色，按精度 8 采样。bezier、bspline、sweep 首参均为管半径，后面依次给控制点 XYZ。loft 按升序的高度和两个半径放样，hyperboloid 指定腰半径、端半径和高度。radial、path、gradient、surface、scatter 分别生成径向阵列、折线路径阵列、渐变缩放、球面分布和固定种子散布，数量 1–128。最后一个参数使用距离实体。

## 曲线、曲线墙与悬链线

[三个 Lua 示例](examples/native-curves.lua) 均通过 `littletiles.design` 创建草稿。几何计算在后台运行，自动保存四视图。先用 `workspace.inspect(id)` 核对实际边界和预览，再单独提交。

```lua
local d = littletiles.design
local draft = d.catenary(0,80,0,16,'iron_block',{0,48,0,128,48,0},32,'between',2)
print(draft.id, draft.folder)
```

前三个整数是**世界整格锚点**，points 是相对锚点的**微格整数偏移**，按 XYZ 三元组平铺，允许负值。精度 16 时，偏移 128 表示 8 格。上例两端位于锚点上方 3 格，水平跨度 8 格，下垂 2 格。厚度为 1 到 grid 个微格。插值、下垂和加厚都可能让草稿超出控制点范围。

| design 下的函数 | 用法 |
|---|---|
| `curve(x,y,z,grid,material,points,interpolation,thickness)` | 至少两个控制点。linear 线性、cubic 三次、hermite 埃尔米特插值。 |
| `curve_wall(x,y,z,grid,material,points,axis,interpolation,thickness)` | 沿 x、y 或 z 轴挤出，其余两轴确定路径。选 y 时曲线在 XZ 平面，最小和最大 Y 偏移均计入墙高。加厚也会扩大轴向范围。 |
| `catenary(x,y,z,grid,material,points,drop,mode,thickness)` | 正好两个端点。drop 是从较低端点向下的微格数，范围 0–128。between 和 beyond 对应原生求解模式。 |

相邻控制点在绘制平面上不能重合。生成结果按静态微方块保存。原生悬链线求解失败时可能回退为直线，垂直两端点会生成包含首尾的竖线。原生路径使用单稿限制，超限时分段或降低精度。原有贝塞尔、B 样条等数学公式仍可使用。

Forge 1.20.1 使用 CreativeCore 插值。LittleTiles pre161 没有新版的原生悬链线工具，桥接层提供按弧长采样的求解器。等高端点使用 `beyond` 时生成直线。跨版本重新生成请复查边缘微格。Forge 相机按微方块面方向和邻格光照着色。

NeoForge 1.21.1 使用 LittleTiles 原生工具。独立服务端缺少客户端选区方法，兼容路径会先用原生曲线工具计算二维路径，再按同一选区范围挤出。离线测试已和原生曲线墙做逐微格对照。测试专用引导类只提供日志字段，不进入发布 JAR。

## 原生斜面与组件库

以下接口位于 `littletiles.design`。它们只处理工作区，检查新草稿后再用完整编号执行 workspace.commit。每段程序只启动一项长任务。

```lua
local d = littletiles.design
local ramp = d.slope(0,80,0,16,"stone","east")
print(ramp.id, ramp.folder)
```

| 接口 | 效果 |
|---|---|
| `slope(x,y,z,grid,material,direction)` | 一个原生变形盒，east、west、north、south 指高边 |
| `corners(x,y,z,grid,material,nw,ne,se,sw)` | 从西北角顺时针指定四个顶点的高度，单位微格，范围 0 到 grid。西北＋东南须等于东北＋西南 |
| `profile(x,y,z,16,material,{0,8,16,8,0},3)` | 沿 X 正向连续四段原生平面，沿 Z 正向延伸三格 |
| `bind("cap",id)`、`catalog()` | 保存或更新组件名，列出最多 100 个名称及编号。名称以小写英文字母开头，可含数字、下划线和连字符 |
| `array("cap",4,3,0,0)` | 沿 X 每隔三格重复，共四份，含原件 |
| `compose("base=foundation,top=cap")` | 按保存坐标组合互不重叠的组件。等号右侧可填编号或名称 |
| `tree(id)`、`revise(id,"top","newcap")` | 查看子节点，或按替换件的保存坐标替换一个直接子节点，生成新草稿 |
| `focus(id,x,y,z,w,h,d,"front")` | 用世界坐标框选局部，尺寸全零表示整图。details 返回图片相对路径 |

组合草稿可以嵌套。修改复用已保存的子模型，重新合并并渲染父稿，不重算原公式。组件改名或重新绑定不影响旧稿。一般回执省略轮廓及材质表，需要时用 workspace.inspect 查看。局部预览根据跨度与盒数自动选择 480、720 或 960 像素宽。

用 design.deform(x,y,z,grid,material,xyz) 定义八顶点。24 个整数先下后上，每层按西北、东北、东南、西南排列。顶点需位于本格网格内并保持角顺序。互不相交的原生变形件可在同一格追加。重叠布尔裁剪可能使用微格近似，不能保证任意形状精确裁切。

[Lua 模板示例](examples/builder.lua) 包含柱、窗、屋顶、亭、穹顶、波面和阵列。littletiles.builder 的 slope 创建草稿，其他函数返回规则字符串。

## 大型项目

`littletiles.project.stage` 接受与草稿相同的八个参数。系统按最长轴自动切分，保留统一模型中心，按分区保存几何并渲染整个项目。以下示例只创建项目。

```lua
local p = littletiles.project
local d = p.stage(0,80,0,100,8,100,8,"stone=y < -3")
print(d.id,d.folder,d.details)
```

- `project.assemble('编号一,编号二')` 按世界坐标组装包围盒互不相交的草稿，支持混合精度。
- `project.list()` 和 `project.inspect(id)` 可找回编号并查看尺寸、统计与四视图位置。
- 核对预览和建造授权后，再单独执行 `littletiles.project.commit(id,'keep')`。支持 keep、resume、append、fill。分批提交按分区读取并预检现场，单次提交的 singleMaxBlocks 对整个项目生效。保持施工区加载，已写入的分区不会自动回滚。完成的 keep 项目可用 scene.undo 整体撤销，keep 中断后可用 resume 补空格。使用 workspace.control 查看进度、暂停、继续或取消。
- 草稿和项目编号分别使用。项目清单位于 projects，分区位于 parts。默认不限制分区数，仍需足够的磁盘、内存与计算时间。

## 接口

| Lua 函数 | 行为 |
|---|---|
| `formula.grids()` | 返回 LittleTiles 启用且桥接支持的网格 |
| `workspace.stage(x,y,z,w,h,d,grid,rules)` | 不检查现场，只保存、渲染草稿 |
| `formula.preview(...)` | 同样的八个参数，生成草稿并统计不可用格 |
| `formula.build(...)` | 兼容接口，要求已预览完全相同的参数，按 keep 提交 |
| `workspace.list()`、`inspect(id)` | 列出最近 30 个草稿，或读取指定草稿 |
| `workspace.combine(a,b,op)` | 世界坐标下组合两个草稿，输出新的草稿 |
| `workspace.transform(id,x,y,z,op)` | 复制到新最小角，支持 move、right、left、mirror_x、mirror_z |
| `workspace.blueprint(file,x,y,z)` | 导入 imports 中普通未染色的 LittleGroup SNBT 并渲染 |
| `workspace.project(id)` | 显示临时粒子，不写方块 |
| `workspace.commit(id,mode)` | 明确选择草稿和放置模式后提交 |
| `workspace.control(op)` | status、pause、resume、cancel，作用于当前伙伴 |
| `workspace.undo(id)` | 尝试撤销当前会话最近一次仍未被改动的提交，重新检查权限 |

各函数位于 `littletiles` 下。长任务使用 Numen 的任务槽，避免同一伙伴同时启动两个长任务。提交会重新读取区块、边界和目标内容。blocked=-1 表示没有检查现场。返回的 placed 为实际修改的格数。检查关键位置的 content.tiles 和实际通行空间。成功完成的 keep 和 update 历史可跨重启使用，原生 append 和 fill 仅支持会话内撤销。进度记录不提供自动回滚，中断后需核查现场。

### 设计与组合

局部坐标 x、y、z 以整个包围盒中心为原点，单位为方块。Y 朝上，正轴沿世界坐标。微格中心采样。r 为三维半径。规则按顺序首个非零命中，未命中留空。材质使用默认方块 ID，省略命名空间时为 minecraft。可写 `stone@8=box(2,1,2);gold_block=sphere(1.2)` 在 16 格网格内混用 8 格采样，规则精度必须整除输出精度。

支持算术、比较、逻辑短路、pi、abs、sin、cos、sqrt、floor、ceil、exp、min、max、atan2。^ 表示幂。角度用弧度。几何函数接受数字字面量作为尺寸，形状可嵌套。

- sphere(r)、box(w,h,d)、cylinder(r,h)、cone(r,h)、ellipsoid(rx,ry,rz)、torus(R,r)、arch(r,厚度,深度)、wedge(w,h,d)、polygon(边数,内切半径,高度)、spiral(半径,螺距,管半径)。
- move(dx,dy,dz,形状)、turn(绕Y轴弧度,形状)、mirror(轴序号,形状)、repeat(x周期,y周期,z周期,形状)、extrude(高度,水平截面)、shell(厚度,形状)。shell 支持球、盒、圆柱和环体。
- union 保留重叠处左材质，append 禁止重叠，overwrite 优先右侧，subtract 从左侧扣除右侧，intersect 保留交集，replace 只替换相交区域的材质。以上只编辑草稿。
- 每份草稿导出 blueprint.snbt。支持本模组导出的静态变形和不透明染色，不支持任意外部角点编码、动态结构和自定义方块状态。导出文件不含世界原点，重新导入时用参数指定。

### 提交策略

在游戏的 `config/numen-littletiles.properties` 使用[配置样例](numen-littletiles.properties)。每次任务开始时重新读取。已有任务保留启动时的几何与写入参数，maxWorkers 为共享线程池设置。配置样例逐项列有中英注释、单位和可选范围。

| 设置 | 默认 | 意义 |
|---|---|---|
| writeMode | batched | batched 分批放置，single 在检查与授权完成后同一游戏刻写入 |
| blocksPerTick | 4 | 分批模式单任务每刻块数上限，随刻耗时降速 |
| microsPerTick | 1800 | 分批软时间预算，无法抢占单次原生调用 |
| singleMaxBlocks | 512 | 一次写入上限，超出则拒绝，可设 1 到 4096 |
| maxAxis / maxBlocks / maxSamples | 1024 / 65536 / 536870912 | 每个草稿或分区的单轴长度、含空气体积、采样点数 |
| maxGrid / maxWorkers | 64 / 12 | 输出精度上限和所有伙伴共享的计算线程上限 |
| maxRules / maxMaterials | 128 / 128 | 条件条数与去重后的材质数 |
| maxRuleChars / maxExpressionTokens | 16384 / 128 | 规则总字符数与每个条件的运算符、分隔符数量 |
| maxBoxes / maxBoxesPerBlock | 262144 / 1024 | 合并后的总盒数和单个方块的盒数 |
| maxExistingBoxes | 2048 | 检查已有容器时单格可读的盒数 |
| maxPlanMiB / maxModelMiB / maxImportMiB | 64 / 64 / 16 | 计划估算内存、单个持久化模型、蓝图导入大小 |
| maxProjectParts | 0 | 每个项目的非空分区数，0 表示不设固定上限 |

single 会提前准备全部指令并统一授权，可能造成较长的游戏刻，不提供事务原子性。两种模式都可能因中断、权限变化、材料不足或世界变化而留下部分结果。取消不会自动删除已完成部分。使用以下放置语义：

- keep 使用 Numen 指令权限，只向空气放置，沿用 setblock keep，不扣材料。resume 跳过与草稿完全相同的位置，仅补空格。
- append 和 fill 使用 Numen 放置授权及 LittleTiles 原生动作。append 有碰撞则拒绝；fill 裁剪已占部分。生存模式受材料限制。遇到复杂结构、变形块或非默认状态时停止。不要在玩家或生物所在处施工。

## 资源调度

| 配置 | 默认值 | 用途 |
|---|---:|---|
| globalMemoryMiB | 1024 | 活动任务共享估算额度，最多为 JVM 最大堆的一半 |
| agentMemoryMiB | 384 | 单伙伴估算额度，受共享额度限制 |
| maxConcurrentParts | 3 | 单个公式项目并行处理的分区上限 |
| commandWindow | 32 | 分批放置时提前准备的指令格数 |

每个任务按 32 MiB 开销加并发分区的计划预算预留额度。组合草稿需预留三份计划。资源不足时新任务排队，同步预览或检查可能返回忙碌提示以免阻塞被抢占的任务。额度不包括其他模组、历史记录等占用。刻耗时升高时降低分区并行度，渲染和清单始终按原顺序合并。

预览和蓝图使用 previews.sha256 校验。首次访问旧版草稿会重建派生文件。发现损坏后根据已验证的模型恢复对应文件，模型损坏则拒绝读取。建议升级前备份工作区。

## 性能与限制

后台线程池按 CPU 使用率、JVM 堆余量和服务器平均刻耗时调整并行度。公式、按格分区、几何合并、草稿编辑、文件读写及四视图渲染使用后台工作线程。公式引擎支持常量折叠，并对基础几何体、`move`/`turn`/`mirror` 变换、CSG 逻辑组合（`&&`/`||`/`!`）、坐标轴/半径比较与外包围盒执行三值空间剪枝与八叉细分（小叶节点回退为无递归扁平循环）。体素采样、合并与草稿编辑复用紧凑 `short[]` 缓冲区；`setblock` 指令由后台按窗口预生成；`blueprint.snbt` 以流式直写与直写像素数组的四视图 PNG 渲染并行执行，且命中同摘要缓存时直接跳过重渲染。`workspace.combine` 对无重叠格免解包直接复用/缩放；分批 `project.commit` 预检对后续分区采用流式哈希与计数校验。注册表、世界快照、授权、原生动作和回读由服务器线程处理，只缓存方块 ID，写入前重新检查材质合法性与权限、对 `keep` 权限预检使用轻量探针以减少主线程重复解析开销。

以 `formula.limits()` 返回值为准。可用精度取 LittleTiles 已启用网格和配置的交集。每格按输出精度的三次方计费（`maxSamples` 预算仍按输出精度计算）。默认精度 32 时单份可容纳 16384 格。实际还受盒数及内存限制。单格过复杂、规则过多时应简化设计。一个材质可写多条规则；一次命中多个相邻微格可能只需保存一个长方体。低精度 `@grid` 规则按自身采样网格去重计算，且当格内所有候选规则均低于输出精度时，合并也会在粗网格完成再缩放输出，可大幅减少实际采样开销。

## 从源码构建

默认使用 Gradle Wrapper，支持 Windows、Linux 和 macOS。用 JDK 21 启动 Gradle，构建 Forge 时还需安装 JDK 17 作为工具链。请在仓库根目录运行。第一次构建需要联网，ModDevGradle 会准备游戏与加载器，脚本会下载锁定版本的 Numen、LittleTiles 和 CreativeCore 并校验 SHA-256。无需本地游戏实例、PowerShell 或单独安装 Gradle。

| 构建目标 | Windows 命令提示符或 PowerShell | Linux / macOS |
|---|---|---|
| Forge 1.20.1 | `.\gradlew.bat :forge-1.20.1:build` | `./gradlew :forge-1.20.1:build` |
| NeoForge 1.21.1 | `.\gradlew.bat :neoforge-1.21.1:build` | `./gradlew :neoforge-1.21.1:build` |
| 两个版本 | `.\gradlew.bat build` | `./gradlew build` |

从 `build/libs/` 取用成品，Forge 已完成 SRG 运行时映射。每次构建都会执行断言测试，检查加载器描述、字节码版本、Lua 和 Skill 资源，拒绝混入依赖文件。构建不会写入游戏实例。详见[多版本开发与压测](versions/README.md)和[六任务 CI 矩阵](.github/workflows/build.yml)。

测试覆盖 Numen API 注册与技能、串并行结果一致性、几何合并、精度转换、提交预算、蓝图往返、预览图及篡改拒绝。完整游戏的指令权限、材料消耗、粒子、撤销和世界写入需要集成测试。公开发布时只打包源码或生成的桥接 JAR。不要上传整个运行目录或 build 目录。

上游参考 [Numen](https://github.com/Dwinovo/minecraft-numen) 和 [LittleTiles](https://github.com/CreativeMD/LittleTiles/tree/1.21)。
