# Multi-version development · 多版本开发

Both targets live on the same branch. Change shared behavior once, then run the matrix. Each build compiles exactly one platform alongside the shared code. Artifacts and loader descriptors are separate.

两个版本在同一分支维护。通用行为只改一处，再跑双版本测试。每次构建只会编译公共代码和一个平台的适配层，各平台单独打包。

| Path | Responsibility · 职责 |
|---|---|
| `src/main/java/bridge` | Shared Lua API, workspaces, geometry, scheduler, permissions, packet contents and camera pipeline · 公共接口、工作区、几何、调度、权限、消息内容和相机流程 |
| `src/main/resources/numen` | Shared Lua modules and skill pages · 共用 Lua 模块与按需帮助 |
| `src/test` | Shared regression suite and offline fixtures · 公共回归测试与离线夹具 |
| `settings.gradle` and `build.gradle` | Project list, plugin pins and release version · 子项目、插件版本和统一版本号 |
| `gradle/bridge.gradle` and `gradle/mods.gradle` | Shared sources, verified downloads, tests and packaging · 公共源码、依赖校验、测试及打包 |
| `versions/<target>/build.gradle` | Loader, Java toolchain and runtime mapping · 加载器、JDK 工具链与映射 |
| `versions/<target>/mods.lock.json` | Upstream URLs, SHA-256 and embedded Numen plugin · 上游地址、摘要和内嵌插件路径 |
| `versions/<target>/java/bridge` | Loader lifecycle, networking, native placement, curve sampling, graphics buffers and lighting · 生命周期、网络、放置、曲线采样、渲染缓冲及光照 |
| `versions/<target>/{resources,test}` | Loader metadata, native comparisons and texture test adapters · 平台元数据、原生对照测试和材质测试适配 |
| `version.txt` | One release version for all targets · 各目标统一发行版本 |

## Build from a checkout · 从干净检出构建

Install JDK 21, select it in `JAVA_HOME` and add JDK 17 for Forge. Run the Wrapper from the root. On Windows replace `./gradlew` with `.\gradlew.bat`. The Wrapper verifies the Gradle distribution against the SHA-256 in `gradle/wrapper/gradle-wrapper.properties`.

安装 JDK 21 并用 `JAVA_HOME` 选中它，构建 Forge 时同时安装 JDK 17。以下命令从仓库根目录执行，Windows 将 `./gradlew` 换为 `.\gradlew.bat`。Wrapper 按仓库记录的 SHA-256 校验 Gradle 发行包。

```sh
./gradlew -q javaToolchains
./gradlew :forge-1.20.1:build
./gradlew :neoforge-1.21.1:build
./gradlew clean build
```

If discovery misses a JDK, set `org.gradle.java.installations.paths` in your user Gradle properties. The first build requires network access. Run `./gradlew --offline build` after all inputs are cached. Each target verifies its upstream JARs under its own `.gradle/bridge-upstream/` before reuse. When updating a dependency, verify the upstream release and digest, the Numen Jar-in-Jar entry, loader constraints and compatibility table together. Keep any machine-specific paths outside version control.

若 Gradle 没发现 JDK，在用户级 Gradle 配置中设置 `org.gradle.java.installations.paths`。首次构建需要联网。依赖齐全后可以运行 `./gradlew --offline build`。每个目标会在复用前核对自己 `.gradle/bridge-upstream/` 下的上游包。升级时请同时核对官方发布、摘要、Numen 内嵌插件、加载器依赖声明以及兼容表。机器路径保留在本地。

## Mapping and distribution · 映射与分发

[ModDevGradle](https://github.com/neoforged/ModDevGradle) prepares the official development classes. The [Legacy Forge plugin](https://github.com/neoforged/ModDevGradle/blob/main/LEGACY.md) converts the four verified Forge inputs from SRG to official names for compilation. Its `reobfJar` converts the finished mod back to SRG. The standalone Forge test JVM uses a classes-only fixture built from the generated development output because remapping changes the original class bytes. NeoForge uses official names throughout.

ModDevGradle 准备官方命名的开发类。Legacy Forge 插件将四个已校验的 Forge 输入包从 SRG 转为官方命名，最终通过 `reobfJar` 将桥接成品映射回 SRG。映射会改变原始字节码，Forge 的独立 JVM 测试仅使用开发输出中的类文件。NeoForge 始终使用官方命名。

Only distribute `build/libs/numen-littletiles-<target>-<version>.jar` after the build succeeds. Intermediate files under `versions/*/build/` may contain mapped game binaries, development JARs or fixtures. Never publish these directories or Gradle caches. The [CI workflow](../.github/workflows/build.yml) runs both targets on Windows, Ubuntu and macOS. Each job collects one verified JAR. It does not publish a release.

只分发构建成功后生成的 `build/libs/numen-littletiles-<目标>-<版本>.jar`。各版本 `build/` 子目录内可能包含映射后的游戏文件、开发包或测试夹具。请勿发布这些目录或 Gradle 缓存。CI 在 Windows、Ubuntu 和 macOS 分别构建两个目标，每个任务仅收集一个成品，不会自动发布版本。

## Tests · 验证

`build` runs `bridgeTest` and `verifyModJar`. The suite uses private working directories under `versions/<target>/build/regression/`. Optional probes run separately and never write to a game world.

`build` 会运行 `bridgeTest` 和 `verifyModJar`。测试目录按版本隔离在 `versions/<目标>/build/regression/`。以下额外测试均不写入世界。

```sh
./gradlew :forge-1.20.1:bridgeTest
./gradlew :neoforge-1.21.1:packReloadTest
./gradlew :forge-1.20.1:workbenchTest "-Plimits=stress.local.properties"
./gradlew :neoforge-1.21.1:showcase "-Plimits=stress.local.properties"
```

The resource pack probe needs client native libraries. For the 128³ probes copy `numen-littletiles.properties` to `stress.local.properties`. Set maxBlocks and maxBoxes to at least 2097152, maxSamples to at least 68719476736 for grid 32 and maxPlanMiB to 256. Allow enough memory for the test JVM and the configured reservation.

资源包测试需要客户端原生库。128³ 压测前复制 `numen-littletiles.properties` 为 `stress.local.properties`。maxBlocks 和 maxBoxes 至少 2097152，精度 32 时 maxSamples 至少 68719476736，maxPlanMiB 设为 256。请为测试 JVM 及任务预算预留足够内存。

## Adding a target · 新增目标

Register the directory in `settings.gradle`. Add its build script, lock file, platform adapters, metadata and test sources. Extend the CI matrix and bilingual tables. Keep shared APIs, authorization and the Skill in common sources. Verify the packaged JAR in a dedicated server and an integrated client before describing a combination as tested.

在 `settings.gradle` 注册版本目录，补充目标构建脚本、依赖锁、平台适配层、模组描述及测试，再扩展 CI 矩阵和中英文兼容表。公共接口、权限策略和 Skill 留在共享源码中。标记某组合已实测前，请在独立服和单人客户端验证成品。

The older PowerShell scripts and `target.psd1` remain available for existing local installation workflows. Gradle and CI do not invoke them.

旧版 PowerShell 脚本及 `target.psd1` 仅保留给已有的本地安装流程。Gradle 和 CI 均不调用它们。
