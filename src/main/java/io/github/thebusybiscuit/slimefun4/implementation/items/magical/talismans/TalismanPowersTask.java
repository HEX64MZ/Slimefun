package io.github.thebusybiscuit.slimefun4.implementation.items.magical.talismans;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.player.EnderChestProvider;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;

/**
 * Tells players when a {@link Talisman} starts or stops working for them, because it was put into or taken out of
 * the place it works from: the inventory, or the Ender Chest for Ender Talismans.
 */
public class TalismanPowersTask implements Runnable, Listener {

    private static final long INTERVAL = 10L;

    /** The usable talismans at the last check. A null set has not been checked yet. */
    private static final class Powers {
        private Set<Talisman> inventory;
        private Set<Talisman> enderChest;
    }

    private final Map<UUID, Powers> players = new HashMap<>();

    public void start(@Nonnull Slimefun plugin) {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this, INTERVAL, INTERVAL);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        players.remove(e.getPlayer().getUniqueId());
    }

    @Override
    public void run() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            // Soulbound items only return on respawn
            if (p.isDead()) {
                continue;
            }

            // Researches are not known before the profile is loaded
            if (PlayerProfile.find(p).isEmpty()) {
                PlayerProfile.request(p);
                continue;
            }

            Powers powers = players.computeIfAbsent(p.getUniqueId(), id -> new Powers());
            powers.inventory = update(p, powers.inventory, findInInventory(p));

            Set<Talisman> enderTalismans = findInEnderChest(p);
            if (enderTalismans != null) {
                powers.enderChest = update(p, powers.enderChest, enderTalismans);
            }
        }
    }

    @Nonnull
    private Set<Talisman> findInInventory(@Nonnull Player p) {
        Set<Talisman> found = new HashSet<>();
        collect(p.getInventory().getStorageContents(), talisman -> add(p, found, talisman, false));
        return found;
    }

    /**
     * @return The usable Ender Talismans, or null if the Ender Chest cannot be checked right now
     */
    @Nullable
    private Set<Talisman> findInEnderChest(@Nonnull Player p) {
        Set<Talisman> found = new HashSet<>();
        collect(p.getEnderChest().getStorageContents(), talisman -> add(p, found, talisman, true));

        for (RegisteredServiceProvider<EnderChestProvider> service :
                Bukkit.getServicesManager().getRegistrations(EnderChestProvider.class)) {
            EnderChestProvider provider = service.getProvider();

            if (!provider.isAvailable(p)) {
                return null;
            }

            // Never matching makes the provider show us every item
            provider.contains(p, item -> {
                Talisman talisman = getTalisman(item);
                return talisman != null && add(p, found, talisman, true);
            });
        }

        return found;
    }

    @ParametersAreNonnullByDefault
    private static void collect(ItemStack[] contents, Predicate<Talisman> consumer) {
        for (ItemStack item : contents) {
            Talisman talisman = getTalisman(item);

            if (talisman != null) {
                consumer.test(talisman);
            }
        }
    }

    /**
     * @return Always false
     */
    @ParametersAreNonnullByDefault
    private static boolean add(Player p, Set<Talisman> found, Talisman talisman, boolean ender) {
        if (talisman instanceof EnderTalisman == ender && !found.contains(talisman) && talisman.isUsableBy(p)) {
            found.add(talisman);
        }

        return false;
    }

    @Nullable
    private static Talisman getTalisman(@Nullable ItemStack item) {
        // Most items can be ruled out by their type alone
        if (item != null && Talisman.TYPES.contains(item.getType()) && SlimefunItem.getByItem(item) instanceof Talisman talisman) {
            return talisman;
        }

        return null;
    }

    @Nonnull
    @ParametersAreNonnullByDefault
    private static Set<Talisman> update(Player p, @Nullable Set<Talisman> before, Set<Talisman> now) {
        // Nothing changed for the player if this is the first check, e.g. after joining
        if (before == null || before.equals(now)) {
            return now;
        }

        // Moving a talisman to another slot is not removing it
        Talisman moving = getTalisman(p.getItemOnCursor());
        if (moving != null && before.contains(moving)) {
            now.add(moving);
        }

        for (Talisman talisman : before) {
            if (!now.contains(talisman)) {
                sendMessage(p, "messages.talisman-powers.removed", talisman);
            }
        }

        for (Talisman talisman : now) {
            if (!before.contains(talisman)) {
                sendMessage(p, "messages.talisman-powers.applied", talisman);
            }
        }

        return now;
    }

    /*
     * This is always sent via chat. On the actionbar, the message of a consumed talisman would be replaced
     * by the one about its powers being removed, and only the last of several talismans would be visible.
     */
    @ParametersAreNonnullByDefault
    private static void sendMessage(Player p, String key, Talisman talisman) {
        Slimefun.getLocalization().sendMessage(p, key, true, msg -> msg.replace("%talisman%", talisman.getItemName()));
    }
}
