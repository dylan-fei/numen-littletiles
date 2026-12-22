# 施工与验收

先检查预览和编号，使用 minecraft.scan.block 复核地面、净空与出入口，避开玩家和生物。blocked=-1 表示未检查。获准后在独立 Lua 程序中执行 `littletiles.workspace.commit(id,'keep')`。裸项目 ID 使用 project.commit。formula.build 只适用于已预览的完全相同参数，优先按 ID 提交。

- keep 需要指令权限，只写空气。resume 跳过相同格。append 拒绝重叠，fill 只填空余微格。后两者使用原生放置，可能消耗材料。
- 核对 placed，抽查 content.tiles。workspace.control 支持 status、pause、resume、cancel。失败或取消可能留下部分结果。
- scene.update 会修改或移除方块，须授权。scene.history 查询进度和历史。已获准撤销或重做时，scene.undo 和 scene.redo 使用相应 keep 或 update 的目标 ID。最近一次原生草稿放置可尝试会话内 workspace.undo。
