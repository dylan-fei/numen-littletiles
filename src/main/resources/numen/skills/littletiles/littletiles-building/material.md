# 按需查询材质

在 Lua 中用 `local p=littletiles.material`。只打印所需结果的 details。

- search('wood',1) 每页五项。可按方块名、命名空间、stone、metal、glass、light、smooth、rough、opaque、transparent 组合筛选。
- match('#48bda2','stone',1) 估算底图与染色相乘后的外观。清空筛选传空字符串。detail('stone') 读属性，sample('stone#abc123') 才输出六面图。
- 材质库构建中请稍后重试。客户端读取当前资源包的默认方块状态和静态帧，透明以抖动近似。独服无客户端纹理时显示 fallback，不能声称看到真实贴图。

用 `littletiles.model.import_mesh('arch.glb',12)` 从 imports 导入，最长边统一缩放为 12 格。自包含 GLB/glTF 或同目录 OBJ/MTL 的材质按底色匹配。忽略外部模型贴图，不加载外部 URI。用 model.read(id,'importNotes',1) 查警告，读 materials 查映射。用 model.revise(id,'{"materials":{"m0":"quartz_block#ddbb99","m1":{"color":"#937435","filter":"wood"}}}') 指定或重新匹配。审阅原图后按 model.md 转换，再核对 missingMaterials 与对照图。
