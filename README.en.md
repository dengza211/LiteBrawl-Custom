# LiteBrawl-Custom

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-1.21.1-blue.svg)](https://papermc.io)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net)

> [中文文档](README.md) · English

**LiteBrawl-Custom is the "source-in-the-jar" build of [LiteBrawl](https://github.com/DengzaDev/LiteBrawl).**
The gameplay is identical, but the jar also ships the full business source tree. On startup the plugin
extracts it to `plugins/LiteBrawl-Custom/bin/`, compiles it with `javac`, and loads the result — so you can
edit the `.java` files on the server instead of rebuilding the jar. Its identity is separate from upstream:
plugin name `LiteBrawl-Custom`, data folder `plugins/LiteBrawl-Custom/`, and a single root command `/lbc`
(no `/lb`). Use it when you need to change game logic; if you only tune config values, use upstream.

The detailed guide (installation, editing, upgrades, troubleshooting, command reference) is in Chinese:
**[README.md](README.md)**. This page is a short English summary of the same facts.

## Requirements

| Item | Requirement |
|---|---|
| Server | Paper 1.21.1 |
| Java | **JDK 21 — not a JRE** (compilation happens inside the server process) |
| Database | SQLite (default) or MySQL (optional) |

With only a JRE the plugin still starts and plays normally, but it logs a "needs JDK 21" message and
falls back to the classes bundled in the jar, so your edits do nothing.

## Install

1. Stop the server (required when replacing an existing jar).
2. Put `LiteBrawl-Custom-<version>.jar` into `plugins/`.
3. Start the server with a JDK 21 runtime.
4. Check the log for the `javac 编译成功` line and `核心来源=bin/ 编译产物`.

First start creates `plugins/LiteBrawl-Custom/` containing `bin/` (source you may edit), `build/classes/`
(rebuilt every start), `bin-state.txt` (sync baseline), `bin-manifest.txt` (shipped sha256 list),
`config.yml`, `messages.yml`, `litebrawl.db`, `backups/`.

Upgrading from 1.0.4 may leave an old `HotFix/` folder behind. The hotfix mechanism was removed in
1.1.0, so it is never loaded and the console tells you it can be deleted — just remove it.

The web console listens on `127.0.0.1:8787`; the token is **not** printed to the log — read
`web.token` from `config.yml`.

## Coexistence with upstream

The plugin name, data folder and root command do not collide, so both jars can be loaded at once.
Do not run both as the active game on the same maps, though: both take over world rules, map rotation
and bots, keep separate player data, and both want port 8787. Enable only one of them.

## Editing code

- Edit `plugins/LiteBrawl-Custom/bin/com/litebrawl/**/*.java` (any editor, or point an IDE at `bin/`).
- **Restart the server to apply.** `/lbc reload` only reloads config; `/lbc bin sync` only re-syncs files.
  Neither one compiles.
- Verify: the log shows `javac 编译成功` plus `核心来源=bin/ 编译产物`, and `/lbc bin` reports the same.
  A quick first edit: change the title in `command/RootCommand.java#help()` and run `/lbc help` after restart.
- Restore official code: delete the file and restart (it is restored from the jar), or delete the whole
  `bin/` folder for a full re-extract. `custom-bin.enabled: false` in `config.yml` bypasses `bin/` entirely.
- Not editable: the startup layer (`com/litebrawl/boot/*`), `plugin.yml`, and `build/`.

## Updating (cold restart only)

This build does **not** support hotfixes. There is exactly one way to update:
**stop the server → replace the jar → start the server**.

- `/lbc reload` only re-reads `config.yml` / `messages.yml`; it never reloads already-loaded classes
  and never recompiles `bin/`.
- The old `plugins/LiteBrawl-Custom/HotFix/` folder is no longer loaded (the console tells you it can
  be deleted).
- The `/lbc hotfix` command is gone; typing it tells you to do a cold restart.

Editing your own `bin/` code follows the same route: edit the file → restart (the restart recompiles
and loads the new classes). `/lbc bin sync` only re-syncs files, `/lbc reload` only reloads config.

During startup, files you never modified are overwritten by the new version; files you modified are kept
and listed in the log. Files removed upstream are kept locally with a notice. The baseline is the
previously shipped content, so a kept file stays kept on later upgrades — which also means it will not
receive upstream fixes until you merge them manually. Extract the official sources from the new jar
(`jar xf ... lbc/payload`) and diff against `bin/` when you need to merge.

Why cold restarts only: the JVM cannot unload the compiled classes, and the real plugin instance is the
thin boot layer while the core is just an object it holds. Rebuilding the core in place would leave stale
listeners, scheduled tasks, database connections and world references behind — riskier than a restart.
The hotfix mechanism was removed entirely in 1.1.0 rather than kept as a half-working feature.

## Troubleshooting

| Log line | Meaning |
|---|---|
| `bin/ 同步完成（随包 N 个文件）：写入/升级覆盖/缺失补回/保留本地修改/无变化` | Sync summary |
| `升级覆盖: <path>` / `跳过（本地已修改，保留你的版本）: <path>` | Overwritten / kept |
| `文件缺失，已按随包版本补回: <path>` | Missing file restored from the jar |
| `<file>:<line>:<col> 错误: ...` | Compile error (max 40 reported), fix and restart |
| `bin/ 编译失败 → 本次启动使用 jar 内置 class` | Nothing you edited is active this run |
| `提示：服务器上改 bin/ 需要 JDK 21（不是 JRE）` | No `javac` in the runtime |
| `bin 版核心在 onEnable 阶段抛异常 → 回退到 jar 内置 class` | Compiled, then failed to initialise |
| `核心来源=bin/ 编译产物` / `核心来源=jar 内置 class（降级）` | Your code is / is not running |
| `本 jar 不含 bin/ 载荷（标准版）` | You installed the upstream jar, not this build |

If a jar swap appears to have no effect, stop the server and delete `plugins/.paper-remapped/`
(Paper's remap cache), or give the new jar a different file name.

## Commands

`/lbc`, `/maps` and `/map` require `litebrawl.admin` (default: op). The root command is `/lbc` only.

| Command | Purpose |
|---|---|
| `/lbc status` | Version, storage, maps, players, bots, boosts, TPS |
| `/lbc reload` | Reload config (no code recompile) |
| `/lbc coins\|exp give\|take\|set <player> <amount>` | Adjust currency / experience |
| `/lbc link <player>` | Issue a web-panel bind code |
| `/lbc backup now\|list` | Backup config + database / list backups |
| `/lbc build` | Toggle build mode (resets on restart) |
| `/lbc bot spawn [n]\|clear\|count` | Practice bots |
| `/lbc npc set\|move\|remove\|name\|skin\|list` | Functional NPCs |
| `/lbc boost start\|stop\|info\|schedule ...` | Coin/XP boosts |
| `/lbc bin` / `bin sync` / `bin path` | Payload diagnostics / re-sync / paths |
| `/maps create\|list\|select\|delete`, `/map setspawn\|scan\|info\|next\|bar` | Map management |

Player commands: `/start`, `/shop`, `/stats`, `/top`, `/board`, `/sb`, `/team`, `/cosmetic`, `/spawn`,
`/vote`, `/play`, `/link`.

## Known limitations

- Cold restart only: code changes need a restart (the restart recompiles and loads them).
- Only `com.litebrawl.*` is editable; the boot layer and `plugin.yml` ship inside the jar.
- Compilation runs on the main thread during startup, adding a few seconds.
- Added `.java` files are compiled but are not treated as shipped files (one warning per start).
- The core is not a registered plugin instance; `PluginManager.getPlugin(...)` returns the boot layer.
- The startup layer implements Paper 1.21.1's `Plugin` interface; a major Paper upgrade may require
  adding delegation methods.

## Build from source

```bash
mvn -B package                # target/LiteBrawl-<version>.jar        (upstream identity, no payload)
mvn -B package -Pcustom-bin   # target/LiteBrawl-Custom-<version>.jar (this build, with lbc/payload)
```

Both profiles build from the same sources; they differ only in identity and whether the payload is
included. Use `clean` when switching profiles.

## License

[MIT](LICENSE). Bundled third-party libraries keep their own licenses: sqlite-jdbc and
mysql-connector-j are shaded into the jar; Paper API, Adventure and snakeyaml are provided by the server.
