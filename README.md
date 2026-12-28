# StarYanWayStones

> 一个使用 CraftEngine 还原传送石碑模组的插件，使用 AI 生成，由星言和万梦制作。

StarYanWayStones 把 **Waystones（传送石碑）** 模组的主要玩法带到了 CraftEngine：由 CraftEngine 提供自定义方块的模型、贴图、掉落与配方，由一个独立的 Paper 机制插件负责激活、传送、菜单、经验与耐久消耗等逻辑。玩家无需安装客户端模组，进服下载服务器资源包即可看到自定义模型。

## 功能特性

- **38 种可放置方块**：6 种基础传送石碑、15 种共享石碑（除白色外 15 色）、16 种传送石座（含基础白色石座）、传送石盘 `warp_plate`。
- **3 个隐藏单状态符文方块**：仅用于给已激活的传送石碑叠加激活符文，不占物品标签；避免给每个石碑额外增加 `active` 方块状态。
- **9 种自定义物品**：传送卷轴、绑定卷轴、返回卷轴、空白卷轴、传送石、沉眠碎片、共鸣碎片、破碎的共鸣碎片、深板岩碎片。
- **45 条原版工作台配方**：保留原模组合成方式。
- **完整中英文界面**：物品名、提示、GUI、配置注释均提供中文；内容包附带多语言资源。
- **Paper Dialog 菜单**：传送目的地选择、管理石碑、重命名、可见性切换、拆除确认、分页等。
- **立体化展示**：激活石碑上方显示金色悬浮名称；通过 `BlockDisplay` 在已激活石碑上叠加激活符文。
- **可配置**：经验消耗、跨维度费用、传送石耐久、卷轴蓄力时长、传送石盘蓄力时间、可随传生物策略等都在插件配置中。

## 环境与依赖

| 组件 | 要求 | 说明 |
|---|---|---|
| **服务端** | **Paper 1.21.6+ 或其衍生服务端** | 菜单使用 Paper Dialog API（1.21.6 引入），旧版 Paper/Spigot 不支持。本项目已在 **Leaf 26.3（Minecraft 26.3 的 Paper 分支）** 与 **Leaves 1.21.11** 上实测。 |
| **Java** | **Java 21 或更高** | 插件源码按 Java 21 编译；实际服务端（Leaf 26.3）使用 Java 25 运行。更高版本服务端请使用其要求的 JDK。 |
| **CraftEngine** | **必需，已实测 26.11 与 26.12.1** | 必须安装 CraftEngine 插件，否则 `StarYanWaystones` 不会启用。内容包已在 **CraftEngine 26.11** 与 **CraftEngine 26.12.1** 上实测可用；本仓库已包含对 26.11 的 `warp_stone` 组件兼容修复（对 26.12.1 同样兼容）。其他版本未逐一测试，请优先使用与你的服务端匹配的 26.x 版本。 |
| Geyser + CraftEngine 扩展 | 可选 | 仅在需要基岩版互通时安装。基岩版对 `BlockDisplay` 叠加显示支持有限；Java 版不受影响。 |
| 客户端 | **无额外模组要求** | 纯服务端插件 + 服务器资源包；不像 Fabric 模组需要玩家安装。 |
| Fabric / NeoForge | 不适用 | 这是 Paper 系插件，不是 Fabric 模组。 |

> **已验证组合：** Leaf 26.3 + CraftEngine 26.11；Leaves 1.21.11 + CraftEngine 26.12.1。其他服务端版本组合尚未逐一验证，遇到问题请附上 `latest.log`。

## 安装

1. 安装 **Paper 1.21.6+ 或衍生服务端**，并确保使用 Java 21+。
2. 将 **CraftEngine** 放入服务端 `plugins/` 并启动一次，生成配置目录。
3. 把编译后的 `StarYanWaystones-*.jar` 放入 `plugins/`。
   > 本仓库只提供源码与内容包，不包含编译产物；可从源码自行构建，或使用作者发布的编译版本。
4. 将本仓库 `waystones-ce-pack/` 里的**全部内容**放入：
   ```
   plugins/CraftEngine/resources/waystones/
   ```
   放好后目录应类似：
   ```
   plugins/CraftEngine/resources/waystones/pack.yml
   plugins/CraftEngine/resources/waystones/configuration/...
   plugins/CraftEngine/resources/waystones/resourcepack/...
   ```
5. **检查并提高 CraftEngine 的服务端方块状态上限。** 本内容包会新增约 299 个服务端方块状态（38 种方块的外观/朝向 + 3 个隐藏符文）。部分整合服原本就接近 2000 上限，如果容量不足，CraftEngine 日志会出现「无法分配足够的服务端方块状态」，部分石碑、符文或其它插件的自定义方块都放不出来。
   编辑 `plugins/CraftEngine/config.yml`：
   ```yaml
   block:
     serverside-blocks: 3000
   ```
   已有大量自定义方块的服务器可酌情继续调高；修改后需要**重启**才生效。
6. **完整重启服务器一次**（`/ce reload` 无法加载新插件，也无法改变方块状态容量）。
7. 进服后让服务器资源包更新完成，即可使用。首次启动后插件会在 `plugins/StarYanWaystones/` 生成 `config.yml`、`messages.yml` 与数据文件。

## 命令与权限

主命令：`/ws`、`/waystone`、`/waystones`（三者等价）。

| 命令 | 说明 |
|---|---|
| `/ws` 或 `/ws menu` | 打开已激活传送石碑的目的地选择界面 |
| `/ws list` | 在聊天栏列出已激活的传送石碑 |
| `/ws give <玩家> <物品id> [数量]` | 管理员给予方块/物品，如 `/ws give Steve waystones:red_sharestone 2` |
| `/ws reload` | 重载插件配置、消息与数据 |
| `/ws help` | 查看命令帮助 |

- 管理员权限节点：`staryanwaystones.admin`（默认 `op`）。

## 玩法速览

- **普通传送石碑**：放置后自动为放置者激活，并在上方显示金色悬浮名称与激活符文。右键打开目的地选择菜单；潜行 + 右键打开管理页（重命名、可见性、拆除）。
- **共享石碑与传送石座**：共享石碑列出同颜色的其它共享石碑；传送石座按白色/其他颜色分别列出普通石碑或同色共享石碑。
- **卷轴与传送石**：右键蓄力 32 tick（1.6 秒）后触发；空白卷轴绑定石碑，传送卷轴打开选点界面，返回卷轴返回最近石碑，传送石打开选点并消耗 80 点耐久（总 10000）。
- **传送石盘**：放置后生成沉眠碎片并自动共鸣；放入绑定其它石盘的共鸣碎片后可站在石盘上传送，破碎的共鸣碎片传送后消耗。
- 传送消耗经验点数，同维度默认 `距离 × 0.01`，跨维度固定 27 点，上限 27 点；可配置关闭或调整。

详细说明、已知限制与移植备注见 [docs/移植说明.md](docs/移植说明.md)。

## 兼容性备注

- **`warp_stone` 组件**：在部分 CraftEngine 版本（如 26.11）中，`max_damage: 10000` 与默认堆叠会冲突并报 `Item cannot be both damageable and stackable`，导致传送石无法创建以及相关配方报 `Recipe cannot have an empty result`。本仓库 `waystones-ce-pack/configuration/item/waystones_items.yml` 已包含：
  ```yaml
  components:
    minecraft:enchantment_glint_override: true
    minecraft:max_stack_size: 1
  ```
  若你使用旧版包，请补上这一项。
- **跨版本资源包**：插件与 CraftEngine 内容包必须配套使用；替换版本后请让 CraftEngine 重新生成并下发资源包。
- **Geyser**：若安装了基岩版互通，首次使用或 CE 重载后建议再重启一次服务器，让 Geyser 的 CraftEngine 扩展重新读取 `craftengine.cedata`。

## 项目结构

```
StarYanWayStones/
├─ source/
│  └─ StarYanWaystones/
│     ├─ src/com/xingyan/waystones/   # 插件 Java 源码（Paper API）
│     └─ resources/                   # plugin.yml / config.yml / messages.yml
├─ waystones-ce-pack/
│  ├─ pack.yml                        # CraftEngine 内容包命名空间 waystones
│  ├─ configuration/                  # 方块、物品、配方、分类
│  └─ resourcepack/                   # 模型、贴图、语言文件
├─ docs/移植说明.md                   # 玩法、实现细节、已知限制
├─ LICENSE
└─ README.md
```

## 从源码构建

仓库只附带纯 Java 源码，没有额外运行期第三方库；插件使用 **Paper API（含 Adventure 与 Paper Dialog API）** 以及 **CraftEngine 的 Bukkit/Core API**。由于 CraftEngine 的 API 随版本有调整，建议用与目标服务端一致的 Paper 版本及 CraftEngine 插件 jar 作为编译 classpath。

参考步骤（JDK 21+）：

```bash
# 在仓库根目录执行；按实际路径替换 PAPER_API_JAR、CRAFTENGINE_JAR
mkdir -p build/classes
javac -encoding UTF-8 -proc:none -nowarn \
  -cp "PATH/TO/paper-api.jar:PATH/TO/craft-engine-paper-plugin.jar" \
  -d build/classes $(find source/StarYanWaystones/src -name '*.java')
cp -r source/StarYanWaystones/resources/* build/classes/
jar --create --file StarYanWaystones.jar -C build/classes .
```

Windows 下可用 `;` 分隔 classpath。`source/StarYanWaystones/resources/plugin.yml` 中的 `version` 字段为插件显示版本，可自行修改；修改 `CraftEngine` 内容包或插件后，请同步更新两者并重新生成服务器资源包。

## 许可协议与致谢

- 本项目原创代码与内容包采用 **GNU General Public License v3.0 or later（GPL-3.0-or-later）** 开源，详见 [LICENSE](LICENSE)。
- 原版模组 **Waystones** 的作者为 **BlayTheNinth**；本仓库是非官方 CraftEngine 移植，与原模组作者没有隶属关系，原模组名称、原始美术/模型/语言等资源的权利归其原作者所有。
- 移植与实现：**星言**、**万梦**；开发过程使用 AI 生成辅助。
- 感谢 CraftEngine 提供自定义方块/物品与资源包生成能力，感谢 Paper 提供服务端 API。
