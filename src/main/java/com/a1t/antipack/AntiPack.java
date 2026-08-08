package com.a1t.antipack;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class AntiPack extends JavaPlugin implements Listener {

    private final Map<String, Long> ipConnections = new HashMap<>();
    private final Map<String, Integer> ipConnectionCounts = new HashMap<>();

    private final Map<UUID, Long> lastCrystalPlaced = new HashMap<>();
    private final Map<UUID, Integer> crystalSpamCount = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        startCrystalCleanup();
        getLogger().info("1a1t-antipack v1.2 (Grim-Style Flight) aktif edildi!");
    }

    // 1. Anti-Bot
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!getConfig().getBoolean("antibot.enabled", true)) return;

        String ip = event.getAddress().getHostAddress();
        long now = System.currentTimeMillis();

        ipConnections.putIfAbsent(ip, now);
        ipConnectionCounts.putIfAbsent(ip, 0);

        if (now - ipConnections.get(ip) < 1000) {
            int count = ipConnectionCounts.get(ip) + 1;
            ipConnectionCounts.put(ip, count);
            int maxConnections = getConfig().getInt("antibot.max-connections-per-second", 3);
            if (count > maxConnections) {
                String kickMsg = getConfig().getString("antibot.kick-message", "§c[1a1t-AntiBot] Cok hizli giris yapiyorsunuz!")
                        .replace("&", "§");
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, kickMsg);
            }
        } else {
            ipConnections.put(ip, now);
            ipConnectionCounts.put(ip, 1);
        }
    }

    // 2. Gamemode ve OP Koruma
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGamemodeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (player.isOp()) return;

        if (getConfig().getBoolean("anti-op-gamemode.prevent-gamemode", true)) {
            if (event.getNewGameMode() != GameMode.SURVIVAL) {
                event.setCancelled(true);
                String msg = getConfig().getString("messages.no-gamemode-permission", "§c[1a1t-AntiPack] Oyun modu degistirme yetkiniz yok.")
                        .replace("&", "§");
                player.sendMessage(msg);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (player.isOp()) return;

        if (getConfig().getBoolean("anti-op-gamemode.prevent-op-command", true)) {
            String cmd = event.getMessage().toLowerCase();
            if (cmd.startsWith("/op ") || cmd.equals("/op") || cmd.startsWith("/minecraft:op")) {
                event.setCancelled(true);
                String msg = getConfig().getString("messages.no-op-permission", "§c[1a1t-AntiPack] Bu komutu kullanamazsin.")
                        .replace("&", "§");
                player.sendMessage(msg);
            }
        }
    }

    // 3. Crystal Limiti
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof EnderCrystal)) return;
        Player player = event.getPlayer();
        if (player == null || player.isOp()) return;

        if (!getConfig().getBoolean("crystal-limit.enabled", true)) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        lastCrystalPlaced.putIfAbsent(uuid, now);
        crystalSpamCount.putIfAbsent(uuid, 0);

        if (now - lastCrystalPlaced.get(uuid) < 1000) {
            int count = crystalSpamCount.get(uuid) + 1;
            crystalSpamCount.put(uuid, count);

            int maxPerSec = getConfig().getInt("crystal-limit.max-per-second", 15);
            if (count > maxPerSec) {
                event.setCancelled(true);
            }
        } else {
            lastCrystalPlaced.put(uuid, now);
            crystalSpamCount.put(uuid, 1);
        }
    }

    // 4. Anti-Flight (GrimAC Mantığı: Anında Geri/Aşağı Çekme)
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player.isOp()) return;
        if (!getConfig().getBoolean("anti-flight.enabled", true)) return;

        if (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE) {
            
            // Elytra ile süzülen oyuncuları engelleme
            if (player.isGliding()) return;

            Location from = event.getFrom();
            Location to = event.getTo();
            if (to == null) return;

            // Yukarı doğru hareket kontrolü (Y ekseni artışı)
            boolean movingUp = to.getY() > from.getY();
            
            // Oyuncunun bastığı zemin kontrolü
            boolean isOnGround = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType() != Material.AIR
                    || player.getLocation().getBlock().getType() != Material.AIR;

            // Eğer havadaysa ve havada kalmaya/yükselmeye çalışıyorsa
            if (!isOnGround) {
                if (movingUp || player.isFlying() || player.getAllowFlight()) {
                    // Yetkileri kapat
                    player.setFlying(false);
                    player.setAllowFlight(false);
                    
                    // Oyuncuyu anında eski konumuna ışınla (GrimAC setback)
                    event.setCancelled(true);
                    
                    // Yerçekimi ivmesini uygula (Anında aşağı çek)
                    player.setVelocity(new Vector(0, -0.5, 0));
                }
            }
        }
    }

    // 5. 5 Dakikadan eski kristalleri silme
    private void startCrystalCleanup() {
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!getConfig().getBoolean("crystal-cleanup.enabled", true)) return;

                int maxTicks = getConfig().getInt("crystal-cleanup.max-age-seconds", 300) * 20;
                for (org.bukkit.World world : Bukkit.getWorlds()) {
                    for (Entity entity : world.getEntities()) {
                        if (entity instanceof EnderCrystal) {
                            if (entity.getTicksLived() >= maxTicks) {
                                entity.remove();
                            }
                        }
                    }
                }
            }
        }.runTaskTimer(this, 1200L, 1200L);
    }
}