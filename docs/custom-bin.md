# LiteBrawl-Custom：bin 分发版设计

> 分支 `custom-bin`（工作树 `.worktrees/custom-bin`，基线 `dff4c24`）。
> 目标：让服主能改插件的**整份 Java 代码**，改完不用重新打包；不修改的话，升级插件时这些代码跟着新版本走。

---

## 1. 一句话结论

机制跑通：jar 里带一份源码载荷 → 启动时同步到 `plugins/LiteBrawl-Custom/bin/` → `javac` 现场编译 → 子优先类加载器装载成"核心"，由 jar 里的薄启动器托管生命周期。三个关键验证都在真实 Paper 1.21.1 服务端上跑过（日志见第 6 节）：

| 验证 | 结果 |
| --- | --- |
| 首次安装：解压 59 个源文件 → 编译 84 个 class → 核心从 bin 加载 → `/lbc` 可用 | 通过 |
| 改 `bin/` 里一个文件 → 重启 → 改动生效 | 通过（`/lbc help` 文案变化） |
| 升级：未改文件被新版覆盖、已改文件被保留并有日志 | 通过（同一份 jar 里两种情形同时出现） |
| 编译失败 → 诊断到「文件:行:列」→ 降级 jar 内置 class → 服务器照常启动 | 通过 |
| 标准版构建目标（无载荷、身份 `LiteBrawl`、`/lb`） | 通过 |

---

## 2. 选型：为什么必须是「薄启动器 + 核心」

### 2.1 Bukkit 挡在前面的三个事实

1. **主类在 `onEnable` 之前就已经从 jar 里加载并实例化了。** `plugin.yml` 的 `main` 由 `PluginClassLoader` 在加载期解析，`onEnable` 只是回调。所以"换掉主类"这条路不存在。
2. **同一个插件名不能注册两次。** 想让 `bin/` 里编译出来的类变成"真正的插件实例"，没有官方入口；`JavaPlugin` 的 `init(...)`、`setEnabled(...)` 都是包级私有，只能反射硬改。这条路能走，但一旦 Paper 改内部结构就整段崩，且插件在 `PluginManager` 里没有身份，`disablePlugin()`、命令命名空间、`getCommand()` 全都要另想办法。
3. **类加载器是单向的。** 启动器（父加载器，jar）**看不见** bin 里编译出来的类（子加载器）。所以"父持有子类型的 getter"编译得过、运行期 `NoClassDefFoundError`。

第 3 条决定了切法：所有互相引用的服务类必须待在**同一个**加载器里（bin），启动器只能用 `Object` / 接口跟它们说话。

### 2.2 采用的切法

```
jar（被 Bukkit 加载的一侧）                      bin/ 编译产物（子加载器）
┌──────────────────────────────┐                ┌────────────────────────────────┐
│ plugin.yml  main=BootPlugin   │                │ com.litebrawl.LiteBrawlPlugin  │  ← 原主类，改成 extends CoreBase
│ com.litebrawl.boot.*          │                │ com.litebrawl.<所有服务>       │  59 个源文件
│   BootPlugin   (真 JavaPlugin)│──反射实例化──▶ │                                │
│   CoreBase     (Plugin 委托)  │◀──static 绑定──│ extends CoreBase               │
│   PayloadSync / SourceCompiler│                │ onEnable() / onDisable()       │
│   CoreClassLoader / LbcCommand│                └────────────────────────────────┘
│ com.litebrawl.*.class（降级备份）│
└──────────────────────────────┘
```

- **`BootPlugin`**：唯一真实的 `JavaPlugin`，`plugin.yml` 的 `main`。职责只有"同步 → 编译 → 装载 → 兜底"。
- **`CoreBase`**：核心的父类，实现 `org.bukkit.plugin.Plugin`，**全量委托**给 `BootPlugin`（`getDataFolder/getConfig/getLogger/getServer/saveDefaultConfig/getResource/getPluginMeta/getCommand/isEnabled/getLifecycleManager/...`，方法集是照 paper-api 1.21.1 的 `javap` 输出逐个实现的）。
- **核心 `com.litebrawl.LiteBrawlPlugin`**：原来的主类，只改了一行 `extends JavaPlugin` → `extends CoreBase`。

这样做的收益是**改动面极小**：49 个文件里 143 处对 `LiteBrawlPlugin` 的引用**一行都不用动**，40 余处 `getScheduler().runTaskTimer(plugin, ...)` 也不用动——因为 `CoreBase` 实现了 `Plugin`，核心对象仍然可以当 `plugin` 用。

### 2.3 代价（Bukkit 层面的真实限制）

| 代价 | 说明 | 处理 |
| --- | --- | --- |
| 核心不是"已注册插件" | `PluginManager.getPlugin("LiteBrawl-Custom")` 返回的是 `BootPlugin`；核心只是借用它的数据目录/日志/配置 | `CoreBase` 全量委托，日志前缀对外仍是 `[LiteBrawl-Custom]` |
| `disablePlugin(core)` 会抛异常 | `JavaPluginLoader` 只认 `JavaPlugin` | 核心的内存库初始化失败分支改成 `disablePlugin(host())`（1 行） |
| 事件归属 | 监听器以核心对象为 `Plugin` 注册 | 实测 `registerEvents` 只检查 `plugin.isEnabled()`，委托后为 true，事件正常送达（第 6 节探针验证）；`onDisable` 里主动 `HandlerList.unregisterAll(core)` + `cancelTasks(core)` |
| 类不能卸载 | bin 的类加载器无法在 JVM 内销毁 | **改代码必须重启**，不做假热重载（见第 8 节） |
| `getCommand()` | 命令注册在 `BootPlugin` 名下 | `CoreBase.getCommand()` 直接转给启动器 |

> 如果哪天 Paper 收紧了 `registerEvents` 的检查（例如要求插件在 `PluginManager` 里有登记），退路是把 `LiteBrawlPlugin.registerListeners()` 里的 18 处 `this` 换成 `host()`，其余不变。这是刻意留的唯一耦合点。

---

## 3. 目录结构与打包

### 3.1 jar 内

```
plugin.yml                                  ← 启动层是 main
com/litebrawl/boot/*.class                  ← 启动层（10 个类）
com/litebrawl/**/*.class                    ← 降级备份（和 bin 编译产物同源，84 个）
lbc/payload/com/litebrawl/**/*.java         ← 载荷：59 个源文件（不含 boot/）
config.yml / messages.yml / web/            ← 资源照旧
```

### 3.2 服务器上

```
plugins/LiteBrawl-Custom-1.0.4-Release.jar
plugins/LiteBrawl-Custom/
├── bin/                     ← 服主改这里（com/litebrawl/... 树）
├── bin-manifest.txt         ← 本次随 jar 下发的 sha256 清单（只读，用来核对）
├── bin-state.txt            ← 同步基准：上一次随包下发的哈希 + 被保留下来的本地修改
├── build/classes/           ← 每次启动清空重编，不给人改
├── config.yml / messages.yml / maps.yml / litebrawl.db ...
```

### 3.3 构建

```bash
mvn clean package -Pcustom-bin     # → target/LiteBrawl-Custom-1.0.4-Release.jar（带载荷）
mvn clean package                  # → target/LiteBrawl-1.0.4-Release.jar（标准版，无载荷）
```

切换 profile 时建议带 `clean`（Maven 不会自动清掉另一种模式复制进 `target/classes` 的资源）。即使忘了 clean 也没关系：标准版 profile 在 `maven-jar-plugin` 层面显式 `<exclude>lbc/**</exclude>`，所以"先构建 custom 再构建 standard"不会把载荷混进标准版 jar（这一点实测过，见 6.6）。

`pom.xml` 里两个 profile 各自声明 `<resources>`（基础 `build` 里不放，避免列表重复合并）：

- `standard`（默认激活）：名字 `LiteBrawl`、命令 `litebrawl`(+`lb`)、无载荷；
- `custom-bin`：`src/custom/resources/plugin.yml`（名字 `LiteBrawl-Custom`、只注册 `lbc`）+ 共用资源 + `src/main/java`（去掉 `com/litebrawl/boot/**`）→ `lbc/payload`。

两个 jar 用的是**同一份源码**，区别只有身份（`name`/命令）与有没有载荷，因此可以拿来直接对比行为。

---

## 4. 同步与升级算法

### 4.1 三个哈希

| 名字 | 来源 | 含义 |
| --- | --- | --- |
| `ship` | 当前 jar 里 `lbc/payload/` 条目的 SHA-256 | 这一版下发的样子 |
| `prev` | `bin-state.txt` 里 `shipped <hash> <path>` | **上一次**下发的样子（同步基准） |
| `local` | 磁盘上 `bin/<path>` 的 SHA-256 | 服主手上现在的内容 |

### 4.2 判定表

| 条件 | 动作 | 日志 |
| --- | --- | --- |
| `local` 不存在 | 写入 `ship` | `文件缺失，已按随包版本补回` |
| `local == ship` | 不动（连 mtime 都不碰） | 无 |
| `prev == null` 且 `local != ship` | 保留 | `已存在且与随包版本不同，保留不动（不是本插件下发的）` |
| `local == prev` | 覆盖成 `ship` | `升级覆盖: <path>` |
| `local != prev` | 保留 | `跳过（本地已修改，保留你的版本）: <path>` |

额外规则：

- 上游删掉的文件**不删本地**，只提示一次（`新版本不再包含 X，本地文件已保留`）——防止把服主复制粘贴过的文件连带删掉；
- 判定表跑完后，`bin-state.txt` 整体滚动为**本次** jar 的哈希表（`shipped` = 新版本，`kept` = 当前被保留文件的本地哈希）。

### 4.3 为什么不会把"用户改过"误判成"版本升级"

关键点：**基准始终是"上一次下发"，不是"上一次磁盘状态"**。

- 被保留的文件，其 `shipped` 记录会被更新成**新版本**的哈希，而 `local` 仍是服主的版本。下次再来一版：`local != ship` 且 `local != prev` → 继续保留。不会因为"上一轮我把它算作已保留"就误覆盖。
- 服主如果把文件改回官方内容（`local == ship`），下一轮就自动恢复成"跟版本走"。
- `kept` 里额外记一份本地哈希，只用于**抑制重复日志**（同一个错误内容不会每次启动都刷一行 WARN），不参与判定。

### 4.4 清单从哪来（一个刻意的取舍）

需求里写的是"随 jar 带一份文件哈希清单"。本实现**不在构建期生成清单文件**，而是启动时对 jar 里的 `lbc/payload/` 条目直接算 SHA-256，并把它写成 `bin-manifest.txt` 给人看。

原因：这台机器的 `~/.m2` 里只有 `clean/compiler/deploy/install/jar/resources/shade/surefire/site` 这些插件，`maven-antrun-plugin`、`exec-maven-plugin` 都没有缓存，构建期做 checksum 需要联网拉插件。而"对 jar 里真实字节算哈希"本来就和 jar 一一对应——一份构建期生成的清单反而可能与实际打包内容漂移。真要构建期清单，联网后加一个 `antrun` 的 `<checksum>` 任务即可，判定逻辑不用改。

---

## 5. 失败与降级

启动阶段是一条**逐级下降**的阶梯，任何一级失败都不会让服务器起不来：

```
1. 同步 bin/          ──失败──▶ 用现有 bin/ 继续（日志 WARN）
2. javac 编译         ──失败──▶ 打印「文件:行:列 错误」→ 走 4
   ├ javac 不存在（JRE）──▶ 明确提示"需要 JDK 21" → 走 4
3. 实例化 + onEnable  ──异常──▶ 撤销该实例的监听器/任务 → 走 4
4. jar 内置 class      ──异常──▶ 插件保持启用但玩法不可用，日志 SEVERE + 栈
```

- 编译诊断按 `Diagnostic` 逐条取 `source/lineNumber/columnNumber`，最多打 40 条，其余汇总行数；`/lbc bin` 里也能看到同样的清单。
- 第 4 步失败时**不 disable 插件**：保持启用，`/lbc bin` 可以现场查原因（"插件 disable 掉"反而让人没法在游戏里查）。服务器本身照常跑完 `Done`。

---

## 6. 真实验证（Paper 1.21.1，JDK 21，独立测试服副本）

环境：`D:\a-code\litebrawl\test-server` 的完整副本（894 MB，含 `libraries/`、`cache/`、世界），端口改 25577、RCON 25599，避免和共享测试服撞端口。命令一律走 RCON，日志取自 `logs/latest.log`。

### 6.1 首次安装（干净目录）

```
[17:57:32] [LiteBrawl-Custom] [boot] 载荷来源 jar: LiteBrawl-Custom-1.0.4-Release.jar
[17:57:32] [LiteBrawl-Custom] [bin] 首次解压 59 个文件到 ...\plugins\LiteBrawl-Custom\bin
[17:57:32] [LiteBrawl-Custom] [bin] bin/ 同步完成（随包 59 个文件）：写入 59，升级覆盖 0，缺失补回 0，保留本地修改 0，无变化 0
[17:57:36] [LiteBrawl-Custom] [bin] javac 编译成功：59 个源文件 → 84 个 class，用时 3728 ms
[17:57:37] [LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=bin/ 编译产物（59 源文件 / 84 class） · 用时 4316 ms
[17:57:37] [Server thread/INFO]: Done (27.977s)! For help, type "help"
```

`/lbc bin`（RCON 回显）：

```
[bin] 插件: LiteBrawl-Custom 1.0.4-Release · 根命令 /lbc
[bin] 核心来源: bin/ 编译产物（59 源文件 / 84 class）
[bin] 编译: 成功 · javac=可用 · 59 源文件 / 84 class · 3728 ms
```

### 6.2 改代码 → 重启生效

改 `bin/com/litebrawl/command/RootCommand.java` 的帮助标题（`LiteBrawl` → `LiteBrawl-Custom 改代码测试 v2（最终 jar）`）：

```
[17:58:22] [LiteBrawl-Custom] [bin] 跳过（本地已修改，保留你的版本）: com/litebrawl/command/RootCommand.java
[17:58:22] [LiteBrawl-Custom] [bin] bin/ 同步完成（随包 59 个文件）：写入 0，升级覆盖 0，缺失补回 0，保留本地修改 1，无变化 58
[17:58:26] [LiteBrawl-Custom] [bin] javac 编译成功：59 个源文件 → 84 个 class，用时 4497 ms
[17:58:27] [LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=bin/ 编译产物（59 源文件 / 84 class）
```

`lbc help` 回显（去色后）：`—— LiteBrawl-Custom 改代码测试 v2（最终 jar） ——` → 改动生效。

### 6.3 升级同步：未改覆盖 + 已改保留（同一次启动）

造一个"新版本 jar"：只改动 `com/litebrawl/LiteBrawlPlugin.java`（改一行启用日志），`RootCommand.java` 保持原样——也就是"服主改过的那个文件，新版本也带着它"。替换 jar 后重启：

```
[17:52:14] [LiteBrawl-Custom] [bin] 升级覆盖: com/litebrawl/LiteBrawlPlugin.java
[17:52:14] [LiteBrawl-Custom] [bin] bin/ 同步完成（随包 59 个文件）：写入 0，升级覆盖 1，缺失补回 0，保留本地修改 1，无变化 57
[17:52:14] [LiteBrawl-Custom] [bin] 以下文件保留了你的修改，升级不会覆盖: com/litebrawl/command/RootCommand.java
[17:52:19] [LiteBrawl-Custom] LiteBrawl 已启用 · 新版本标记 v2 · 存储=SQLite ...
```

- 覆盖侧：磁盘上 `LiteBrawlPlugin.java` 已含新版本内容，且**运行中的核心打印了 v2 标记**（不只是文件被替换，是真的编译进去了）；
- 保留侧：磁盘上 `RootCommand.java` 仍是服主的 `改代码测试 v1`，`/lbc help` 仍输出 v1 文案。

### 6.4 编译失败 → 行号诊断 + 降级

把 `bin/com/litebrawl/chat/MessageService.java` 第 70 行的一个逗号删掉：

```
[17:53:07] [LiteBrawl-Custom] [bin] 跳过（本地已修改，保留你的版本）: com/litebrawl/chat/MessageService.java
[17:53:08] [LiteBrawl-Custom] [ERROR] [bin] com/litebrawl/chat/MessageService.java:70:26 错误: ')' or ',' expected
[17:53:08] [LiteBrawl-Custom] [ERROR] [bin] com/litebrawl/chat/MessageService.java:70:59 错误: ';' expected
[17:53:08] [LiteBrawl-Custom] [ERROR] [bin] bin/ 编译失败 → 本次启动使用 jar 内置 class。按上面列出的「文件:行号」改好 bin/ 里的源码，重启即可。
[17:53:09] [LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=jar 内置 class（降级） · 用时 1547 ms
[17:53:09] [Server thread/INFO]: Done (19.155s)! For help, type "help"
```

`/lbc bin` 同样能读到这两条诊断 + `编译: 失败/跳过 · javac=可用 · 59 源文件 / 0 class · 821 ms`。

### 6.5 附带验证

```
# 文件被删 → 补回（删掉 bin/com/litebrawl/util/Msg.java 后重启）
[17:54:14] [bin] 文件缺失，已按随包版本补回: com/litebrawl/util/Msg.java
[17:54:18] [bin] javac 编译成功：60 个源文件 → 85 个 class，用时 4147 ms

# 事件真的能送达"以核心身份注册"的监听器（临时探针，仅存在于测试服 bin/）
[17:54:34] [LiteBrawl-Custom] [probe] 事件已送达核心注册的监听器: lbc status

# 标准版：无载荷、身份 LiteBrawl、/lb 可用、/lbc 不存在
[17:55:58] [LiteBrawl] Enabling LiteBrawl v1.0.4-Release
[17:55:58] [LiteBrawl] [bin] 本 jar 不含 bin/ 载荷（标准版），直接使用 jar 内置 class
[17:55:59] [LiteBrawl] LiteBrawl 已启用 · 存储=SQLite ...\plugins\LiteBrawl\litebrawl.db
（RCON）lb status → 正常输出状态面板；lbc status → Unknown or incomplete command
```

探针是**临时**的：只写进测试服的 `plugins/LiteBrawl-Custom/bin/`，用完后已删除并重启复位，没有进仓库。

### 6.6 交付版 jar 复验（构建脚本最后两处改动之后）

最后一轮只改了两处：同步阶段加了运行时异常兜底、标准版在 jar 插件层排除 `lbc/**`。两个交付 jar 都重新跑过一次：

```
# custom：保留上次修改 → 重新编译 → 从 bin 加载（用的是挂在测试服里的交付 jar）
[18:01:17] [LiteBrawl-Custom] [bin] bin/ 同步完成（随包 59 个文件）：写入 0，升级覆盖 0，缺失补回 0，保留本地修改 1，无变化 58
[18:01:21] [LiteBrawl-Custom] [bin] javac 编译成功：59 个源文件 → 84 个 class，用时 4455 ms
[18:01:22] [LiteBrawl-Custom] LiteBrawl-Custom 已启用 · 核心来源=bin/ 编译产物（59 源文件 / 84 class）
[18:01:22] [Server thread/INFO]: Done (34.095s)! For help, type "help"
（lbc help）—— LiteBrawl-Custom 改代码测试 v2（最终 jar） ——

# standard：无载荷、身份 LiteBrawl、/lb 正常
[18:02:15] [LiteBrawl] Enabling LiteBrawl v1.0.4-Release
[18:02:15] [LiteBrawl] [bin] 本 jar 不含 bin/ 载荷（标准版），直接使用 jar 内置 class
[18:02:17] [LiteBrawl] LiteBrawl 已启用 · 核心来源=jar 内置 class（标准版） · 用时 1850 ms
（lb status）—— LiteBrawl 状态 —— / 版本：1.0.4-Release
```

jar 内容核对（`先 custom 后 standard`、故意不 clean）：

```
LiteBrawl-Custom-1.0.4-Release.jar  payload=59  boot=10
LiteBrawl-1.0.4-Release.jar         payload=0   boot=10
```

---

## 7. 服主怎么改代码

1. **改哪里**：`plugins/LiteBrawl-Custom/bin/` 下的 `.java`，目录结构就是包名（`bin/com/litebrawl/game/GameService.java`）。用任何编辑器都行，IDE 直接把这个目录当源码根也可以。
2. **改完怎么生效**：`/lbc bin` 确认路径 → **重启服务器**（`stop` 或直接重启进程）。`/lbc reload` 只重载配置，不会重新编译代码。
3. **看有没有生效**：启动日志里应该有
   `[bin] javac 编译成功：N 个源文件 → M 个 class` 和 `核心来源=bin/ 编译产物`；
   如果写错了，会看到 `文件:行:列 错误: ...`，改好再重启即可，服务器不会因此起不来。
4. **`/lbc bin` 子命令**：
   - `/lbc bin`（= `status`）：载荷目录、本次同步结果、编译结果、核心来源、失败原因；
   - `/lbc bin sync`：重新按 jar 同步一次（只同步、不编译；被改过的文件不会被覆盖）；
   - `/lbc bin path`：三个关键路径。
5. **哪些坑**：
   - **需要 JDK 21，不是 JRE。** 只有 JRE 时日志会明确写"需要 JDK 21"，并自动用 jar 内置 class 启动，服务器照常跑，但你的修改不生效。校验方式：控制台没有 `javac 编译成功` 这一行。
   - **改过的文件不会被升级覆盖。** 想拿到新版实现（例如上游修了 bug），要手动把该文件恢复到官方内容——`bin-manifest.txt` 里有官方哈希，或者删掉该文件后 `/lbc bin sync` 让插件补回官方版本。
   - **删文件 = 会被补回**（当成"丢了"处理）。真想删一个类，得同时改掉引用它的代码，并把该文件内容改成空壳/或者接受它被补回。
   - **不要同时装原版 LiteBrawl 和 LiteBrawl-Custom**：两者都会接管世界规则、地图轮换、数据库，行为会互相打架（命令虽然不冲突，`/lb` 只属于原版）。
   - **升级请用新文件名**（版本号不同）。Paper 会把插件重映射到 `plugins/.paper-remapped/`，同名覆盖时偶尔会读到旧的 remap 结果；怀疑缓存时删掉 `plugins/.paper-remapped/` 再启动。启动层优先从 `plugins/` 里按"插件名 + 版本号"找 jar，就是为了绕开 remap 副本。
   - **帮助文案还写着 `/litebrawl ...`**（上游原文）。它在 `bin/com/litebrawl/command/RootCommand.java` 的 `help()` 里，正好可以拿来做第一次练手改动。
6. **配置项**（`config.yml`）：

   ```yaml
   custom-bin:
     enabled: true    # false = 完全不碰 bin/，直接跑 jar 内置 class（等于标准模式，排障用）
     compile: true    # false = 只同步不编译
     release: '21'    # 编译目标，与 pom 的 maven.compiler.release 一致
   ```

---

## 8. 未完成、差距与风险

**没做到的：**

1. **没有真正的热重载。** JVM 不能卸载已加载的类，重编译后只能重启。硬做"新 ClassLoader + 重建全部服务"会留下旧监听器、旧定时任务、旧数据库连接和旧 world 引用，比重启危险得多，所以没做。
2. **载荷只有 Java 源码**，不含 `config.yml`/`messages.yml`/`web/`。那些本来就在数据目录里可直接改，放进载荷反而会和"首次生成配置"的逻辑打架。
3. **构建期哈希清单没做**（缺 antrun/exec 插件且离线），改为运行时对 jar 条目算哈希，清单写到 `bin-manifest.txt`。
4. **`/lb` 兼容开关没做。** 需求是"如果要保留就做成配置项默认关闭"；实际做法是 Custom 版只注册 `lbc`，`lb`/`litebrawl` 完全留给上游，标准版则照旧保留 `/lb`。既然两个插件名不同、本就不该同装，加一个默认关闭的开关只会多一条能踩的雷。
5. **`bin` 版的 `onEnable` 抛异常时的回退是"尽力而为"**：会撤销核心注册的监听器和定时任务再重试 jar 版，但已打开的数据库连接/已绑定的网页端口若在 `onDisable` 前就崩，可能残留到进程结束（服务器重启即清）。

**与"整份代码可改"的差距（诚实版）：**

- 可改的是 `com.litebrawl.*` 下 59 个文件——也就是业务代码的全部。**不可改**的是 `com.litebrawl.boot.*`（启动层，10 个类）和 `plugin.yml`：前者是脚手架，后者决定插件身份，二者都属于"要改就得重新打包"的部分。
- 核心不是 `JavaPlugin`，凡是"必须是已注册插件"的能力都不可用：`PluginManager.disablePlugin(core)`、按插件名查 `getPlugin()`、`plugin.yml` 之外的命令动态注册（这些在现有代码里没有用到，`disablePlugin` 那处已改）。

**风险：**

- `CoreBase` 的委托面是照着 paper-api **1.21.1** 的 `Plugin` 接口实现的。升级 Paper 大版本时若 `Plugin` 新增抽象方法，启动层会编译失败（这是好事：构建期就暴露），需要补一两个委托方法。
- 事件注册依赖"`registerEvents` 只检查 `isEnabled()`"。已在 1.21.1 实测通过；若未来收紧，退路见 2.3 节最后一段。
- `bin/` 的编译在主线程做，59 个文件约 3.6–4.5 秒（含 javac 冷启动）。这是启动时间成本，不是运行期成本。
- 后续和缺陷修复分支合并时，本分支只碰了 5 个文件（`pom.xml`、`plugin.yml`、`config.yml`、`LiteBrawlPlugin.java`、`RootCommand.java`，其中后两个各改几行）+ 新增两个目录（`src/main/java/com/litebrawl/boot/`、`src/custom/`），冲突面很小。`LiteBrawlPlugin.java` 的三处改动是：`extends CoreBase`、`disablePlugin(host())`、命令注册改为按 `plugin.yml` 遍历并暴露 `rootCommand()`。

---

## 9. 附：本次改动的文件清单

| 文件 | 性质 |
| --- | --- |
| `src/main/java/com/litebrawl/boot/BootPlugin.java` | 新增：薄启动器（同步/编译/装载/降级/`/lbc` 路由） |
| `src/main/java/com/litebrawl/boot/CoreBase.java` | 新增：`Plugin` 全量委托 + 静态宿主绑定 |
| `src/main/java/com/litebrawl/boot/PayloadSync.java` | 新增：载荷解压、差分同步、状态滚动 |
| `src/main/java/com/litebrawl/boot/SourceCompiler.java` | 新增：`javax.tools` 编译、classpath 收集、诊断 |
| `src/main/java/com/litebrawl/boot/CoreClassLoader.java` | 新增：子优先加载 `com.litebrawl.*` |
| `src/main/java/com/litebrawl/boot/LbcCommand.java` | 新增：`/lbc bin` 与转发到核心 |
| `src/main/java/com/litebrawl/boot/BinOptions.java` | 新增：启动层配置读取 |
| `src/custom/resources/plugin.yml` | 新增：Custom 版身份（`LiteBrawl-Custom` + 只注册 `lbc`） |
| `src/main/resources/plugin.yml` | 改 1 行：`main: com.litebrawl.boot.BootPlugin` |
| `src/main/resources/config.yml` | 追加 `custom-bin:` 三个配置项 |
| `src/main/java/com/litebrawl/LiteBrawlPlugin.java` | 改 3 处：`extends CoreBase`、`disablePlugin(host())`、命令注册按 `plugin.yml` + `rootCommand()` |
| `src/main/java/com/litebrawl/command/RootCommand.java` | 改 2 处：`implements TabExecutor`、`case "lbc"` |
| `pom.xml` | 两个构建 profile + 载荷资源配置 |
| `.gitignore` | 加 `.volatile/`（本地验证用测试服副本） |
