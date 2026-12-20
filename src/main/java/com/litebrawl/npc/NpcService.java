package com.litebrawl.npc;

import com.litebrawl.LiteBrawlPlugin;
import com.litebrawl.compat.PlatformScheduler;
import com.litebrawl.map.LiteMap;
import com.litebrawl.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 功能 NPC：站在地图里的盔甲架，头上顶着玩家皮肤，右键打开对应界面。
 *
 * <p>/lb npc set shop|cosmetic 在脚下创建，/lb npc skin <玩家> 换皮肤，
 * /lb npc remove 删掉最近的，全部持久化在 npcs.yml。</p>
 */
public final class NpcService implements Listener {

    private static final String TAG_PREFIX = "litebrawl:npc:";

    public enum NpcType {
        SHOP("shop", "物品商店"),
        COSMETIC("cosmetic", "外观商城"),
        BOARD("board", "排行榜");

        public String defaultName() {
            return label;
        }

        private final String id;
        private final String label;

        NpcType(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public static NpcType byId(String raw) {
            if (raw == null) {
                return null;
            }
            for (NpcType type : values()) {
                if (type.id.equalsIgnoreCase(raw.trim())) {
                    return type;
                }
            }
            return null;
        }
    }

    private static final class Npc {
        private final String id;
        private NpcType type;
        private Location location;
        private String skin;
        private String name;
        private Component displayComponent;
        private String displaySource;
        private String displayPlain;

        private Npc(String id, NpcType type, Location location, String skin, String name) {
            this.id = id;
            this.type = type;
            this.location = location;
            this.skin = skin;
            this.name = name;
        }
    }

    private final LiteBrawlPlugin plugin;
    private final File file;
    private final Map<String, Npc> npcs = new LinkedHashMap<>();
    private final Map<String, UUID> npcEntities = new LinkedHashMap<>();
    /** 已分配过的最大序号，保证删掉 NPC 后重建不会复用旧 id（D5）。 */
    private int npcSeq;

    public NpcService(LiteBrawlPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "npcs.yml");
    }

    // ---------------- 持久化 ----------------

    public void load() {
        despawnEverywhere();
        npcs.clear();
        npcSeq = 0;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("npcs");
        if (root == null) {
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section == null) {
                continue;
            }
            NpcType type = NpcType.byId(section.getString("type"));
            World world = Bukkit.getWorld(section.getString("world", ""));
            if (type == null || world == null) {
                continue;
            }
            Location location = new Location(world,
                    section.getDouble("x"), section.getDouble("y"), section.getDouble("z"),
                    (float) section.getDouble("yaw"), 0.0F);
            npcs.put(id, new Npc(id, type, location,
                    section.getString("skin", ""), section.getString("name", "")));
            // 重启后序号要接着已有 id 的最大后缀，否则又会从 1 开始覆盖
            npcSeq = Math.max(npcSeq, trailingNumber(id));
        }
        spawnAll();
    }

    /** 取 id 里最后一个 '_' 后面的数字；不是这个格式返回 0。 */
    static int trailingNumber(String id) {
        if (id == null) {
            return 0;
        }
        int underscore = id.lastIndexOf('_');
        if (underscore < 0 || underscore == id.length() - 1) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(id.substring(underscore + 1)));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * 生成一个没被占用的 id。
     *
     * <p>原来用 {@code npcs.size() + 1}：建两个、删一个、再建一个就会复用已有 id，
     * {@code npcs.put} 直接覆盖旧 NPC 的坐标，存档里也丢一条（D5）。</p>
     *
     * @param from 从哪个序号之后开始找
     */
    static GeneratedId nextId(String prefix, int from, java.util.function.Predicate<String> taken) {
        int seq = Math.max(0, from);
        String id;
        do {
            id = prefix + "_" + (++seq);
        } while (taken.test(id));
        return new GeneratedId(seq, id);
    }

    /** 生成结果：新序号 + 新 id。 */
    record GeneratedId(int seq, String id) {
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Npc npc : npcs.values()) {
            String base = "npcs." + npc.id + ".";
            yml.set(base + "type", npc.type.id());
            yml.set(base + "world", npc.location.getWorld() == null ? "" : npc.location.getWorld().getName());
            yml.set(base + "x", npc.location.getX());
            yml.set(base + "y", npc.location.getY());
            yml.set(base + "z", npc.location.getZ());
            yml.set(base + "yaw", npc.location.getYaw());
            yml.set(base + "skin", npc.skin);
            yml.set(base + "name", npc.name);
        }
        try {
            if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) {
                return;
            }
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("保存 npcs.yml 失败: " + ex.getMessage());
        }
    }

    // ---------------- 创建 / 删除 ----------------

    public String create(NpcType type, Location location, Player creator) {
        GeneratedId generated = nextId(type.id(), npcSeq, npcs::containsKey);
        npcSeq = generated.seq();
        String id = generated.id();
        String skin = creator == null ? "" : creator.getName();
        Npc npc = new Npc(id, type, location.clone(), skin, type.label());
        npcs.put(id, npc);
        save();
        runNpcTask(npc, () -> spawn(npc));
        return id;
    }

    public int removeNearest(Location location, double radius) {
        Npc best = null;
        double bestDistance = radius * radius;
        for (Npc npc : npcs.values()) {
            if (npc.location.getWorld() == null || location.getWorld() == null
                    || !npc.location.getWorld().equals(location.getWorld())) {
                continue;
            }
            double distance = npc.location.distanceSquared(location);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = npc;
            }
        }
        if (best == null) {
            return 0;
        }
        Npc target = best;
        npcs.remove(target.id);
        save();
        UUID expected = npcEntities.get(target.id);
        runNpcTask(target, () -> despawnExpected(target.id, expected));
        return 1;
    }

    public boolean setSkinNearest(Location location, String skin, double radius) {
        Npc best = null;
        double bestDistance = radius * radius;
        for (Npc npc : npcs.values()) {
            if (npc.location.getWorld() == null || location.getWorld() == null
                    || !npc.location.getWorld().equals(location.getWorld())) {
                continue;
            }
            double distance = npc.location.distanceSquared(location);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = npc;
            }
        }
        if (best == null) {
            return false;
        }
        Npc target = best;
        target.skin = skin;
        save();
        runNpcTask(target, () -> {
            despawn(target.id);
            spawn(target);
        });
        return true;
    }

    /** 把最近的 NPC 挪到当前位置。 */
    public boolean moveNearest(Location location, double radius) {
        Npc best = nearest(location, radius);
        if (best == null) {
            return false;
        }
        UUID expected = npcEntities.get(best.id);
        runNpcTask(best, () -> despawnExpected(best.id, expected));
        best.location = location.clone();
        save();
        runNpcTask(best, () -> spawn(best));
        return true;
    }

    /** 改最近 NPC 的显示名。 */
    public boolean renameNearest(Location location, String name, double radius) {
        Npc best = nearest(location, radius);
        if (best == null) {
            return false;
        }
        Npc target = best;
        target.name = name;
        target.displayComponent = null;
        target.displayPlain = null;
        save();
        runNpcTask(target, () -> {
            despawn(target.id);
            spawn(target);
        });
        return true;
    }

    /**
     * 切图时先清除所有已加载世界中的旧实体，再把全部 NPC 按源地图出生点的
     * 相对位置迁移到新地图并重建。Custom 版 NPC 是全局布局，因此不按地图拆分。
     */
    public void onMapSwitch(String previousMapId, String currentMapId) {
        int removed = despawnEverywhere();
        LiteMap source = plugin.maps().byId(previousMapId).orElse(null);
        LiteMap target = plugin.maps().byId(currentMapId)
                .orElseGet(() -> plugin.maps().active().orElse(null));
        int moved = 0;
        if (target != null && (source == null || !source.id().equalsIgnoreCase(target.id()))) {
            double[] anchor = source != null && source.spawn() != null
                    ? new double[]{source.spawnX(), source.spawnY(), source.spawnZ()}
                    : averageLocation();
            for (Npc npc : npcs.values()) {
                Location next = relocated(npc.location, target, anchor);
                if (next != null) {
                    npc.location = next;
                    moved++;
                }
            }
            if (moved > 0) {
                save();
            }
        }
        spawnAll();
        plugin.getLogger().info("地图切换：清除 " + removed + " 个 NPC 实体，在新地图重建 "
                + moved + " 个");
    }

    private double[] averageLocation() {
        double x = 0;
        double y = 0;
        double z = 0;
        int count = 0;
        for (Npc npc : npcs.values()) {
            if (npc.location != null) {
                x += npc.location.getX();
                y += npc.location.getY();
                z += npc.location.getZ();
                count++;
            }
        }
        return count == 0 ? null : new double[]{x / count, y / count, z / count};
    }

    private int despawnEverywhere() {
        if (PlatformScheduler.isFolia()) {
            int scheduled = 0;
            for (Npc npc : new ArrayList<>(npcs.values())) {
                UUID expected = npcEntities.get(npc.id);
                if (expected == null) {
                    continue;
                }
                scheduled++;
                runNpcTask(npc, () -> despawnExpected(npc.id, expected));
            }
            return scheduled;
        }
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (ArmorStand stand : world.getEntitiesByClass(ArmorStand.class)) {
                if (npcTag(stand) != null) {
                    stand.remove();
                    removed++;
                }
            }
        }
        npcEntities.clear();
        return removed;
    }

    private Location relocated(Location old, LiteMap target, double[] anchor) {
        Location spawn = target.spawn();
        World world = target.world();
        if (old == null || anchor == null || spawn == null || world == null) {
            return null;
        }
        double dx = clamp(old.getX() - anchor[0], -64.0D, 64.0D);
        double dy = clamp(old.getY() - anchor[1], -8.0D, 16.0D);
        double dz = clamp(old.getZ() - anchor[2], -64.0D, 64.0D);
        return new Location(world,
                spawn.getX() + dx, spawn.getY() + dy, spawn.getZ() + dz,
                old.getYaw(), old.getPitch());
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private Npc nearest(Location location, double radius) {
        Npc best = null;
        double bestDistance = radius * radius;
        for (Npc npc : npcs.values()) {
            if (npc.location.getWorld() == null || location.getWorld() == null
                    || !npc.location.getWorld().equals(location.getWorld())) {
                continue;
            }
            double distance = npc.location.distanceSquared(location);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = npc;
            }
        }
        return best;
    }

    public List<String> list() {
        List<String> result = new ArrayList<>();
        for (Npc npc : npcs.values()) {
            result.add(npc.id + " " + npc.type.id() + " @ "
                    + (npc.location.getWorld() == null ? "?" : npc.location.getWorld().getName())
                    + " " + Math.round(npc.location.getX()) + "," + Math.round(npc.location.getY())
                    + "," + Math.round(npc.location.getZ())
                    + (npc.skin == null || npc.skin.isBlank() ? "" : " skin=" + npc.skin));
        }
        return result;
    }

    // ---------------- 实体 ----------------

    private PlatformScheduler.Handle guard;
    private PlatformScheduler.Handle nameGuard;

    /**
     * 定时检查 NPC 是否还在。
     *
     * <p>盔甲架是非持久实体，区块卸载时会被服务端直接抹掉（不会触发任何事件），
     * 所以每 10 秒核对一次，缺了就原地补回来。</p>
     */
    public void start() {
        guard = PlatformScheduler.runTimer(plugin, 200L, 200L, this::guardAll);
        // 每 2 秒把被改坏的名字恢复回来（命名牌等外部手段的兜底）
        nameGuard = PlatformScheduler.runTimer(plugin, 40L, 40L, this::enforceNames);
    }

    public void stop() {
        if (guard != null) {
            guard.cancel();
            guard = null;
        }
        if (nameGuard != null) {
            nameGuard.cancel();
            nameGuard = null;
        }
    }

    private boolean exists(Npc npc) {
        if (npc.location.getWorld() == null) {
            return true;
        }
        UUID entityId = npcEntities.get(npc.id);
        if (entityId != null) {
            Entity entity = Bukkit.getEntity(entityId);
            if (entity instanceof ArmorStand stand && stand.isValid()
                    && stand.getScoreboardTags().contains(TAG_PREFIX + npc.id)) {
                return true;
            }
            npcEntities.remove(npc.id, entityId);
        }
        return false;
    }

    public void spawnAll() {
        for (Npc npc : npcs.values()) {
            runNpcTask(npc, () -> spawn(npc));
        }
    }

    public void removeAll() {
        for (Npc npc : new ArrayList<>(npcs.values())) {
            UUID expected = npcEntities.get(npc.id);
            runNpcTask(npc, () -> despawnExpected(npc.id, expected));
        }
    }

    private void spawn(Npc npc) {
        World world = npc.location.getWorld();
        if (world == null) {
            return;
        }
        despawn(npc.id);
        ArmorStand stand = world.spawn(npc.location, ArmorStand.class);
        stand.setArms(true);
        stand.setBasePlate(false);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setSilent(true);
        stand.setPersistent(false);
        Component display = displayComponent(npc);
        stand.customName(display);
        stand.setCustomNameVisible(true);
        stand.addScoreboardTag(TAG_PREFIX + npc.id);
        npcEntities.put(npc.id, stand.getUniqueId());
        stand.getEquipment().setHelmet(head(npc.skin));
        stand.getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
        stand.getEquipment().setItemInMainHand(new ItemStack(Material.AIR));
    }

    private ItemStack head(String skin) {
        if (skin == null || skin.isBlank()) {
            return new ItemStack(Material.PLAYER_HEAD);
        }
        // 不联网拉皮肤：只用在线的、已有 profile 的玩家
        return com.litebrawl.util.Heads.ofName(skin);
    }

    private void despawn(String id) {
        UUID entityId = npcEntities.remove(id);
        if (entityId != null) {
            removeEntity(entityId);
            return;
        }
        Npc npc = npcs.get(id);
        if (npc == null || npc.location.getWorld() == null) {
            return;
        }
        String tag = TAG_PREFIX + id;
        for (Entity entity : npc.location.getWorld().getNearbyEntities(npc.location, 3, 3, 3)) {
            if (entity instanceof ArmorStand stand && stand.getScoreboardTags().contains(tag)) {
                stand.remove();
            }
        }
    }

    private void despawnExpected(String id, UUID expected) {
        if (expected == null || !npcEntities.remove(id, expected)) {
            return;
        }
        removeEntity(expected);
    }

    private void removeEntity(UUID entityId) {
        if (entityId == null) {
            return;
        }
        Entity entity = Bukkit.getEntity(entityId);
        if (entity != null && entity.isValid()) {
            entity.remove();
        }
    }

    // ---------------- 点击 ----------------

    @EventHandler
    public void onInteract(PlayerInteractAtEntityEvent event) {
        Entity entity = event.getRightClicked();
        String tag = npcTag(entity);
        if (tag == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        // 命名牌对盔甲架能用，玩家会拿它把 NPC 改成任意名字，这里直接挡掉
        if (holdingNameTag(player)) {
            tellNameTagRefused(player);
            return;
        }
        Npc npc = npcs.get(tag.substring(TAG_PREFIX.length()));
        if (npc == null) {
            return;
        }
        switch (npc.type) {
            case SHOP -> plugin.shop().open(player);
            case COSMETIC -> plugin.cosmeticShop().open(player);
            case BOARD -> plugin.boardPanel().open(player);
        }
    }

    /** 兜底：某些点击路径只触发父类事件，这里同样拦命名牌。 */
    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        String tag = npcTag(event.getRightClicked());
        if (tag == null || !holdingNameTag(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
        tellNameTagRefused(event.getPlayer());
    }

    private static boolean holdingNameTag(Player player) {
        return player.getInventory().getItemInMainHand().getType() == Material.NAME_TAG
                || player.getInventory().getItemInOffHand().getType() == Material.NAME_TAG;
    }

    private void tellNameTagRefused(Player player) {
        plugin.messages().send(player, "npc.rename-blocked");
    }

    /**
     * NPC 头顶显示的名字。
     *
     * <p>NPC 名按**服务器默认语言**（config.yml 的 language.default）显示，不随玩家切：
     * 它是一个实体，按人切要每个玩家各生成一份实体。这里优先用语言文件
     * {@code npc.name.<类型>}；只有服主用 {@code /lb npc name} 显式改过名字时才用改过的
     * ——判断依据是「存的名字既不等于旧的固定文案、也不等于当前语言的文案」，
     * 所以升级前建好的 NPC 会自动跟随语言，不需要重建。</p>
     */
    private String displayName(Npc npc) {
        String localized = plugin.messages().server("npc.name." + npc.type.id());
        String stored = npc.name;
        if (stored == null || stored.isBlank()) {
            return localized;
        }
        boolean customized = !stored.equals(npc.type.label()) && !stored.equals(localized);
        return customized ? stored : localized;
    }

    /**
     * 定时校正：扫一遍已加载的 NPC，名字被外部改动就恢复。
     *
     * <p>事件拦截覆盖不到的路径（其他插件、客户端差异）用这里兜底，
     * 最坏情况只会短暂显示错误名字，不会被永久改掉。</p>
     */
    private void enforceNames() {
        for (Npc npc : npcs.values()) {
            runNpcTask(npc, () -> enforceName(npc));
        }
    }

    private void guardAll() {
        for (Npc npc : npcs.values()) {
            runNpcTask(npc, () -> {
                if (!exists(npc)) {
                    spawn(npc);
                }
            });
        }
    }

    private void enforceName(Npc npc) {
        UUID entityId = npcEntities.get(npc.id);
        if (entityId == null) {
            return;
        }
        Entity entity = Bukkit.getEntity(entityId);
        if (!(entity instanceof ArmorStand stand) || !stand.isValid()
                || !stand.getScoreboardTags().contains(TAG_PREFIX + npc.id)) {
            npcEntities.remove(npc.id, entityId);
            return;
        }
        Component display = displayComponent(npc);
        String actual = stand.getCustomName() == null ? "" : stand.getCustomName();
        if (!npc.displayPlain.equals(actual)) {
            stand.customName(display);
            stand.setCustomNameVisible(true);
        }
    }

    private void runNpcTask(Npc npc, Runnable task) {
        if (PlatformScheduler.isFolia()) {
            PlatformScheduler.runAtLocation(plugin, npc.location, task);
        } else {
            task.run();
        }
    }

    private Component displayComponent(Npc npc) {
        String rendered = displayName(npc);
        if (npc.displayComponent == null || !Objects.equals(rendered, npc.displaySource)) {
            npc.displaySource = rendered;
            npc.displayComponent = Msg.mini("<gold>" + rendered + "</gold>");
            npc.displayPlain = Msg.plain(npc.displayComponent);
        }
        return npc.displayComponent;
    }

    private static String npcTag(Entity entity) {
        for (String tag : entity.getScoreboardTags()) {
            if (tag.startsWith(TAG_PREFIX)) {
                return tag;
            }
        }
        return null;
    }

    static Component empty() {
        return Component.empty();
    }

    static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
