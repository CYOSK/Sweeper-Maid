# Sweeper Maid — Minecraft 1.7.10 / GTNH 移植版

这是把 [Sweeper Maid 1.2.1](https://github.com/Viola-Siemens/Sweeper-Maid)（原版面向 Minecraft 1.20.2+ / NeoForge）按 Minecraft 1.7.10 Forge API **重写的非官方移植版**，面向 GTNH 2.9.x（Forge 10.13.4.1614）。原模组逻辑、默认配置和命令尽量保持 1:1；原模组版权归原作者 Liu Dongyu（Hexagram）所有，移植修改由 [CYOSK](https://github.com/CYOSK) 完成。

- 上游仓库：<https://github.com/Viola-Siemens/Sweeper-Maid>
- 本分支：`dev/Forge-1.7.10`
- 许可：GNU AGPL-3.0（见 [LICENSE](LICENSE)）

## 下载与安装

从本仓库的 [Releases](https://github.com/CYOSK/Sweeper-Maid/releases) 下载 `sweeper_maid-1.2.1-gtnh.jar`，然后：

1. 完全退出游戏与启动器实例。
2. 把 jar 放入 GTNH 实例的 `.minecraft/mods/` 目录。不要放入名称以 `-dev.jar` 结尾的开发映射包。
3. 启动游戏。本模组会建立配置文件 `config/sweeper_maid.cfg`，修改后重启生效。
4. 垃圾桶 GUI 使用 Forge 1.7.10 的原生打开容器流程；**单机**把 jar 放进客户端 mods 即可，**多人**服务器与打开 GUI 的客户端都需要安装本模组。

## 功能与默认行为

- 每 **600 秒**自动清扫一次掉落物（`ITEM_SWEEP_INTERVAL=600`，设为 0 可关闭自动清扫，手动命令仍可用）；清扫前 60/30/15 秒和最后 10 秒有倒计时提示。
- **黑名单**（默认 `minecraft:cobblestone`、`minecraft:sand`）：直接清除并单独计数，不进入垃圾桶。
- **白名单**（默认 `minecraft:nether_star`、`minecraft:heavy_core`）：永不扫描，留在原地。`heavy_core` 在 1.7.10 中不存在，保留它只是为与原版默认配置一致，不影响运行。
- 其余掉落物按堆叠存入 **8 个垃圾桶**（`DUSTBIN_COUNT=8`），每个垃圾桶 63 格，超过 64 的一组会自动跨槽续存；清扫后聊天栏会出现可点击的 `[Dustbin i]` 链接，点击会填入 `/sweepermaid dustbin i`。
- 单个区块内同种物品被清扫数量超过 640 时会通知 OP（`ITEM_OVERLOAD_THRESHOLD=640`）。
- 额外实体清扫列表 `EXTRA_ENTITY_TYPES` 默认含 `minecraft:arrow`、`minecraft:spectral_arrow`、`oceanworld:drip_ice`（后两个在 1.7.10/GTNH 中通常不存在，只是匹配不到）。
- 数据使用 1.7.10 标准的 `WorldSavedData`（`SweeperMaid-SavedData.dat`）随存档保存，服务器重启后垃圾桶内容保留。

## 命令与权限（默认值）

| 命令 | 权限等级 | 说明 |
|---|---|---|
| `/sweepermaid clean` | 2 (OP) | 立即触发一次清扫 |
| `/sweepermaid dustbin [index]` | 0 (所有人) | 打开垃圾桶，index 省略时默认 0 |
| `/sweepermaid open <index>` | 0 (所有人) | 打开垃圾桶，必须带 index |
| `/sweepermaid pour <index>` | 2 (OP) | 清空对应垃圾桶 |

权限可在 `config/sweeper_maid.cfg` 中用 `PERMISSION_LEVEL_CLEAN`、`PERMISSION_LEVEL_DUSTBIN`、`PERMISSION_LEVEL_POUR` 调整；`SEND_CHAT_MESSAGE_TO_NORMAL_PLAYERS=true` 时清扫统计消息和垃圾桶链接发给所有玩家，否则只发给 OP。

## 与原版的对应关系

- 原版 `SavedData` → 1.7.10 `MapStorage` + `WorldSavedData`；`SimpleContainer` → `DustbinInventory`（63 格）。
- 原版 `CustomPacketPayload` / 动作栏与聊天包 → `S02PacketChat`（动作栏 `true`、聊天 `false`）；`/sweepermaid` 命令、`GuiHandler` / `ContainerChest` GUI 流程改为 Forge 1.7.10 的 `player.openGui` / FML OpenGui 代理包。
- 原版 `ResourceLocation` 物品/实体 ID → 1.7.10 `Item.itemRegistry`、`EntityList.getEntityString`，同时兼容原版的 `modid.name` 与 1.7.10/GTNH 的 `modid:name`。
- 这是按 1.7.10 Forge API 重写的移植，而非逐字节修改原 jar；原版 1.20.2 的纯视觉细节在 1.7.10 使用其原生等价物。

## 从源码构建

构建使用 GTNH 1.7.10 模板（GTNH Gradle 约定插件 2.0.33、Forge 10.13.4.1614、RetroFuturaGradle），Gradle wrapper 为 9.7.1，项目的 `gradle/gradle-daemon-jvm.properties` 固定使用 **JDK 25** 工具链。

1. 安装 JDK 25。
2. 指向 JDK 25 后运行构建（首次构建需要联网下载 GTNH 模板和 Gradle 依赖）：

```powershell
# Windows PowerShell
$env:SWEEPERMAID_JAVA_HOME = "C:\Path\To\jdk-25"
C:\Python314\python.exe -u tools\run_gradle.py build
```

```bash
# Linux / macOS（如果 Python 可执行文件名为 python3）
export SWEEPERMAID_JAVA_HOME=/path/to/jdk-25
python3 tools/run_gradle.py build
```

也可以直接执行 `./gradlew build`（Windows 为 `gradlew.bat build`），只要 `JAVA_HOME` 指向 JDK 25 即可。`build` 任务包含 `reobfJar`，成品输出到 `build/libs/`，其中 `sweeper_maid-1.2.1-gtnh.jar` 是生产环境可用的重混淆包。

> `tools/run_gradle.py` 默认使用仓库内的 `.gradle-home/` 作为 `GRADLE_USER_HOME`（已加入 `.gitignore`）；也可以先设置环境变量 `GRADLE_USER_HOME` 覆盖。

## 验证

本版本在开发环境完成了以下验证：

- `gradlew build`（含 `reobfJar`）成功；成品类已抽样确认使用 SRG 名称，可供 1.7.10 生产环境加载。
- 使用真实 Forge 1.7.10 开发服务端 + 自写的 1.7.10/FML 协议客户端 `tools/mc_client_test.py` 跑通端到端测试，**PASS（0 failures）**，覆盖：手动清扫与统计消息、可点击垃圾桶链接、打开垃圾桶 63 格界面、堆叠存入与跨槽（2×64 占 0/1 槽）、`pour` 清空、黑名单优先与白名单保留、错误/非法参数提示、服务器重启后持久化、普通玩家权限控制。

复跑端到端测试（目前脚本使用 Windows 的 `taskkill` 和 `gradlew.bat`）：

```powershell
$env:SWEEPERMAID_JAVA_HOME = "C:\Path\To\jdk-25"
C:\Python314\python.exe -u tools\mc_client_test.py
```

该测试会启动本地 Forge 开发服务端（端口 25577，离线模式），在 `run/server/` 下建立测试世界、写入测试玩家数据，并在首次运行时生成接受 Mojang EULA 的 `eula.txt` 及测试用 `server.properties`，仅用于本地开发验证。

**未验证项**：没有在 251 个 mod 的完整 GTNH 2.9.x 图形客户端中实测，也没有针对 2.9.0 专门运行；本模组只依赖 Forge 1.7.10 API，不依赖 GTNH / GT5U 的额外类，因此预期可在 GTNH 2.9.x 的 1.7.10 环境中使用。

## 仓库结构

```text
.
├── build.gradle.kts / settings.gradle.kts / gradle.properties   # GTNH 模板构建配置
├── gradle/wrapper/                                            # Gradle 9.7.1 wrapper
├── src/main/java/com/hexagram2021/sweeper_maid/                # 1.7.10 移植源码
├── src/main/resources/                                        # mcmod.info、logo、AGPL 许可证
├── tools/run_gradle.py                                        # 构建辅助脚本
├── tools/mc_client_test.py                                    # Forge 1.7.10 开发服端到端测试
└── README.md
```

## 已知说明

- 默认配置中的 `minecraft:heavy_core`、`minecraft:spectral_arrow`、`oceanworld:drip_ice` 是沿用原版的条目，在 1.7.10 中匹配不到，不影响运行；可删除或替换为本服实际存在的物品/实体 ID。
- 清扫为强制移除掉落物并按原版规则入垃圾桶、不回馈给玩家背包，属于原模组设计；如果服务器装有日志回滚或审计类模组，请自行确认兼容性。

## 致谢与许可

- 原模组 **Sweeper Maid**：作者 Liu Dongyu（Hexagram），上游仓库 <https://github.com/Viola-Siemens/Sweeper-Maid>。
- 本仓库为粉丝向非官方移植，不代表原作者背书；原代码与衍生代码继续按 **GNU Affero General Public License v3.0** 发布，详见 [LICENSE](LICENSE)。
