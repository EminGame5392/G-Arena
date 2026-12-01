// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

final class ArenaSnapshot {
    private static final int MAX_CHARS = 262_144;
    private static final int FORMAT = 1;
    private final YamlConfiguration data;
    private final ItemStack[] inventory;
    private final List<PotionEffect> effects;
    private final GameMode mode;

    private ArenaSnapshot(YamlConfiguration data, ItemStack[] inventory, List<PotionEffect> effects, GameMode mode) {
        this.data = data;
        this.inventory = inventory;
        this.effects = effects;
        this.mode = mode;
    }

    static String capture(Player player) {
        YamlConfiguration data = new YamlConfiguration();
        data.set("format", FORMAT);
        Location position = player.getLocation();
        data.set("location.world", position.getWorld().getUID().toString());
        data.set("location.x", position.getX());
        data.set("location.y", position.getY());
        data.set("location.z", position.getZ());
        data.set("location.yaw", (double) position.getYaw());
        data.set("location.pitch", (double) position.getPitch());
        data.set("contents", Arrays.asList(player.getInventory().getContents()));
        data.set("selected-slot", player.getInventory().getHeldItemSlot());
        data.set("effects", new ArrayList<>(player.getActivePotionEffects()));
        data.set("gamemode", player.getGameMode().name());
        data.set("health", player.getHealth());
        data.set("food", player.getFoodLevel());
        data.set("saturation", (double) player.getSaturation());
        data.set("exhaustion", (double) player.getExhaustion());
        data.set("experience", (double) player.getExp());
        data.set("level", player.getLevel());
        data.set("total-experience", player.getTotalExperience());
        String encoded = data.saveToString();
        checkSize(encoded);
        return encoded;
    }

    static ArenaSnapshot decode(String encoded, int inventorySize) throws InvalidConfigurationException {
        checkSize(encoded);
        YamlConfiguration data = new YamlConfiguration();
        data.loadFromString(encoded);
        List<?> items = data.getList("contents");
        List<?> savedEffects = data.getList("effects");
        if (data.getInt("format") != FORMAT || items == null || items.size() != inventorySize
                || savedEffects == null) {
            throw new IllegalArgumentException("Несовместимый снимок дуэли.");
        }
        ItemStack[] inventory = new ItemStack[inventorySize];
        for (int index = 0; index < inventory.length; index++) {
            Object item = items.get(index);
            if (item != null && !(item instanceof ItemStack)) {
                throw new IllegalArgumentException("Некорректный предмет в снимке дуэли.");
            }
            inventory[index] = item == null ? null : ((ItemStack) item).clone();
        }
        List<PotionEffect> effects = new ArrayList<>();
        for (Object effect : savedEffects) {
            if (!(effect instanceof PotionEffect)) {
                throw new IllegalArgumentException("Некорректный эффект в снимке дуэли.");
            }
            effects.add((PotionEffect) effect);
        }
        GameMode mode = GameMode.valueOf(data.getString("gamemode", ""));
        validateState(data);
        return new ArenaSnapshot(data, inventory, effects, mode);
    }

    private static void validateState(YamlConfiguration data) {
        UUID.fromString(data.getString("location.world", ""));
        bounded(data, "location.x", -30_000_000, 30_000_000);
        bounded(data, "location.y", -2_048, 2_048);
        bounded(data, "location.z", -30_000_000, 30_000_000);
        bounded(data, "location.yaw", -Float.MAX_VALUE, Float.MAX_VALUE);
        bounded(data, "location.pitch", -Float.MAX_VALUE, Float.MAX_VALUE);
        bounded(data, "health", Double.MIN_VALUE, Double.MAX_VALUE);
        bounded(data, "selected-slot", 0, 8);
        bounded(data, "food", 0, 20);
        bounded(data, "saturation", 0, Float.MAX_VALUE);
        bounded(data, "exhaustion", 0, Float.MAX_VALUE);
        bounded(data, "experience", 0, 1);
        bounded(data, "level", 0, Integer.MAX_VALUE);
        bounded(data, "total-experience", 0, Integer.MAX_VALUE);
    }

    Location originalPosition(Server server) {
        World world = server.getWorld(UUID.fromString(data.getString("location.world")));
        return world == null ? null : new Location(world, data.getDouble("location.x"),
                data.getDouble("location.y"), data.getDouble("location.z"),
                (float) data.getDouble("location.yaw"), (float) data.getDouble("location.pitch"));
    }

    boolean restore(Player player) {
        if (player.getGameMode() != mode) {
            player.setGameMode(mode);
            if (player.getGameMode() != mode) {
                return false;
            }
        }
        player.getInventory().setContents(inventory);
        player.getInventory().setHeldItemSlot(data.getInt("selected-slot"));
        for (PotionEffect active : player.getActivePotionEffects()) {
            player.removePotionEffect(active.getType());
        }
        player.addPotionEffects(effects);
        player.setHealth(Math.min(data.getDouble("health"), player.getMaxHealth()));
        player.setFoodLevel(data.getInt("food"));
        player.setSaturation((float) data.getDouble("saturation"));
        player.setExhaustion((float) data.getDouble("exhaustion"));
        player.setTotalExperience(data.getInt("total-experience"));
        player.setLevel(data.getInt("level"));
        player.setExp((float) data.getDouble("experience"));
        return true;
    }

    private static void checkSize(String encoded) {
        if (encoded.isEmpty() || encoded.length() > MAX_CHARS) {
            throw new IllegalArgumentException("Снимок дуэли вышел за допустимый размер.");
        }
    }

    private static void bounded(YamlConfiguration data, String key, double lower, double upper) {
        double value = data.getDouble(key, Double.NaN);
        if (!Double.isFinite(value) || value < lower || value > upper) {
            throw new IllegalArgumentException("Повреждено поле снимка дуэли: " + key);
        }
    }
}
