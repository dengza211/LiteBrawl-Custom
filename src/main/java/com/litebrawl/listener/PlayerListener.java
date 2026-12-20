package com.litebrawl.listener;

import com.litebrawl.LiteBrawlPlugin;
import com.litebrawl.compat.AuthMeCompat;
import com.litebrawl.compat.PlatformScheduler;
import com.litebrawl.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 玩家生命周期：进服、死亡、重生、右键开始。 */
public final class PlayerListener implements Listener {

    private final LiteBrawlPlugin plugin;
    private final Set<UUID> waitingAuth = ConcurrentHashMap.newKeySet();

    public PlayerListener(LiteBrawlPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.profiles().loadAsync(player);
        // 首次进服按客户端语言选一次（档案里已有语言就不动它）
        plugin.languages().onJoin(player);
        PlatformScheduler.runEntityLater(plugin, player, 5L, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (!AuthMeCompat.isAuthenticated(player)) {
                waitingAuth.add(player.getUniqueId());
                return;
            }
            finishJoin(player);
        });
    }

    private void finishJoin(Player player) {
        if (!player.isOnline()) {
            return;
        }
        plugin.game().prepareLobby(player);
        plugin.sidebar().update(player);
        plugin.display().refresh(player);
        plugin.bots().refreshVisibility(player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAuthMove(PlayerMoveEvent event) {
        if (waitingAuth.isEmpty()) {
            return;
        }
        Player player = event.getPlayer();
        if (waitingAuth.contains(player.getUniqueId())
                && AuthMeCompat.isAuthenticated(player)
                && waitingAuth.remove(player.getUniqueId())) {
            finishJoin(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (plugin.game().isPlaying(player)) {
            plugin.getLogger().info("玩家 " + player.getName() + " 在战场断开连接: reason="
                    + event.getReason() + ", world=" + player.getWorld().getName());
        }
        plugin.game().handleDisconnectKill(player);
        if (plugin.privateRooms() != null) {
            plugin.privateRooms().onQuit(player);
        }
        waitingAuth.remove(player.getUniqueId());
        // game.quit 里现在一并清延迟传送、观战、连杀阶梯与本局统计（D6 的清单在这条路径上）
        plugin.game().quit(player);
        plugin.teams().quit(player);
        plugin.sidebar().remove(player);
        // 按玩家维度保存的状态都要一起清：原来只清了上面四家，反刷分历史、赏金连杀、
        // 战斗标签、地图投票都会对离线玩家永久保留（票还会继续计入轮换，D6）。
        plugin.antiFarm().clear(player.getUniqueId());
        // N5：退出**不能**清战斗标签和赏金 —— 拔线重连跑掉、赏金被洗掉都是现成的漏洞。
        // 战斗标签保留 30 秒的重连窗口；赏金只清连杀，赏金本身由内存治理兜底。
        plugin.bounty().markQuit(player.getUniqueId());
        plugin.combatTag().markQuit(player.getUniqueId());
        plugin.votes().remove(player.getUniqueId());
        plugin.languages().forget(player.getUniqueId());
        plugin.profiles().unload(player);
        // N11：即死方块临时切过去的创造模式要还回去，否则下次正常死亡会把他变回创造
        plugin.lethalBlocks().clearRestore(player.getUniqueId());
    }

    /** 即死方块改由 LethalBlockService 轮询判定（站桩不移动时事件不会触发）。 */

    /**
     * 被踢：quit 事件随后也会到，但踢人可能发生在延迟传送的最后一 tick，
     * 这里提前取消一次，保证不会先被传送再被踢下线（幂等，重复调用无副作用）。
     */
    @EventHandler
    public void onKick(org.bukkit.event.player.PlayerKickEvent event) {
        Player player = event.getPlayer();
        plugin.autoRespawn().cancel(player.getUniqueId());
        plugin.spectate().cancel(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(PlayerDeathEvent event) {
        plugin.game().handleDeath(event);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Location privateSpawn = plugin.privateRooms() == null
                ? null : plugin.privateRooms().respawnLocation(event.getPlayer());
        Location spawn = privateSpawn != null ? privateSpawn : plugin.maps().activeSpawn();
        if (spawn != null) {
            event.setRespawnLocation(spawn);
        }
        plugin.game().onRespawn(event.getPlayer());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player joined = event.getPlayer();
        if (!AuthMeCompat.isAuthenticated(joined)) {
            event.setCancelled(true);
            return;
        }
        if (waitingAuth.remove(joined.getUniqueId())) {
            event.setCancelled(true);
            finishJoin(joined);
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        if (plugin.teams().isTeamItem(item)) {
            event.setCancelled(true);
            plugin.teams().openGui(event.getPlayer());
            return;
        }
        if (plugin.kits().isShopButton(item)) {
            event.setCancelled(true);
            plugin.shop().open(event.getPlayer());
            return;
        }
        if (plugin.kits().isCosmeticButton(item)) {
            event.setCancelled(true);
            plugin.cosmeticShop().open(event.getPlayer());
            return;
        }
        if (plugin.kits().isSettingsButton(item)) {
            event.setCancelled(true);
            plugin.settingsGui().open(event.getPlayer());
            return;
        }
        if (plugin.kits().isPersonalButton(item)) {
            event.setCancelled(true);
            plugin.personalGui().open(event.getPlayer());
            return;
        }
        if (plugin.kits().isLobbyButton(item)) {
            event.setCancelled(true);
            Player player = event.getPlayer();
            if (plugin.combatTag().inCombat(player)) {
                plugin.messages().send(player, "lobby.combat-blocked",
                        "seconds", String.valueOf(plugin.combatTag().remainingSeconds(player)));
                return;
            }
            plugin.lobby().send(player);
            return;
        }
        if (!plugin.kits().isStartItem(item)) {
            return;
        }
        event.setCancelled(true);
        plugin.game().start(event.getPlayer());
    }
}
