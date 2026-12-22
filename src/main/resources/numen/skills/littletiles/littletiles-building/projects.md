# 大模型和分区

优先用 `littletiles.workspace.stage` 给整栋建筑一份坐标与公式。超出单稿预算时自动分区并统一预览。单格过密或规则太多仍要简化。用 formula.limits 查看当前分区容量和内存预算。

- workspace.stage 返回普通草稿 ID 或带 p- 的流式 ID。用 workspace.list 找回编号，原样传给 workspace.inspect、scene.camera、design.focus、scene.patch、scene.export_obj 和 workspace.commit。
- project.stage 强制分区，project.assemble 用逗号分隔的互不重叠草稿 ID 组装项目。两者返回裸项目 ID，配合 project.list、project.inspect、project.commit 使用。
- blocked=-1 表示没有检查现场。审阅预览并获得授权后才提交。施工细节见 build.md。
