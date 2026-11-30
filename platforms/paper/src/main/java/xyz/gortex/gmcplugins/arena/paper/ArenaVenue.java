// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.configuration.ConfigurationSection;

final class ArenaVenue {
    final ArenaZone zone;
    final Location first;
    final Location second;
    final Location exit;

    private ArenaVenue(ArenaZone zone, Location first, Location second) {
        this.zone = zone;
        this.first = first;
        this.second = second;
        this.exit = zone.exit;
    }

    static ArenaVenue read(Server server, ConfigurationSection root) {
        ArenaZone zone = ArenaZone.read(server, root, "venue");
        Location first = ArenaZone.point(root, "venue.first", zone.world);
        Location second = ArenaZone.point(root, "venue.second", zone.world);
        if (!zone.contains(first) || !zone.contains(second) || first.distanceSquared(second) < 4) {
            throw new IllegalArgumentException("Нужны две разные точки внутри зоны дуэли.");
        }
        return new ArenaVenue(zone, first, second);
    }

    boolean contains(Location location) {
        return zone.contains(location);
    }

    boolean playable() {
        return ArenaZone.safe(first) && ArenaZone.safe(second) && ArenaZone.safe(exit);
    }
}
