# 修订与比较

`littletiles.scene.patch` 只替换世界整格框内的内容，规则坐标仍以整体为中心。未命中的位置会在新稿中清空。scene.diff 比较两个普通草稿或两个流式模型的增删改数量。

普通草稿可用 workspace.transform 重新定位，操作可选 move、right、left、mirror_x、mirror_z。workspace.combine 在同一世界坐标下组合两个草稿。

- union 保留左侧重叠材质，overwrite 优先右侧，append 拒绝相交。
- subtract 从左侧扣除右侧，intersect 取交集，replace 仅替换相交处材质。

重新查看预览。写入差异的 scene.update 可能删除方块，需单独授权并核对旧稿和现场。
