# Numen × LittleTiles

NeoForge 1.21.1 模组。向 Numen 注册 littletiles.formula，MCP Agent 可从 ApiSearch 查询，再用 Lua 调用。无需另开 MCP 服务。仅适配本实例的 Numen 0.1.5（含 numen_minecraft）、LittleTiles 1.6.0-pre245、CreativeCore 2.13.58 和 NeoForge 21.1.267。

## 安装和验证

使用 JDK 21 或更高版本，在本目录运行 PowerShell。脚本从上级实例目录与启动器的 libraries 加载依赖，编译目标为 Java 21。保持当前目录结构，也可以用 -Instance 指定相同布局的实例路径。

```powershell
./build.ps1
./build.ps1 -Install
```

第一条编译、运行断言测试并生成 build/numen-littletiles-0.1.0.jar。第二条重新构建并复制到实例 mods。同名文件会更新。安装后完整重启 Minecraft，进入世界并让 MCP 连接伙伴。多人游戏需服务端安装相同依赖和桥接模组。不要在加载期间更换 JAR。

1. 在 Numen ApiSearch 中查询 `select:littletiles,littletiles.formula`，确认有 grids、preview、build。
2. 用 Numen Lua 运行 `print(littletiles.formula.grids())`，以实际返回列表为准。
3. 找一处无人且已加载的空地，改好下方坐标。先运行 preview。它返回统计数据，不创建投影。
4. 确认 blocked 为 0、blocks 大于 0 后执行 build。最后检查 placed 和方块实体的 content.tiles。示例文件在 [examples](examples)。

```lua
local f = littletiles.formula
local rules = "gold_block=r<0.2;glass=r<0.48"
print(f.preview(0,80,0,1,1,1,16,rules))
-- print(f.build(0,80,0,1,1,1,16,rules))
-- print(minecraft.command.run("data get block 0 80 0 content.tiles"))
```

预期结果为 1 个方块、1904 个填充采样点和 143 个长方体。build 使用 Numen 的 CommandApi.run 逐格执行 setblock keep，须有对应指令权限，可能弹出授权请求。它不会扣除生存材料。空地检查不判断玩家和生物占位。不会向已有 LittleTiles 容器追加内容。操作期间不要切换维度。中途取消、权限拒绝或目标变化可能留下已完成部分，无自动回滚。

## Agent 建造技能

模组将 [littletiles-building](src/main/resources/numen/skills/littletiles/littletiles-building/SKILL.md) 随 JAR 注册到 Numen 技能库。用 ApiSearch 查询 `select:littletiles` 可以在动工前阅读完整指南。已挂载该技能的伙伴也可用 Skill 工具按名称读取。

每段 Lua 程序第一次进入 grids、preview 或 build 时，模组通过 Numen 的非紧急事件 littletiles_building_skill 把正文发给调用者，无需手动挂载。相同伙伴在同一程序内只发一次，按伙伴和程序编号保留最近 256 条去重记录。事件随执行回执或后续 get_events 到达，不会在 Lua 程序执行途中暂停让 Agent 阅读。建议先单独调用 grids，阅读后再准备预览。调用参数在进入函数前就被 SDK 拒绝时不会发送。

## 公式

preview 和 build 都接受八个位置参数 `(x, y, z, width, height, depth, grid, rules)`。前三个是包围盒最小角的世界整格坐标，后三个尺寸沿 X、Y、Z 正方向，以完整方块为单位。grid 为每格每轴的分割数。一次调用采用一种精度，不同区域可以分别调用。

公式内 x、y、z 表示相对整个包围盒中心的局部坐标，单位为方块，Y 向上。采样在微格中心，例如 x = (微格序号 + 0.5) / grid − width / 2。r 表示到中心的三维距离。角度用弧度。

- 规则格式为 `方块ID=条件;方块ID=条件`，最多 8 条。按顺序取首个非零结果，未命中留空。省略命名空间时使用 minecraft。支持注册过且通过 LittleAction.isBlockValid 的默认方块状态，不接受附加 NBT 或方块属性。
- 支持数字、pi、括号、+ - * / % ^、< <= > >= == !=、&& || !，以及 sin、cos、sqrt、abs、floor、ceil、exp、min、max、atan2。^ 为右结合幂。逻辑短路，可用 `x>=0 && sqrt(x)<0.5` 防止无效运算。非有限结果会拒绝整个计划。
- 单次包围盒至多 64 方块、262144 采样点，精度受 LittleTiles 当前配置及桥接上限 64 共同限制。每格最多 1024 个合并长方体和 30000 个命令字符，总计最多 8192 个长方体。规则文本上限 1024 字符，表达式最多 128 个操作符和标点。超限请降低精度或按整格分区并调整局部坐标。
- 返回 blocks（非空格）、voxels（填充微格）、boxes（合并长方体）、blocked（被占用、未加载或越界的非空格）、placed（成功放置格数）。

## 测试与版本

离线测试覆盖公式优先级、短路和错误输入、跨格采样、多种精度、100 组随机几何合并回读、Minecraft TagParser、LittleTiles LittleBox.createExtended、Numen 注册及 ApiSearch。测试未启动完整游戏，不验证实时渲染或服务端权限交互。

参考 [Numen 源码](https://github.com/Dwinovo/minecraft-numen/tree/ef3c3b7) 与 [LittleTiles 源码](https://github.com/CreativeMD/LittleTiles/tree/096c19723ea9b1cd5b3495effd7537f561cf0e74)。本地参考仓库在 build/upstream，不参与编译和发布。升级时应先验证 SDK 签名和 LittleCollection.loadExtended 的颜色及面缓存格式。
