// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

final class ArenaGear implements Listener {
    private static final int INVENTORY_SIZE = 41;
    private final ArenaPlugin plugin;
    private final NamespacedKey snapshotKey;
    private ItemStack[] kit;
    private String fallback;

    ArenaGear(ArenaPlugin plugin) {
        this.plugin = plugin;
        this.snapshotKey = new NamespacedKey(plugin, "duel-snapshot");
    }

    void configure(ConfigurationSection config) {
        fallback = config.getString("kit.recovery-fallback", "");
        if (!config.getBoolean("kit.enabled")) {
            return;
        }
        if (!"exit-or-spawn".equals(fallback) && !"spawn".equals(fallback) && !"original-only".equals(fallback)) {
            throw new IllegalArgumentException("Для комплекта укажите kit.recovery-fallback.");
        }
        ConfigurationSection slots = config.getConfigurationSection("kit.slots");
        if (slots == null || slots.getKeys(false).isEmpty()) {
            throw new IllegalArgumentException("Для временного комплекта укажите kit.slots.");
        }
        ItemStack[] configured = new ItemStack[INVENTORY_SIZE];
        for (String key : slots.getKeys(false)) {
            if (!key.matches("0|[1-9][0-9]?")) {
                throw new IllegalArgumentException("Некорректный слот комплекта: " + key);
            }
            int slot = Integer.parseInt(key);
            String name = slots.getString(key + ".material", "");
            Material material = Material.matchMaterial(name);
            int amount = slots.getInt(key + ".amount", 1);
            if (slot >= configured.length || material == null || !material.isItem() || material.isAir()
                    || amount < 1 || amount > material.getMaxStackSize()
                    || (slots.contains(key + ".amount") && !slots.isInt(key + ".amount"))) {
                throw new IllegalArgumentException("Некорректный предмет комплекта в слоте " + key + ".");
            }
            configured[slot] = new ItemStack(material, amount);
        }
        kit = configured;
    }

    boolean enabled() {
        return kit != null;
    }

    boolean pending(Player player) {
        return player.getPersistentDataContainer().has(snapshotKey, PersistentDataType.STRING);
    }

    String prepare(Player player) {
        player.closeInventory();
        if (pending(player) || player.getInventory().getSize() != INVENTORY_SIZE
                || !player.getItemOnCursor().getType().isAir()) {
            throw new IllegalStateException("Игрок не готов к выдаче комплекта.");
        }
        String snapshot = ArenaSnapshot.capture(player);
        try {
            ArenaSnapshot.decode(snapshot, INVENTORY_SIZE);
        } catch (InvalidConfigurationException invalid) {
            throw new IllegalArgumentException("Не удалось проверить снимок игрока.", invalid);
        }
        return snapshot;
    }

    boolean equip(Player player, String snapshot) {
        player.getPersistentDataContainer().set(snapshotKey, PersistentDataType.STRING, snapshot);
        player.setGameMode(GameMode.ADVENTURE);
        if (player.getGameMode() != GameMode.ADVENTURE) {
            return false;
        }
        ItemStack[] contents = new ItemStack[kit.length];
        for (int i = 0; i < kit.length; i++) {
            contents[i] = kit[i] == null ? null : kit[i].clone();
        }
        player.getInventory().setContents(contents);
        for (PotionEffect active : player.getActivePotionEffects()) {
            player.removePotionEffect(active.getType());
        }
        player.setHealth(player.getMaxHealth());
        player.setFoodLevel(20);
        player.setSaturation(5);
        player.setExhaustion(0);
        return true;
    }

    boolean restore(Player player) {
        String encoded = player.getPersistentDataContainer().get(snapshotKey, PersistentDataType.STRING);
        if (encoded == null) {
            return true;
        }
        if (player.isDead()) {
            return false;
        }
        try {
            ArenaSnapshot snapshot = ArenaSnapshot.decode(encoded, player.getInventory().getSize());
            Location original = snapshot.originalPosition(plugin.getServer());
            if (!move(player, original) && !moveToFallback(player)) {
                return false;
            }
            if (!snapshot.restore(player)) {
                return false;
            }
            player.getPersistentDataContainer().remove(snapshotKey);
            return true;
        } catch (InvalidConfigurationException | RuntimeException failure) {
            plugin.getLogger().warning("Не удалось восстановить снимок дуэли игрока " + player.getUniqueId()
                    + " (" + failure.getClass().getSimpleName() + ").");
            return false;
        }
    }

    void recover(Player player) {
        if (!player.isDead() && pending(player) && !restore(player)) {
            String message = plugin.getConfig().getString("messages.recovery-denied",
                    "Восстановление после дуэли ожидает безопасной точки. Обратитесь к оператору.");
            player.kickPlayer(message);
        }
    }

    private boolean moveToFallback(Player player) {
        if ("exit-or-spawn".equals(fallback)) {
            return move(player, plugin.duelExit()) || move(player, primarySpawn());
        }
        return "spawn".equals(fallback) && move(player, primarySpawn());
    }

    private Location primarySpawn() {
        return plugin.getServer().getWorlds().isEmpty() ? null
                : plugin.getServer().getWorlds().get(0).getSpawnLocation();
    }

    private boolean move(Player player, Location target) {
        return target != null && ArenaZone.safe(target)
                && player.teleport(target.clone(), TeleportCause.PLUGIN)
                && plugin.outsidePlayAreas(player.getLocation()) && ArenaZone.safe(player.getLocation());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void join(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (pending(player)) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && !player.isDead()) {
                    recover(player);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player && pending((Player) event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void arrow(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof AbstractArrow && event.getEntity().getShooter() instanceof Player
                && pending((Player) event.getEntity().getShooter())) {
            ((AbstractArrow) event.getEntity()).setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if ((!(event instanceof Cancellable) || !((Cancellable) event).isCancelled()) && pending(event.getEntity())) {
            event.getDrops().clear();
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player && pending((Player) event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player && pending((Player) event.getWhoClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player && pending((Player) event.getWhoClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void changeBlock(BlockBreakEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void empty(PlayerBucketEmptyEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interactEntity(PlayerInteractEntityEvent event) {
        if (pending(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void command(PlayerCommandPreprocessEvent event) {
        if (!pending(event.getPlayer())) {
            return;
        }
        String[] parts = event.getMessage().trim().split("\\s+");
        if (parts.length == 2 && ("/garena".equalsIgnoreCase(parts[0])
                || "/g-arena:garena".equalsIgnoreCase(parts[0])) && "leave".equalsIgnoreCase(parts[1])) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(plugin.getConfig().getString("messages.kit-command-denied",
                "Во время дуэли с комплектом доступна только команда /garena leave."));
    }
}
