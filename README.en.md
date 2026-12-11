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

Upgrading from 1.0.4 may leave an old `HotFix/` folder behind. Since 1.1.1 the hotfix mechanism is
back, but it is **disabled by default** (`hotfix.enabled: false`), and old patches are rejected
because they carry no signature — the console reports how many old patches need re-signing (it
never deletes them). If you do not want hotfixes, just remove the whole `HotFix/` folder.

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

## Updating: code via `bin/`, values via hotfix

> **This build has two update routes, and they cover different things:**
>
> | What you want to change | Route | Restart? |
> |---|---|---|
> | **Code logic** (reward formulas, announcements, rule checks) | Edit the `.java` files under `bin/` | **Yes** — the restart recompiles and loads them |
> | **Config values** (bounty, kits, durations, temporary events) | A hotfix patch (`.hotfix`) | No |
>
> - Hotfixes support **declarative patches (L1) only**: config overrides plus notifications.
>   **Code patches (L2, packages containing `.class`) are force-disabled in LiteBrawl-Custom**,
>   and no config setting can turn them back on.
> - `/lbc reload` only re-reads `config.yml` / `messages.yml`; it never reloads already-loaded classes
>   and never recompiles `bin/`.
> - `/lbc bin sync` only re-syncs files; `/lbc hotfix` is the hotfix management entry point
>   (requires the `litebrawl.hotfix` permission).

### Why code patches (L2) are disabled in the Custom build

Three things stack up:

1. **A third class source.** The Custom build already has two sources of core classes: the `bin/`
   compilation output (child-first) and the jar's built-in classes (fallback backup). A patch module
   carrying `.class` could make three versions of the core coexist at runtime, while
   `CoreClassLoader`'s hard rule is "throw `ClassNotFoundException`, never fall back to the old core".
   Two loading semantics mixed together are extremely hard to debug.
2. **Classes cannot be unloaded → unload would be fake.** The JVM cannot unload a loaded class.
   A patch `unload` can only restore config while the code keeps running in memory — that is exactly
   the "shows as unloaded, still running" illusion. The Custom build already documents
   "classes cannot be unloaded → changing code requires a restart" as a hard limit, so it should not
   open another door that cannot honour that guarantee.
3. **Duplicated functionality.** Custom's `bin/` already covers "change the code": edit, restart,
   done. Adding runtime class loading would leave server owners unable to tell whether their `bin/`
   edit actually took effect.

So the split is fixed: **in Custom, change code through `bin/` (cold restart); hotfixes only change
values and temporary events.**

Whether this is the Custom build is decided by the **class loader and the superclass chain**
(`CoreClassLoader` / `CoreBase`) — **not** by `custom-bin.enabled` in `config.yml`, because that is
a server-owner-editable setting and server owners who upgraded from Custom to the standard build
still have `custom-bin.enabled: true` on disk, which would cause a false verdict. So even with
`hotfix.level: permissive` and `hotfix.allow-code-patches: true`, code patches are rejected here.

### How to use hotfixes

Hotfixes are **disabled by default** (`hotfix.enabled: false`). To enable them:

1. Generate an Ed25519 key pair; put the public key in
   `plugins/LiteBrawl-Custom/hotfix-keys.txt` (one base64 public key per line).
2. Set `hotfix.enabled: true` in `config.yml` (leave `hotfix.load-on-start` at `false` for now).
3. Drop the patch package into `plugins/LiteBrawl-Custom/HotFix/`, then run
   `/lbc hotfix check <file>` to validate it before loading.
4. Load it with `/lbc hotfix load <file>`; `/lbc hotfix policy` shows the active policy and
   trusted keys.

A patch package is a zip containing a `hotfix.yml` manifest, for example:

```yaml
id: double-bounty
api: 2
enabled: true
kind: rules          # only "rules" is supported in the Custom build
rules:
  bounty.base: "+15" # temporarily raise the bounty
actions:
  - "broadcast:<gold>[Event]</gold> <gray>Double bounty is on</gray>"
auto-disable-after: 3600   # auto-unload and restore after one hour
```

See [`docs/hotfix.md`](docs/hotfix.md) for the full guide.

> Note: notification actions (`broadcast:` / `title:` / `msg:` …) take their text from the patch
> itself and **do not go through the language files**, so they are single-language. On a
> multi-language server, send one action per language.

Editing your own `bin/` code follows the cold-restart route: edit the file → restart (the restart
recompiles and loads the new classes). `/lbc bin sync` only re-syncs files, `/lbc reload` only
reloads config.

During startup, files you never modified are overwritten by the new version; files you modified are kept
and listed in the log. Files removed upstream are kept locally with a notice. The baseline is the
previously shipped content, so a kept file stays kept on later upgrades — which also means it will not
receive upstream fixes until you merge them manually. Extract the official sources from the new jar
(`jar xf ... lbc/payload`) and diff against `bin/` when you need to merge.

Why a cold restart for code: the JVM cannot unload the compiled classes, and the real plugin instance is the
thin boot layer while the core is just an object it holds. Rebuilding the core in place would leave stale
listeners, scheduled tasks, database connections and world references behind — riskier than a restart.
Hotfixes only touch config values; they can never reach already-loaded classes.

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

`/maps` and `/map` require `litebrawl.admin` (default: op), as do the admin subcommands of `/lbc`
(checked per subcommand in `RootCommand`). `/lbc` itself carries **no command-level permission** —
that would lock players out of `/lbc lang`; player commands are unrestricted.
`/lbc hotfix ...` requires `litebrawl.hotfix` (default: op), kept separate from `litebrawl.admin`
so you can delegate "patch management" on its own. The root command is `/lbc` only.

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

Hotfix subcommands (permission `litebrawl.hotfix`):
`/lbc hotfix list | info <id> | check <file> | load <file> | reload <id> | reloadall |
unload <id> | export <id> | policy | keys`.

> This build supports declarative patches (L1) only: packages containing `.class` and `cmd-as:`
> actions are always rejected, no config setting changes that
> (see [Why code patches (L2) are disabled in the Custom build](#why-code-patches-l2-are-disabled-in-the-custom-build)).

Player commands: `/start`, `/shop`, `/stats`, `/top`, `/board`, `/sb`, `/team`, `/cosmetic`, `/spawn`,
`/vote`, `/play`, `/link`.

## Known limitations

- Code changes need a cold restart: edit `bin/` then restart (the restart recompiles and loads them).
- Hotfixes only change values, never code. Declarative patches (L1) work; code patches (L2, packages
  containing `.class`) are force-disabled in the Custom build and no config setting re-enables them.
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
