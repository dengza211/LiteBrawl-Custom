package com.litebrawl.shop;

import com.litebrawl.LiteBrawlPlugin;
import com.litebrawl.config.ConfigMerger;
import com.litebrawl.compat.AuthMeCompat;
import com.litebrawl.data.Profile;
import com.litebrawl.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 硬币商店。
 *
 * <p>商品完全由 config.yml 的 shop.items 驱动：普通物品、药水（带效果）、
 * 以及特殊商品（箭袋扩容）都走同一套配置，加道具不用改代码。</p>
 */
public final class ShopService {

    private final LiteBrawlPlugin plugin;
    private final File file;
    private YamlConfiguration config;
    private final NamespacedKey priceKey;
    private final NamespacedKey pageKey;

    private final Map<String, ShopItem> byKey = new LinkedHashMap<>();
    private final Map<Integer, Map<Integer, ShopItem>> byPage = new LinkedHashMap<>();
    private final Map<String, ItemStack> templates = new LinkedHashMap<>();
    private int rows = 3;
    private int totalPages = 1;

    public ShopService(LiteBrawlPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "shop.yml");
        this.priceKey = new NamespacedKey(plugin, "shop_item");
        this.pageKey = new NamespacedKey(plugin, "shop_page");
    }

    public void load() {
        byKey.clear();
        byPage.clear();
        templates.clear();
        ensureConfig();
        ConfigurationSection section = config.getConfigurationSection("shop.items");
        if (section == null) {
            rows = Math.max(2, Math.min(6, config.getInt("shop.rows", 3)));
            totalPages = 1;
            return;
        }
        int configuredRows = Math.max(2, Math.min(6, config.getInt("shop.rows", 3)));
        int largestSlot = 0;
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            if (entry != null) {
                largestSlot = Math.max(largestSlot, entry.getInt("slot", 0));
            }
        }
        rows = Math.min(6, Math.max(configuredRows, largestSlot / 9 + 2));
        int contentSize = (rows - 1) * 9;

        int highestPage = 0;
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            if (entry == null) {
                continue;
            }
            String rawMaterial = entry.getString("material", "STONE");
            Material material = Material.matchMaterial(rawMaterial == null ? "STONE" : rawMaterial.toUpperCase(Locale.ROOT));
            if (material == null || material.isAir()) {
                plugin.getLogger().warning("shop.items." + key + " 的 material 无效: " + rawMaterial);
                continue;
            }
            int page = Math.max(0, Math.min(64, entry.getInt("page", 0)));
            int slot = entry.getInt("slot", 0);
            if (slot < 0 || slot >= contentSize) {
                plugin.getLogger().warning("shop.items." + key + " 的 slot " + slot
                        + " 超出第 " + page + " 页商品区，已跳过");
                continue;
            }
            Map<Integer, ShopItem> pageItems =
                    byPage.computeIfAbsent(page, ignored -> new LinkedHashMap<>());
            if (pageItems.containsKey(slot)) {
                plugin.getLogger().warning("shop.items." + key + " 的 page " + page
                        + " slot " + slot + " 已被占用，已跳过");
                continue;
            }
            // YAML 键区分大小写，但查找时统一转小写：Apple / apple 会映射到同一个 map key，
            // 后写入的会覆盖前一个，玩家点 A 却买到 B 的货（D11）。直接跳过并告警。
            String lookupKey = key.toLowerCase(Locale.ROOT);
            if (byKey.containsKey(lookupKey)) {
                plugin.getLogger().warning("shop.items." + key + " 与已有商品仅大小写不同，已跳过"
                        + "（商品 key 不区分大小写）");
                continue;
            }

            PotionEffectType effect = null;
            String effectName = entry.getString("potion-effect", null);
            if (effectName != null && !effectName.isBlank()) {
                effect = PotionEffectType.getByName(effectName.trim().toUpperCase(Locale.ROOT));
                if (effect == null) {
                    plugin.getLogger().warning("shop.items." + key + " 的 potion-effect 无效: " + effectName);
                }
            }

            ShopItem.Special special = ShopItem.Special.NONE;
            String specialName = entry.getString("special", "");
            String cosmeticId = entry.getString("cosmetic", "");
            if (specialName != null && specialName.equalsIgnoreCase("quiver")) {
                special = ShopItem.Special.QUIVER;
            } else if (specialName != null && specialName.equalsIgnoreCase("cosmetic")) {
                continue;
            } else if (specialName != null && specialName.equalsIgnoreCase("weapon_rename")) {
                special = ShopItem.Special.WEAPON_RENAME;
            }

            ShopItem item = new ShopItem(key, page, slot, material,
                    entry.getInt("amount", 1),
                    entry.getLong("price", 0L),
                    entry.getString("name", key),
                    entry.getStringList("lore"),
                    effect,
                    entry.getInt("duration", 200),
                    entry.getInt("amplifier", 0),
                    special,
                    cosmeticId);
            byKey.put(lookupKey, item);
            pageItems.put(slot, item);
            highestPage = Math.max(highestPage, page);
        }
        totalPages = highestPage + 1;
    }

    public Map<String, ShopItem> items() {
        return byKey;
    }

    public YamlConfiguration config() {
        if (config == null) {
            ensureConfig();
        }
        return config;
    }

    public boolean lobbyOnly() {
        return config().getBoolean("shop.lobby-only", true);
    }

    public boolean save() {
        try {
            config().save(file);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().warning("保存 shop.yml 失败: " + ex.getMessage());
            return false;
        }
    }

    public void open(Player player) {
        open(player, 0);
    }

    public void open(Player player, int requestedPage) {
        if (!AuthMeCompat.isAuthenticated(player)) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>请先完成 AuthMe 登录，再打开商店。</red>");
            return;
        }
        if (lobbyOnly() && plugin.game().isPlaying(player)) {
            plugin.messages().send(player, "shop.combat-blocked");
            return;
        }
        int page = Math.max(0, Math.min(totalPages - 1, requestedPage));
        String title = plugin.messages().text(player, "gui.shop.title");
        ShopHolder holder = new ShopHolder(page);
        Inventory inventory = Bukkit.createInventory(holder, rows * 9, Msg.mini(title));
        holder.inventory(inventory);
        boolean privateFree = inPrivateFreeShop(player);

        for (ShopItem item : byPage.getOrDefault(page, Map.of()).values()) {
            inventory.setItem(item.slot(), render(item, privateFree));
        }
        renderFooter(inventory, player, page, privateFree);
        player.openInventory(inventory);
        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.6F, 1.2F);
    }

    private void renderFooter(Inventory inventory, Player player, int page, boolean privateFree) {
        int base = (rows - 1) * 9;
        inventory.setItem(base + 4, balanceItem(player, privateFree));
        if (totalPages <= 1) {
            return;
        }
        if (page > 0) {
            inventory.setItem(base, navigationItem(Material.ARROW, "<yellow>上一页</yellow>",
                    "<gray>第 " + page + " / " + totalPages + " 页</gray>", "prev"));
        }
        inventory.setItem(base + 2, navigationItem(Material.BARRIER, "<red>关闭商店</red>",
                "<gray>点击返回大厅</gray>", "close"));
        inventory.setItem(base + 3, navigationItem(Material.PAPER,
                "<white>第 " + (page + 1) + " / " + totalPages + " 页</white>",
                "<gray>用箭头切换商品页</gray>", "page"));
        if (page + 1 < totalPages) {
            inventory.setItem(base + 8, navigationItem(Material.ARROW, "<yellow>下一页</yellow>",
                    "<gray>第 " + (page + 2) + " / " + totalPages + " 页</gray>", "next"));
        }
    }

    private ItemStack navigationItem(Material material, String name, String lore, String action) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(name));
            meta.lore(List.of(Msg.mini(lore)));
            meta.getPersistentDataContainer().set(pageKey, PersistentDataType.STRING, action);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    ItemStack render(ShopItem item) {
        return render(item, false);
    }

    private ItemStack render(ShopItem item, boolean privateFree) {
        ItemStack cached = templates.get(item.key());
        ItemStack stack;
        if (cached != null) {
            stack = cached.clone();
        } else {
            stack = new ItemStack(item.material(), item.amount());
            ItemMeta rawMeta = stack.getItemMeta();
            if (rawMeta == null) {
                return stack;
            }
            ItemMeta meta = rawMeta;
            if (item.potionEffect() != null && rawMeta instanceof PotionMeta potionMeta) {
                potionMeta.setBasePotionType(PotionType.WATER);
                potionMeta.addCustomEffect(
                        new PotionEffect(item.potionEffect(), item.duration(), item.amplifier()), true);
                meta = potionMeta;
            }
            meta.displayName(Msg.mini(item.name()));
            List<Component> lore = new ArrayList<>();
            for (String line : item.lore()) {
                lore.add(Msg.mini(line.replace("%price%", String.valueOf(item.price()))));
            }
            meta.lore(lore);
            // 存小写，和 byKey 的查找键保持一致（旧物品里可能是原始大小写，itemOf 仍然兼容）
            meta.getPersistentDataContainer().set(priceKey, PersistentDataType.STRING,
                    item.key().toLowerCase(Locale.ROOT));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            stack.setItemMeta(meta);
            templates.put(item.key(), stack.clone());
        }
        if (privateFree) {
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                List<Component> lore = meta.lore() == null
                        ? new ArrayList<>() : new ArrayList<>(meta.lore());
                lore.add(Msg.mini("<aqua>私人房间免费</aqua>"));
                lore.add(Msg.mini("<gray>点击后加入本房间待发放队列</gray>"));
                meta.lore(lore);
                stack.setItemMeta(meta);
            }
        }
        return stack;
    }

    ItemStack balanceItem(Player player) {
        return balanceItem(player, false);
    }

    private ItemStack balanceItem(Player player, boolean privateFree) {
        if (privateFree) {
            ItemStack stack = new ItemStack(Material.EMERALD);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.displayName(Msg.mini("<aqua>私人房间免费商店</aqua>"));
                meta.lore(List.of(
                        Msg.mini("<green>不消耗硬币，也不改动公共档案</green>"),
                        Msg.mini("<gray>普通道具在下次开始时发放</gray>"),
                        Msg.mini("<gray>箭袋扩容仅在当前房间有效</gray>")
                ));
                stack.setItemMeta(meta);
            }
            return stack;
        }
        Profile profile = plugin.profiles().get(player);
        ItemStack stack = new ItemStack(Material.GOLD_NUGGET);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(plugin.messages().text(player, "shop.balance.name")));
            meta.lore(List.of(
                    Msg.mini(plugin.messages().text(player, "shop.balance.coins",
                            "coins", String.valueOf(profile.getCoins()))),
                    Msg.mini(plugin.messages().text(player, "shop.balance.level",
                            "level", String.valueOf(plugin.profiles().levelOf(profile.getExperience()))))
            ));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void ensureConfig() {
        boolean first = !file.exists();
        if (first) {
            plugin.saveResource("shop.yml", false);
        }
        config = YamlConfiguration.loadConfiguration(file);
        int layoutVersion = first
                ? config.getInt("shop.layout-version", ShopLayoutMigrator.CURRENT_VERSION)
                : config.getInt("shop.layout-version", 0);
        boolean legacyMigrated = first && migrateLegacyShop();
        try (InputStream defaults = plugin.getResource("shop.yml")) {
            ConfigMerger.mergeMissing(file, defaults, config);
        } catch (IOException ex) {
            plugin.getLogger().warning("自动合并 shop.yml 失败: " + ex.getMessage());
        }
        if (layoutVersion < ShopLayoutMigrator.CURRENT_VERSION || legacyMigrated) {
            migrateLayout();
        }
    }

    private void migrateLayout() {
        try (InputStream defaults = plugin.getResource("shop.yml")) {
            if (ShopLayoutMigrator.migrate(
                    config, defaults, "shop", ShopLayoutMigrator.CURRENT_VERSION)) {
                save();
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("自动修正 shop.yml 排版失败: " + ex.getMessage());
        }
    }

    private boolean migrateLegacyShop() {
        ConfigurationSection legacy = plugin.getConfig().getConfigurationSection("shop");
        if (legacy == null) {
            return false;
        }
        for (String key : legacy.getKeys(false)) {
            if (!key.equals("items")) {
                config.set("shop." + key, legacy.get(key));
            }
        }
        ConfigurationSection oldItems = legacy.getConfigurationSection("items");
        if (oldItems == null) {
            return true;
        }
        for (String key : oldItems.getKeys(false)) {
            ConfigurationSection entry = oldItems.getConfigurationSection(key);
            if (entry == null || "cosmetic".equalsIgnoreCase(entry.getString("special", ""))) {
                continue;
            }
            copySection(entry, "shop.items." + key);
        }
        save();
        return true;
    }

    private void copySection(ConfigurationSection source, String target) {
        for (String key : source.getKeys(true)) {
            if (!source.isConfigurationSection(key)) {
                config.set(target + "." + key, source.get(key));
            }
        }
    }

    /**
     * 取走待发放物品（进战场时调用）。
     *
     * <p><b>先落库、再发放</b>（N13）：队列清空后的那一版数据必须落库成功，才把物品交给调用方。
     * 原来是 {@code saveAsync} 排队 + 立刻 decode 发放，异步落库前进程被杀就会重复发放。</p>
     *
     * <p><b>主线程零等待</b>（R3）：原来这里是「丢到异步线程 + 主线程等一下（最多 5 秒）」，
     * 库慢或库挂时每个进战场的玩家都把主线程按住最多 5 秒。
     * 现在取件与落库都在后台线程做，主线程只在最后把物品交到背包里。</p>
     *
     * <p>落库失败（库不可用）时把队列放回内存并且**不发件**：
     * 玩家这一局少拿几件、日志里有一条 warning，比"每局都重复发"安全得多。</p>
     *
     * @param deliver 物品到手后的回调（主线程）
     */
    public void consumePending(Player player, java.util.function.Consumer<List<ItemStack>> deliver) {
        Profile profile = plugin.profiles().get(player);
        if (!profile.isHydrated()) {
            // 数据还没载入：这时候既不能发（可能发的是别人的存档）也不能清队列
            plugin.getLogger().warning("玩家数据未载入，跳过待发放物品: " + player.getName());
            return;
        }
        com.litebrawl.compat.PlatformScheduler.runAsync(plugin, () -> {
            // 批次号：与清空队列在同一次落库里写进去，重复批次直接丢弃
            long batch = profile.nextDeliveryBatch();
            PendingDelivery.Outcome outcome =
                    PendingDelivery.takeWithBatch(profile, batch, this::persistBeforeDelivery);
            if (outcome.saveFailed()) {
                plugin.getLogger().warning("待发放物品落库失败，已放回队列稍后重试: " + player.getName());
                com.litebrawl.compat.PlatformScheduler.runEntity(plugin, player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    plugin.messages().send(player, "shop.delivery-failed");
                });
                return;
            }
            if (outcome.items().isEmpty()) {
                return;
            }
            List<ItemStack> items = new ArrayList<>(outcome.items().size());
            for (String raw : outcome.items()) {
                ItemStack stack = decodePending(raw);
                if (stack == null) {
                    plugin.getLogger().warning("待发放物品无法还原，已跳过: " + raw);
                    continue;
                }
                items.add(stack);
            }
            if (items.isEmpty()) {
                return;
            }
            com.litebrawl.compat.PlatformScheduler.runEntity(plugin, player, () -> {
                if (!player.isOnline()) {
                    return;
                }
                // 重复批次直接丢弃：已经有更新的批次提交了，这一批不能再发一遍
                if (!profile.isCurrentBatch(batch)) {
                    plugin.getLogger().warning("待发放批次 " + batch
                            + " 已被更新的批次取代，丢弃: " + player.getName());
                    return;
                }
                deliver.accept(items);
            });
        });
    }

    /**
     * 在交付前把档案写进库。
     *
     * <p>调用方已经在后台线程上，这里直接写库即可：远端 MySQL 建连失败时
     * JDBC 会阻塞到操作系统的 TCP 超时（可能几十秒），但那条卡顿落在后台线程上，
     * 不会拖住所有玩家（原来这条等待落在主线程，每个进战场的玩家都中招）。</p>
     */
    private boolean persistBeforeDelivery(Profile profile) {
        try {
            return plugin.storage().save(profile);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("待发放物品落库异常: " + ex.getMessage());
            return false;
        }
    }

    public int pendingCount(Player player) {
        return plugin.profiles().get(player).pendingItems().size();
    }

    /**
     * 待发放物品的存储编码：{@code key|MATERIAL|amount|effect|duration|amplifier}。
     *
     * <p>不直接序列化 ItemStack：那串二进制依赖 Bukkit 内部注册表，跨版本/跨端容易炸；
     * 这里只存「还原一件物品真正需要的字段」，配置文件改了商品也能按材质还原。</p>
     */
    private String encodePending(ShopItem item) {
        String effect = item.potionEffect() == null ? "-" : item.potionEffect().getKey().getKey();
        return item.key().toLowerCase(Locale.ROOT) + "|"
                + item.material().name() + "|"
                + item.amount() + "|"
                + effect + "|"
                + item.duration() + "|"
                + item.amplifier();
    }

    private ItemStack decodePending(String encoded) {
        String[] parts = encoded.split("\\|", -1);
        if (parts.length < 3) {
            return null;
        }
        ShopItem configItem = byKey.get(parts[0]);
        Material material = configItem != null
                ? configItem.material() : Material.matchMaterial(parts[1].toUpperCase(Locale.ROOT));
        if (material == null || material.isAir()) {
            return null;
        }
        int amount = 1;
        try {
            amount = Math.max(1, Integer.parseInt(parts[2].trim()));
        } catch (NumberFormatException ignored) {
            // 用默认值 1
        }
        ItemStack stack = new ItemStack(material, amount);
        ItemMeta rawMeta = stack.getItemMeta();
        if (rawMeta == null) {
            return stack;
        }
        ItemMeta meta = rawMeta;
        PotionEffectType effectType = parts.length > 3 && !"-".equals(parts[3])
                ? PotionEffectType.getByName(parts[3].toUpperCase(Locale.ROOT)) : null;
        if (effectType != null && rawMeta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(PotionType.WATER);
            potionMeta.addCustomEffect(new PotionEffect(effectType,
                    parseInt(parts, 4, 200, 1), parseInt(parts, 5, 0, 0)), true);
            meta = potionMeta;
        }
        if (configItem != null) {
            meta.displayName(Msg.mini(configItem.name()));
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        stack.setItemMeta(meta);
        return stack;
    }

    private static int parseInt(String[] parts, int index, int fallback, int min) {
        if (parts.length <= index) {
            return fallback;
        }
        try {
            return Math.max(min, Integer.parseInt(parts[index].trim()));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public ShopItem itemOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        String key = meta.getPersistentDataContainer().get(priceKey, PersistentDataType.STRING);
        return key == null ? null : byKey.get(key.toLowerCase(Locale.ROOT));
    }

    public String pageActionOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta == null ? null
                : meta.getPersistentDataContainer().get(pageKey, PersistentDataType.STRING);
    }

    private boolean inPrivateFreeShop(Player player) {
        return plugin.privateRooms() != null && plugin.privateRooms().freeShopFor(player);
    }

    private void refreshFooter(Player player) {
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getHolder() instanceof ShopHolder) {
            top.setItem((rows - 1) * 9 + 4, balanceItem(player, inPrivateFreeShop(player)));
        }
    }

    /** 私人房间免费商店：只改当前房间的临时状态，不扣硬币、不写公共档案。 */
    private boolean purchaseInPrivateRoom(Player player, ShopItem item) {
        if (item == null) {
            return false;
        }
        if (item.special() == ShopItem.Special.COSMETIC) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>私人房间免费商店不包含永久外观。</red> "
                            + "<gray>如需购买，请离开房间后使用硬币购买。</gray>");
            return false;
        }
        if (item.special() == ShopItem.Special.WEAPON_RENAME) {
            Msg.info(player, plugin.settings().prefix(),
                    "<gold>武器改名</gold> <dark_gray>·</dark_gray> "
                            + "<gray>这是公共档案功能，私人房间免费商店不会永久修改它。</gray>"
                            + "<newline><gray>离开房间后可使用 </gray><white>/weaponname sword|bow <名称></white>");
            player.closeInventory();
            return false;
        }

        if (item.special() == ShopItem.Special.QUIVER) {
            int maxPossible = plugin.settings().kitArrows() + plugin.settings().quiverMaxBonus();
            int newMax = plugin.privateRooms().upgradeFreeQuiver(player);
            if (newMax < 0) {
                Msg.info(player, plugin.settings().prefix(),
                        "<red>房间箭袋已经到上限了（%max% 支）。</red>",
                        "max", String.valueOf(maxPossible));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
                return false;
            }
            Msg.info(player, plugin.settings().prefix(),
                    "<green>私人房间箭袋上限提升到</green> <white>%max%</white> <gray>支</gray>"
                            + " <dark_gray>·</dark_gray> <gray>免费，仅在当前房间有效</gray>",
                    "max", String.valueOf(newMax));
        } else if (item.special() == ShopItem.Special.NONE) {
            ItemStack stack = decodePending(encodePending(item));
            if (stack == null || !plugin.privateRooms().addFreeItem(player, stack)) {
                Msg.info(player, plugin.settings().prefix(),
                        "<red>私人房间待发放队列已满（64 件），或房间正在关闭。</red>");
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
                return false;
            }
            Msg.info(player, plugin.settings().prefix(),
                    "<green>已免费加入房间待发放队列</green> <dark_gray>·</dark_gray> <white>%name%</white>"
                            + "<newline><gray>下次点击开始时发放；离开房间后失效。</gray>",
                    "name", Msg.plain(Msg.mini(item.name())));
        } else {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>该商品不支持在私人房间免费购买。</red>");
            return false;
        }

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7F, 1.4F);
        refreshFooter(player);
        return true;
    }

    /** @return 是否购买成功 */
    public boolean purchase(Player player, ShopItem item) {
        if (!AuthMeCompat.isAuthenticated(player)) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>请先完成 AuthMe 登录，再购买商品。</red>");
            return false;
        }
        if (inPrivateFreeShop(player)) {
            return purchaseInPrivateRoom(player, item);
        }
        Profile profile = plugin.profiles().get(player);
        // 数据还在异步载入时不要扣钱：载入完成会整体覆盖这个占位对象，刚扣的款和刚买的东西都会消失
        if (!profile.isHydrated()) {
            plugin.messages().send(player, "game.data-loading");
            return false;
        }

        if (item.special() == ShopItem.Special.COSMETIC) {
            var cosmetic = plugin.cosmetics().get(item.cosmeticId());
            if (cosmetic == null) {
                plugin.messages().send(player, "shop.error.cosmetic-missing");
                return false;
            }
            if (plugin.cosmetics().owns(player, cosmetic)) {
                plugin.messages().send(player, "shop.error.already-owned",
                        "name", Msg.plain(Msg.mini(cosmetic.name())));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
                return false;
            }
        }

        if (item.special() == ShopItem.Special.QUIVER) {
            int maxPossible = plugin.settings().kitArrows() + plugin.settings().quiverMaxBonus();
            if (plugin.quivers().maxFor(player) >= maxPossible) {
                plugin.messages().send(player, "shop.error.quiver-full",
                        "max", String.valueOf(maxPossible));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
                return false;
            }
        }

        if (item.special() == ShopItem.Special.WEAPON_RENAME) {
            if (!plugin.features().weaponRename()) {
                plugin.messages().send(player, "shop.weapon-rename.disabled");
                return false;
            }
            plugin.messages().send(player, "shop.weapon-rename.hint",
                    "initial", String.valueOf(plugin.settings().weaponRenameInitialCost()),
                    "change", String.valueOf(plugin.settings().weaponRenameChangeCost()));
            player.closeInventory();
            return false;
        }

        // 待发放队列有硬上限（N2）：必须在扣款前拦住，否则扣了钱入库失败等于吞币。
        // 队列是一列文本，攒太多会让整行保存失败，连硬币经验一起不落库。
        boolean queuesForBattle = item.special() == ShopItem.Special.NONE;
        if (queuesForBattle && profile.pendingItemsFull()) {
            plugin.messages().send(player, "shop.error.pending-full",
                    "max", String.valueOf(Profile.MAX_PENDING_ITEMS));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
            return false;
        }

        // 扣款结果直接决定后续：takeCoins 在余额不足时返回 false 且不扣钱。
        // 原来是「先 getCoins() 预检 + 再 takeCoins() 丢掉返回值」，两次加锁之间有空窗，
        // 任何把经济挪到异步线程的改动都会立刻变成免费购买（D7）。
        if (!profile.takeCoins(item.price())) {
            plugin.messages().send(player, "shop.error.not-enough-coins",
                    "price", String.valueOf(item.price()),
                    "have", String.valueOf(profile.getCoins()));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6F, 1.0F);
            return false;
        }
        // 本局结算：只在本局统计里记「花掉的硬币」；买了再退款的路径（箭袋到顶）下面会加回去
        plugin.settlement().recordCoins(player, -item.price());

        if (item.special() == ShopItem.Special.COSMETIC) {
            var cosmetic = plugin.cosmetics().get(item.cosmeticId());
            plugin.cosmetics().unlockAndEquip(player, cosmetic);
            plugin.profiles().saveAsync(profile);
            plugin.messages().send(player, "shop.bought.cosmetic",
                    "name", Msg.plain(Msg.mini(cosmetic.name())),
                    "price", String.valueOf(item.price()));
        } else if (item.special() == ShopItem.Special.QUIVER) {
            int newMax = plugin.quivers().upgrade(player);
            if (newMax < 0) {
                // 理论上预检已经挡住；真发生了就退款，绝不吞硬币
                profile.addCoins(item.price());
                plugin.settlement().recordCoins(player, item.price());
                plugin.profiles().saveAsync(profile);
                plugin.messages().send(player, "shop.error.quiver-refunded");
                return false;
            }
            // upgrade() 内部已经把扩容写进 Profile 并异步保存，这里不再重复保存
            plugin.messages().send(player, "shop.bought.quiver",
                    "max", String.valueOf(newMax),
                    "price", String.valueOf(item.price()));
        } else {
            // 不立刻发放：进玩家数据里的待发放队列（重启不丢），下一次进战场时由 giveKit 一起给
            if (!profile.addPendingItem(encodePending(item))) {
                // 预检之后又被塞满（理论上只在并发/回滚后出现）：退钱，绝不让玩家付了钱没货
                profile.addCoins(item.price());
                plugin.settlement().recordCoins(player, item.price());
                plugin.profiles().saveAsync(profile);
                plugin.messages().send(player, "shop.error.queue-refunded");
                return false;
            }
            plugin.profiles().saveAsync(profile);
            plugin.messages().send(player, "shop.bought.item",
                    "name", Msg.plain(Msg.mini(item.name())),
                    "price", String.valueOf(item.price()));
        }

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7F, 1.4F);
        refreshFooter(player);
        return true;
    }

    /** 商店 GUI 的持有者标记，用于安全识别点击来源。 */
    public static final class ShopHolder implements InventoryHolder {

        private Inventory inventory;
        private final int page;

        ShopHolder(int page) {
            this.page = page;
        }

        public int page() {
            return page;
        }

        void inventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
