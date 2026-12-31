package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Lets the input nodes of a {@link CargoNet} sleep while they have nothing to move.
 *
 * After two runs in a row without a transfer, a node falls asleep. It then no longer offers its items to
 * every output, but only looks whether something happened that could let it move items again:
 * <ul>
 * <li>an item its filter may accept showed up in the inventory it takes from</li>
 * <li>an output that refused its items got a free slot, or room next to an item of the same type</li>
 * <li>the setup of the network was changed</li>
 * </ul>
 * If so, it wakes up in that same run.
 *
 * Not every change is visible from the outside (another plugin may decide what an inventory accepts, for
 * example), so sleeping nodes still try a normal transfer once per interval. These are spread out, otherwise
 * they would all end up in the same tick.
 *
 * Everything but {@link #invalidate()} and {@link #forget(Location)} is only used on the main thread.
 */
final class CargoSleepTracker {

    /** A node which did not move anything in its last run, but is not asleep yet. */
    private static final Sleep DROWSY = new Sleep(0, null, 0, null, null, null);

    private static final Material[] MATERIALS = Material.values();
    private static final int AMOUNT_BITS = 8;
    private static final int AMOUNT_MASK = (1 << AMOUNT_BITS) - 1;

    private final Map<Location, Sleep> nodes = new ConcurrentHashMap<>();
    private final Map<Location, OutputState> outputs = new ConcurrentHashMap<>();
    private final AtomicInteger setup = new AtomicInteger();
    private int run = 0;
    /** Goes up whenever an output got room for something, which tells what happened before and after a transfer. */
    private long clock = 0;

    /**
     * The last known contents of an output, and when it last got room for which items.
     */
    final class OutputState {

        private int[] contents;
        private long freeSlot;
        private final Map<Material, Long> room = new EnumMap<>(Material.class);

        void update(@Nonnull int[] current) {
            int[] previous = contents;
            contents = current;

            if (previous == null || previous.length != current.length) {
                freeSlot = ++clock;
                return;
            }

            for (int i = 0; i < current.length; i++) {
                int before = previous[i];
                int after = current[i];

                if (before == after) {
                    continue;
                }

                if (before == 0) {
                    // It did not want our item in this slot, but it may want to add to the new one
                    room.put(typeOf(after), ++clock);
                } else if (before >> AMOUNT_BITS != after >> AMOUNT_BITS) {
                    freeSlot = ++clock;
                } else if (after < before) {
                    room.put(typeOf(after), ++clock);
                }
            }
        }

        private boolean gotRoomSince(long time, @Nonnull List<Material> types) {
            if (freeSlot > time) {
                return true;
            }

            for (Material type : types) {
                if (room.getOrDefault(type, 0L) > time) {
                    return true;
                }
            }

            return false;
        }
    }

    /**
     * What the world looked like when a node could not move anything.
     * The source is always the one from the last run.
     */
    private record Sleep(int setup, ChannelKey channel, long since, int[] source, List<OutputState> refusedBy, List<Material> refusedTypes) {}

    /**
     * Identifies the frequency of a node and the outputs on it, regardless of their order.
     */
    record ChannelKey(int frequency, int size, long nodes) {}

    /**
     * Describes a slot. This only looks at type and amount, since comparing anything else would
     * cost as much as trying to move the item.
     */
    static int describe(@Nullable ItemStack item) {
        return item == null || item.isEmpty() ? 0 : item.getType().ordinal() << AMOUNT_BITS | Math.min(item.getAmount(), AMOUNT_MASK);
    }

    private static Material typeOf(int slot) {
        return MATERIALS[slot >> AMOUNT_BITS];
    }

    /**
     * Has to be called once at the start of every run.
     */
    void nextRun() {
        run++;
    }

    /**
     * Has to be read before a transfer is tried, so that changes made during the transfer are noticed.
     */
    int getSetup() {
        return setup.get();
    }

    /**
     * Wakes up all nodes, because a node or its settings were changed.
     */
    void invalidate() {
        setup.incrementAndGet();
    }

    void forget(@Nonnull Location node) {
        nodes.remove(node);
        outputs.remove(node);
        invalidate();
    }

    @Nonnull
    OutputState getOutput(@Nonnull Location node) {
        return outputs.computeIfAbsent(node, k -> new OutputState());
    }

    /**
     * @return Whether the node failed to move anything in its last run, so another failure sends it to sleep
     */
    boolean isDrowsy(@Nonnull Location node) {
        return nodes.containsKey(node);
    }

    /**
     * @param input
     *            The input node
     * @param channel
     *            Its current channel
     * @param source
     *            The current contents of the inventory it takes items from
     * @param refresh
     *            Updates the {@link OutputState} of every output on this channel
     * @param skipBlocked
     *            Whether nodes go on with the next item if the first one is refused
     * @param interval
     *            In how many runs a sleeping node tries a normal transfer
     *
     * @return Whether the node can be skipped in this run
     */
    boolean isAsleep(@Nonnull CargoEndpoint input, @Nonnull ChannelKey channel, @Nonnull int[] source, @Nonnull Runnable refresh, boolean skipBlocked, int interval) {
        Location node = input.getLocation();
        Sleep sleep = nodes.get(node);

        if (sleep == null || sleep == DROWSY
                || sleep.setup != setup.get()
                || !sleep.channel.equals(channel)
                || Math.floorMod(run + spread(node), interval) == 0
                || hasNewItem(input, sleep.source, source, skipBlocked)) {
            return false;
        }

        // Compare with the last run next time, an item may leave and come back
        System.arraycopy(source, 0, sleep.source, 0, source.length);

        if (!sleep.refusedBy.isEmpty()) {
            refresh.run();

            for (OutputState output : sleep.refusedBy) {
                if (output.gotRoomSince(sleep.since, sleep.refusedTypes)) {
                    return false;
                }
            }
        }

        return true;
    }

    private static boolean hasNewItem(CargoEndpoint input, int[] previous, int[] current, boolean skipBlocked) {
        if (previous.length != current.length) {
            return true;
        }

        for (int i = 0; i < current.length; i++) {
            int before = previous[i];
            int after = current[i];

            if (before == after) {
                continue;
            }

            if (after == 0) {
                // The items behind it only had their chance already if blocked ones are skipped
                if (!skipBlocked) {
                    return true;
                }
            } else if (before >> AMOUNT_BITS != after >> AMOUNT_BITS || after < before) {
                // More of an item that was refused is refused as well, but a smaller stack may be fine
                if (!skipBlocked || input.mayAccept(typeOf(after))) {
                    return true;
                }
            }
        }

        return false;
    }

    void moved(@Nonnull Location node) {
        nodes.remove(node);
    }

    void drowsy(@Nonnull Location node) {
        nodes.put(node, DROWSY);
    }

    /**
     * Has to be called right after the transfer failed.
     */
    void sleep(@Nonnull Location node, int setup, @Nonnull ChannelKey channel, @Nonnull int[] source, @Nonnull List<OutputState> refusedBy, @Nonnull List<Material> refusedTypes) {
        nodes.put(node, new Sleep(setup, channel, clock, source, refusedBy, refusedTypes));
    }

    private static int spread(@Nonnull Location node) {
        // Mix the coordinates, so that rows of nodes do not end up in the same run
        int hash = node.getBlockX() * 73856093 ^ node.getBlockY() * 19349663 ^ node.getBlockZ() * 83492791;
        hash ^= hash >>> 16;
        hash *= 0x45d9f3b;
        return hash ^ (hash >>> 16);
    }
}
