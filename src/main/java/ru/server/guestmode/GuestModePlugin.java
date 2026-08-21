package ru.server.guestmode;

import fr.xephi.authme.events.LoginEvent;
import fr.xephi.authme.events.LogoutEvent;
import fr.xephi.authme.events.RegisterEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.OfflinePlayer;

public final class GuestModePlugin extends JavaPlugin implements Listener, CommandExecutor {
    private final Set<UUID> paidPlayers = new HashSet<>();
    private File paidFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        paidFile = new File(getDataFolder(), "paid.yml");
        loadPaid();

        Bukkit.getPluginManager().registerEvents(this, this);
        getCommand("guestmode").setExecutor(this);

        getLogger().info("GuestMode enabled. Paid players stored: " + paidPlayers.size());
    }

    @Override
    public void onDisable() {
        savePaid();
    }

    private void loadPaid() {
        if (!paidFile.exists()) return;
        org.bukkit.configuration.file.YamlConfiguration yml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(paidFile);
        for (String s : yml.getStringList("players")) {
            try { paidPlayers.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) {}
        }
    }

    private void savePaid() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        org.bukkit.configuration.file.YamlConfiguration yml = new org.bukkit.configuration.file.YamlConfiguration();
        List<String> list = paidPlayers.stream().map(UUID::toString).toList();
        yml.set("players", list);
        try { yml.save(paidFile); } catch (Exception e) { getLogger().severe("Could not save paid.yml: " + e.getMessage()); }
    }

    private boolean isBypass(Player player) {
        return (getConfig().getBoolean("op-bypass", true) && player.isOp())
                || player.hasPermission(getConfig().getString("bypass-permission", "guestmode.bypass"));
    }

    private boolean isPaid(Player player) {
        return paidPlayers.contains(player.getUniqueId());
    }

    private void applyGuest(Player player) {
        if (!player.isOnline() || isBypass(player) || isPaid(player)) return;
        setGroup(player, getConfig().getString("guest-group", "guest"));
        player.setGameMode(parseGameMode(getConfig().getString("guest-gamemode", "ADVENTURE"), GameMode.ADVENTURE));
    }

    private void applyPlayer(Player player) {
        if (!player.isOnline() || isBypass(player)) return;
        setGroup(player, getConfig().getString("player-group", "default"));
        player.setGameMode(parseGameMode(getConfig().getString("player-gamemode", "SURVIVAL"), GameMode.SURVIVAL));
    }

    private GameMode parseGameMode(String value, GameMode fallback) {
        try { return GameMode.valueOf(value.toUpperCase()); }
        catch (IllegalArgumentException e) { return fallback; }
    }

    /** Uses LuckPerms console commands, so no LuckPerms API jar is bundled. */
    private void setGroup(Player player, String group) {
        setGroupByName(player.getName(), group);
    }

    private void setGroupByName(String name, String group) {
        if (Bukkit.getPluginManager().getPlugin("LuckPerms") == null) {
            getLogger().warning("LuckPerms is not installed; cannot set group for " + name);
            return;
        }
        String safeName = name.replace("'", "");
        String safeGroup = group.replace("'", "");
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + safeName + " parent set " + safeGroup);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (isBypass(player)) return;
            if (isPaid(player)) applyPlayer(player); else applyGuest(player);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegister(RegisterEvent event) {
        Bukkit.getScheduler().runTask(this, () -> applyGuest(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogin(LoginEvent event) {
        Bukkit.getScheduler().runTask(this, () -> {
            if (isPaid(event.getPlayer())) applyPlayer(event.getPlayer());
            else applyGuest(event.getPlayer());
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogout(LogoutEvent event) {
        Player player = event.getPlayer();
        if (player != null) Bukkit.getScheduler().runTask(this, () -> applyGuest(player));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { }

    private boolean isGuest(Player player) {
        return !isBypass(player) && !isPaid(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) { if (isGuest(event.getPlayer())) event.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) { if (isGuest(event.getPlayer())) event.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) { if (isGuest(event.getPlayer())) event.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && isGuest(player)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player player && isGuest(player)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isGuest(player)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) { if (isGuest(event.getPlayer())) event.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        if (isGuest(event.getPlayer()) && getConfig().getBoolean("block-chat", true)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!isGuest(event.getPlayer()) || !getConfig().getBoolean("block-commands", true)) return;
        String msg = event.getMessage().trim().toLowerCase();
        String root = msg.split(" ")[0];
        List<String> allowed = getConfig().getStringList("allowed-guest-commands");
        boolean ok = allowed.stream().anyMatch(s -> root.equals(s.toLowerCase()));
        if (!ok) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("guestmode.admin")) {
            sender.sendMessage("§cNo permission.");
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage("§e/guestmode promote <player>");
            sender.sendMessage("§e/guestmode demote <player>");
            sender.sendMessage("§e/guestmode status <player>");
            return true;
        }

        String sub = args[0].toLowerCase();
        if ((sub.equals("promote") || sub.equals("demote") || sub.equals("status")) && args.length < 2) {
            sender.sendMessage("§cSpecify a player.");
            return true;
        }

        Player player = Bukkit.getPlayerExact(args.length > 1 ? args[1] : "");
        if (sub.equals("promote")) {
            OfflinePlayer target = player != null ? player : Bukkit.getOfflinePlayer(args[1]);
            paidPlayers.add(target.getUniqueId());
            savePaid();
            if (player != null) applyPlayer(player);
            else setGroupByName(args[1], getConfig().getString("player-group", "default"));
            sender.sendMessage("§a" + args[1] + " is now a full player.");
            return true;
        }

        if (sub.equals("demote")) {
            OfflinePlayer target = player != null ? player : Bukkit.getOfflinePlayer(args[1]);
            paidPlayers.remove(target.getUniqueId());
            savePaid();
            if (player != null) applyGuest(player);
            else setGroupByName(args[1], getConfig().getString("guest-group", "guest"));
            sender.sendMessage("§e" + args[1] + " is now a guest.");
            return true;
        }

        if (sub.equals("status")) {
            sender.sendMessage("§e" + args[1] + ": " + (player != null && isPaid(player) ? "§aplayer" : "§6guest"));
            return true;
        }

        if (sub.equals("reload")) {
            reloadConfig();
            sender.sendMessage("§aGuestMode reloaded.");
            return true;
        }

        sender.sendMessage("§cUnknown subcommand.");
        return true;
    }
}
