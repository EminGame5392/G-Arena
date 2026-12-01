// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.arena.paper;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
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
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.scheduler.BukkitTask;
import xyz.gortex.gmcplugins.arena.api.ArenaService;
import xyz.gortex.gmcplugins.arena.common.DuelQueue;
import xyz.gortex.gmcplugins.arena.common.DuelInvitations;
import xyz.gortex.gmcplugins.arena.common.DuelRound;
import xyz.gortex.gmcplugins.core.GCoreApi;

public final class ArenaPlugin extends JavaPlugin implements Listener {
    private final Set<UUID> respawnAtExit = new HashSet<>();
    private ArenaVenue venue;
    private FfaArena ffa;
    private ArenaGear gear;
    private DuelQueue queue;
    private DuelInvitations invitations;
    private long countdown;
    private long timeLimit;
    private DuelRound round;
    private BukkitTask worker;
    private boolean announced;
    private boolean starting;

    @Override
    public void onEnable() {
        if (getServer().getServicesManager().load(GCoreApi.class) == null
                || !getServer().getPluginManager().isPluginEnabled("G-Combat")) {
            getLogger().severe("Для G-Arena нужны запущенные G-Core и G-Combat.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        ArenaSetup setup = new ArenaSetup(this);
        getCommand("garenaadmin").setExecutor(setup);
        getServer().getPluginManager().registerEvents(setup, this);
        getServer().getServicesManager().register(ArenaService.class, this::snapshot, this, ServicePriority.Normal);
        gear = new ArenaGear(this);
        getServer().getPluginManager().registerEvents(gear, this);
        getServer().getScheduler().runTask(this, () -> getServer().getOnlinePlayers().forEach(gear::recover));
        try {
            gear.configure(getConfig());
        } catch (IllegalArgumentException invalid) {
            getLogger().severe(invalid.getMessage());
            return;
        }
        if (!getConfig().getBoolean("enabled")) {
            getLogger().info("Площадка отключена в config.yml.");
            return;
        }
        try {
            if (!"existing-server".equals(getConfig().getString("pvp-rules"))
                    || !"none".equals(getConfig().getString("rewards"))) {
                throw new IllegalArgumentException("Для первого режима явно укажите pvp-rules: existing-server и rewards: none.");
            }
            ArenaVenue configured = ArenaSetup.read(this);
            queue = new DuelQueue(integer("queue-capacity", 2, 1024));
            invitations = new DuelInvitations(integer("invitation-capacity", 1, 1024),
                    TimeUnit.SECONDS.toNanos(integer("invitation-seconds", 1, 300)));
            countdown = TimeUnit.SECONDS.toNanos(integer("countdown-seconds", 0, 30));
            timeLimit = TimeUnit.SECONDS.toNanos(integer("round-seconds", 10, 1800));
            venue = configured;
        } catch (IllegalArgumentException invalid) {
            getLogger().severe(invalid.getMessage());
            return;
        }
        if (getConfig().getBoolean("ffa.enabled")) {
            try {
                ArenaZone zone = ArenaZone.read(getServer(), getConfig(), "ffa");
                Location spawn = ArenaZone.point(getConfig(), "ffa.spawn", zone.world);
                if (!zone.contains(spawn) || zone.overlaps(venue.zone)
                        || zone.contains(venue.exit) || venue.contains(zone.exit)) {
                    throw new IllegalArgumentException("Нужна точка внутри FFA и отдельные зоны с раздельными выходами.");
                }
                ffa = new FfaArena(this, zone, spawn, integer("ffa.capacity", 1, 128));
            } catch (IllegalArgumentException invalid) {
                getLogger().warning("FFA отключено: " + invalid.getMessage());
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        if (ffa != null) {
            getServer().getPluginManager().registerEvents(ffa, this);
        }
        worker = getServer().getScheduler().runTaskTimer(this, this::tick, 1, 1);
        getLogger().info("Площадка дуэлей готова.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (venue == null) {
            send(sender, "disabled", "Арена отключена.");
            return true;
        }
        if (!(sender instanceof Player)) {
            send(sender, "player-only", "Команда доступна игроку.");
            return true;
        }
        if (args.length == 0) {
            return false;
        }
        Player player = (Player) sender;
        String action = args[0].toLowerCase(Locale.ROOT);
        if ("invite".equals(action) || "accept".equals(action)) {
            return args.length == 2 && invitationCommand(player, action, args[1]);
        }
        if (args.length != 1) {
            return false;
        }
        UUID id = player.getUniqueId();
        switch (action) {
            case "join":
                if (!eligible(player) || participates(id) || inFfa(id)
                        || invitations.has(id, System.nanoTime()) || !queue.join(id)) {
                    send(player, "join-denied", "Вход в очередь недоступен.");
                } else {
                    send(player, "queued", "Вы в очереди на дуэль.");
                }
                return true;
            case "leave":
                if (participates(id)) {
                    finish(id, "left", "Участник покинул дуэль.", false);
                } else if (inFfa(id)) {
                    if (ffa.leave(player)) {
                        send(player, "ffa-left", "Вы вышли из FFA.");
                    } else {
                        send(player, "ffa-exit-denied", "Не удалось выйти из FFA.");
                    }
                } else if (cancelInvitation(player)) {
                    return true;
                } else {
                    boolean left = queue.leave(id);
                    send(player, left ? "unqueued" : "not-queued",
                            left ? "Вы вышли из очереди." : "Вы не в очереди и не в дуэли.");
                }
                return true;
            case "ffa":
                if (ffa == null || !player.hasPermission("garena.ffa") || !availableForInvitation(player)
                        || invitations.has(id, System.nanoTime()) || !ffa.join(player)) {
                    send(player, "ffa-denied", "Вход в FFA недоступен.");
                } else {
                    send(player, "ffa-joined", "Вы вошли в FFA.");
                }
                return true;
            case "cancel":
                if (!cancelInvitation(player)) {
                    send(player, "invitation-missing", "Активное приглашение не найдено.");
                }
                return true;
            default:
                return false;
        }
    }

    private boolean cancelInvitation(Player player) {
        UUID id = player.getUniqueId();
        if (!invitations.has(id, System.nanoTime()) || !invitations.cancel(id)) {
            return false;
        }
        send(player, "invitation-cancelled", "Приглашение отменено.");
        return true;
    }

    private boolean invitationCommand(Player player, String action, String opponentName) {
        Player opponent = getServer().getPlayerExact(opponentName);
        if (!availableForInvitation(player) || !availableForInvitation(opponent)) {
            send(player, "invitation-unavailable", "Игрок недоступен для приглашения.");
            return true;
        }
        UUID playerId = player.getUniqueId();
        UUID opponentId = opponent.getUniqueId();
        long now = System.nanoTime();
        if ("invite".equals(action)) {
            if (invitations.send(playerId, opponentId, now)) {
                send(player, "invitation-sent", "Приглашение отправлено.");
                send(opponent, "invitation-received", "{player} приглашает на дуэль. /garena accept {player}",
                        player.getName());
            } else {
                send(player, "invitation-unavailable", "Игрок недоступен для приглашения.");
            }
        } else if (starting || round != null || !queue.headPair().isEmpty()) {
            send(player, "arena-busy", "Площадка занята. Повторите принятие позже.");
        } else if (invitations.accept(playerId, opponentId, now)) {
            startRound(opponent, player);
        } else {
            send(player, "invitation-missing", "Активное приглашение не найдено.");
        }
        return true;
    }

    private boolean availableForInvitation(Player player) {
        return eligible(player) && !participates(player.getUniqueId()) && !inFfa(player.getUniqueId())
                && !queue.contains(player.getUniqueId());
    }

    private boolean inFfa(UUID id) {
        return ffa != null && ffa.has(id);
    }

    private void tick() {
        long now = System.nanoTime();
        if (round != null) {
            if (!announced && (!readyForCountdown(round.first()) || !readyForCountdown(round.second()))) {
                finish(null, "countdown-aborted", "Дуэль отменена: участник больше не готов к старту.", false);
            } else if (round.expired(now)) {
                finish(null, "timeout", "Время дуэли истекло.", false);
            } else if (!announced && round.started(now)) {
                announced = true;
                sendBoth("started", "Дуэль началась.");
            }
            return;
        }
        List<UUID> pair = queue.headPair();
        if (pair.size() < 2) {
            return;
        }
        Player first = getServer().getPlayer(pair.get(0));
        Player second = getServer().getPlayer(pair.get(1));
        if (!eligible(first)) {
            queue.leave(pair.get(0));
        }
        if (!eligible(second)) {
            queue.leave(pair.get(1));
        }
        if (!queue.confirm(pair.get(0), pair.get(1))) {
            return;
        }
        startRound(first, second);
    }

    private boolean readyForCountdown(UUID id) {
        Player player = getServer().getPlayer(id);
        return player != null && player.isOnline() && !player.isDead() && player.hasPermission("garena.play")
                && venue.contains(player.getLocation()) && venue.zone.world.getPVP();
    }

    private void startRound(Player first, Player second) {
        starting = true;
        try {
            startPreparedRound(first, second);
        } finally {
            starting = false;
        }
    }

    private void startPreparedRound(Player first, Player second) {
        if (!venue.playable()) {
            send(first, "unsafe", "Площадка или выход пока недоступны.");
            send(second, "unsafe", "Площадка или выход пока недоступны.");
            return;
        }
        Location firstOrigin = first.getLocation();
        Location secondOrigin = second.getLocation();
        String firstSnapshot = null;
        String secondSnapshot = null;
        if (gear.enabled()) {
            try {
                firstSnapshot = gear.prepare(first);
                secondSnapshot = gear.prepare(second);
            } catch (RuntimeException failed) {
                getLogger().warning("Не удалось подготовить снимки дуэли (" + failed.getClass().getSimpleName() + ").");
                send(first, "kit-denied", "Не удалось подготовить временные комплекты.");
                send(second, "kit-denied", "Не удалось подготовить временные комплекты.");
                return;
            }
        }
        if (!moveToStart(first, venue.first) || !moveToStart(second, venue.second)
                || !eligible(first) || !eligible(second)
                || !arrived(first, venue.first) || !arrived(second, venue.second)) {
            if (!firstOrigin.equals(first.getLocation())) {
                restorePosition(first, firstOrigin);
            }
            if (!secondOrigin.equals(second.getLocation())) {
                restorePosition(second, secondOrigin);
            }
            send(first, "transfer-denied", "Телепортация на арену отменена.");
            send(second, "transfer-denied", "Телепортация на арену отменена.");
            return;
        }
        if (gear.enabled() && !equipPair(first, firstSnapshot, second, secondSnapshot)) {
            restorePosition(first, firstOrigin);
            restorePosition(second, secondOrigin);
            send(first, "kit-denied", "Не удалось подготовить временные комплекты.");
            send(second, "kit-denied", "Не удалось подготовить временные комплекты.");
            return;
        }
        round = new DuelRound(first.getUniqueId(), second.getUniqueId(), System.nanoTime(), countdown, timeLimit);
        announced = false;
        sendBoth("countdown", "Участники на площадке. Ожидайте начала дуэли.");
    }

    private boolean moveToStart(Player player, Location destination) {
        try {
            Location target = destination.clone();
            return player.teleport(target, TeleportCause.COMMAND) && arrived(player, destination);
        } catch (RuntimeException failed) {
            getLogger().warning("Ошибка перехода в дуэль для игрока " + player.getUniqueId()
                    + " (" + failed.getClass().getSimpleName() + ").");
            return false;
        }
    }

    private boolean arrived(Player player, Location destination) {
        Location actual = player.getLocation();
        return venue.contains(actual) && ArenaZone.sameBlock(destination, actual) && ArenaZone.safe(actual);
    }

    private boolean equipPair(Player first, String firstSnapshot, Player second, String secondSnapshot) {
        try {
            return gear.equip(first, firstSnapshot) && gear.equip(second, secondSnapshot)
                    && first.isOnline() && second.isOnline()
                    && venue.contains(first.getLocation()) && venue.contains(second.getLocation());
        } catch (RuntimeException failed) {
            getLogger().warning("Не удалось выдать комплекты дуэли (" + failed.getClass().getSimpleName() + ").");
            return false;
        }
    }

    private void restorePosition(Player player, Location origin) {
        if (gear.pending(player)) {
            if (player.isOnline() && !player.isDead()) {
                gear.recover(player);
            }
            return;
        }
        if (player.isOnline() && !player.isDead() && ArenaZone.safe(origin)
                && !venue.contains(origin) && player.teleport(origin.clone(), TeleportCause.PLUGIN)
                && !venue.contains(player.getLocation())) {
            return;
        }
        if (player.isOnline() && !player.isDead()) {
            exitVenue(player);
        }
    }

    private void exitVenue(Player player) {
        if (!ArenaZone.safe(venue.exit) || !player.teleport(venue.exit.clone(), TeleportCause.PLUGIN)
                || venue.contains(player.getLocation())) {
            send(player, "exit-denied", "Не удалось вернуть вас. Обратитесь к оператору.");
            getLogger().warning("Не удалось вывести с площадки игрока " + player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageByEntityEvent event) {
        if (round == null || !(event.getEntity() instanceof Player)) {
            return;
        }
        Object source = attacker(event.getDamager());
        if (!(source instanceof Player)) {
            return;
        }
        UUID target = event.getEntity().getUniqueId();
        UUID own = ((Player) source).getUniqueId();
        if ((participates(target) || participates(own))
                && (!own.equals(round.opponent(target)) || !announced)) {
            event.setCancelled(true);
        }
    }

    private static Object attacker(Entity entity) {
        return entity instanceof Projectile ? ((Projectile) entity).getShooter() : entity;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (participates(event.getPlayer().getUniqueId()) && venue.contains(event.getFrom())
                && !venue.contains(event.getTo())) {
            if (event.getTo() != null && event.getFrom().getWorld().equals(event.getTo().getWorld())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleported(PlayerTeleportEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (participates(id) && !venue.contains(event.getTo())) {
            DuelRound expected = round;
            getServer().getScheduler().runTask(this, () -> {
                Player player = getServer().getPlayer(id);
                if (round == expected && player != null && !venue.contains(player.getLocation())) {
                    finish(id, "left", "Участник покинул дуэль.", false);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if (event instanceof Cancellable && ((Cancellable) event).isCancelled()) {
            return;
        }
        UUID id = event.getEntity().getUniqueId();
        if (participates(id)) {
            finish(id, "defeat", "Дуэль завершилась после смерти участника.", true);
        }
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        if (respawnAtExit.remove(event.getPlayer().getUniqueId()) && ArenaZone.safe(venue.exit)) {
            event.setRespawnLocation(venue.exit.clone());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reconnect(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!gear.pending(player) && !participates(player.getUniqueId()) && venue.contains(player.getLocation())) {
            exitVenue(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        queue.leave(id);
        invitations.cancel(id);
        respawnAtExit.remove(id);
        if (participates(id)) {
            finish(id, "left", "Участник отключился от сервера.", true);
            respawnAtExit.remove(id);
        }
    }

    private void finish(UUID loser, String key, String fallback, boolean skipLoserTransfer) {
        DuelRound finished = round;
        round = null;
        UUID winner = loser == null ? null : finished.opponent(loser);
        if (skipLoserTransfer && loser != null) {
            respawnAtExit.add(loser);
        }
        finishPlayer(finished.first(), loser, winner, key, fallback, skipLoserTransfer);
        finishPlayer(finished.second(), loser, winner, key, fallback, skipLoserTransfer);
    }

    private void finishPlayer(UUID id, UUID loser, UUID winner, String key, String fallback, boolean skipLoserTransfer) {
        Player player = getServer().getPlayer(id);
        if (player == null) {
            return;
        }
        send(player, key, fallback);
        if (id.equals(winner)) {
            send(player, "winner", "Вы победили в дуэли.");
        }
        if (!player.isDead() && !(skipLoserTransfer && id.equals(loser))) {
            if (gear.pending(player)) {
                gear.recover(player);
            } else if (venue.contains(player.getLocation())) {
                exitVenue(player);
            }
        }
    }

    private boolean participates(UUID id) {
        return round != null && round.has(id);
    }

    private boolean eligible(Player player) {
        return player != null && player.isOnline() && !player.isDead() && player.hasPermission("garena.play")
                && !gear.pending(player);
    }

    Location duelExit() {
        return venue == null ? null : venue.exit;
    }

    private ArenaService.Snapshot snapshot() {
        if (!getServer().isPrimaryThread()) {
            throw new IllegalStateException("Снимок G-Arena доступен в игровом потоке.");
        }
        ArenaService.Phase phase = venue == null ? ArenaService.Phase.DISABLED : ArenaService.Phase.WAITING;
        ArenaService.Match match = null;
        if (round != null) {
            phase = announced ? ArenaService.Phase.ACTIVE : ArenaService.Phase.COUNTDOWN;
            match = new ArenaService.Match(round.id(), round.first(), round.second());
        }
        return new ArenaService.Snapshot(phase, queue == null ? Collections.emptyList() : queue.snapshot(),
                ffa == null ? Collections.emptyList() : ffa.members(), match);
    }

    void report(CommandSender sender) {
        ArenaService.Snapshot state = snapshot();
        String format = getConfig().getString("messages.admin-status",
                "Состояние: {phase}. Очередь: {queue}. FFA: {ffa}. Матч: {match}.");
        sender.sendMessage(format.replace("{phase}", state.phase().name())
                .replace("{queue}", Integer.toString(state.queue().size()))
                .replace("{ffa}", Integer.toString(state.ffa().size()))
                .replace("{match}", state.match().map(match -> match.id().toString()).orElse("—")));
    }

    void cancelMatch(CommandSender sender) {
        if (round == null) {
            send(sender, "admin-no-match", "Нет активной дуэли.");
            return;
        }
        finish(null, "admin-match-cancelled", "Дуэль отменена оператором.", false);
        send(sender, "admin-match-cancelled", "Дуэль отменена оператором.");
    }

    boolean outsidePlayAreas(Location position) {
        return (venue == null || !venue.contains(position)) && (ffa == null || !ffa.contains(position));
    }

    private void sendBoth(String key, String fallback) {
        send(getServer().getPlayer(round.first()), key, fallback);
        send(getServer().getPlayer(round.second()), key, fallback);
    }

    void send(CommandSender recipient, String key, String fallback) {
        send(recipient, key, fallback, null);
    }

    void send(CommandSender recipient, String key, String fallback, String player) {
        if (recipient != null) {
            String configured = getConfig().getString("messages." + key);
            String message = configured == null ? fallback : configured;
            recipient.sendMessage(player == null ? message : message.replace("{player}", player));
        }
    }

    private int integer(String key, int min, int max) {
        int value = getConfig().getInt(key);
        if (!getConfig().isInt(key) || value < min || value > max) {
            throw new IllegalArgumentException(key + ": ожидается целое число " + min + "–" + max);
        }
        return value;
    }

    @Override
    public void onDisable() {
        if (worker != null) {
            worker.cancel();
        }
        if (round != null) {
            finish(null, "shutdown", "Арена закрыта.", false);
        }
        if (ffa != null) {
            ffa.close();
        }
        respawnAtExit.clear();
        getServer().getServicesManager().unregisterAll(this);
    }
}
