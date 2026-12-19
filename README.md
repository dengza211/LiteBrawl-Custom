# LiteBrawl-Custom

<img src="assets/icon.png" alt="LiteBrawl-Custom" width="160" align="right" />

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-1.21.1-blue.svg)](https://papermc.io)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net)

> [English](README.en.md) · 中文

**这是 LiteBrawl 的「源码随包」版本**：玩法内核和原版一样，但 jar 里额外带一份完整的业务源码，
启动时解压到 `plugins/LiteBrawl-Custom/bin/`、用 javac 现场编译再加载，所以你可以直接改服务器上的
`.java` 文件，不用搭构建环境、也不用重新打包。**和原版的区别在身份层**：插件名 `LiteBrawl-Custom`、
数据目录 `plugins/LiteBrawl-Custom/`、根命令只有 `/lbc`（不注册 `/lb`），三样都与原版错开，
同服安装时不会抢插件名、抢数据目录、抢根命令。**什么时候该用它**：你要按自己服务器改玩法逻辑
（奖励公式、播报、规则判定）；如果只是想调配置数值，用原版更省事。

> 上游项目：[DengzaDev/LiteBrawl](https://github.com/DengzaDev/LiteBrawl)。本仓库是 Custom 版，
> 两个版本共用同一份源码，只在构建 profile 和身份上不同。

## 目录

- [它是什么](#它是什么)
- [安装](#安装)
- [改代码](#改代码)
- [更新：改代码走 bin/，改数值走热更新](#更新改代码走-bin改数值走热更新)
- [排障](#排障)
- [命令与权限](#命令与权限)
- [常见问题与已知限制](#常见问题与已知限制)
- [从源码构建](#从源码构建)
- [项目结构](#项目结构)
- [许可证](#许可证)

## 它是什么

Custom 版把「整份业务代码」当成数据下发：

```
LiteBrawl-Custom-<版本>.jar
├── plugin.yml                  启动层是 main（BootPlugin）
├── com/litebrawl/boot/*.class  启动层：同步 / 编译 / 装载 / 降级 / 命令路由
├── com/litebrawl/**/*.class    降级备份：bin/ 编译失败时用它，服务器照常启动
└── lbc/payload/**/*.java       源码载荷：启动时解压到数据目录的 bin/
```

启动流程：**同步 `bin/` → javac 编译 → 用子优先类加载器装载核心 → 核心接管全部玩法**。
任何一步失败都往下退一级，最差退到「用 jar 内置 class」，服务器不会因为你的改动起不来。

和原版对照：

| 项 | 原版 LiteBrawl | LiteBrawl-Custom |
|---|---|---|
| jar 文件名 | `LiteBrawl-<版本>.jar` | `LiteBrawl-Custom-<版本>.jar` |
| 插件名 / 数据目录 | `LiteBrawl` / `plugins/LiteBrawl/` | `LiteBrawl-Custom` / `plugins/LiteBrawl-Custom/` |
| 根命令 | `/lb`、`/litebrawl` | 只有 `/lbc` |
| 代码来源 | jar 内置 class | 启动时编译 `bin/` 里的源码；失败降级到 jar 内置 class |
| 改代码的方式 | 改源码 → 重新打包 → 换 jar | 改 `bin/` 里的 `.java` → 重启服务器 |
| JDK 要求 | 只在构建时需要 | **运行服务端时也需要**（要有 javac） |
| 启动开销 | 无编译 | 每次启动多几秒（主线程编译） |

玩法本身（随机出生点、固定装备、即死方块、赏金、商店、外观、组队、假人、NPC、加成、
数据库、网页控制台）与原版完全一致，配置项也一致。

## 安装

### 环境要求

| 项 | 要求 |
|---|---|
| 服务端 | Paper 1.21.1 |
| Java | **JDK 21**（不是 JRE，见下） |
| 数据库 | SQLite（默认，零配置）或 MySQL（可选） |

**必须是 JDK，不是 JRE。** 编译发生在服务器进程里，用的是 JVM 自带的 javac：
只有 JRE 时插件会明确提示 `需要 JDK 21`，然后用 jar 内置 class 启动——
服务器能开、玩法能用，但你对 `bin/` 的任何修改都不生效。
用 JDK 启动的方式：启动脚本里写 JDK 21 的 `java`，或让 `JAVA_HOME` 指向 JDK 21。

判断当前跑的是不是 JDK：看启动日志里有没有 `[bin] javac 编译成功` 这一行；
也可以进游戏执行 `/lbc bin`，输出里 `javac=可用/不可用` 是现场结论。

### 安装步骤

1. 停服（首次安装可以直接放，替换已有 jar 时务必先停）
2. 把 `LiteBrawl-Custom-<版本>.jar` 放进服务器的 `plugins/` 目录
3. 确认服务端是用 **JDK 21** 启动的
4. 起服。首次启动会创建 `plugins/LiteBrawl-Custom/` 并把源码解压、编译
5. 检查日志里出现 `核心来源=bin/ 编译产物`（详见[首次启动会发生什么](#首次启动会发生什么)）

产物从本仓库的 **Releases** 页面获取；也可以在本地按[从源码构建](#从源码构建)自己打。

### 和原版共存

Custom 版的插件名、数据目录、根命令都和原版错开，所以两个 jar 可以同时被加载、不会抢命令。
但**不要指望两套同时运营同一批地图**：

- 两套都会接管世界规则（禁建造、禁流动、不刷怪）、地图轮换计时和假人生成；
- 两套各自有一份玩家数据（各自的数据目录里）；
- 两套都想监听 `127.0.0.1:8787`，网页控制台会撞端口。

实际做法：同服只启用一套；想先放着做 A/B 对比，就把其中一套的 jar 移出 `plugins/`，
别让两套同时跑完整玩法。命令归属也因此很干净：`/lb`、`/litebrawl` 属于原版，`/lbc` 属于 Custom 版。

其它命令（`/maps`、`/map`、`/start`、`/shop` 等）两版都注册：同时装两份时，同一个命令标签只会
指向最后加载的那份，先加载的那份收不到这些命令——这也是同服只建议装一套的原因之一。

### 首次启动会发生什么

```
plugins/
├── LiteBrawl-Custom-<版本>.jar
└── LiteBrawl-Custom/
    ├── bin/                    ← 你要改的源码树（com/litebrawl/...）
    ├── build/classes/          ← 每次启动清空重编，不要手改
    ├── bin-state.txt           ← 同步基准（自动生成，不要手改）
    ├── bin-manifest.txt        ← 本次随包下发的 sha256 清单（只读，可核对）
    ├── config.yml              ← 全部玩法参数，带中文注释
    ├── messages.yml            ← 播报文案
    ├── maps.yml / boards.yml / npcs.yml / boost.yml   ← 用到对应功能时写入
    ├── litebrawl.db            ← SQLite 数据库（用 MySQL 时不生成）
    └── backups/                ← /lbc backup now 生成
```

> 从 1.0.4 升上来的话，数据目录里可能还留着旧的 `HotFix/` 目录。
> 1.1.1 起热更新机制恢复了，但**默认关闭**（`hotfix.enabled: false`），
> 而且旧补丁没有签名会被拒——控制台会提示目录里有几个旧补丁需要重新签名（不会自动删）。
> 不用热更新的话，直接把整个 `HotFix/` 目录删掉即可。

日志大致长这样（数量随版本变化）：

```
[LiteBrawl-Custom] [boot] 载荷来源 jar: LiteBrawl-Custom-<版本>.jar
[LiteBrawl-Custom] [bin] 首次解压 N 个文件到 ...\plugins\LiteBrawl-Custom\bin
[LiteBrawl-Custom] [bin] bin/ 同步完成（随包 N 个文件）：写入 N，升级覆盖 0，缺失补回 0，保留本地修改 0，无变化 0
[LiteBrawl-Custom] [bin] javac 编译成功：N 个源文件 → M 个 class，用时 ... ms
[LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=bin/ 编译产物（N 源文件 / M class） · 用时 ... ms
```

同时会启动网页控制台：`网页管理已启动: http://127.0.0.1:8787/?token=...`。
**token 不会打进日志**（贴日志求助不会泄露控制面），从 `config.yml` 的 `web.token` 里取。
需要远程访问就把 `web.bind` 改成 `0.0.0.0`，并在 `web.allowed-hosts` 里写上你实际访问的域名/IP，
否则请求会被 403。

## 改代码

### 目录结构

`plugins/LiteBrawl-Custom/bin/` 就是一棵标准 Java 源码树，目录层级等于包名：

```
bin/
└── com/litebrawl/
    ├── LiteBrawlPlugin.java      核心入口（extends CoreBase，由启动层装载）
    ├── game/                     对局、赏金、装备等
    ├── combat/                   战斗与伤害结算
    ├── command/                  RootCommand：所有命令的实现
    ├── data/                     存储与玩家数据
    ├── map/  board/  shop/  cosmetic/  team/  vote/  bot/  web/  ...
    └── util/
```

用任何编辑器都能改；也可以直接把 `bin/` 当作 IDE 的源码根（JDK 21 + Paper API 作依赖）。

### 能改哪些文件

| 位置 | 能否改 | 说明 |
|---|---|---|
| `bin/com/litebrawl/**/*.java` | ✅ 可以 | 业务代码，当前 70 余个源文件；改完**重启**生效 |
| `bin/` 下自己新增的 `.java` | ⚠️ 可以但要留意 | 会一起编译；因为它不随包下发，每次启动会打一行「不是本插件下发的」WARN |
| `build/` | ❌ 不要改 | 每次启动清空重编 |
| `bin-state.txt` | ❌ 不要改 | 同步基准，手改会让升级判定错乱 |
| `config.yml` / `messages.yml` / 其它 yml | ✅ 但不是代码 | 改完 `/lbc reload` 生效；它们不在载荷里，升级不会覆盖 |
| 启动层 `com/litebrawl/boot/*` | ❌ 改不了 | 不在 `bin/` 里，随 jar 下发；要改只能改源码重新打包 |
| `plugin.yml` | ❌ 改不了 | 不在 `bin/` 里，它决定插件名、数据目录和命令注册 |

`bin/` 里的代码可以直接 `import` Paper API 和随 jar 打包的依赖（SQLite / MySQL 驱动），
和官方源码的编译环境一致。

### 改完怎么生效

**保存文件 → 重启服务器。** 没有第二条路：

- `/lbc reload` 只重读配置、重建运行时组件，**不会重新编译** `bin/`；
- `/lbc bin sync` 只按 jar 重新同步文件，**也不编译**；
- 真正的编译只发生在启动阶段。

### 怎么验证改动生效

按可靠性从高到低：

1. **看行为**。最省事的第一次练手：`bin/com/litebrawl/command/RootCommand.java` 的 `help()`
   里，标题还写着 `LiteBrawl`、用法还印着 `/litebrawl ...`。改成你要的文案，重启后
   游戏里执行 `/lbc help`，看到新标题就证明你改的代码被编译并装载了。
2. 启动日志里有两行必须同时成立：
   - `[bin] javac 编译成功：N 个源文件 → M 个 class`（编译通过）
   - `核心来源=bin/ 编译产物（N 源文件 / M class）`（装的是 bin 版本）
3. 游戏内 `/lbc bin`：打印插件与根命令、核心来源、同步结果（含被保留的修改）、编译结果与诊断，
   是本次启动的现场结论。
4. 如果看到 `核心来源=jar 内置 class（降级）`，说明这次跑的是 jar 里的旧 class——
   你的改动没有生效，往上看编译错误。

### 回到官方实现

- **单个文件**：删掉 `bin/` 下那个文件，然后重启。启动时会把它按随包版本补回
  （日志 `文件缺失，已按随包版本补回`），并参与这次编译。
  也可以先 `/lbc bin sync` 让它立刻补回，但**仍需重启**才会编译。
- **全部文件**：停服，删掉整个 `bin/` 目录，起服——等同于一次「首次解压」。
- **只想临时绕开 `bin/`**：把 `config.yml` 的 `custom-bin.enabled` 改成 `false`，
  插件会完全跳过 `bin/`，直接用 jar 内置 class（身份仍是 Custom、命令仍是 `/lbc`）。
  适合排查「到底是我改的问题还是插件本身的问题」。

核对某个文件是否被改过：`bin-manifest.txt` 里是本次随包下发的 sha256，Windows 下可以这样比：

```powershell
Get-FileHash -Algorithm SHA256 plugins\LiteBrawl-Custom\bin\com\litebrawl\util\Msg.java
```

### 启动层配置项

`config.yml` 里只有三个键影响 `bin/` 机制：

```yaml
custom-bin:
  enabled: true    # false = 完全不碰 bin/，直接用 jar 内置 class（排障用）
  compile: true    # false = 只同步文件，不编译
  release: '21'    # 编译目标版本，与 pom 的 maven.compiler.release 一致
```

改完这三个键也要重启才生效（它们在核心启动之前就被读取）。

## 本地扩展

扩展 JAR 放入 `plugins/LiteBrawl-Custom/extensions/`，启动时自动加载。
扩展清单 `litebrawl-extension.yml` 与标准版一致；`ExtensionContext` 同样提供独立配置、
事件监听、Paper 顶层命令和调度器。管理命令为
`/lbc extension list|load|unload|reload|info`，使用独立权限 `litebrawl.extension`。
完整示例见 `tools/extension-example/`。扩展代码权限等同 Bukkit 插件，只安装可信 JAR。

## 更新：改代码走 bin/，改数值走热更新

> **Custom 版的更新分两条路，各管各的：**
>
> | 要改什么 | 走哪条路 | 要重启吗 |
> |---|---|---|
> | **代码逻辑**（奖励公式、播报、规则判定） | 改 `bin/` 里的 `.java` | **要**，重启时重新编译并装载 |
> | **配置数值**（赏金、装备、时长、临时活动） | 热更新补丁（`.hotfix`） | 不要 |
>
> - 热更新**只支持声明式补丁（L1）**：改配置数值 + 发通知。
>   **代码补丁（L2，带 `.class` 的包）在 Custom 版被强制禁用**，改配置也开不了。
> - `/lbc reload` 只重读 `config.yml` / `messages.yml`，**不会**重新加载已经加载的类，也不重新编译 `bin/`；
> - `/lbc bin sync` 只同步文件，不编译；`/lbc hotfix` 是热更新的管理入口（需要 `litebrawl.hotfix` 权限）。
> - 每次 GitHub Release 都会附带 `LiteBrawl-Custom-vX.Y.Z.hotfix`；配置
>   `HOTFIX_PRIVATE_KEY` GitHub Secret 后发布流程会自动完成 Ed25519 签名。

### 为什么代码补丁（L2）在 Custom 版被禁用

这不是偷懒，是三件事叠在一起的结果：

1. **会多出第三个 class 来源。** Custom 版本来就有两处核心 class：`bin/` 编译产物（子优先加载）
   与 jar 内置 class（降级备份）。补丁模块若带 `.class`，运行期就可能同时存在
   「jar 内置核心」「bin 核心」「补丁 class」三处版本，而 `CoreClassLoader` 的硬规矩是
   「找不到就抛 `ClassNotFoundException`，不回落旧核心」——两套加载语义混在一起极难排查。
2. **类不可卸载 → 只能做假卸载。** JVM 没法卸载已加载的类。补丁 `unload` 只能还原配置，
   实际代码还在内存里跑，做出来就是「显示为已卸载、实际类还在内存」的假象。
   Custom 版本来就把「类不能卸载 → 改代码必须重启」写成硬限制，那就不该另开一个给不了这个保证的口子。
3. **功能重复。** Custom 的 `bin/` 已经覆盖「改代码」——改完重启即生效。
   再叠一层运行时装载新 class，服主会分不清「我改了 bin 到底生效没」。

所以分工是死的：**Custom 改代码走 `bin/`（冷重启），热更新只做数值与临时活动。**

判定「这是不是 Custom 版」靠的是**类加载器与父类链**（`CoreClassLoader` / `CoreBase`），
**不靠 `config.yml` 里的 `custom-bin.enabled`** —— 那是服主可改的配置项，
从 Custom 升到标准版的服主磁盘上仍然留着 `custom-bin.enabled: true`，按配置判会误判。
所以哪怕你把 `hotfix.level` 设成 `permissive`、把 `hotfix.allow-code-patches` 设成 `true`，
Custom 版的代码补丁照样被拒。

### 热更新怎么用

热更新**默认关闭**（`hotfix.enabled: false`），要用得自己开：

1. 生成一对 Ed25519 密钥，公钥放进 `plugins/LiteBrawl-Custom/hotfix-keys.txt`（一行一个 base64 公钥）；
2. `config.yml` 里设 `hotfix.enabled: true`（`hotfix.load-on-start` 建议先留 `false`）；
3. 把补丁包放进 `plugins/LiteBrawl-Custom/HotFix/`，用 `/lbc hotfix check <文件>` 先验一遍；
4. `/lbc hotfix load <文件>` 加载；`/lbc hotfix policy` 看当前策略与可信公钥。

补丁包是 zip 格式，里面放一份 `hotfix.yml`（manifest），内容形如：

```yaml
id: double-bounty
api: 2
enabled: true
kind: rules          # Custom 版只支持 rules
rules:
  bounty.base: "+15" # 临时把赏金调高
actions:
  - "broadcast:<gold>[活动]</gold> <gray>赏金翻倍已开启</gray>"
auto-disable-after: 3600   # 一小时后自动卸载并还原
```

完整说明见 [`docs/hotfix.md`](docs/hotfix.md)。

> 提醒：通知类动作（`broadcast:` / `title:` / `msg:` 等）的文案来自补丁本身，**不走语言文件**，
> 是单语的。多语言服上要按语言各发一条。

### 升级步骤

1. **停服**。不要在运行中替换 jar。
2. 把旧 jar 从 `plugins/` 移走（不要在同一目录留两份同名插件）。
3. 放入新版本的 `LiteBrawl-Custom-<版本>.jar`。
4. 起服，看同步汇总那一行：

   ```
   [bin] bin/ 同步完成（随包 N 个文件）：写入 0，升级覆盖 X，缺失补回 0，保留本地修改 Y，无变化 Z
   ```

5. 看紧随其后的 `以下文件保留了你的修改，升级不会覆盖: ...`，逐个决定要不要把新版本的改动合并进去。
6. 看 `javac 编译成功` 与 `核心来源=bin/ 编译产物`，确认新版本真的装上了。

数据目录（`bin/`、配置、数据库、备份）原地保留，不需要迁移。
`HotFix/` 目录也在数据目录下，升级不会动它（补丁也不进 jar 载荷）。

### 你的修改会被怎么处理

判定依据是三个哈希：`ship`（本次 jar 里的内容）、`prev`（`bin-state.txt` 里记录的上次随包内容）、
`local`（磁盘上你现在的内容）。

| 情况 | 动作 | 日志 |
|---|---|---|
| 本地文件不存在 | 按随包内容补回 | `文件缺失，已按随包版本补回: <路径>` |
| 本地 == 本次随包 | 不动（连修改时间都不碰） | 无 |
| 没有下发记录，且内容不同 | 保留（当成你自己的文件） | `<路径> 已存在且与随包版本不同，保留不动（不是本插件下发的）` |
| 本地 == 上次随包 | **被新版本覆盖** | `升级覆盖: <路径>` |
| 本地 != 上次随包（你改过） | **保留你的版本** | `跳过（本地已修改，保留你的版本）: <路径>` |

补充两条：

- **上游删掉的文件不会删你本地的**，只提示一次 `新版本不再包含 <路径>，本地文件已保留（需要的话自行删除）`。
- 基准始终是「上一次随包下发的内容」，不是「上一次磁盘状态」。所以被保留下来的文件，
  下一版升级仍然继续保留；而你把文件改回官方内容后，下一版又会自动跟着走。

代价是：**被保留的文件收不到上游的修复**。想拿到新版实现，需要自己合并——
最直接的办法是把新 jar 里的官方源码解出来对比：

```bash
mkdir payload-check && cd payload-check
jar xf ../LiteBrawl-Custom-<版本>.jar lbc/payload
# 然后和 plugins/LiteBrawl-Custom/bin/ 做 diff
```

### 为什么改代码只能冷重启

- **类加载器装进去的类没法卸载。** `bin/` 的编译产物由子优先类加载器装载，JVM 没有
  「卸载已加载类再用新 class 顶替」的公开途径；重编译后只能靠新进程重新装载。
- **核心不是「已注册插件」。** 真正的插件实例是启动层的 `BootPlugin`，核心只是它持有的对象。
  想「重建核心」就得把旧的监听器、旧的定时任务、旧的数据库连接、旧的 world 引用全部收干净，
  任何一处漏掉都比一次重启危险得多。
- 所以这里刻意不做假热重载：热更新机制只管配置数值，管不到已装载的类——
  **改代码只有冷重启这一条路**。

重启的代价是启动时多几秒编译时间（编译在主线程，见[已知限制](#常见问题与已知限制)），
换来的是「改了就能生效、不用打包」。

## 排障

### 编译失败

日志会逐条给出 `文件:行:列 错误: 原因`，最多 40 条，多出来的汇总成 `还有 N 条错误未显示`：

```
[LiteBrawl-Custom] [ERROR] [bin] com/litebrawl/chat/MessageService.java:70:26 错误: ')' or ',' expected
[LiteBrawl-Custom] [ERROR] [bin] bin/ 编译失败 → 本次启动使用 jar 内置 class。按上面列出的「文件:行号」改好 bin/ 里的源码，重启即可。
[LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=jar 内置 class（降级）
```

- 服务器照常启动，玩法可用，但**你所有 `bin/` 改动都不生效**；
- 游戏内 `/lbc bin` 能看到同一份诊断清单；
- 修好文件后重启即可，不需要删 `build/`（每次启动会清空重编）。

### 服务端跑在 JRE 上

```
[bin] 当前 JVM 没有 javac（是 JRE 或裁剪过的运行时）。bin/ 改代码需要 JDK 21 ...
[bin] 提示：服务器上改 bin/ 需要 JDK 21（不是 JRE）。本次启动使用 jar 内置 class，服务器照常运行。
```

换成 JDK 21 启动：改启动脚本里的 `java` 路径，或把 `JAVA_HOME` 指向 JDK 21。
换好之后重启，日志应出现 `javac 编译成功`。

### 文件被判成「已修改」

症状：明明没动过某个文件，每次启动都打 `跳过（本地已修改，保留你的版本）: <路径>`。常见原因：

- 编辑器把行尾改了（CRLF ↔ LF）或加了 BOM——哈希随之变化；
- 文件是从别的版本手工拷过来的；
- `bin-state.txt` 被删过/被改过，同步基准丢了。

处理：

- **想保留现状**：不用管，插件不会再覆盖它；
- **想换回官方版**：删掉该文件后重启（或 `/lbc bin sync` 补回再重启）；
- **想确认到底改没改**：用 `bin-manifest.txt` 里的哈希和本地文件比（见上文 PowerShell 示例）。

### 日志关键字对照

| 关键字 | 含义 | 要不要处理 |
|---|---|---|
| `[boot] 载荷来源 jar: <文件名>` | 本次读的是哪个 jar 的载荷 | 文件名不对 = 放错了 jar |
| `[bin] 首次解压 N 个文件` | `bin/` 是新建的 | 正常 |
| `[bin] bin/ 同步完成（随包 N 个文件）：写入/升级覆盖/缺失补回/保留本地修改/无变化` | 本次同步的五个计数 | 看「升级覆盖」「保留本地修改」是否符合预期 |
| `[bin] 升级覆盖: <路径>` | 这个文件你没改过，已被新版替换 | 正常 |
| `[bin] 跳过（本地已修改，保留你的版本）: <路径>` | 这个文件你改过，保留你的 | 想跟进新版就手动合并 |
| `[bin] 文件缺失，已按随包版本补回: <路径>` | 文件被删了，插件补回来了 | 真想删这个类，得同时改引用它的代码 |
| `[bin] 新版本不再包含 <路径>，本地文件已保留` | 上游删了这个文件 | 留着通常无害；确认没用到可自行删除 |
| `[bin] javac 编译成功：N 个源文件 → M 个 class` | 编译通过 | 正常 |
| `[bin] <文件>:<行>:<列> 错误: ...` | 编译错误定位 | 按行修 |
| `[bin] bin/ 编译失败 → 本次启动使用 jar 内置 class` | 降级了 | 你的改动本次全部不生效 |
| `[bin] 提示：服务器上改 bin/ 需要 JDK 21（不是 JRE）` | 没有 javac | 换 JDK |
| `[bin] bin 版核心在 onEnable 阶段抛异常 → 回退到 jar 内置 class` | 编译过了，但初始化崩了 | 看紧随其后的堆栈 |
| `[bin] bin 产物缺类 <类名> → 已整体回退到 jar 内置 class（不混用两版核心）` | `bin/` 里少了这个类，或它没编译出来 | 补回这个类；本次跑的是 jar 里的旧代码 |
| `[bin] 服务端根目录: <路径>` | 本次编译把哪个目录的 `libraries/`、`versions/` 加进了 classpath | 路径不对就换启动目录 |
| `[bin] 推导不出服务端根目录，本次编译不加入 libraries/` | 找不到服务端根目录 | 少了服务端依赖；改代码前先确认用到的类在运行时 classpath 或插件 jar 里 |
| `[boot] 核心启动失败，插件保持启用但玩法不可用` | bin 版和 jar 版都没起来 | 用 `/lbc bin` 看诊断，修好重启 |
| `[bin] 本 jar 不含 bin/ 载荷（标准版）` | 这个 jar 没有源码载荷 | 你装的是原版 jar，不是 Custom 版 |
| `[bin] 已按配置关闭 bin（custom-bin.enabled=false）` | 按配置跳过了 `bin/` | 排障模式，正常 |
| `核心来源=bin/ 编译产物（N 源文件 / M class）` | 跑的是你改的代码 | 正常 |
| `核心来源=jar 内置 class（降级）` | 跑的是 jar 里的旧代码 | 改动没生效 |

### 换了 jar 但行为没变

Paper 会把插件重映射到 `plugins/.paper-remapped/`，同名覆盖时偶尔会读到旧的 remap 结果。
停服后删掉 `plugins/.paper-remapped/`（或给新 jar 用带版本号的文件名）再启动。
启动层本身也优先从 `plugins/` 里按「插件名 + 版本号」找 jar，就是为了绕开这份副本；
如果它找不到，会在日志里提示 `[boot] 找不到插件 jar，无法读取 bin/ 载荷`。

### 关键路径在哪里

游戏内 `/lbc bin path` 会直接打印：数据目录、源码目录（`bin/`）、编译产物目录（`build/classes`）、
同步基准文件（`bin-state.txt`）。

## 命令与权限

### 权限

| 权限 | 默认 | 作用 |
|---|---|---|
| `litebrawl.admin` | op | `/maps`、`/map` 的准入（写在 `plugin.yml` 里，按命令生效）；**`/lbc` 的管理类子命令也校验它**（在 `RootCommand` 里逐个校验） |
| `litebrawl.hotfix` | op | 只用于 `/lbc hotfix ...`。它与 `litebrawl.admin` 分开，可以只给「管补丁」的人 |
| `litebrawl.bypass.build` | 否 | 永久允许绕过方块保护（临时建造用 `/lbc build`） |
| `litebrawl.bypass.lethal` | 否 | 免疫即死方块 |

`/lbc` 本身**不写命令级 permission**（写了会把玩家挡在 `/lbc lang` 之外）；
准入由 `RootCommand` 逐个子命令判定：`hotfix` 走 `litebrawl.hotfix`，其余管理类走 `litebrawl.admin`，
玩家命令（`/lbc lang`）不限。
`litebrawl.hotfix` 比 `litebrawl.admin` 更严一档：加载热更新 ≈ 给服务器装插件。

`litebrawl.bypass.build` 不会让你免疫即死方块，两者是分开的。

### 玩家命令

| 命令 | 别名 | 说明 |
|---|---|---|
| `/start` | | 进入战场 |
| `/shop` | | 打开商店（大厅可用） |
| `/stats [玩家]` | | 查看战绩 |
| `/top <kills\|level\|coins\|deaths>` | `/leaderboard`、`/lbboard` | 聊天版排行榜 |
| `/board` | `/boards`、`/rank` | 排行榜面板，左右键切换时间维度 |
| `/sb` | `/sidebar` | 开关侧边栏记分板 |
| `/team [create\|accept\|leave\|invite <玩家>]` | | 组队 |
| `/cosmetic [list\|equip <id>\|off <类型>]` | `/cos` | 管理已购买的外观 |
| `/spawn` | | 返回出生点（战斗中不可用） |
| `/vote [地图id]` | `/mapvote` | 给下一张地图投票 |
| `/play [服务器名]` | `/hub` | 通过代理跳服（需配置 `proxy`） |
| `/link` | `/bind` | 生成网页面板绑定码 |

### `/lbc` 子命令

根命令只有 `/lbc`（原版的 `/lb`、`/litebrawl` 在本版不存在）。
`/lbc` 与 `/lbc help` 打印帮助；帮助文案里的 `/litebrawl ...` 是上游遗留的写法，
实际前缀是 `/lbc`（这段文案在 `bin/.../command/RootCommand.java` 的 `help()` 里，可以直接改）。

| 子命令 | 说明 |
|---|---|
| `/lbc status` | 一次性看清状态：版本、存储、地图、在线/战场/假人、加成数、周期数据保留、TPS |
| `/lbc reload` | 重载配置（不重新编译代码，切换存储类型需要重启） |
| `/lbc coins give\|take\|set <玩家> <数量>` | 调整硬币 |
| `/lbc exp give\|take\|set <玩家> <数量>` | 调整经验 |
| `/lbc link <玩家名>` | 替玩家代发网页绑定码（离线也行） |
| `/lbc backup now\|list` | 完整备份（配置 + 数据库）/ 查看已有备份 |
| `/lbc build` | 开关建造模式（默认关闭，重启重置） |
| `/lbc bot spawn [数量]` / `clear` / `count` | 手动控制陪练假人 |
| `/lbc npc set <shop\|cosmetic\|board>` / `move` / `remove` / `name <名字>` / `skin <玩家>` / `list` | 功能 NPC（`board` 是排行榜 NPC；用法提示里只写了前两种） |
| `/lbc boost start <coins\|exp\|both> <秒> [倍率] [玩家,...]` | 开启加成 |
| `/lbc boost stop <coins\|exp\|both>` / `info` | 关闭 / 查看加成 |
| `/lbc boost schedule add <HH:mm> <coins\|exp\|both> <秒> [倍率]` / `list` / `remove <id>` | 每天定时加成 |
| `/lbc bin` = `/lbc bin status` | 载荷诊断：核心来源、同步结果、编译结果与诊断、保留的修改（`payload`、`diag` 是它的同义写法） |
| `/lbc bin sync` | 按 jar 重新同步 `bin/`（只同步、不编译；改过的文件不会被覆盖） |
| `/lbc bin path` | 数据目录 / 源码目录 / 编译产物 / 同步基准四个路径 |

需要 `litebrawl.hotfix` 的子命令（与 `litebrawl.admin` 分开授权）：

| 子命令 | 说明 |
|---|---|
| `/lbc hotfix list` | 列出已加载的补丁 |
| `/lbc hotfix info <id>` | 某个补丁覆盖了哪些键 |
| `/lbc hotfix check <文件>` | 只校验不加载（结构 / 签名 / 动作白名单 / 规则键判定） |
| `/lbc hotfix load <文件>` | 加载补丁 |
| `/lbc hotfix reload <id>` / `reloadall` | 重新加载 |
| `/lbc hotfix unload <id>` | 卸载并还原被覆盖的配置 |
| `/lbc hotfix export <id>` | 把当前覆盖导出成新补丁（固化数值） |
| `/lbc hotfix policy` / `keys` | 当前策略 / 可信公钥指纹 |

> Custom 版只支持声明式补丁（L1），带 `.class` 的代码补丁与 `cmd-as:` 一律被拒，
> 改配置也开不了（见[为什么代码补丁（L2）在 Custom 版被禁用](#为什么代码补丁l2在-custom-版被禁用)）。

`/lbc bin` 由启动层直接处理，所以即使核心没起来（编译失败、初始化异常）也能用它看诊断。

### 地图命令

需要 `litebrawl.admin`。

| 命令 | 说明 |
|---|---|
| `/maps create <目录名> <显示名>` | 把服务器里已存在的世界注册为地图 |
| `/maps list` / `/maps select <id>` / `/maps delete <id>` | 列出 / 切换 / 删除注册（不删世界文件） |
| `/map setspawn [地图id]` | 把脚下设为当前地图出生点 |
| `/map scan [半径]` | 重新扫描地图里已有的出生方块（只读，默认半径 160） |
| `/map info` | 当前地图信息 |
| `/map next` | 立刻切到下一张地图 |
| `/map bar set\|remove\|list <榜单>` | 全息排行榜 |

开图三步：`/maps create <目录名> <显示名>` → `/map setspawn` → `/map scan`。
地图必须是服务器目录里真实存在的世界文件夹，插件不会凭空生成。

## 常见问题与已知限制

**已知限制**

- **改代码只能冷重启。** 改 `bin/` 必须重启（重启时重新编译并装载）；`/lbc reload` 只重载配置，不重编译代码。
- **热更新只改数值，不改代码。** 声明式补丁（L1）可用；带 `.class` 的代码补丁（L2）在 Custom 版
  被强制禁用，改配置也开不了。理由见[为什么代码补丁被禁用](#为什么代码补丁l2在-custom-版被禁用)。
- **可改范围是 `com.litebrawl.*` 的业务代码。** 启动层（`com/litebrawl/boot/*`）和 `plugin.yml`
  不在载荷里，改不了；要改它们只能改源码重新打包。
- **编译在主线程做，启动会慢几秒。** 当前规模是 70 余个源文件 → 上百个 class，
  每次启动都要重新编译一遍（`build/classes` 每次清空）。这是启动成本，不是运行期成本。
- **新增的 `.java` 不属于随包文件。** 会参与编译，但每次启动都会打一行「不是本插件下发的」。
- **核心不是「已注册插件」。** `PluginManager.getPlugin("LiteBrawl-Custom")` 拿到的是启动层实例；
  第三方插件如果按插件实例/插件名做判断，需要留意这一层包装。
  事件监听、调度器、配置、数据目录都由启动层委托，正常玩法不受影响。
- **启动层是按 Paper 1.21.1 的 `Plugin` 接口实现的。** 升级 Paper 大版本时若接口新增方法，
  需要跟着补委托方法（构建期就会编译失败，是好事）。
- **同服装两套会互相干扰**：世界规则、地图轮换、网页端口都会冲突，只建议启用一套。
- **Paper remap 缓存**：同名 jar 覆盖时可能读到旧副本，见[排障](#换了-jar-但行为没变)。

**常见问题**

- *改完没生效？* 先确认重启了，再看日志是 `编译成功 + bin/ 编译产物` 还是 `编译失败 → 降级`。
- *升级会不会冲掉我的改动？* 不会，改过的文件会被保留；反过来它也收不到上游修复，需要手动合并。
- *能不能只用 JRE？* 服务器能跑、玩法能用，但改代码不生效（每次启动都降级到 jar 内置 class）。
- *能不能当原版用？* 可以，把 `custom-bin.enabled` 设为 `false`，但命令仍然是 `/lbc`、数据目录仍然是 Custom 版。
- *`/lbc help` 里为什么印着 `/litebrawl`？* 上游文案没改，属于可以拿来做第一次练手改动的地方。
- *多台服务器能共用一份 `bin/` 吗？* 不能，`bin/` 在各自的数据目录里，需要各自部署和修改。

## 从源码构建

需要 **JDK 21** 和 Maven。两个构建目标共用同一份源码，差别只有身份与载荷：

```bash
mvn -B package                # 标准版：target/LiteBrawl-<版本>.jar（无载荷、名字 LiteBrawl、/lb）
mvn -B package -Pcustom-bin   # Custom 版：target/LiteBrawl-Custom-<版本>.jar（带 lbc/payload 载荷、名字 LiteBrawl-Custom、/lbc）
```

- 两个 profile 各自声明资源目录：Custom 版额外把 `src/main/java`（排除 `com/litebrawl/boot/**`）
  复制到 jar 的 `lbc/payload/`，并使用 `src/custom/resources/plugin.yml` 作为身份。
- 切换 profile 建议带 `clean`：Maven 不会自动清掉另一种模式复制进 `target/classes` 的资源。
  即使忘了 clean 也不会把载荷混进标准版 jar——标准版在 jar 插件层显式排除了 `lbc/**`。
- `mvn test` 跑单元测试（只覆盖不依赖服务端运行时的纯逻辑）。

`tools/` 里是开发期用的离线校验脚本（不参与打包），主要有：

| 脚本 | 作用 |
|---|---|
| `YamlSmoke.java` | 校验 `config.yml` 结构与关键段 |
| `StorageCheck.java` / `SqlSmoke.java` | 校验 SQLite 列顺序、跑一遍读写往返 |
| `DbSeed.java` / `DbPurge.java` / `DbTables.java` / `DbCheck.java` | 造/清测试数据、看表结构 |
| `ChatFormatCheck.java` / `HealthCheck.java` | 离线渲染聊天格式与血量条 |
| `WebCheck.cjs` | 校验 `web/index.html` 的内联 JS 语法 |
| `rcon.ps1` | 极简 RCON 客户端，方便脚本化下发命令 |

## 项目结构

```
src/main/java/com/litebrawl/
├── boot/          启动层：BootPlugin（真插件）/ CoreBase（Plugin 委托）/ PayloadSync（同步）
│                  / SourceCompiler（javac）/ CoreClassLoader（子优先装载）/ LbcCommand（/lbc 路由）
├── LiteBrawlPlugin.java   核心入口（extends CoreBase，由 bin/ 编译产物提供）
├── game/ combat/ command/ data/ map/ board/ shop/ cosmetic/ team/ vote/      玩法与业务
├── bot/ npc/ boost/ web/ display/ ui/ chat/ scoreboard/ settings/ util/
src/main/resources/            config.yml / messages.yml / web/ （两版共用）
src/custom/resources/plugin.yml  Custom 版身份（名字、命令）
docs/                          设计与改造记录
tools/                         开发期离线校验脚本
```

设计细节与实现取舍见 `docs/` 下的记录（其中的文件/class 数量是当时的基线，会随版本变化）。

## 许可证

[MIT](LICENSE)。第三方依赖遵循各自协议，本项目只在编译期引用或打包分发：

| 依赖 | 用途 | 是否打包进 jar |
|---|---|---|
| Paper API | 服务端接口 | 否（`provided`） |
| Adventure / snakeyaml | 文本渲染 / YAML | 否（Paper 自带） |
| sqlite-jdbc | SQLite 驱动 | 是 |
| mysql-connector-j | MySQL 驱动 | 是 |
