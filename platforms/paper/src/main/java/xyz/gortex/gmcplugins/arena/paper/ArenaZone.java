// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

final class ArenaZone {
    final World world;
    final Location exit;
    private final Location minimum;
    private final Location maximum;

    private ArenaZone(World world, Location exit, Location min, Location max) {
        this.world = world;
        this.exit = exit;
        this.minimum = min;
        this.maximum = max;
    }

    static ArenaZone read(Server server, ConfigurationSection config, String path) {
        World world = world(server, config.getString(path + ".world"));
        World exitWorld = world(server, config.getString(path + ".exit.world"));
        Location exit = point(config, path + ".exit", exitWorld);
        Location min = point(config, path + ".min", world);
        Location max = point(config, path + ".max", world);
        ArenaZone zone = new ArenaZone(world, exit, min, max);
        if (!world.getPVP() || min.getX() > max.getX() || min.getY() > max.getY()
                || min.getZ() > max.getZ() || zone.contains(exit)) {
            throw new IllegalArgumentException(path + ": нужны PvP-мир, корректные границы и выход за пределами зоны.");
        }
        return zone;
    }

    boolean contains(Location location) {
        return location != null && world.equals(location.getWorld())
                && location.getX() >= minimum.getX() && location.getX() <= maximum.getX()
                && location.getY() >= minimum.getY() && location.getY() <= maximum.getY()
                && location.getZ() >= minimum.getZ() && location.getZ() <= maximum.getZ();
    }

    boolean overlaps(ArenaZone other) {
        return world.equals(other.world)
                && minimum.getX() <= other.maximum.getX() && other.minimum.getX() <= maximum.getX()
                && minimum.getY() <= other.maximum.getY() && other.minimum.getY() <= maximum.getY()
                && minimum.getZ() <= other.maximum.getZ() && other.minimum.getZ() <= maximum.getZ();
    }

    static boolean safe(Location location) {
        World targetWorld = location.getWorld();
        int y = location.getBlockY();
        if (targetWorld == null || !targetWorld.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                || !targetWorld.getWorldBorder().isInside(location) || y < 1 || y + 1 >= targetWorld.getMaxHeight()) {
            return false;
        }
        Material floor = location.clone().add(0, -1, 0).getBlock().getType();
        return floor.isSolid() && floor != Material.MAGMA_BLOCK && floor != Material.CACTUS
                && floor != Material.CAMPFIRE && floor != Material.SOUL_CAMPFIRE
                && location.getBlock().getType().isAir() && location.clone().add(0, 1, 0).getBlock().getType().isAir();
    }

    static boolean sameBlock(Location first, Location second) {
        return first.getWorld() != null && first.getWorld().equals(second.getWorld())
                && first.getBlockX() == second.getBlockX() && first.getBlockY() == second.getBlockY()
                && first.getBlockZ() == second.getBlockZ();
    }

    static Location point(ConfigurationSection config, String key, World world) {
        double x = coordinate(config, key + ".x", -29_999_984, 29_999_984);
        double y = coordinate(config, key + ".y", 1, world.getMaxHeight() - 1);
        double z = coordinate(config, key + ".z", -29_999_984, 29_999_984);
        return new Location(world, x, y, z);
    }

    private static World world(Server server, String name) {
        World world = name == null || name.isEmpty() ? null : server.getWorld(name);
        if (world == null) {
            throw new IllegalArgumentException("В конфигурации должна быть указана загруженная карта: " + name);
        }
        return world;
    }

    private static double coordinate(ConfigurationSection config, String key, double min, double max) {
        Object raw = config.get(key);
        double value = raw instanceof Number ? ((Number) raw).doubleValue() : Double.NaN;
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException("Координата " + key + " вне допустимых границ.");
        }
        return value;
    }
}
