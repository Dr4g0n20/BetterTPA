package net.dr4g0n20.bettertpa;

import java.io.File;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public class BetterTPA extends JavaPlugin implements Listener, CommandExecutor {
    private final Map<UUID, Request> incoming = new HashMap<UUID, Request>();
    private final Map<UUID, UUID> outgoing = new HashMap<UUID, UUID>();
    private final Map<UUID, BukkitTask> countdowns = new HashMap<UUID, BukkitTask>();
    private final Map<UUID, PlayerData> playerData = new HashMap<UUID, PlayerData>();
    private File dataFile;
    private YamlConfiguration dataYaml;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadPlayerData();
        getServer().getPluginManager().registerEvents(this, this);
        for (String name : Arrays.asList("tpa", "tpahere", "tpaccept", "tpdeny", "tpcancel",
                "back", "tpignore", "tpunignore", "tpatoggle")) {
            if (getCommand(name) != null) getCommand(name).setExecutor(this);
        }
        getLogger().info("BetterTPA enabled.");
    }

    @Override
    public void onDisable() {
        for (BukkitTask task : countdowns.values()) task.cancel();
        countdowns.clear();
        savePlayerData();
    }

    private PlayerData data(Player player) {
        PlayerData result = playerData.get(player.getUniqueId());
        if (result == null) {
            result = new PlayerData();
            playerData.put(player.getUniqueId(), result);
        }
        return result;
    }

    private Player findPlayer(String name) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().equalsIgnoreCase(name)) return player;
        }
        return null;
    }

    private void message(CommandSender sender, String text) {
        sender.sendMessage("§8[§bBetterTPA§8] §f" + text);
    }

    private boolean playerOnly(CommandSender sender) {
        if (sender instanceof Player) return true;
        message(sender, "This command can only be used by a player.");
        return false;
    }

    private boolean allowed(Player player, String permission) {
        if (player.hasPermission(permission)) return true;
        message(player, "You do not have permission to do that.");
        return false;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!playerOnly(sender)) return true;
        Player player = (Player) sender;
        String cmd = command.getName().toLowerCase(Locale.ROOT);

        if (cmd.equals("tpa") || cmd.equals("tpahere")) {
            if (!allowed(player, "bettertpa.use")) return true;
            if (args.length != 1) {
                message(player, "Usage: /" + cmd + " <player>");
                return true;
            }
            Player target = findPlayer(args[0]);
            if (target == null) {
                message(player, "That player is not online.");
                return true;
            }
            if (target.equals(player)) {
                message(player, "You cannot send a teleport request to yourself.");
                return true;
            }
            PlayerData targetData = data(target);
            if (!targetData.acceptRequests) {
                message(player, target.getName() + " is not accepting teleport requests.");
                return true;
            }
            if (targetData.ignored.contains(player.getUniqueId())) {
                message(player, target.getName() + " is ignoring your requests.");
                return true;
            }
            UUID oldTarget = outgoing.remove(player.getUniqueId());
            if (oldTarget != null) {
                Request old = incoming.get(oldTarget);
                if (old != null && old.sender.equals(player.getUniqueId())) incoming.remove(oldTarget);
            }
            Request request = new Request(player.getUniqueId(), target.getUniqueId(), cmd.equals("tpahere"));
            Request replaced = incoming.put(target.getUniqueId(), request);
            if (replaced != null) outgoing.remove(replaced.sender);
            outgoing.put(player.getUniqueId(), target.getUniqueId());
            int expiry = Math.max(5, getConfig().getInt("request-expiry-seconds", 60));
            Bukkit.getScheduler().runTaskLater(this, new Runnable() {
                @Override public void run() {
                    Request current = incoming.get(target.getUniqueId());
                    if (current == request) {
                        incoming.remove(target.getUniqueId());
                        outgoing.remove(player.getUniqueId());
                        if (player.isOnline()) message(player, "Your request to " + target.getName() + " expired.");
                        if (target.isOnline()) message(target, "The teleport request from " + player.getName() + " expired.");
                    }
                }
            }, expiry * 20L);
            message(player, "Teleport request sent to " + target.getName() + ".");
            message(target, player.getName() + (request.here ? " wants you to teleport to them." : " wants to teleport to you.")
                    + " Use /tpaccept or /tpdeny.");
            return true;
        }

        if (cmd.equals("tpaccept") || cmd.equals("tpdeny")) {
            Request request = incoming.remove(player.getUniqueId());
            if (request == null) {
                message(player, "You do not have a pending teleport request.");
                return true;
            }
            outgoing.remove(request.sender);
            Player requester = Bukkit.getPlayer(request.sender);
            if (requester == null || !requester.isOnline()) {
                message(player, "That player is no longer online.");
                return true;
            }
            if (cmd.equals("tpdeny")) {
                message(player, "Teleport request denied.");
                message(requester, player.getName() + " denied your teleport request.");
                return true;
            }
            message(player, "You accepted " + requester.getName() + "'s request.");
            message(requester, player.getName() + " accepted your request.");
            Player mover = request.here ? player : requester;
            Player destination = request.here ? requester : player;
            beginTeleport(mover, destination.getLocation(), false, "teleport request");
            return true;
        }

        if (cmd.equals("tpcancel")) {
            UUID targetId = outgoing.remove(player.getUniqueId());
            if (targetId == null) {
                message(player, "You do not have an outgoing request.");
                return true;
            }
            Request request = incoming.get(targetId);
            if (request != null && request.sender.equals(player.getUniqueId())) incoming.remove(targetId);
            Player target = Bukkit.getPlayer(targetId);
            if (target != null) message(target, player.getName() + " cancelled their teleport request.");
            message(player, "Your teleport request was cancelled.");
            return true;
        }

        if (cmd.equals("back")) {
            if (!allowed(player, "bettertpa.back")) return true;
            Location last = data(player).lastFrom;
            if (last == null || last.getWorld() == null) {
                message(player, "You do not have a previous teleport location.");
                return true;
            }
            beginTeleport(player, last, true, "/back");
            return true;
        }

        if (cmd.equals("tpignore") || cmd.equals("tpunignore")) {
            if (args.length != 1) {
                message(player, "Usage: /" + cmd + " <player>");
                return true;
            }
            Player target = findPlayer(args[0]);
            UUID targetId = target == null ? findKnownUuid(args[0]) : target.getUniqueId();
            if (targetId == null) {
                message(player, "Player not found. They must have joined this server before.");
                return true;
            }
            if (targetId.equals(player.getUniqueId())) {
                message(player, "You cannot ignore yourself.");
                return true;
            }
            boolean add = cmd.equals("tpignore");
            if (add) {
                data(player).ignored.add(targetId);
                message(player, "You are now ignoring that player's teleport requests.");
            } else {
                data(player).ignored.remove(targetId);
                message(player, "You are no longer ignoring that player.");
            }
            savePlayerData();
            return true;
        }

        if (cmd.equals("tpatoggle")) {
            data(player).acceptRequests = !data(player).acceptRequests;
            message(player, "Incoming teleport requests are now " + (data(player).acceptRequests ? "enabled." : "disabled."));
            savePlayerData();
            return true;
        }
        return false;
    }

    private UUID findKnownUuid(String name) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getName().equalsIgnoreCase(name)) return online.getUniqueId();
        }
        // Offline player lookup uses the server cache; it does not require the player to be online.
        @SuppressWarnings("deprecation")
        org.bukkit.OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline.getUniqueId() : null;
    }

    private void beginTeleport(final Player mover, final Location requested, final boolean avoidKillerArea, final String reason) {
        cancelCountdown(mover, false);
        int delay = Math.max(0, getConfig().getInt("teleport-delay-seconds", 3));
        if (delay > 0) message(mover, "Teleporting in " + delay + " seconds. Do not move or take damage.");
        BukkitTask task = Bukkit.getScheduler().runTaskLater(this, new Runnable() {
            @Override public void run() {
                countdowns.remove(mover.getUniqueId());
                if (!mover.isOnline()) return;
                Location safe;
                if ("/back".equals(reason)) {
                    // /back must use the exact saved location, never a nearby substitute.
                    safe = isExactSafeDestination(requested) ? requested.clone() : null;
                } else {
                    safe = findSafeLocation(requested, mover.getUniqueId(), avoidKillerArea);
                }
                if (safe == null) {
                    message(mover, "/back".equals(reason)
                            ? "Your last location is blocked or dangerous. Teleport cancelled."
                            : "No safe destination was found. Teleport cancelled.");
                    return;
                }
                Location origin = mover.getLocation().clone();
                if (mover.teleport(safe)) {
                    data(mover).lastFrom = origin;
                    savePlayerData();
                    message(mover, "Teleported safely.");
                } else {
                    message(mover, "Teleport failed.");
                }
            }
        }, delay * 20L);
        countdowns.put(mover.getUniqueId(), task);
    }

    private void cancelCountdown(Player player, boolean notify) {
        BukkitTask task = countdowns.remove(player.getUniqueId());
        if (task != null) {
            task.cancel();
            if (notify) message(player, "Teleport cancelled.");
        }
    }

    private Location findSafeLocation(Location center, UUID playerId, boolean avoidKillerArea) {
        if (center == null || center.getWorld() == null) return null;
        World world = center.getWorld();
        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        int radius = Math.max(1, getConfig().getInt("safe-search-radius", 16));
        int height = Math.max(1, getConfig().getInt("safe-search-height", 4));
        List<int[]> offsets = new ArrayList<int[]>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                offsets.add(new int[] { dx, dz });
            }
        }
        Collections.sort(offsets, new Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) {
                return Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]);
            }
        });
        PlayerData pd = playerData.get(playerId);
        for (int[] offset : offsets) {
            for (int dy = 0; dy <= height * 2; dy++) {
                int y = cy + (dy <= height ? dy : -(dy - height));
                int x = cx + offset[0];
                int z = cz + offset[1];
                if (y < 1 || y >= world.getMaxHeight() - 1) continue;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                Location candidate = new Location(world, x + 0.5, y, z + 0.5, center.getYaw(), center.getPitch());
                if (!isSafeBlock(candidate)) continue;
                if (nearHostile(candidate)) continue;
                double killerDistance = getConfig().getDouble("killer-area-distance", 32.0);
                if (avoidKillerArea && pd != null) {
                    // Keep the death area excluded even if the killer has logged out.
                    if (pd.killerDeathLocation != null && pd.killerDeathLocation.getWorld() != null
                            && pd.killerDeathLocation.getWorld().equals(world)
                            && pd.killerDeathLocation.distance(candidate) < killerDistance) continue;
                    // Also avoid the killer's current position if they are still online.
                    if (pd.lastKiller != null) {
                        Player killer = Bukkit.getPlayer(pd.lastKiller);
                        if (killer != null && killer.isOnline() && killer.getWorld().equals(world)
                                && killer.getLocation().distance(candidate) < killerDistance) continue;
                    }
                }
                return candidate;
            }
        }
        return null;
    }

    private boolean isExactSafeDestination(Location location) {
        if (location == null || location.getWorld() == null) return false;
        World world = location.getWorld();
        int x = location.getBlockX();
        int z = location.getBlockZ();
        if (location.getBlockY() < 1 || location.getBlockY() >= world.getMaxHeight() - 1) return false;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return false;
        return isSafeBlock(location);
    }

    private boolean isSafeBlock(Location feet) {
        Material ground = feet.clone().subtract(0, 1, 0).getBlock().getType();
        Material atFeet = feet.getBlock().getType();
        Material atHead = feet.clone().add(0, 1, 0).getBlock().getType();
        if (!ground.isSolid()) return false;
        if (atFeet != Material.AIR || atHead != Material.AIR) return false;
        if (dangerous(ground) || dangerous(atFeet) || dangerous(atHead)) return false;
        return true;
    }

    private boolean dangerous(Material material) {
        return material == Material.LAVA || material == Material.STATIONARY_LAVA
                || material == Material.WATER || material == Material.STATIONARY_WATER
                || material == Material.FIRE || material == Material.CACTUS
                || material == Material.MAGMA || material == Material.CACTUS;
    }

    private boolean nearHostile(Location location) {
        double distance = Math.max(0.0, getConfig().getDouble("hostile-mob-distance", 8.0));
        for (Entity entity : location.getWorld().getNearbyEntities(location, distance, distance, distance)) {
            if (entity instanceof Monster || entity instanceof Slime || entity instanceof Ghast
                    || entity instanceof EnderDragon || entity instanceof Wither) return true;
        }
        return false;
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!getConfig().getBoolean("cancel-on-move", true) || !countdowns.containsKey(event.getPlayer().getUniqueId())) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to != null && (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY()
                || from.getBlockZ() != to.getBlockZ() || !from.getWorld().equals(to.getWorld()))) {
            cancelCountdown(event.getPlayer(), true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (getConfig().getBoolean("cancel-on-damage", true) && event.getEntity() instanceof Player) {
            Player player = (Player) event.getEntity();
            if (countdowns.containsKey(player.getUniqueId())) cancelCountdown(player, true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        cancelCountdown(player, false);
        UUID id = player.getUniqueId();
        Request pending = incoming.remove(id);
        if (pending != null) outgoing.remove(pending.sender);
        UUID targetId = outgoing.remove(id);
        if (targetId != null) {
            Request request = incoming.get(targetId);
            if (request != null && request.sender.equals(id)) incoming.remove(targetId);
        }
        savePlayerData();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        // The most recent death becomes a valid /back destination, even without a player killer.
        data(victim).lastFrom = victim.getLocation().clone();
        if (killer != null) {
            data(victim).killerDeathLocation = victim.getLocation().clone();
            data(victim).lastKiller = killer.getUniqueId();
        }
        savePlayerData();
    }

    private void loadPlayerData() {
        dataFile = new File(getDataFolder(), "players.yml");
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        dataYaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection root = dataYaml.getConfigurationSection("players");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                ConfigurationSection section = root.getConfigurationSection(key);
                PlayerData pd = new PlayerData();
                pd.acceptRequests = section.getBoolean("accept-requests", true);
                for (String ignored : section.getStringList("ignored")) {
                    try { pd.ignored.add(UUID.fromString(ignored)); } catch (IllegalArgumentException ignoredUuid) { }
                }
                pd.lastFrom = readLocation(section.getConfigurationSection("last-from"));
                pd.killerDeathLocation = readLocation(section.getConfigurationSection("killer-death-location"));
                String killer = section.getString("last-killer");
                if (killer != null) {
                    try { pd.lastKiller = UUID.fromString(killer); } catch (IllegalArgumentException ignoredUuid) { }
                }
                playerData.put(id, pd);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void savePlayerData() {
        if (dataYaml == null || dataFile == null) return;
        dataYaml.set("players", null);
        for (Map.Entry<UUID, PlayerData> entry : playerData.entrySet()) {
            String path = "players." + entry.getKey().toString();
            PlayerData pd = entry.getValue();
            dataYaml.set(path + ".accept-requests", pd.acceptRequests);
            List<String> ignored = new ArrayList<String>();
            for (UUID id : pd.ignored) ignored.add(id.toString());
            dataYaml.set(path + ".ignored", ignored);
            writeLocation(path + ".last-from", pd.lastFrom);
            writeLocation(path + ".killer-death-location", pd.killerDeathLocation);
            dataYaml.set(path + ".last-killer", pd.lastKiller == null ? null : pd.lastKiller.toString());
        }
        try { dataYaml.save(dataFile); }
        catch (Exception ex) { getLogger().severe("Could not save players.yml: " + ex.getMessage()); }
    }

    private void writeLocation(String path, Location location) {
        if (location == null || location.getWorld() == null) {
            dataYaml.set(path, null);
            return;
        }
        dataYaml.set(path + ".world", location.getWorld().getName());
        dataYaml.set(path + ".x", location.getX());
        dataYaml.set(path + ".y", location.getY());
        dataYaml.set(path + ".z", location.getZ());
        dataYaml.set(path + ".yaw", location.getYaw());
        dataYaml.set(path + ".pitch", location.getPitch());
    }

    private Location readLocation(ConfigurationSection section) {
        if (section == null) return null;
        World world = Bukkit.getWorld(section.getString("world", ""));
        if (world == null) return null;
        return new Location(world, section.getDouble("x"), section.getDouble("y"), section.getDouble("z"),
                (float) section.getDouble("yaw"), (float) section.getDouble("pitch"));
    }

    private static class Request {
        final UUID sender;
        final UUID target;
        final boolean here;
        Request(UUID sender, UUID target, boolean here) {
            this.sender = sender;
            this.target = target;
            this.here = here;
        }
    }

    private static class PlayerData {
        Location lastFrom;
        Location killerDeathLocation;
        UUID lastKiller;
        boolean acceptRequests = true;
        final Set<UUID> ignored = new HashSet<UUID>();
    }
}
