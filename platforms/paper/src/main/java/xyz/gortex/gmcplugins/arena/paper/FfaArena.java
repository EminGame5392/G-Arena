// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

final class FfaArena implements Listener {
    private final ArenaPlugin plugin;
    private final ArenaZone zone;
    private final Location spawn;
    private final int capacity;
    private final Set<UUID> members = new HashSet<>();
    private final Set<UUID> respawnAtExit = new HashSet<>();

    FfaArena(ArenaPlugin plugin, ArenaZone zone, Location spawn, int capacity) {
        this.plugin = plugin;
        this.zone = zone;
        this.spawn = spawn;
        this.capacity = capacity;
    }

    boolean has(UUID player) {
        return members.contains(player);
    }

    boolean contains(Location point) {
        return zone.contains(point);
    }

    Set<UUID> members() {
        return members;
    }

    boolean join(Player player) {
        UUID id = player.getUniqueId();
        if (has(id) || members.size() >= capacity || !zone.world.getPVP()
                || !ArenaZone.safe(spawn) || !ArenaZone.safe(zone.exit)) {
            return false;
        }
        Location origin = player.getLocation();
        // Резерв виден обработчику телепортации до попытки входа.
        members.add(id);
        boolean moved = player.teleport(spawn.clone(), TeleportCause.COMMAND);
        Location actual = player.getLocation();
        if (!moved || !zone.contains(actual) || !ArenaZone.sameBlock(spawn, actual) || !ArenaZone.safe(actual)) {
            members.remove(id);
            if (moved && ArenaZone.safe(origin) && !player.teleport(origin, TeleportCause.PLUGIN)) {
                plugin.getLogger().warning("Не удалось вернуть игрока после перенаправления входа FFA: " + id);
            }
            return false;
        }
        return true;
    }

    boolean leave(Player player) {
        if (!ArenaZone.safe(zone.exit) || !player.teleport(zone.exit.clone(), TeleportCause.COMMAND)
                || zone.contains(player.getLocation())) {
            return false;
        }
        members.remove(player.getUniqueId());
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void restrictMovement(PlayerMoveEvent event) {
        Location destination = event.getTo();
        if (destination == null) {
            return;
        }
        boolean wasInside = zone.contains(event.getFrom());
        boolean isInside = zone.contains(destination);
        if (wasInside != isInside && isInside != has(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void restrictTeleport(PlayerTeleportEvent event) {
        if (zone.contains(event.getTo()) && !has(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void trackTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (has(id) && !zone.contains(event.getTo())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (plugin.getServer().getPlayer(id) == player && !zone.contains(player.getLocation())) {
                    members.remove(id);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Entity source = event.getDamager();
        Object attacker = source instanceof Projectile ? ((Projectile) source).getShooter() : source;
        if (!(attacker instanceof Player)) {
            return;
        }
        Player first = (Player) attacker;
        Player second = (Player) event.getEntity();
        boolean firstInside = zone.contains(first.getLocation());
        boolean secondInside = zone.contains(second.getLocation());
        if ((firstInside || secondInside) && !(firstInside && secondInside
                && has(first.getUniqueId()) && has(second.getUniqueId()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(PlayerDeathEvent event) {
        if (event instanceof Cancellable && ((Cancellable) event).isCancelled()) {
            return;
        }
        UUID id = event.getEntity().getUniqueId();
        if (members.remove(id)) {
            respawnAtExit.add(id);
        }
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        if (respawnAtExit.remove(event.getPlayer().getUniqueId()) && ArenaZone.safe(zone.exit)) {
            event.setRespawnLocation(zone.exit.clone());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        members.remove(id);
        respawnAtExit.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reconnect(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (zone.contains(player.getLocation()) && ArenaZone.safe(zone.exit)) {
            player.teleport(zone.exit.clone(), TeleportCause.PLUGIN);
        }
    }

    void close() {
        for (UUID member : new ArrayList<>(members)) {
            Player player = plugin.getServer().getPlayer(member);
            if (player != null && !player.isDead() && zone.contains(player.getLocation())
                    && ArenaZone.safe(zone.exit)) {
                player.teleport(zone.exit.clone(), TeleportCause.PLUGIN);
            }
        }
        members.clear();
        respawnAtExit.clear();
    }
}
