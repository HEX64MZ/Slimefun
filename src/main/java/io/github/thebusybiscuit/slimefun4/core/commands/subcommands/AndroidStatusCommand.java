package io.github.thebusybiscuit.slimefun4.core.commands.subcommands;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.commands.SlimefunCommand;
import io.github.thebusybiscuit.slimefun4.core.commands.SubCommand;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.items.androids.ProgrammableAndroid;
import io.github.bakedlibs.dough.protection.Interaction;
import io.github.bakedlibs.dough.protection.ProtectionModule;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Read-only, cache-only sampling of an Android across several Slimefun ticks. */
class AndroidStatusCommand extends SubCommand {
    private final Set<UUID> sampling = new HashSet<>();

    AndroidStatusCommand(Slimefun plugin, SlimefunCommand cmd) {
        super(plugin, cmd, "androidstatus", true);
    }

    @Override
    public void onExecute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("slimefun.command.androidstatus")) {
            sender.sendMessage("You need slimefun.command.androidstatus to use this command.");
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Look at an Android in game and run /sf androidstatus.");
            return;
        }
        Block block = player.getTargetBlockExact(8, FluidCollisionMode.NEVER);
        var data = block == null ? null : StorageCacheUtils.getUniversalBlock(block.getLocation());
        if (data == null || !(SlimefunItem.getById(data.getSfId()) instanceof ProgrammableAndroid)) {
            sender.sendMessage("Look at an Android within 8 blocks.");
            return;
        }
        if (!sampling.add(player.getUniqueId())) {
            sender.sendMessage("An Android sample is already running; wait for its result.");
            return;
        }
        Location initial = block.getLocation();
        snapshot(sender, data, initial, "start");
        sender.sendMessage("Sampling for 5 seconds. Output is also recorded in the server log.");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                snapshot(sender, data, initial, "after 5 seconds");
            } finally {
                sampling.remove(player.getUniqueId());
            }
        }, 100L);
    }

    private void snapshot(CommandSender sender, SlimefunUniversalBlockData data, Location initial, String phase) {
        Location location = data.getLastPresent() == null ? initial : data.getLastPresent().toLocation();
        boolean loaded = location.getWorld() != null && location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4);
        var ticker = Slimefun.getTickerTask();
        boolean registered = loaded && ticker.getTickLocations(location.getChunk()).stream()
                .anyMatch(entry -> data.getUUID().equals(entry.getUuid()) && location.equals(entry.getLocation()));
        var item = SlimefunItem.getById(data.getSfId());
        String owner = data.isDataLoaded() ? data.getData("owner") : null;
        String online = "unknown";
        if (owner != null) {
            try {
                online = String.valueOf(Bukkit.getPlayer(UUID.fromString(owner)) != null);
            } catch (IllegalArgumentException ignored) {
                online = "invalid owner UUID";
            }
        }
        report(sender, "Android " + phase + ": " + data.getSfId() + " / " + data.getUUID());
        report(sender, "At " + (location.getWorld() == null ? "unknown-world" : location.getWorld().getName()) + " " + location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ()
                + "; chunk-loaded=" + loaded + "; ticker-registered=" + registered + "; global-halted=" + ticker.isHalted()
                + "; tick-delay=" + ticker.getTickRate());
        report(sender, "data-loaded=" + data.isDataLoaded() + "; pending-remove=" + data.isPendingRemove()
                + "; menu-present=" + (data.getMenu() != null) + "; owner-online=" + online
                + "; disabled-in-world=" + (item == null || location.getWorld() == null || item.isDisabledIn(location.getWorld()))
                + "; block=" + (loaded ? location.getBlock().getType() : "unloaded"));
        if (data.isDataLoaded()) {
            report(sender, "paused=" + data.getData("paused") + "; fuel=" + data.getData("fuel")
                    + "; index=" + data.getData("index") + "; script=" + data.getData("script"));
            if (owner != null && loaded) {
                reportProtection(sender, data, location, owner);
            }
        }
    }

    /** Inspect exactly the original owner's identity; do not substitute a trusted viewer. */
    private void reportProtection(CommandSender sender, SlimefunUniversalBlockData data, Location location, String ownerId) {
        try {
            OfflinePlayer owner = Bukkit.getOfflinePlayer(UUID.fromString(ownerId));
            if (owner == null) {
                report(sender, "Protection: owner identity unavailable: " + ownerId);
                return;
            }
            BlockFace facing = BlockFace.NORTH;
            String rotation = data.getData("rotation");
            if (rotation != null) {
                facing = BlockFace.valueOf(rotation);
            }
            var manager = Slimefun.getProtectionManager();
            Field field = manager.getClass().getDeclaredField("protectionModules");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Set<ProtectionModule> modules = Set.copyOf((Set<ProtectionModule>) field.get(manager));
            report(sender, "Protection: owner=" + ownerId + "; facing=" + facing + "; modules=" + modules.size());
            BlockFace[] directions = {facing, BlockFace.UP, BlockFace.DOWN};
            String[] labels = {"front", "up", "down"};
            for (int i = 0; i < directions.length; i++) {
                BlockFace direction = directions[i];
                Location target = location.clone().add(direction.getModX(), direction.getModY(), direction.getModZ());
                if (!target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
                    report(sender, "Protection " + labels[i] + ": target chunk unloaded (skipped)");
                    continue;
                }
                for (Interaction interaction : new Interaction[] {Interaction.BREAK_BLOCK, Interaction.PLACE_BLOCK}) {
                    List<String> results = new ArrayList<>();
                    for (ProtectionModule module : modules) {
                        String name = module.getClass().getSimpleName();
                        try {
                            results.add(name + "=" + module.hasPermission(owner, target, interaction));
                        } catch (Exception | LinkageError error) {
                            results.add(name + "=ERROR:" + error.getClass().getSimpleName());
                        }
                    }
                    report(sender, "Protection " + labels[i] + " " + interaction + ": "
                            + (results.isEmpty() ? "no registered protection modules" : String.join(", ", results)));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            report(sender, "Protection diagnostic unavailable: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private void report(CommandSender sender, String text) {
        sender.sendMessage(text);
        plugin.getLogger().info("[AndroidStatus] " + text);
    }
}
