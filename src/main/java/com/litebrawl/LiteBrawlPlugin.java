package com.litebrawl;

import com.litebrawl.board.BoardPanelGui;
import com.litebrawl.board.BoardService;
import com.litebrawl.boot.CoreBase;
import com.litebrawl.boost.BoostService;
import com.litebrawl.backup.BackupService;
import com.litebrawl.bot.BotService;
import com.litebrawl.chat.LanguageService;
import com.litebrawl.chat.MessageService;
import com.litebrawl.cosmetic.CosmeticGui;
import com.litebrawl.display.DisplayService;
import com.litebrawl.cosmetic.CosmeticService;
import com.litebrawl.combat.CombatService;
import com.litebrawl.combat.AntiFarmService;
import com.litebrawl.combat.CombatTagService;
import com.litebrawl.command.RootCommand;
import com.litebrawl.compat.NoCheatPlusCompat;
import com.litebrawl.compat.GrimCompat;
import com.litebrawl.compat.PlatformScheduler;
import com.litebrawl.config.ConfigMerger;
import com.litebrawl.config.FeatureService;
import com.litebrawl.data.ProfileService;
import com.litebrawl.data.SqlStorage;
import com.litebrawl.data.Storage;
import com.litebrawl.extension.ExtensionManager;
import com.litebrawl.game.BountyService;
import com.litebrawl.game.GameService;
import com.litebrawl.game.InvisibilityArmorService;
import com.litebrawl.game.KitService;
import com.litebrawl.game.LethalBlockService;
import com.litebrawl.game.WorldBorderPearlService;
import com.litebrawl.game.ArrowService;
import com.litebrawl.game.AutoRespawnService;
import com.litebrawl.game.KillstreakService;
import com.litebrawl.game.LobbyService;
import com.litebrawl.game.MobCleanupService;
import com.litebrawl.game.ProtectionService;
import com.litebrawl.game.QuiverService;
import com.litebrawl.game.WeaponNameService;
import com.litebrawl.game.SettlementService;
import com.litebrawl.game.SpectateService;
import com.litebrawl.hotfix.HotfixLoader;
import com.litebrawl.hotfix.HotfixPolicy;
import com.litebrawl.listener.ChatListener;
import com.litebrawl.listener.CombatListener;
import com.litebrawl.listener.PlayerListener;
import com.litebrawl.listener.ProtectionListener;
import com.litebrawl.listener.ShopListener;
import com.litebrawl.map.MapService;
import com.litebrawl.map.MapWizardGui;
import com.litebrawl.map.RegionSnapshotService;
import com.litebrawl.map.RotationService;
import com.litebrawl.npc.NpcService;
import com.litebrawl.proxy.ProxyService;
import com.litebrawl.vote.VoteService;
import com.litebrawl.web.WebConfigServer;
import com.litebrawl.shop.ShopService;
import com.litebrawl.rules.BottleService;
import com.litebrawl.room.PrivateRoomService;
import com.litebrawl.room.PrivateRoomGui;
import com.litebrawl.replay.ReplayService;
import com.litebrawl.progress.ProgressionGui;
import com.litebrawl.progress.ProgressionService;
import com.litebrawl.duel.DuelService;
import com.litebrawl.scoreboard.ScoreboardService;
import com.litebrawl.settings.PersonalGui;
import com.litebrawl.settings.PlayerSettingsService;
import com.litebrawl.settings.SettingsGui;
import com.litebrawl.team.TeamService;
import com.litebrawl.ui.TabService;
import org.bukkit.command.PluginCommand;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * 插件核心（LiteBrawl-Custom）。
 *
 * <p>这里不再直接继承 {@code JavaPlugin}：真正的插件实例是 jar 里的
 * {@link com.litebrawl.boot.BootPlugin}，本类由它从 {@code bin/} 编译后装载，
 * 生命周期方法与 {@code getServer()/getConfig()/getLogger()/getDataFolder()} 等
 * 全部由 {@link CoreBase} 转交给启动器。</p>
 */
public final class LiteBrawlPlugin extends CoreBase {

    private RootCommand rootCommand;
    private Settings settings;
    private FeatureService features;
    private ExtensionManager extensions;
    private Storage storage;

    private ProfileService profiles;
    private ProgressionService progression;
    private MapService maps;
    private RegionSnapshotService regions;
    private MapWizardGui mapWizard;
    private KitService kits;
    private WeaponNameService weaponNames;
    private QuiverService quivers;
    private CombatService combat;
    private GameService game;
    private WorldBorderPearlService worldBorderPearls;
    private com.litebrawl.game.BuildModeService buildMode;
    private LethalBlockService lethalBlocks;
    private BountyService bounty;
    private RotationService rotation;
    private TeamService teams;
    private PrivateRoomService privateRooms;
    private DuelService duels;
    private ReplayService replays;
    private ProtectionService protection;
    private MessageService messages;
    /** 语言中枢：语言文件、玩家语言、旧配置文案迁移。 */
    private LanguageService languages;
    private CosmeticService cosmetics;
    private TabService tab;
    private LobbyService lobby;
    private CosmeticGui cosmeticGui;
    private NpcService npcs;
    private BotService bots;
    private MobCleanupService mobCleanup;
    private CombatTagService combatTag;
    private AntiFarmService antiFarm;
    private ProxyService proxy;
    private VoteService votes;
    private WebConfigServer web;
    private boolean firstRun;
    private ArrowService arrows;
    private BoostService boost;
    private BottleService bottles;
    private DisplayService display;
    private PlayerSettingsService playerSettings;
    private SettingsGui settingsGui;
    private PersonalGui personalGui;
    private PrivateRoomGui privateRoomGui;
    private ProgressionGui progressionGui;
    private ShopService shop;
    private com.litebrawl.shop.CosmeticShopService cosmeticShop;
    private BoardService boards;
    private BackupService backups;
    private BoardPanelGui boardPanel;
    private ScoreboardService sidebar;
    private boolean placeholderStarted;
    /** 一局闭环：连杀阶梯 / 自动再进场 / 战斗结算 / 观战。 */
    private KillstreakService killstreak;
    private AutoRespawnService autoRespawn;
    private SettlementService settlement;
    private SpectateService spectate;
    /** 热更新加载器（默认关闭，配置开关在 config.yml 的 hotfix 段）。 */
    private HotfixLoader hotfixes;
    /** 当前的热更新策略快照（档位、白名单、公钥）。 */
    private HotfixPolicy hotfixPolicy;

    @Override
    public void onEnable() {
        boolean firstInstall = !new java.io.File(getDataFolder(), "config.yml").exists();
        this.firstRun = firstInstall;
        saveDefaultConfig();
        migrateHotfixSafety();
        mergeDefaultConfig();
        this.settings = new Settings(this);
        this.features = new FeatureService(this);
        this.extensions = new ExtensionManager(this);

        this.storage = new SqlStorage(this, settings);
        try {
            storage.init();
        } catch (Exception ex) {
            getLogger().severe("数据库初始化失败，LiteBrawl 将被禁用: " + ex.getMessage());
            ex.printStackTrace();
            getServer().getPluginManager().disablePlugin(host());
            return;
        }

        this.profiles = new ProfileService(this);
        this.progression = new ProgressionService(this);
        this.maps = new MapService(this);
        this.regions = new RegionSnapshotService(this);
        this.mapWizard = new MapWizardGui(this);
        this.kits = new KitService(this);
        this.weaponNames = new WeaponNameService(this);
        this.quivers = new QuiverService(this);
        this.combat = new CombatService(this);
        // 一局闭环的四个服务先于 GameService 建好：GameService 的死亡/重生回调会用到它们
        this.killstreak = new KillstreakService(this);
        this.autoRespawn = new AutoRespawnService(this);
        this.settlement = new SettlementService(this);
        this.spectate = new SpectateService(this);
        this.game = new GameService(this);
        this.worldBorderPearls = new WorldBorderPearlService(this);
        this.buildMode = new com.litebrawl.game.BuildModeService(this);
        this.lethalBlocks = new LethalBlockService(this);
        this.bounty = new BountyService(this);
        this.rotation = new RotationService(this);
        this.teams = new TeamService(this);
        this.privateRooms = new PrivateRoomService(this);
        this.duels = new DuelService(this);
        this.replays = new ReplayService(this);
        this.protection = new ProtectionService(this);
        this.languages = new LanguageService(this);
        this.messages = new MessageService(this);
        // 文案在后面的 load() 里就会被用到（NPC 名牌、排行榜标题），先把语言装好
        this.languages.load();
        this.cosmetics = new CosmeticService(this);
        this.tab = new TabService(this);
        this.lobby = new LobbyService(this);
        this.cosmeticGui = new CosmeticGui(this);
        this.npcs = new NpcService(this);
        this.bots = new BotService(this);
        this.mobCleanup = new MobCleanupService(this);
        this.combatTag = new CombatTagService(this);
        this.antiFarm = new AntiFarmService(this);
        this.proxy = new ProxyService(this);
        this.votes = new VoteService(this);
        this.web = new WebConfigServer(this);
        this.arrows = new ArrowService(this);
        this.boost = new BoostService(this);
        this.bottles = new BottleService(this);
        this.display = new DisplayService(this);
        this.playerSettings = new PlayerSettingsService(this);
        this.settingsGui = new SettingsGui(this);
        this.personalGui = new PersonalGui(this);
        this.privateRoomGui = new PrivateRoomGui(this);
        this.progressionGui = new ProgressionGui(this);
        this.shop = new ShopService(this);
        this.cosmeticShop = new com.litebrawl.shop.CosmeticShopService(this);
        this.boards = new BoardService(this);
        this.boardPanel = new BoardPanelGui(this);
        this.backups = new BackupService(this);
        this.sidebar = new ScoreboardService(this);

        maps.load();
        // 外观必须先于商店加载：商店里引用了 cosmetics.items 的 id
        cosmetics.load();
        shop.load();
        cosmeticShop.load();
        boards.load();
        npcs.load();
        npcs.start();
        profiles.startAutoSave();

        registerListeners();
        registerCommands();
        extensions.start();

        quivers.start();
        boards.start();
        sidebar.start();
        lethalBlocks.start();
        rotation.start();
        tab.start();
        display.start();
        startWeb();
        startPeriodCleanup();
        backups.start();
        boost.start();
        bottles.start();
        mobCleanup.start();
        bots.start();
        privateRooms.start();
        replays.start();
        // 赏金内存治理：5 分钟扫一次，清掉 30 分钟没人动的赏金（N5）
        bounty.start();
        // 热更新：策略先建好，再按开关决定要不要扫 HotFix/ 目录（默认关，目录都不建）
        this.hotfixPolicy = HotfixPolicy.from(this);
        this.hotfixes = new HotfixLoader(this, hotfixPolicy);
        hotfixes.autoLoad();
        applyWorldRules();
        startPlaceholderApi();

        getLogger().info("LiteBrawl 已启用 · 存储=" + storage.describe());
        getLogger().info("更新方式：改代码改 bin/ 下的 .java 后重启（冷重启）；"
                + "热更新默认关闭，放好公钥后用 /lbc hotfix load <文件> 手动加载"
                + "（加载热更新 ≈ 给服务器装插件，先看 /lbc hotfix policy）");
        warnLegacyHotFixFolder();
        if (maps.active().isEmpty()) {
            getLogger().warning("还没有配置任何地图。使用 /maps create <目录名> <显示名> 开始。");
        }
        if (firstInstall) {
            printFirstRunGuide();
        }
    }

    /**
     * 旧版本留下的 {@code HotFix/} 目录：<b>只提示，不删</b>。
     *
     * <p>目录还在说明这台服务器升级前用过热更新。1.1.1 起热更新要求签名，
     * 里面的旧补丁没有 {@code hotfix.sig}，strict / balanced 档会被拒绝；
     * 但目录是服主的文件，插件不替他删。</p>
     */
    private void warnLegacyHotFixFolder() {
        java.io.File legacy = new java.io.File(getDataFolder(), "HotFix");
        if (!legacy.isDirectory()) {
            return;
        }
        java.io.File[] patches = legacy.listFiles((dir, name) ->
                name.toLowerCase(java.util.Locale.ROOT).endsWith(".hotfix"));
        int count = patches == null ? 0 : patches.length;
        if (count <= 0) {
            return;
        }
        getLogger().warning("检测到 " + count + " 个旧热更新补丁（" + legacy.getAbsolutePath()
                + "）：1.1.1 起热更新默认要求签名，这些补丁不会被加载。"
                + "如仍要使用，请用 HotfixSigner 重新签名；否则可以自己删掉整个目录。");
    }

    /**
     * 周期榜数据定期清理：日 / 周 / 月 / 年榜每期每个玩家一行，不清理就会无限膨胀。
     *
     * <p>启动时先异步清一次，之后每 6 小时一次。保留天数每次现读配置，
     * 所以 {@code /lbc reload} 改完立即生效；设为 0 表示不清理。</p>
     */
    private void startPeriodCleanup() {
        Runnable purge = () -> {
            int keepDays = settings.periodRetentionDays();
            if (keepDays <= 0) {
                return;
            }
            int removed = storage.purgeOldPeriods(keepDays);
            if (removed > 0) {
                getLogger().info("已清理 " + removed + " 条过期的周期榜数据（保留最近 " + keepDays + " 天）");
            }
        };
        PlatformScheduler.runAsync(this, purge);
        long ticks = 6L * 60 * 60 * 20;
        PlatformScheduler.runAsyncTimer(this, ticks, ticks, purge);
    }

    /** 网页配置服务：首次启动自动生成 token，并在本机尝试打开浏览器。 */
    private void startWeb() {
        if (!settings.webEnabled()) {
            return;
        }
        String token = settings.webToken();
        if (token == null || token.isBlank()) {
            getConfig().set("web.token", java.util.UUID.randomUUID().toString().replace("-", ""));
            saveConfig();
            settings.reload();
        }
        web.start();
        // 不把 token 打进日志：贴日志求助、传控制台截图都会外泄。
        // 要用的人自己从 config.yml / web.token 文件里取。
        getLogger().info("配置管理页面: " + web.baseUrl() + "/?token=<见 config.yml 的 web.token>");
        if (firstRun && settings.webOpenBrowser()) {
            try {
                // 首次自动打开浏览器时仍然带 token（否则页面打不开），
                // 代价是进浏览器历史；想避免就把 web.open-browser 关掉。
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(web.url()));
            } catch (Throwable ignored) {
                // 服务器没有图形界面时打开浏览器会失败，忽略即可
            }
        }
    }

    /** 首次安装时打印一份上手清单，顺便写一份 txt 到插件目录。 */
    private void printFirstRunGuide() {
        String[] lines = {
                "",
                "========================================",
                " LiteBrawl 首次安装 · 三步开玩",
                "========================================",
                " 1) 把地图世界文件夹放进服务端根目录",
                " 2) /maps create <文件夹名> <显示名>",
                " 3) /map setspawn   然后   /map scan",
                "",
                " 可选：",
                "   /map bar set <榜单>   在脚下生成全息榜（左键/右键切时间维度）",
                "   /lbc npc set shop     在脚下生成商店 NPC",
                "   /lbc boost start coins 600 2   开 10 分钟双倍硬币",
                "   /lbc status           随时查看运行状态",
                "",
                " 更新方式：",
                "   改代码 → 编辑 bin/ 下的 .java → 重启（冷重启）",
                "   改数值 → 热更新补丁（默认关闭，见 config.yml 的 hotfix 段）",
                "   /lbc reload 只重读 config.yml / messages.yml，不重载已加载的类",
                "",
                " 配置都在 plugins/LiteBrawl-Custom/ 下：",
                "   config.yml    主配置（装备/经济/地图/假人/外观…）",
                "   messages.yml  播报文案",
                "   详细说明见插件目录的 README.md",
                "========================================",
        };
        for (String line : lines) {
            getLogger().info(line);
        }
        writeQuickStartFile();
    }

    private void writeQuickStartFile() {
        java.io.File target = new java.io.File(getDataFolder(), "快速上手.txt");
        if (target.exists()) {
            return;
        }
        try {
            java.nio.file.Files.writeString(target.toPath(), String.join(System.lineSeparator(),
                    "LiteBrawl 快速上手",
                    "",
                    "1. 把地图世界文件夹放进服务端根目录（和 world 同级）",
                    "2. /maps create <文件夹名> <显示名>",
                    "3. /map setspawn        站到出生点执行",
                    "4. /map scan            扫描地图里已有的绿宝石块作为出生点",
                    "5. 玩家进服点大厅的下界之星开始",
                    "",
                    "常用命令：",
                    "  /lbc status                     运行状态",
                    "  /map bar set kills_week         生成击杀周榜（左键/右键切维度）",
                    "  /lbc npc set shop               生成商店 NPC",
                    "  /lbc boost start coins 600 2    双倍硬币 10 分钟",
                    "",
                    "更新方式：改代码改 bin/ 下的 .java 后重启（冷重启）；",
                    "  改数值用热更新补丁（默认关闭，见 config.yml 的 hotfix 段）",
                    "  /lbc reload 只重读 config.yml / messages.yml，不重载已加载的类",
                    "",
                    "详细配置项见 config.yml 里的中文注释。"
            ), java.nio.charset.StandardCharsets.UTF_8);
            getLogger().info("已生成 " + target.getName());
        } catch (java.io.IOException ex) {
            getLogger().warning("写快速上手文件失败: " + ex.getMessage());
        }
    }

    @Override
    public void onDisable() {
        NoCheatPlusCompat.clearAll();
        stopPlaceholderApi();
        if (extensions != null) {
            extensions.stop();
        }
        // 延迟任务与观战状态先清：插件卸载后调度器就没了，留下的定时任务会变成「幽灵传送」
        if (autoRespawn != null) {
            autoRespawn.cancelAll();
        }
        if (spectate != null) {
            spectate.cancelAll();
        }
        if (settlement != null) {
            settlement.clearAll();
        }
        if (killstreak != null) {
            killstreak.clearAll();
        }
        if (backups != null) {
            backups.stop();
        }
        if (tab != null) {
            tab.stop();
        }
        if (web != null) {
            web.stop();
        }
        if (bottles != null) {
            bottles.stop();
        }
        if (boost != null) {
            boost.stop();
        }
        if (display != null) {
            display.stop();
        }
        if (mobCleanup != null) {
            mobCleanup.stop();
        }
        if (bots != null) {
            bots.stop();
        }
        if (privateRooms != null) {
            privateRooms.stop();
        }
        if (replays != null) {
            replays.stop();
        }
        if (combatTag != null) {
            combatTag.clearAll();
        }
        if (npcs != null) {
            npcs.stop();
            npcs.removeAll();
        }
        if (teams != null) {
            teams.clearAll();
        }
        if (protection != null) {
            protection.clearAll();
        }
        if (rotation != null) {
            rotation.stop();
        }
        if (bounty != null) {
            bounty.stop();
            bounty.clearAll();
        }
        if (lethalBlocks != null) {
            lethalBlocks.stop();
        }
        if (quivers != null) {
            quivers.stop();
        }
        if (boards != null) {
            boards.shutdown();
        }
        if (sidebar != null) {
            sidebar.stop();
        }
        if (combat != null) {
            combat.clearAll();
        }
        if (profiles != null) {
            profiles.shutdown();
        }
        if (hotfixes != null) {
            // 停服前把热更新撤掉：只还原内存配置，绝不重建运行时——
            // 这一步会重启八个已经 stop() 掉的调度器，服务端还会拒绝给已禁用的插件注册任务（H2）。
            // 单独 try：无论这里出什么事，都不能拦住下面的 storage.close()
            try {
                hotfixes.shutdown();
            } catch (Exception ex) {
                getLogger().warning("撤销热更新失败（继续关闭数据库）: " + ex.getMessage());
            }
        }
        if (storage != null) {
            try {
                storage.close();
            } catch (Exception ex) {
                getLogger().warning("关闭数据库连接失败: " + ex.getMessage());
            }
        }
    }

    /**
     * /lbc reload：重读磁盘配置 + 重建运行时组件。
     *
     * <p>{@code reloadConfig()} 会把配置对象换成从磁盘重读的<b>新实例</b>，热更新写进旧实例的
     * 覆盖会全部消失，而加载器里还记着那些补丁（界面上仍显示「已加载、覆盖 N 项」）。
     * 所以重读之后、重建运行时之前先让加载器把覆盖重放一遍，保证「说生效的就是真生效的」（H1）。</p>
     *
     * @return 重放的配置键数（0 表示没有热更新覆盖配置）
     */
    public int reload() {
        reloadConfig();
        mergeDefaultConfig();
        // 必须在 reloadRuntime() 之前：运行时组件重建时读的是内存配置，覆盖得已经就位
        int replayed = hotfixes == null ? 0 : hotfixes.reapplyAfterConfigReload();
        reloadRuntime();
        // 档位与白名单是运行时配置项：reload 之后立刻按新配置重新判定
        refreshHotfixPolicy();
        if (replayed > 0) {
            getLogger().info("[热更新] 重读配置后已重放 " + replayed + " 项补丁覆盖（"
                    + hotfixes.loadedIds().size() + " 个补丁仍在加载中）");
        }
        return replayed;
    }

    /**
     * 重新读一次热更新策略（档位、开关、白名单、公钥）。
     *
     * <p>服主改完 config.yml 执行 {@code /lbc reload} 就切换档位，不用发新 jar。</p>
     */
    public void refreshHotfixPolicy() {
        if (hotfixes == null) {
            return;
        }
        this.hotfixPolicy = HotfixPolicy.from(this);
        hotfixes.setPolicy(hotfixPolicy);
    }

    /**
     * 只把覆盖写进内存配置，<b>不</b>重建运行时。
     *
     * <p>热更新加载器分两步走：写配置（{@code writeConfigOverrides}）和重建运行时
     * （{@link #reloadRuntime()}）分开，这样「撤销补丁」和「重读配置后重放覆盖」可以只动内存。
     * 停服路径上重建运行时会重启已停止的调度器，那是必须避免的（H2）。</p>
     *
     * <p>值写 {@code null} 表示删掉这个键（{@code ConfigurationSection#set(path, null)} 即移除）。</p>
     *
     * <p><b>只给热更新加载器用</b>：它自己记账（哪个键被哪个补丁压着）。绕开加载器直接调这里，
     * 账本会对不上，卸载补丁时就会还原错值。</p>
     */
    public void writeConfigOverrides(java.util.Map<String, Object> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            return;
        }
        for (java.util.Map.Entry<String, Object> entry : overrides.entrySet()) {
            getConfig().set(entry.getKey(), entry.getValue());
        }
    }

    /** 只重建运行时组件，不重读磁盘（网页保存后 / reload 走这条）。 */
    public void reloadRuntime() {
        settings.reload();
        features.load();
        if (extensions != null && !features.extensionsEnabled()) {
            extensions.stop();
        }
        // 语言先加载：后面的组件重建时会立刻开始发消息，文本要已经就位
        languages.load();
        messages.load();
        cosmetics.load();
        shop.load();
        cosmeticShop.load();
        // 直接改 maps.yml 后 /lbc reload 原来不生效（只有网页保存那条路会额外 load），
        // 同一个文件两条路径行为不同（D10）
        maps.load();
        boards.reload();
        sidebar.restart();
        rotation.restart();
        tab.restart();
        display.restart();
        boost.restart();
        bottles.restart();
        mobCleanup.restart();
        bots.restart();
        applyWorldRules();
    }

    /**
     * 切换当前地图后的收尾：应用世界规则，并把所有在线玩家送回新地图的大厅。
     *
     * <p>手动 {@code /maps select} 原来只改了 activeId、不传送任何人，
     * 玩家会留在旧世界，看起来就像"切图没生效"。这条统一由这里处理。</p>
     */
    public void afterMapSwitch() {
        afterMapSwitch(null, maps.activeId());
    }

    public void afterMapSwitch(String previousMapId, String currentMapId) {
        applyWorldRules();
        bots.onMapSwitch();
        // 先杀掉所有旧 NPC，再按源地图相对出生点的位置在新地图重建
        npcs.onMapSwitch(previousMapId, currentMapId);
        // 切图会把人全部送回大厅：所有按玩家维度的一局状态在这里一并作废
        autoRespawn.cancelAll();
        spectate.cancelAll();
        settlement.clearAll();
        // 跨世界切图会同时发送出生点周围大量区块包。每 4 人一批、隔 2 tick 传送，
        // 避免几十名玩家在同一 tick 触发网络突发，降低客户端 Connection reset。
        java.util.List<org.bukkit.entity.Player> online =
                new java.util.ArrayList<>(getServer().getOnlinePlayers());
        online.removeIf(player -> privateRooms != null && privateRooms.isInRoom(player));
        int batchSize = GrimCompat.teleportBatchSize();
        long lastDelay = 0L;
        for (int i = 0; i < online.size(); i++) {
            org.bukkit.entity.Player player = online.get(i);
            long delay = mapSwitchTeleportDelay(i, batchSize);
            lastDelay = Math.max(lastDelay, delay);
            PlatformScheduler.runEntityLater(this, player, Math.max(1L, delay), () -> {
                if (player.isOnline()) {
                    game.prepareLobby(player);
                }
            });
        }
        long resetDelay = 20L;
        if (online.isEmpty()) {
            game.startQueued();
        } else {
            long queuedDelay = Math.max(1L, lastDelay) + 2L;
            PlatformScheduler.runLater(this, queuedDelay, game::startQueued);
            resetDelay = queuedDelay + 12L;
        }
        scheduleRegionReset(previousMapId, resetDelay);
    }

    /** 切图跨世界传送的分批延迟：默认每 4 人一批，批次间隔 2 tick。 */
    static long mapSwitchTeleportDelay(int playerIndex) {
        return mapSwitchTeleportDelay(playerIndex, 4);
    }

    static long mapSwitchTeleportDelay(int playerIndex, int batchSize) {
        return (Math.max(0, playerIndex) / (long) Math.max(1, batchSize)) * 2L;
    }

    private void scheduleRegionReset(String mapId, long delayTicks) {
        if (mapId == null || mapId.isBlank()) {
            return;
        }
        var map = maps.byId(mapId).orElse(null);
        if (map == null || !map.regionResetEnabled() || !regions.hasSnapshot(map.id())) {
            return;
        }
        PlatformScheduler.runLater(this, Math.max(20L, delayTicks), () ->
                regions.resetMapAsync(map, result -> {
                    if (!result.success()) {
                        getLogger().warning("旧地图 " + map.id()
                                + " 自动区域重置失败: " + result.message());
                    }
                }));
    }

    /**
     * 把 {@code world.*} 配置应用到**插件注册的地图世界**。
     *
     * <p>昼夜更替 = {@code doDaylightCycle}，天气轮换 = {@code doWeatherCycle}；
     * 两个都默认关闭，让地图保持静态（时间不走、天气不变），保证每局环境一致。
     * 只作用于 {@link MapService#all()} 里登记过的世界：原来遍历 {@code getWorlds()}
     * 会把同一台服务器上的生存世界一起冻住时间（D3）。</p>
     */
    public void applyWorldRules() {
        getServer().setDefaultGameMode(org.bukkit.GameMode.ADVENTURE);
        boolean dayNight = settings.dayNightCycle();
        boolean weather = settings.weatherCycle();
        for (org.bukkit.World world : getServer().getWorlds()) {
            if (!maps.isMapWorld(world)) {
                continue;
            }
            world.setDifficulty(org.bukkit.Difficulty.EASY);
            world.setGameRule(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE, dayNight);
            world.setGameRule(org.bukkit.GameRule.DO_WEATHER_CYCLE, weather);
            worldBorderPearls.apply(world);
        }
    }

    private void registerListeners() {
        var manager = getServer().getPluginManager();
        manager.registerEvents(new ProtectionListener(this), this);
        manager.registerEvents(new PlayerListener(this), this);
        manager.registerEvents(new CombatListener(this), this);
        manager.registerEvents(new InvisibilityArmorService(this), this);
        manager.registerEvents(worldBorderPearls, this);
        manager.registerEvents(new ChatListener(this), this);
        manager.registerEvents(new ShopListener(this), this);
        manager.registerEvents(mapWizard, this);
        manager.registerEvents(cosmeticShop, this);
        // 即死方块换回原游戏模式要听重生事件（D14）
        manager.registerEvents(lethalBlocks, this);
        manager.registerEvents(teams, this);
        manager.registerEvents(cosmeticGui, this);
        manager.registerEvents(npcs, this);
        manager.registerEvents(bots, this);
        manager.registerEvents(mobCleanup, this);
        manager.registerEvents(arrows, this);
        manager.registerEvents(boardPanel, this);
        manager.registerEvents(boards, this);
        manager.registerEvents(display, this);
        manager.registerEvents(bottles, this);
        manager.registerEvents(settingsGui, this);
        manager.registerEvents(personalGui, this);
        manager.registerEvents(privateRoomGui, this);
        manager.registerEvents(progressionGui, this);
        // 结算面板（settlement.mode = GUI 时才有界面，点击一律取消）
        manager.registerEvents(settlement.gui(), this);
    }

    private void registerCommands() {
        RootCommand root = new RootCommand(this);
        this.rootCommand = root;
        // 按 plugin.yml 里声明的命令注册：标准版是 litebrawl(+lb)，Custom 版是 lbc。
        // 不再写死命令名，改 plugin.yml 就够了。
        for (String name : getDescription().getCommands().keySet()) {
            PluginCommand command = getCommand(name);
            if (command == null) {
                getLogger().warning("plugin.yml 中缺少命令注册: " + name);
                continue;
            }
            command.setExecutor(root);
            command.setTabCompleter(root);
        }
    }

    /** 根命令执行器。启动层用它把 {@code /lbc <子命令>} 转发进来。 */
    @Override
    public RootCommand rootCommand() {
        return rootCommand;
    }

    private void startPlaceholderApi() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        try {
            Class.forName("com.litebrawl.integration.PlaceholderHook")
                    .getMethod("start", LiteBrawlPlugin.class)
                    .invoke(null, this);
            placeholderStarted = true;
            getLogger().info("PlaceholderAPI 占位符已注册: %litebrawl_<key>%");
        } catch (Throwable ex) {
            getLogger().warning("PlaceholderAPI 接入失败: " + ex.getMessage());
        }
    }

    /**
     * 旧版模板默认 auto-load=true。升级到安全版本时自动关闭一次，
     * 用户确认后仍可手动改回 true。
     */
    private void migrateHotfixSafety() {
        if (getConfig().getBoolean("hotfix.security-reviewed", false)) {
            return;
        }
        if (getConfig().getBoolean("hotfix.auto-load", false)) {
            getConfig().set("hotfix.auto-load", false);
            getLogger().warning("检测到旧版热更新自动加载配置，出于安全考虑已自动关闭；"
                    + "确认文件可信后可手动改回 hotfix.auto-load: true");
        }
        getConfig().set("hotfix.security-reviewed", true);
        saveConfig();
    }

    /** 版本升级时把发行包中新增的配置键补进现有文件，不覆盖用户值。 */
    private void mergeDefaultConfig() {
        java.io.File file = new java.io.File(getDataFolder(), "config.yml");
        try (InputStream defaults = getResource("config.yml")) {
            ConfigMerger.Result result = ConfigMerger.mergeMissing(file, defaults, getConfig());
            if (result.added() > 0) {
                getLogger().info("config.yml 已自动合并 " + result.added()
                        + " 个新增配置项，原文件备份为 " + result.backup().getFileName());
            }
        } catch (IOException ex) {
            getLogger().warning("自动合并 config.yml 失败: " + ex.getMessage());
        }
    }

    private void stopPlaceholderApi() {
        if (!placeholderStarted) {
            return;
        }
        try {
            Class.forName("com.litebrawl.integration.PlaceholderHook")
                    .getMethod("stop")
                    .invoke(null);
        } catch (Throwable ex) {
            getLogger().warning("注销 PlaceholderAPI 扩展失败: " + ex.getMessage());
        }
        placeholderStarted = false;
    }

    public Settings settings() {
        return settings;
    }

    public FeatureService features() {
        return features;
    }

    public ExtensionManager extensions() {
        return extensions;
    }

    public Storage storage() {
        return storage;
    }

    /** 热更新加载器（默认关闭；用法见 {@code /lbc hotfix policy}）。 */
    public HotfixLoader hotfixes() {
        return hotfixes;
    }

    /** 当前的热更新策略快照（档位、白名单、公钥指纹）。 */
    public HotfixPolicy hotfixPolicy() {
        return hotfixPolicy;
    }

    public ProfileService profiles() {
        return profiles;
    }

    public ProgressionService progression() {
        return progression;
    }

    public MapService maps() {
        return maps;
    }

    public RegionSnapshotService regions() {
        return regions;
    }

    public MapWizardGui mapWizard() {
        return mapWizard;
    }

    public KitService kits() {
        return kits;
    }

    public WeaponNameService weaponNames() {
        return weaponNames;
    }

    public QuiverService quivers() {
        return quivers;
    }

    public CombatService combat() {
        return combat;
    }

    public GameService game() {
        return game;
    }

    public WorldBorderPearlService worldBorderPearls() {
        return worldBorderPearls;
    }

    public com.litebrawl.game.BuildModeService buildMode() {
        return buildMode;
    }

    public ShopService shop() {
        return shop;
    }

    public com.litebrawl.shop.CosmeticShopService cosmeticShop() {
        return cosmeticShop;
    }

    public BoardService boards() {
        return boards;
    }

    public BoardPanelGui boardPanel() {
        return boardPanel;
    }

    public ScoreboardService sidebar() {
        return sidebar;
    }

    public KillstreakService killstreak() {
        return killstreak;
    }

    public AutoRespawnService autoRespawn() {
        return autoRespawn;
    }

    public SettlementService settlement() {
        return settlement;
    }

    public SpectateService spectate() {
        return spectate;
    }

    public BountyService bounty() {
        return bounty;
    }

    public RotationService rotation() {
        return rotation;
    }

    public TeamService teams() {
        return teams;
    }

    public PrivateRoomService privateRooms() {
        return privateRooms;
    }

    public DuelService duels() {
        return duels;
    }

    public ReplayService replays() {
        return replays;
    }

    public ProtectionService protection() {
        return protection;
    }

    public MessageService messages() {
        return messages;
    }

    public LanguageService languages() {
        return languages;
    }

    /**
     * 插件 jar 本身（语言文件要从 jar 里枚举并释放）。
     *
     * <p>Custom 版的核心不是 {@link org.bukkit.plugin.java.JavaPlugin}，拿不到 protected 的
     * {@code getFile()}，所以走启动器那一层暴露的 jar。</p>
     */
    public java.io.File pluginJar() {
        return host().pluginJar();
    }

    public CosmeticService cosmetics() {
        return cosmetics;
    }

    /** 即死方块服务（玩家退出时要清掉临时切换的游戏模式，N11）。 */
    public LethalBlockService lethalBlocks() {
        return lethalBlocks;
    }

    public TabService tab() {
        return tab;
    }

    public LobbyService lobby() {
        return lobby;
    }

    public CosmeticGui cosmeticGui() {
        return cosmeticGui;
    }

    public NpcService npcs() {
        return npcs;
    }

    public BotService bots() {
        return bots;
    }

    public CombatTagService combatTag() {
        return combatTag;
    }

    public AntiFarmService antiFarm() {
        return antiFarm;
    }

    public ProxyService proxy() {
        return proxy;
    }

    public VoteService votes() {
        return votes;
    }

    public WebConfigServer web() {
        return web;
    }

    public ArrowService arrows() {
        return arrows;
    }

    public DisplayService display() {
        return display;
    }

    public BackupService backups() {
        return backups;
    }

    public BoostService boost() {
        return boost;
    }

    public PlayerSettingsService playerSettings() {
        return playerSettings;
    }

    public SettingsGui settingsGui() {
        return settingsGui;
    }

    public PersonalGui personalGui() {
        return personalGui;
    }

    public PrivateRoomGui privateRoomGui() {
        return privateRoomGui;
    }

    public ProgressionGui progressionGui() {
        return progressionGui;
    }
}
