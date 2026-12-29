---
name: littletiles-building
description: LittleTiles 原始三维、材质、草稿与施工。
---

# LittleTiles 建造指南

同伙伴、世界、维度下用 Numen Lua。ApiSearch 精确查 `select:littletiles.workspace.stage`。原始三维与材质见 Skill `littletiles-building`。用 `littletiles.formula.limits()` 查完整限制。先看草稿预览并检查现场，获准后单独提交 `littletiles.workspace.commit(id,'keep')`。更新或撤销也须授权。

## 按任务选一页

Skill 参数示例 `{"skill":"littletiles-building","file":"paths.md"}`。知道函数名就直接查签名，无需读其他页。以下 Lua 函数都以 `littletiles.` 开头。

- `model.md` 原始三维、组件、原模导出与转换对照。用 model.create。
- `material.md` 材质匹配、贴图与多材质导入。用 material.match。
- `formula.md` 公式、坐标、网格与多材质。用 formula.preview 试算。
- `templates.md` 建筑模板与阵列。用 builder.pavilion 起稿。
- `paths.md` 原生曲线、曲线墙与悬链线。用 design.curve 指定控制点。
- `parts.md` 斜面、变形和组件树。用 design.compose 组合。
- `projects.md` 大模型与分区。优先 workspace.stage。
- `mesh.md` 单材质网格、微格 OBJ 与蓝图。
- `preview.md` 草稿相机、投影与检查。用 scene.camera。
- `camera.md` 实景拍摄。用独立 MCP 工具 LittleTilesCamera。
- `edit.md` 局部修改、布尔运算与差异。用 scene.patch 修订。
- `build.md` 世界写入、续建与撤销。先核对 scene.history。

独立 Lua 程序需重新定义变量。每次只启动一个长任务，只打印需要的字段。
