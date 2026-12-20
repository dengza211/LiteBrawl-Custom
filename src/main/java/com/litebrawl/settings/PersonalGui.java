package com.litebrawl.settings;

import com.litebrawl.LiteBrawlPlugin;
import com.litebrawl.compat.AuthMeCompat;
import com.litebrawl.cosmetic.Cosmetic;
import com.litebrawl.cosmetic.CosmeticType;
import com.litebrawl.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * 个人设置：物品栏预设 + 外观（名字样式 / 称号 / 各种特效）。
 *
 * <p>外观类别分两排居中展示，点击后进入对应分类外观管理界面。</p>
 */
public final class PersonalGui implements Listener {

    private static final int SIZE = 54;
    private static final int SLOT_CLEAR = 49;
    private static final int SLOT_PRIVATE_ROOM = 33;
    private static final int[] CATEGORY_SLOTS = {
            10, 11, 12, 13, 14,
            19, 20, 21, 22, 23
    };

    private static final CosmeticType[] CATEGORIES = {
            CosmeticType.NAME_STYLE,
            CosmeticType.TITLE,
            CosmeticType.KILL_MESSAGE,
            CosmeticType.DEATH_MESSAGE,
            CosmeticType.KILL_EFFECT,
            CosmeticType.HIT_EFFECT,
            CosmeticType.DEATH_EFFECT,
            CosmeticType.SPAWN_EFFECT,
            CosmeticType.PROJECTILE_TRAIL,
            CosmeticType.CHAT_EFFECT
    };

    private final LiteBrawlPlugin plugin;

    public PersonalGui(LiteBrawlPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private final List<String> layoutIds = new ArrayList<>();

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public void open(Player player) {
        if (!AuthMeCompat.isAuthenticated(player)) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>请先完成 AuthMe 登录，再打开个人设置。</red>");
            return;
        }
        Holder holder = new Holder();
        Inventory inventory = Bukkit.createInventory(holder, SIZE,
                Msg.mini(plugin.messages().text(player, "gui.personal.title")));
        holder.inventory = inventory;
        decorate(inventory);

        // 第一排：物品栏预设
        int slot = 0;
        String current = plugin.playerSettings().layout(player);
        for (var layout : plugin.settings().layouts()) {
            if (slot >= 9) {
                break;
            }
            inventory.setItem(slot, layoutItem(player, layout, layout.id().equalsIgnoreCase(current)));
            holder.layoutIds.add(layout.id());
            slot++;
        }

        // 中上部：外观类别（5 + 5 居中排列）
        for (int i = 0; i < CATEGORIES.length && i < CATEGORY_SLOTS.length; i++) {
            inventory.setItem(CATEGORY_SLOTS[i], cosmeticItem(player, CATEGORIES[i]));
        }

        // 第三排：自己调物品栏槽位
        inventory.setItem(27, slotItem(player, "sword", "gui.personal.item.sword", Material.IRON_SWORD));
        inventory.setItem(28, slotItem(player, "bow", "gui.personal.item.bow", Material.BOW));
        inventory.setItem(29, slotItem(player, "arrows", "gui.personal.item.arrows", Material.ARROW));
        inventory.setItem(30, slotItem(player, "food", "gui.personal.item.food", Material.COOKED_BEEF));
        if (plugin.features().weaponRename()) {
            inventory.setItem(31, weaponNameItem(player));
        }
        inventory.setItem(32, botsItem(player));
        inventory.setItem(34, simple(player, Material.BOOK, "gui.personal.item.board",
                "gui.personal.board-lore.left",
                "gui.personal.board-lore.right",
                "gui.personal.board-lore.open"));
        if (showPrivateRoomEntry(player)) {
            inventory.setItem(SLOT_PRIVATE_ROOM, privateRoomItem(player));
        }

        ItemStack clear = new ItemStack(Material.BARRIER);
        ItemMeta meta = clear.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(plugin.messages().text(player, "gui.personal.item.clear")));
            clear.setItemMeta(meta);
        }
        inventory.setItem(SLOT_CLEAR, clear);

        player.openInventory(inventory);
    }

    private void decorate(Inventory inventory) {
        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = filler.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(""));
            filler.setItemMeta(meta);
        }
        for (int i = 0; i < SIZE; i++) {
            inventory.setItem(i, filler.clone());
        }
    }

    private ItemStack layoutItem(Player viewer, com.litebrawl.Settings.KitLayout layout, boolean selected) {
        ItemStack stack = new ItemStack(selected ? Material.LIME_DYE : Material.GRAY_DYE);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini((selected ? "<green>" : "<gray>") + layout.name()));
            meta.lore(List.of(
                    Msg.mini(plugin.messages().text(viewer, "gui.personal.layout.lore",
                            "sword", String.valueOf(layout.slot("sword", 0)),
                            "bow", String.valueOf(layout.slot("bow", 1)),
                            "arrows", String.valueOf(layout.slot("arrows", 2)),
                            "food", String.valueOf(layout.slot("food", 3)))),
                    Msg.mini(plugin.messages().text(viewer, selected
                            ? "gui.personal.layout.selected" : "gui.personal.layout.unselected"))
            ));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** 单个物品的槽位调节项。 */
    private ItemStack slotItem(Player viewer, String key, String labelKey, Material material) {
        int slot = plugin.playerSettings().slot(viewer, key, switch (key) {
            case "bow" -> 1;
            case "arrows" -> 2;
            case "food" -> 3;
            default -> 0;
        });
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(plugin.messages().text(viewer, "gui.personal.slot.name",
                    "label", plugin.messages().text(viewer, labelKey),
                    "slot", String.valueOf(slot + 1))));
            meta.lore(List.of(
                    Msg.mini(plugin.messages().text(viewer, "gui.personal.slot.lore",
                            "slot", String.valueOf(slot))),
                    Msg.mini(plugin.messages().text(viewer, "gui.personal.slot.hint"))
            ));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** 假人开关。 */
    private ItemStack botsItem(Player viewer) {
        boolean on = plugin.playerSettings().bots(viewer);
        ItemStack stack = new ItemStack(on ? Material.LIME_DYE : Material.GRAY_DYE);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(plugin.messages().text(viewer, "gui.personal.bots.name")));
            meta.lore(List.of(
                    Msg.mini(plugin.messages().text(viewer,
                            on ? "gui.personal.bots.lore.on" : "gui.personal.bots.lore.off")),
                    Msg.mini(plugin.messages().text(viewer, "gui.personal.bots.hint"))
            ));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack weaponNameItem(Player player) {
        String sword = plugin.profiles().get(player).setting("weapon-name-sword", "");
        String bow = plugin.profiles().get(player).setting("weapon-name-bow", "");
        ItemStack stack = new ItemStack(Material.NAME_TAG);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini("<gold>自定义武器名称</gold>"));
            meta.lore(List.of(
                    net.kyori.adventure.text.Component.text(
                            "剑：" + (sword.isBlank() ? "未设置" : sword)),
                    net.kyori.adventure.text.Component.text(
                            "弓：" + (bow.isBlank() ? "未设置" : bow)),
                    Msg.mini("<gray>首次 499，之后每次 99</gray>"),
                    Msg.mini("<yellow>点击查看命令</yellow>")
            ));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack simple(Player viewer, Material material, String nameKey, String... loreKeys) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini(plugin.messages().text(viewer, nameKey)));
            List<Component> lore = new ArrayList<>();
            for (String loreKey : loreKeys) {
                lore.add(Msg.mini(plugin.messages().text(viewer, loreKey)));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack cosmeticItem(Player viewer, CosmeticType type) {
        String current = plugin.profiles().get(viewer).equippedCosmetic(type.name());
        Cosmetic equipped = plugin.cosmetics().get(current);
        long owned = plugin.cosmetics().ownedOf(viewer).stream()
                .filter(c -> c.type() == type).count();

        ItemStack stack = new ItemStack(equipped == null ? Material.GRAY_DYE : Material.LIME_DYE);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Msg.mini("<white>"
                    + plugin.messages().text(viewer, "cosmetic.type." + type.name()) + "</white>"));
            List<String> lore = new ArrayList<>();
            lore.add(equipped == null
                    ? plugin.messages().text(viewer, "gui.personal.cosmetic.none")
                    : plugin.messages().text(viewer, "gui.personal.cosmetic.current",
                    "name", equipped.name()));
            lore.add(plugin.messages().text(viewer, "gui.personal.cosmetic.owned",
                    "count", String.valueOf(owned)));
            lore.add(plugin.messages().text(viewer, owned == 0
                    ? "gui.personal.cosmetic.not-owned" : "gui.personal.cosmetic.switch"));
            meta.lore(lore.stream().map(Msg::mini).toList());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null
                || !event.getClickedInventory().equals(event.getInventory())) {
            return;
        }
        int slot = event.getRawSlot();

        if (slot < 9 && slot < holder.layoutIds.size()) {
            String id = holder.layoutIds.get(slot);
            plugin.playerSettings().setLayout(player, id);
            plugin.messages().send(player, "gui.personal.msg.layout-switched",
                    "name", plugin.settings().layout(id).name());
            open(player);
            return;
        }

        for (int i = 0; i < CATEGORY_SLOTS.length; i++) {
            if (slot == CATEGORY_SLOTS[i]) {
                player.closeInventory();
                plugin.cosmeticGui().openCategory(player, CATEGORIES[i], 0);
                return;
            }
        }

        if (slot == 34) {
            player.closeInventory();
            plugin.boardPanel().open(player);
            return;
        }

        if (slot == SLOT_PRIVATE_ROOM) {
            openPrivateRoomEntry(player);
            return;
        }

        if (slot == 32) {
            boolean on = plugin.playerSettings().toggle(player,
                    PlayerSettingsService.KEY_BOTS, true);
            plugin.bots().refreshVisibility(player);
            plugin.messages().send(player, on
                    ? "gui.personal.msg.bots-on" : "gui.personal.msg.bots-off");
            open(player);
            return;
        }

        if (slot == 31) {
            player.closeInventory();
            Msg.info(player, plugin.settings().prefix(),
                    "<gray>使用</gray> <white>/lbc weaponname sword|bow <名称></white>"
                            + " <dark_gray>·</dark_gray> <gray>支持 &a &b &c &l</gray>");
            return;
        }

        if (slot >= 27 && slot <= 30) {
            String key = switch (slot) {
                case 27 -> "sword";
                case 28 -> "bow";
                case 29 -> "arrows";
                default -> "food";
            };
            int current = plugin.playerSettings().slot(player, key, 0);
            plugin.playerSettings().setSlot(player, key, (current + 1) % 9);
            open(player);
            return;
        }

        if (slot == SLOT_CLEAR) {
            for (CosmeticType type : CosmeticType.values()) {
                plugin.cosmetics().unequip(player, type);
            }
            plugin.display().refresh(player);
            plugin.messages().send(player, "gui.personal.msg.cleared");
            open(player);
        }
    }

    private boolean showPrivateRoomEntry(Player player) {
        if (plugin.privateRooms() == null || !plugin.settings().privateRoomEnabled()
                || !player.hasPermission("litebrawl.private-room.create")) {
            return false;
        }
        return plugin.privateRooms().isInRoom(player) || !plugin.game().isPlaying(player);
    }

    private ItemStack privateRoomItem(Player player) {
        var room = plugin.privateRooms().roomOf(player.getUniqueId());
        if (room != null) {
            return simple(player, Material.NETHER_STAR, "<gold>私人房间管理</gold>",
                    "<gray>当前房间：<white>" + room.id() + "</white></gray>",
                    "<gray>成员：<white>" + room.members().size() + "</white> 人</gray>",
                    "<yellow>点击打开独立管理界面</yellow>");
        }
        var team = plugin.teams().teamOf(player.getUniqueId());
        if (team != null && !team.leader().equals(player.getUniqueId())) {
            return simple(player, Material.GRAY_DYE, "<gray>私人房间</gray>",
                    "<red>只有组队长可以创建私人房间</red>",
                    "<dark_gray>请让队长打开个人设置</dark_gray>");
        }
        var profile = plugin.profiles().get(player);
        if (!profile.isHydrated()) {
            return simple(player, Material.GRAY_DYE, "<gray>私人房间</gray>",
                    "<red>玩家数据尚未加载完成</red>");
        }
        long cost = plugin.settings().privateRoomCost();
        return profile.privateRoomUnlocked()
                ? simple(player, Material.ENDER_PEARL, "<gold>私人房间</gold>",
                "<green>已永久解锁</green>",
                "<gray>点击立即克隆当前地图</gray>",
                "<yellow>点击创建</yellow>")
                : simple(player, Material.ENDER_PEARL, "<gold>开通私人房间</gold>",
                "<gray>首次需要 <gold>" + cost + "</gold> 硬币</gray>",
                "<gray>当前硬币：<gold>" + profile.getCoins() + "</gold></gray>",
                profile.getCoins() >= cost
                        ? "<yellow>点击直接开通并创建</yellow>"
                        : "<red>硬币不足</red>");
    }

    private void openPrivateRoomEntry(Player player) {
        if (plugin.privateRooms() == null || !plugin.settings().privateRoomEnabled()
                || !player.hasPermission("litebrawl.private-room.create")) {
            plugin.messages().send(player, "error.no-permission");
            return;
        }
        var room = plugin.privateRooms().roomOf(player.getUniqueId());
        if (room != null) {
            player.closeInventory();
            plugin.privateRoomGui().open(player);
            return;
        }
        if (plugin.game().isPlaying(player)) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>请先回到公共大厅，再创建私人房间。</red>");
            return;
        }
        var team = plugin.teams().teamOf(player.getUniqueId());
        if (team != null && !team.leader().equals(player.getUniqueId())) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>只有组队长可以创建私人房间。</red>");
            return;
        }
        var profile = plugin.profiles().get(player);
        if (!profile.isHydrated()) {
            plugin.messages().send(player, "game.data-loading");
            return;
        }
        long cost = plugin.settings().privateRoomCost();
        if (!profile.privateRoomUnlocked() && profile.getCoins() < cost) {
            Msg.info(player, plugin.settings().prefix(),
                    "<red>首次开通需要 <gold>%cost%</gold> 硬币，当前只有 <gold>%have%</gold>。</red>",
                    "cost", String.valueOf(cost), "have", String.valueOf(profile.getCoins()));
            return;
        }
        player.closeInventory();
        Msg.info(player, plugin.settings().prefix(),
                profile.privateRoomUnlocked()
                        ? "<gray>已永久解锁，正在克隆当前地图，请稍候…</gray>"
                        : "<gray>正在开通并克隆当前地图，请稍候…</gray>");
        plugin.privateRooms().create(player, result -> Msg.info(player, plugin.settings().prefix(),
                result.success() ? "<green>%message%</green>" : "<red>%message%</red>",
                "message", result.message()));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    /** 在已拥有的同类外观之间循环，越界表示卸下。 */
    private void cycle(Player player, CosmeticType type) {
        List<Cosmetic> owned = plugin.cosmetics().ownedOf(player).stream()
                .filter(c -> c.type() == type)
                .toList();
        if (owned.isEmpty()) {
            plugin.messages().send(player, "gui.personal.msg.no-cosmetic");
            return;
        }
        String current = plugin.profiles().get(player).equippedCosmetic(type.name());
        int index = -1;
        for (int i = 0; i < owned.size(); i++) {
            if (owned.get(i).id().equals(current)) {
                index = i;
                break;
            }
        }
        int next = index + 1;
        if (next >= owned.size()) {
            plugin.cosmetics().unequip(player, type);
            plugin.messages().send(player, "gui.personal.msg.unequipped",
                    "type", plugin.messages().text(player, "cosmetic.type." + type.name()));
        } else {
            plugin.cosmetics().equip(player, owned.get(next).id());
            plugin.messages().send(player, "gui.personal.msg.equipped",
                    "name", Msg.plain(Msg.mini(owned.get(next).name())));
        }
        plugin.display().refresh(player);
    }
}
