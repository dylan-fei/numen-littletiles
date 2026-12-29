# Multi-version development · 多版本开发

Both targets live on the same branch. Change shared behavior once, then run the matrix. Each build compiles exactly one platform alongside the shared code. Artifacts and loader descriptors are separate.

两个版本在同一分支维护。通用行为只改一处，再跑双版本测试。每次构建只会编译公共代码和一个平台的适配层，各平台单独打包。

| Path | Responsibility · 职责 |
|---|---|
| `src/main/java/bridge` | Shared Lua API, workspaces, geometry, scheduler, permissions, packet contents and camera pipeline · 公共接口、工作区、几何、调度、权限、消息内容和相机流程 |
| `src/main/resources/numen` | Shared Lua modules and skill pages · 共用 Lua 模块与按需帮助 |
| `src/test` | Shared regression suite and offline fixtures · 公共回归测试与离线夹具 |
| `versions/<target>/target.psd1` | Minecraft, loader, Java, mapping namespace, LittleTiles and descriptor · 构建依赖及映射参数 |
| `versions/<target>/java/bridge` | Loader lifecycle, networking, native placement, curve sampling, graphics buffers and lighting · 生命周期、网络、放置、曲线采样、渲染缓冲及光照 |
| `versions/<target>/{resources,test}` | Loader metadata, native comparisons and texture test adapters · 平台元数据、原生对照测试和材质测试适配 |
| `version.txt` | One release version for all targets · 各目标统一发行版本 |

## Local setup · 本地环境

Use PowerShell 7. Install a matching Minecraft client and the dependencies from the [version table](../README.md#install). Supply a merged profile JSON containing the client and loader libraries, a Maven-layout library root, and an instance with the three mod JARs under `mods`. The scripts operate offline. Keep local paths in the ignored `targets.local.json`. The following paths are placeholders relative to the repository root.

使用 PowerShell 7，先按[版本表](../README.zh-CN.md#兼容版本与安装)准备客户端及模组。版本 JSON 应包含合并后的游戏及加载器库，依赖根目录采用 Maven 布局，实例的 `mods` 内应包含三个依赖。构建脚本离线运行。将本地路径写入已忽略的 `targets.local.json`，下例路径均为相对仓库根目录的占位示例。

```json
{
  "forge-1.20.1": {
    "Instance": "run/forge",
    "Profile": "run/forge/profile.json",
    "Libraries": "libs",
    "JavaHome": "run/jdk17"
  },
  "neoforge-1.21.1": {
    "Instance": "run/neoforge",
    "Profile": "run/neoforge/profile.json",
    "Libraries": "libs",
    "JavaHome": "run/jdk21"
  }
}
```

```powershell
./build.ps1 -Target list
./build-all.ps1
```

`JavaHome` is optional if a suitable JDK is already on PATH. Run the scripts from the repository root. A single-target build uses the active JDK. For NeoForge, `DependencyDir` can replace the three profile options if it contains the mod dependencies, official-name game and loader JARs and all runtime libraries. The matrix never installs artifacts. It stops on a missing target or failed test.

若 PATH 已提供所需 JDK，可省略 `JavaHome`。从仓库根目录运行脚本。单目标构建使用当前 JDK。NeoForge 也可用 `DependencyDir` 代替三个实例参数，目录内需有模组、使用官方命名的游戏和加载器 JAR 及所有运行依赖。批量构建不会安装，缺失目标或测试失败即停止。

### Forge mapping · Forge 映射

Run the Forge 47.4.10 installer first. Keep the generated client SRG JAR, patched Forge client, universal JAR, FML modules, MCP merged mappings and Mojang client mappings for `1.20.1-20230612.114412`. The following development tools must also be present in the same Maven-layout library root. A launcher may use other versions, so check the coordinates.

先安装 Forge 47.4.10，保留安装器产生的客户端 SRG、Forge 补丁客户端、universal、FML 模块、MCP 合并映射和对应的 Mojang 客户端映射。以下开发工具也需按 Maven 布局放入同一依赖根目录。启动器自带的版本可能不同。

- [ForgeAutoRenamingTool 1.0.6](https://maven.minecraftforge.net/net/minecraftforge/ForgeAutoRenamingTool/1.0.6/) · `net.minecraftforge:ForgeAutoRenamingTool:1.0.6`
- [srgutils 0.5.10](https://maven.minecraftforge.net/net/minecraftforge/srgutils/0.5.10/) · `net.minecraftforge:srgutils:0.5.10`
- [ASM 9.7.1](https://repo.maven.apache.org/maven2/org/ow2/asm/) · `org.ow2.asm` modules `asm`, `asm-tree`, `asm-commons`, `asm-analysis`, `asm-util`

The adapter compiles and tests against temporary official-name classes and maps only the bridge back to SRG. The build checks the final namespace, loader descriptor, skill pages and absence of dependency classes. Distribute only the versioned JAR directly under `build/`. Run directories contain private development inputs and intermediate artifacts.

Forge 构建先临时转换为官方命名，编译测试完成后仅将桥接模组映射回 SRG。脚本检查成品命名、加载器描述、Skill 页面及依赖隔离。只分发 `build/` 顶层的目标 JAR。运行子目录内包含开发依赖和中间文件。

## Adding a target · 新增目标

1. Create a directory named `<loader>-<minecraft>` and a corresponding target definition. Keep loader-specific imports under that directory. Add a build adapter when the mapping format or dependency layout changes.
2. Implement the platform, client, network, sampling and lighting entry points. Keep the common Lua names and authorization rules intact. Test against the actual upstream binaries.
3. Add the new local matrix entry. Run all targets and the optional `bridge.PackReloadTest` with client native libraries. Verify dedicated startup, integrated client placement and undo, texture sampling and camera images before documenting the tested combination.

1. 新建 `<加载器>-<游戏版本>` 目录及目标定义。加载器专有导入留在版本目录，映射或依赖布局变化时补构建适配。
2. 实现对应平台的注册、客户端、网络、几何采样和光照入口，保持 Lua 名称和权限规则一致，使用真实依赖验证。
3. 补充本地构建矩阵，运行所有目标。有客户端原生库时，使用构建目录生成的 `test.args` 额外运行 `bridge.PackReloadTest`。验证独立服启动、单人放置与撤销、材质采样及相机回图，再更新版本表。
