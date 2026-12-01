// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleBinaryOperator;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.IllegalPluginAccessException;

final class ArenaSetup implements CommandExecutor, Listener {
    private static final String[] STEPS = {"corner1", "corner2", "first", "second", "exit"};
    private final ArenaPlugin plugin;
    private final Path file;
    private final Map<UUID, List<Location>> drafts = new HashMap<>();
    private boolean saving;

    ArenaSetup(ArenaPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("venue.yml");
    }

    static ArenaVenue read(ArenaPlugin plugin) {
        Path saved = plugin.getDataFolder().toPath().resolve("venue.yml");
        if (Files.notExists(saved)) {
            return ArenaVenue.read(plugin.getServer(), plugin.getConfig());
        }
        try {
            if (!Files.isRegularFile(saved) || Files.size(saved) > 16_384) {
                throw new IOException("Ожидается файл до 16 КиБ.");
            }
            YamlConfiguration data = new YamlConfiguration();
            data.load(saved.toFile());
            return ArenaVenue.read(plugin.getServer(), data);
        } catch (IOException | InvalidConfigurationException failure) {
            throw new IllegalArgumentException("Не удалось прочитать venue.yml.", failure);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && "status".equalsIgnoreCase(args[0])) {
            if (sender.hasPermission("garena.view")) {
                plugin.report(sender);
            } else {
                plugin.send(sender, "admin-denied", "Недостаточно прав.");
            }
            return true;
        }
        if (args.length == 1 && "cancel".equalsIgnoreCase(args[0])) {
            if (sender.hasPermission("garena.cancel-match")) {
                plugin.cancelMatch(sender);
            } else {
                plugin.send(sender, "admin-denied", "Недостаточно прав.");
            }
            return true;
        }
        if (args.length != 2 || !"setup".equalsIgnoreCase(args[0])) {
            return false;
        }
        if (!(sender instanceof Player) || !sender.hasPermission("garena.setup")) {
            plugin.send(sender, "setup-denied", "Настройка доступна игроку с правом garena.setup.");
            return true;
        }
        Player player = (Player) sender;
        UUID id = player.getUniqueId();
        if ("start".equalsIgnoreCase(args[1])) {
            if (drafts.size() >= 16 && !drafts.containsKey(id)) {
                plugin.send(sender, "setup-busy", "Слишком много открытых настроек.");
                return true;
            }
            drafts.put(id, new ArrayList<>());
        } else if ("abort".equalsIgnoreCase(args[1])) {
            drafts.remove(id);
            plugin.send(sender, "setup-aborted", "Черновик удалён.");
            return true;
        } else {
            List<Location> points = drafts.get(id);
            if (points == null) {
                plugin.send(sender, "setup-start", "Начните с /garenaadmin setup start.");
                return true;
            }
            if ("save".equalsIgnoreCase(args[1]) && points.size() == STEPS.length) {
                return save(player, points);
            }
            if (points.size() < STEPS.length && STEPS[points.size()].equalsIgnoreCase(args[1])) {
                points.add(player.getLocation());
            }
        }
        int next = drafts.get(id).size();
        plugin.send(sender, "setup-next", "Следующая команда: /garenaadmin setup {player}",
                next == STEPS.length ? "save" : STEPS[next]);
        return true;
    }

    @EventHandler
    public void forget(PlayerQuitEvent event) {
        drafts.remove(event.getPlayer().getUniqueId());
    }

    private boolean save(Player player, List<Location> points) {
        if (saving) {
            plugin.send(player, "setup-busy", "Ожидайте окончания записи.");
            return true;
        }
        String encoded;
        try {
            encoded = validate(points);
        } catch (IllegalArgumentException invalid) {
            player.sendMessage(invalid.getMessage());
            return true;
        }
        UUID id = player.getUniqueId();
        saving = true;
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> write(id, points, encoded));
        return true;
    }

    private String validate(List<Location> points) {
        Location firstCorner = points.get(0);
        Location secondCorner = points.get(1);
        for (int i = 1; i < 4; i++) {
            if (!firstCorner.getWorld().equals(points.get(i).getWorld())) {
                throw new IllegalArgumentException("Углы и точки дуэли должны быть в одном мире.");
            }
        }
        YamlConfiguration data = new YamlConfiguration();
        data.set("venue.world", firstCorner.getWorld().getName());
        point(data, "venue.min", boundary(firstCorner, secondCorner, Math::min));
        point(data, "venue.max", boundary(firstCorner, secondCorner, Math::max));
        point(data, "venue.first", points.get(2));
        point(data, "venue.second", points.get(3));
        point(data, "venue.exit", points.get(4));
        data.set("venue.exit.world", points.get(4).getWorld().getName());
        ArenaVenue candidate = ArenaVenue.read(plugin.getServer(), data);
        if (!candidate.playable()) {
            throw new IllegalArgumentException("Входы и выход должны быть безопасны, а их чанки загружены.");
        }
        if (plugin.getConfig().getBoolean("ffa.enabled")) {
            ArenaZone ffa = ArenaZone.read(plugin.getServer(), plugin.getConfig(), "ffa");
            if (candidate.zone.overlaps(ffa) || candidate.contains(ffa.exit) || ffa.contains(candidate.exit)) {
                throw new IllegalArgumentException("Площадка дуэли пересекается с зоной или выходом FFA.");
            }
        }
        return data.saveToString();
    }

    private static Location boundary(Location first, Location second, DoubleBinaryOperator choose) {
        return new Location(first.getWorld(),
                choose.applyAsDouble(first.getX(), second.getX()),
                choose.applyAsDouble(first.getY(), second.getY()),
                choose.applyAsDouble(first.getZ(), second.getZ()));
    }

    private static void point(YamlConfiguration data, String path, Location location) {
        data.set(path + ".x", location.getX());
        data.set(path + ".y", location.getY());
        data.set(path + ".z", location.getZ());
    }

    private void write(UUID id, List<Location> draft, String text) {
        boolean saved = false;
        try {
            Path temp = Files.createTempFile(file.getParent(), "venue-", ".yml");
            try {
                Files.write(temp, text.getBytes(StandardCharsets.UTF_8));
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                saved = true;
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException failure) {
            plugin.getLogger().warning("Не удалось сохранить venue.yml: " + failure.getClass().getSimpleName());
        }
        boolean completed = saved;
        try {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                saving = false;
                if (completed) {
                    drafts.remove(id, draft);
                }
                plugin.send(plugin.getServer().getPlayer(id), completed ? "setup-saved" : "setup-failed", completed
                        ? "Площадка сохранена в venue.yml. Настройки применятся после перезапуска."
                        : "Не удалось сохранить площадку. Прежняя конфигурация сохранена.");
            });
        } catch (IllegalPluginAccessException disabled) {
            // Сохранённая конфигурация применяется при следующем запуске.
        }
    }
}
