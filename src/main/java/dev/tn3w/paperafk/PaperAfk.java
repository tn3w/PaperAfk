package dev.tn3w.paperafk;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public final class PaperAfk extends JavaPlugin implements Listener {
    private static final long CHECK_INTERVAL_TICKS = 20 * 30;
    private static final Set<TeleportCause> BLOCKED_TELEPORTS =
            Set.of(TeleportCause.ENDER_PEARL, TeleportCause.CHORUS_FRUIT);

    private final Map<UUID, Location> returnLocations = new HashMap<>();
    private final Set<UUID> autoAfkPlayers = new HashSet<>();
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastCombat = new HashMap<>();
    private AfkRooms rooms;
    private JukeboxMenu jukeboxMenu;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        var config = getConfig();
        try {
            rooms = new AfkRooms(
                    config.getString("afk-world-name", "afk_world"),
                    config.getInt("room-size", 10),
                    config.getInt("room-distance", 100));
        } catch (IOException exception) {
            getLogger().severe("Could not reset AFK world: " + exception.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        jukeboxMenu = new JukeboxMenu(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(jukeboxMenu, this);
        Bukkit.getOnlinePlayers().forEach(this::markActive);

        if (config.getBoolean("auto-afk.enabled", true)) {
            long interval = CHECK_INTERVAL_TICKS;
            var scheduler = Bukkit.getScheduler();
            scheduler.runTaskTimer(this, this::checkInactivePlayers, interval, interval);
        }
    }

    @Override
    public void onDisable() {
        for (UUID playerId : Set.copyOf(returnLocations.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) leaveAfk(player);
        }
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] arguments) {
        if (arguments.length > 1) return false;
        if (arguments.length == 1) {
            toggleOther(sender, arguments[0]);
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(error("Usage from console: /afk <player>"));
            return true;
        }
        boolean needsPermission = getConfig().getBoolean("require-afk-permission");
        if (needsPermission && !player.hasPermission("paperafk.afk")) {
            player.sendMessage(error("You don't have permission to use this command."));
            return true;
        }

        long remaining = combatSecondsRemaining(player);
        if (remaining > 0 && !isAfk(player)) {
            String message = "You are in combat. Wait " + remaining + " seconds.";
            player.sendMessage(error(message));
            return true;
        }
        toggle(player);
        return true;
    }

    private void toggleOther(CommandSender sender, String targetName) {
        var config = getConfig();
        boolean needsPermission = config.getBoolean("require-afk-other-permission", true);
        if (needsPermission && !sender.hasPermission("paperafk.afk.other")) {
            sender.sendMessage(error("You can't set other players AFK."));
            return;
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            sender.sendMessage(error("Player not found."));
            return;
        }
        toggle(target);
        String state = isAfk(target) ? " is now AFK" : " is no longer AFK";
        sender.sendMessage(success(target.getName() + state));
    }

    private boolean isAfk(Player player) {
        return returnLocations.containsKey(player.getUniqueId());
    }

    private void toggle(Player player) {
        if (isAfk(player)) {
            leaveAfk(player);
        } else {
            enterAfk(player, false);
        }
    }

    private void enterAfk(Player player, boolean automatic) {
        UUID playerId = player.getUniqueId();
        returnLocations.put(playerId, player.getLocation());
        if (automatic) autoAfkPlayers.add(playerId);

        player.teleport(rooms.roomFor(playerId));
        jukeboxMenu.playPreference(player, rooms.jukeboxFor(playerId));
        showAfkName(player, true);

        if (automatic && getConfig().getBoolean("auto-afk.show-overlay", true)) {
            showOverlay(player);
        } else {
            player.sendMessage(success("You are now AFK."));
        }
    }

    private void leaveAfk(Player player) {
        UUID playerId = player.getUniqueId();
        Location returnLocation = returnLocations.remove(playerId);
        autoAfkPlayers.remove(playerId);
        markActive(player);

        player.teleport(returnLocation != null ? returnLocation : mainSpawn());
        player.clearTitle();
        showAfkName(player, false);
        player.sendMessage(success("You are no longer AFK."));
    }

    private void showAfkName(Player player, boolean afk) {
        if (!afk) {
            player.playerListName(null);
            return;
        }
        String indicator = getConfig().getString("afk-indicator", "zZ");
        player.playerListName(Component.text(player.getName(), NamedTextColor.GRAY)
                .append(Component.text(" " + indicator, NamedTextColor.DARK_GRAY)));
    }

    private void showOverlay(Player player) {
        var title = error("You are AFK").decorate(TextDecoration.BOLD);
        var subtitle = Component.text("Move or use /afk to return", NamedTextColor.GRAY);
        var times = Title.Times.times(
                Duration.ofMillis(500), Duration.ofDays(1), Duration.ofSeconds(1));
        player.showTitle(Title.title(title, subtitle, times));
    }

    private void checkInactivePlayers() {
        long threshold = getConfig().getInt("auto-afk.time-minutes", 5) * 60_000L;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            long inactive = now - lastActivity.getOrDefault(player.getUniqueId(), now);
            if (!isAfk(player) && inactive >= threshold) enterAfk(player, true);
        }
    }

    private void markActive(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    private void onActivity(Player player) {
        markActive(player);
        if (autoAfkPlayers.contains(player.getUniqueId())) leaveAfk(player);
    }

    private long combatSecondsRemaining(Player player) {
        boolean canBypass = getConfig().getBoolean("combat.admin-bypass", true)
                && player.hasPermission("paperafk.bypass.combat");
        Long taggedAt = lastCombat.get(player.getUniqueId());
        if (canBypass || taggedAt == null) return 0;

        long cooldown = getConfig().getInt("combat.cooldown-seconds", 30) * 1000L;
        long remaining = taggedAt + cooldown - System.currentTimeMillis();
        return Math.max(0, (remaining + 999) / 1000);
    }

    private static Location mainSpawn() {
        return Bukkit.getWorlds().getFirst().getSpawnLocation();
    }

    private boolean inAfkWorld(Entity entity) {
        return entity.getWorld().equals(rooms.world());
    }

    private void protect(Cancellable event, Player player, String message) {
        if (!inAfkWorld(player)) return;
        event.setCancelled(true);
        if (message != null) player.sendMessage(error(message));
    }

    private static Player attacker(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    private static Component error(String message) {
        return Component.text(message, NamedTextColor.RED);
    }

    private static Component success(String message) {
        return Component.text(message, NamedTextColor.GREEN);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        markActive(player);
        if (inAfkWorld(player)) {
            player.teleport(mainSpawn());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (isAfk(player)) leaveAfk(player);
        lastActivity.remove(player.getUniqueId());
        lastCombat.remove(player.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.hasChangedBlock()) onActivity(event.getPlayer());
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        markActive(player);
        Bukkit.getScheduler().runTask(this, () -> onActivity(player));
    }

    @EventHandler
    public void onCommandUse(PlayerCommandPreprocessEvent event) {
        String message = event.getMessage().toLowerCase();
        if (!message.equals("/afk") && !message.startsWith("/afk ")) {
            onActivity(event.getPlayer());
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        markActive(player);
        var block = event.getClickedBlock();
        boolean isJukebox = block != null && block.getType() == Material.JUKEBOX;
        boolean isRightClick = event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (!inAfkWorld(player) || !isJukebox || !isRightClick) return;
        event.setCancelled(true);
        jukeboxMenu.open(player, block);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        protect(event, event.getPlayer(), "You cannot break blocks in the AFK world.");
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        protect(event, event.getPlayer(), "You cannot place blocks in the AFK world.");
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        protect(event, event.getPlayer(), "You cannot drop items in the AFK world.");
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) protect(event, player, null);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        if (BLOCKED_TELEPORTS.contains(event.getCause())) {
            protect(event, event.getPlayer(), "You cannot teleport in the AFK world.");
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) protect(event, player, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombat(EntityDamageByEntityEvent event) {
        Player attacker = attacker(event.getDamager());
        if (!(event.getEntity() instanceof Player victim) || attacker == null) return;
        if (attacker.equals(victim)) return;

        long now = System.currentTimeMillis();
        lastCombat.put(victim.getUniqueId(), now);
        lastCombat.put(attacker.getUniqueId(), now);
    }
}
