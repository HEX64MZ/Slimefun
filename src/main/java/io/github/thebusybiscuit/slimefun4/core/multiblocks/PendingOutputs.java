package io.github.thebusybiscuit.slimefun4.core.multiblocks;

import io.github.thebusybiscuit.slimefun4.api.items.ItemSpawnReason;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

/**
 * Keeps finished items whose machine filled up while it was still working, and stores them
 * as soon as there is room again. They are only dropped when the machine's storage was removed
 * or the server shuts down.
 *
 * Must only be used from the main thread.
 */
public final class PendingOutputs {

    private static final long RETRY_DELAY = 20L;

    private static final Map<Location, Deque<Entry>> pending = new HashMap<>();
    private static BukkitTask task;

    private PendingOutputs() {}

    /**
     * @param block
     *            The {@link Block} the output was held for
     *
     * @return Whether this machine still has finished items waiting for space
     */
    public static boolean isWaiting(@Nonnull Block block) {
        return pending.containsKey(block.getLocation());
    }

    /**
     * Holds an item until it can be stored.
     *
     * @param block
     *            The {@link Block} of the machine
     * @param dropLocation
     *            Where to drop the item if the storage is gone
     * @param item
     *            The item to hold
     * @param hasStorage
     *            Whether the storage still exists
     * @param store
     *            Tries to store the item and returns what did not fit, or null
     */
    @ParametersAreNonnullByDefault
    public static void hold(
            Block block, Location dropLocation, ItemStack item, BooleanSupplier hasStorage, UnaryOperator<ItemStack> store) {
        pending.computeIfAbsent(block.getLocation(), l -> new ArrayDeque<>())
                .add(new Entry(dropLocation, item.clone(), hasStorage, store));

        if (task == null) {
            task = Bukkit.getScheduler()
                    .runTaskTimer(Slimefun.instance(), PendingOutputs::retry, RETRY_DELAY, RETRY_DELAY);
        }
    }

    static void retry() {
        for (Location l : new ArrayList<>(pending.keySet())) {
            if (!l.isWorldLoaded() || !l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) {
                continue;
            }

            Deque<Entry> entries = pending.get(l);

            while (!entries.isEmpty()) {
                Entry entry = entries.peek();

                if (entry.hasStorage.getAsBoolean()) {
                    entry.item = entry.store.apply(entry.item);

                    if (entry.item != null) {
                        // Still full
                        break;
                    }
                } else {
                    entry.drop();
                }

                entries.remove();
            }

            if (entries.isEmpty()) {
                pending.remove(l);
            }
        }

        if (pending.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    /**
     * Drops everything that is still being held, so that a shutdown does not delete it.
     */
    public static void dropAll() {
        List<Deque<Entry>> remaining = new ArrayList<>(pending.values());
        pending.clear();
        task = null;

        for (Deque<Entry> entries : remaining) {
            entries.forEach(Entry::drop);
        }
    }

    private static final class Entry {

        private final Location dropLocation;
        private final BooleanSupplier hasStorage;
        private final UnaryOperator<ItemStack> store;
        private @Nullable ItemStack item;

        private Entry(
                Location dropLocation, ItemStack item, BooleanSupplier hasStorage, UnaryOperator<ItemStack> store) {
            this.dropLocation = dropLocation;
            this.item = item;
            this.hasStorage = hasStorage;
            this.store = store;
        }

        private void drop() {
            if (dropLocation.isWorldLoaded()) {
                SlimefunUtils.spawnItem(dropLocation, item, ItemSpawnReason.MULTIBLOCK_MACHINE_OVERFLOW, true);
            }
        }
    }
}
