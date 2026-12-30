package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;

import org.bukkit.Location;

/**
 * Lets the input nodes of a {@link CargoNet} sleep while they have nothing to move.
 *
 * After two runs in a row without a transfer, a node falls asleep. It then no longer offers its items to
 * every output, but only looks whether something changed: the items it could take, the inventories which
 * refused them, or the setup of the network. If so, it wakes up in that same run.
 *
 * Not every change is visible from the outside (another plugin may decide what an inventory accepts, for
 * example), so sleeping nodes still try a normal transfer once per interval. These are spread out, otherwise
 * they would all end up in the same tick.
 *
 * Everything but {@link #invalidate()} and {@link #forget(Location)} is only used on the main thread.
 */
final class CargoSleepTracker {

    /** A node which did not move anything in its last run, but is not asleep yet. */
    private static final Sleep DROWSY = new Sleep(0, null, 0, null, null);

    private final Map<Location, Sleep> nodes = new ConcurrentHashMap<>();
    private final Map<Location, OutputState> outputs = new ConcurrentHashMap<>();
    private final AtomicInteger setup = new AtomicInteger();
    private int run = 0;

    /**
     * The last known contents of an output. The revision goes up whenever they changed.
     */
    static final class OutputState {

        private long contents;
        private int revision;

        void update(long current) {
            if (current != contents) {
                contents = current;
                revision++;
            }
        }
    }

    /**
     * What the world looked like when a node could not move anything.
     */
    private record Sleep(int setup, ChannelKey channel, long source, OutputState[] refusedBy, int[] revisions) {}

    /**
     * Identifies the frequency of a node and the outputs on it, regardless of their order.
     */
    record ChannelKey(int frequency, int size, long nodes) {}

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
     * @param node
     *            The input node
     * @param channel
     *            Its current channel
     * @param source
     *            The current contents of the inventory it takes items from
     * @param refresh
     *            Updates the {@link OutputState} of every output on this channel
     * @param interval
     *            In how many runs a sleeping node tries a normal transfer
     *
     * @return Whether the node can be skipped in this run
     */
    boolean isAsleep(@Nonnull Location node, @Nonnull ChannelKey channel, long source, @Nonnull Runnable refresh, int interval) {
        Sleep sleep = nodes.get(node);

        if (sleep == null || sleep == DROWSY
                || sleep.setup != setup.get()
                || sleep.source != source
                || !sleep.channel.equals(channel)
                || Math.floorMod(run + spread(node), interval) == 0) {
            return false;
        }

        if (sleep.refusedBy.length > 0) {
            refresh.run();

            for (int i = 0; i < sleep.refusedBy.length; i++) {
                if (sleep.refusedBy[i].revision != sleep.revisions[i]) {
                    return false;
                }
            }
        }

        return true;
    }

    void moved(@Nonnull Location node) {
        nodes.remove(node);
    }

    void drowsy(@Nonnull Location node) {
        nodes.put(node, DROWSY);
    }

    void sleep(@Nonnull Location node, int setup, @Nonnull ChannelKey channel, long source, @Nonnull List<OutputState> refusedBy, @Nonnull int[] revisions) {
        nodes.put(node, new Sleep(setup, channel, source, refusedBy.toArray(OutputState[]::new), revisions));
    }

    static int[] revisions(@Nonnull List<OutputState> outputs) {
        int[] revisions = new int[outputs.size()];

        for (int i = 0; i < revisions.length; i++) {
            revisions[i] = outputs.get(i).revision;
        }

        return revisions;
    }

    private static int spread(@Nonnull Location node) {
        // Mix the coordinates, so that rows of nodes do not end up in the same run
        int hash = node.getBlockX() * 73856093 ^ node.getBlockY() * 19349663 ^ node.getBlockZ() * 83492791;
        hash ^= hash >>> 16;
        hash *= 0x45d9f3b;
        return hash ^ (hash >>> 16);
    }
}
