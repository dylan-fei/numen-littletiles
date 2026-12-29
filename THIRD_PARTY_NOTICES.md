# Third-party notices / 第三方授权声明

Numen × LittleTiles is an independent community bridge. The [MIT License](LICENSE) applies to the original bridge code, Lua modules, examples, build scripts, tests and documentation. Third-party software, license texts, artwork and trademarks remain subject to their respective terms. The bridge JAR contains no third-party dependency JARs or game assets.

本项目是社区独立开发的桥接模组。原创代码、Lua 模块、示例、构建脚本、测试和文档采用 [MIT 许可证](LICENSE)。第三方软件、许可证文本、美术资源和商标仍适用各自的条款。桥接 JAR 不包含第三方依赖 JAR 或游戏资源。

## Runtime and build dependencies / 运行与构建依赖

| Component and upstream source / 组件与上游源码 | License or terms / 许可证或条款 | Use / 用途 |
|---|---|---|
| [Numen and numen_minecraft](https://github.com/Dwinovo/minecraft-numen) by Dwinovo | LGPL-3.0-only for code. See the upstream plugin exception and [asset terms](https://github.com/Dwinovo/minecraft-numen/blob/1.21.1/licenses/ASSETS.txt). | Companion APIs, Lua, permissions and commands / 伙伴接口、脚本、授权和指令 |
| [LittleTiles](https://github.com/CreativeMD/LittleTiles/tree/1.21) by CreativeMD | LGPL-3.0-only | Tile geometry and placement / 微方块几何和放置 |
| [CreativeCore](https://github.com/CreativeMD/CreativeCore) by CreativeMD | LGPL-3.0-only | Geometry, vectors and colors / 几何、向量和颜色 |
| [Minecraft Forge](https://github.com/MinecraftForge/MinecraftForge/tree/1.20.x) | [Forge license](https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/LICENSE.txt) | 1.20.1 events, packets, loading and rendering / 事件、网络、加载与渲染 |
| [ForgeAutoRenamingTool](https://github.com/MinecraftForge/ForgeAutoRenamingTool) and [SrgUtils](https://github.com/MinecraftForge/SrgUtils) | Upstream terms apply / 适用上游条款 | Local name mapping during the Forge build only / 仅用于本地 Forge 构建映射 |
| [NeoForge](https://github.com/neoforged/NeoForge/tree/1.21.1) and [EventBus](https://github.com/neoforged/Bus) | LGPL-2.1 | Mod lifecycle, events, networking and rendering / 模组生命周期、事件、网络和渲染 |
| [Gradle Wrapper 8.14.3](https://github.com/gradle/gradle/tree/v8.14.3/gradle/wrapper) | [Apache-2.0](LICENSES/Apache-2.0.txt) | Wrapper scripts and bootstrap JAR in the source distribution only / 仅在源码包内提供启动脚本及 Wrapper JAR |
| [ModDevGradle](https://github.com/neoforged/ModDevGradle) | Upstream terms apply / 适用上游条款 | Resolves and maps development artifacts locally / 本地准备开发环境和映射 |
| [FancyModLoader](https://github.com/neoforged/FancyModLoader) | MIT | Mod loading / 模组加载 |
| [Gson](https://github.com/google/gson) by Google | Apache-2.0 | glTF JSON parsing / glTF 数据解析 |
| [LuaJ](https://github.com/luaj/luaj) as provided by Numen | MIT, see LICENSE_numen-lua in Numen | Lua sandbox used in tests / 测试用 Lua 沙箱 |
| [Minecraft: Java Edition](https://www.minecraft.net/en-us/eula) by Mojang Studios | Minecraft EULA and [Usage Guidelines](https://www.minecraft.net/en-us/usage-guidelines) | Game runtime and APIs / 游戏运行环境及接口 |

Install dependencies separately. Library modifications and debugging of those modifications are permitted under the applicable LGPL terms. You may replace the libraries with interface-compatible modified builds that meet the version requirements. If you redistribute any dependencies, retain their required notices and comply with their respective source and redistribution obligations.

请单独安装依赖。可在适用的 LGPL 条款下修改和调试相关库，并使用符合版本要求且接口兼容的修改版替换原库。若另行分发依赖，请保留其要求的声明并履行相应的源码提供及分发义务。

## License texts / 许可证全文

- [GNU Lesser General Public License v3](LICENSES/LGPL-3.0-only.txt) and [GNU General Public License v3](LICENSES/GPL-3.0-only.txt)
- [GNU Lesser General Public License v2.1](LICENSES/LGPL-2.1-only.txt)
- [Apache License 2.0](LICENSES/Apache-2.0.txt)
- [MIT License](https://opensource.org/license/mit)

Blender is an optional external mesh editor. The bridge exchanges files without bundling Blender or invoking its Python API. Imported models and textures remain subject to their own licenses.

Blender 是可选的外部建模软件。桥接模组通过文件交换模型，不打包 Blender，也不调用其 Python 接口。导入模型和纹理的使用须遵守相应授权。

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
