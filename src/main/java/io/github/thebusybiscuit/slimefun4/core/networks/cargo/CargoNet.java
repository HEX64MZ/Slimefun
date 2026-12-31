package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.xzavier0722.mc.plugin.slimefuncomplib.event.cargo.CargoTickEvent;
import io.github.bakedlibs.dough.common.CommonPatterns;
import io.github.thebusybiscuit.slimefun4.api.network.Network;
import io.github.thebusybiscuit.slimefun4.api.network.NetworkComponent;
import io.github.thebusybiscuit.slimefun4.core.attributes.HologramOwner;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

/**
 * The {@link CargoNet} is a type of {@link Network} which deals with {@link ItemStack} transportation.
 * It is also an extension of {@link AbstractItemNetwork} which provides methods to deal
 * with the addon ChestTerminal.
 *
 * @author meiamsome
 * @author Poslovitch
 * @author John000708
 * @author BigBadE
 * @author SoSeDiK
 * @author TheBusyBiscuit
 * @author Walshy
 * @author DNx5
 *
 */
public class CargoNet extends AbstractItemNetwork implements HologramOwner {

    private static final int RANGE = 5;
    private static final int MIN_INPUTS_PER_PART = 10;

    /** The output node whose turn it is, for every input node and type of item. Only used on the main thread. */
    protected final Map<Location, Map<String, Location>> roundRobin = new HashMap<>();
    private final CargoSleepTracker sleepTracker = new CargoSleepTracker();
    private static final AtomicInteger NEXT_POSITION = new AtomicInteger();
    /** Networks take turns, otherwise all of them would do their work in the same tick */
    private final int position = NEXT_POSITION.getAndIncrement();
    private int tickDelayThreshold = 0;

    public static @Nullable CargoNet getNetworkFromLocation(@Nonnull Location l) {
        return Slimefun.getNetworkManager()
                .getNetworkFromLocation(l, CargoNet.class)
                .orElse(null);
    }

    public static @Nonnull CargoNet getNetworkFromLocationOrCreate(@Nonnull Location l) {
        Optional<CargoNet> cargoNetwork = Slimefun.getNetworkManager().getNetworkFromLocation(l, CargoNet.class);

        if (cargoNetwork.isPresent()) {
            return cargoNetwork.get();
        } else {
            CargoNet network = new CargoNet(l);
            Slimefun.getNetworkManager().registerNetwork(network);
            return network;
        }
    }

    /**
     * This constructs a new {@link CargoNet} at the given {@link Location}.
     *
     * @param l
     *            The {@link Location} marking the manager of this {@link Network}.
     */
    protected CargoNet(@Nonnull Location l) {
        super(l);
    }

    public boolean isAdvanced() {
        var data = StorageCacheUtils.getBlock(regulator);
        return data != null && "ADVANCED_CARGO_MANAGER".equals(data.getSfId());
    }

    @Override
    protected int getDiscoveryBudget() {
        int normal = super.getDiscoveryBudget();
        if (!isAdvanced()) {
            return normal;
        }
        return Math.max(normal, Slimefun.instance().getConfig().getInt("networks.advanced-cargo-discovery-budget", normal * 2));
    }

    public int getChannelCount() {
        return isAdvanced() ? 32 : 16;
    }

    // Frequency 16 belongs to ChestTerminal. Keep its persisted value unchanged.
    private boolean isTransportChannel(int frequency) {
        return frequency >= 0 && (frequency < 16 || (isAdvanced() && frequency >= 17 && frequency <= 32));
    }

    @Override
    public String getId() {
        return "CARGO_NETWORK";
    }

    @Override
    public int getRange() {
        return RANGE;
    }

    @Override
    public NetworkComponent classifyLocation(@Nonnull Location l) {
        var data = StorageCacheUtils.getBlock(l);

        if (data == null) {
            return null;
        }

        return switch (data.getSfId()) {
            case "CARGO_MANAGER", "ADVANCED_CARGO_MANAGER" -> NetworkComponent.REGULATOR;
            case "CARGO_NODE" -> NetworkComponent.CONNECTOR;
            case "CARGO_NODE_INPUT", "CARGO_NODE_OUTPUT", "CARGO_NODE_OUTPUT_ADVANCED" -> NetworkComponent.TERMINUS;
            default -> null;
        };
    }

    @Override
    public void onClassificationChange(Location l, NetworkComponent from, NetworkComponent to) {
        connectorCache.remove(l);
        sleepTracker.forget(l);
    }

    @Override
    public void markCargoNodeConfigurationDirty(@Nonnull Location node) {
        super.markCargoNodeConfigurationDirty(node);
        sleepTracker.invalidate();
    }

    @Override
    public void purgeCacheFor(@Nonnull Location node) {
        super.purgeCacheFor(node);
        sleepTracker.forget(node);
    }

    public void tick(@Nonnull Block b, SlimefunBlockData blockData) {
        if (!regulator.equals(b.getLocation())) {
            updateHologram(b, "&4Multiple cargo regulators detected nearby", blockData::isPendingRemove);
            return;
        }

        super.tick();

        if (connectorNodes.isEmpty() && terminusNodes.isEmpty()) {
            updateHologram(b, "&cNo nearby cargo network nodes found", blockData::isPendingRemove);
        } else {
            updateHologram(b, "&7Status: &a&lConnected", blockData::isPendingRemove);

            // Skip ticking if the threshold is not reached. The delay is not same as minecraft tick,
            // but it's based on 'custom-ticker-delay' config.
            if (tickDelayThreshold < Slimefun.getCfg().getInt("networks.cargo-ticker-delay")) {
                tickDelayThreshold++;
                return;
            }

            // Reset the internal threshold, so we can start skipping again
            tickDelayThreshold = 0;

            Map<Location, Integer> inputs = new HashMap<>();
            Map<Integer, List<Location>> outputs = new HashMap<>();
            mapTerminals(inputs, outputs);

            if (StorageCacheUtils.getData(b.getLocation(), "visualizer") == null) {
                display(getDelay(1));
            }

            int parts = getParts(inputs.size());
            // Has to happen before the ticker ends its report, otherwise a random part of the nodes is missing in it
            int entries = inputs.size() + parts;
            Slimefun.getProfiler().scheduleEntries(entries);

            Slimefun.runSync(() -> {
                if (blockData.isPendingRemove()) {
                    Slimefun.getProfiler().cancelEntries(entries);
                    return;
                }
                var event = new CargoTickEvent(inputs, outputs);
                Bukkit.getPluginManager().callEvent(event);
                event.getHologramMsg().ifPresent(msg -> updateHologram(b, msg));
                if (event.isCancelled()) {
                    Slimefun.getProfiler().cancelEntries(entries);
                    return;
                }

                // Listeners can add or remove nodes
                Slimefun.getProfiler().cancelEntries(entries - (inputs.size() + parts));
                sleepTracker.nextRun();
                runParts(blockData, inputs, outputs, parts);
            }, getDelay(parts));
        }
    }

    /**
     * Moves the items of this run. Large networks do this in several parts, one per tick.
     */
    private void runParts(SlimefunBlockData blockData, Map<Location, Integer> inputs, Map<Integer, List<Location>> outputs, int parts) {
        List<Map.Entry<Location, Integer>> nodes = new ArrayList<>(inputs.entrySet());
        // Nodes on the same channel share the work of looking at its outputs, so keep them together
        nodes.sort(Map.Entry.comparingByValue());

        for (int i = 0; i < parts; i++) {
            var part = nodes.subList(nodes.size() * i / parts, nodes.size() * (i + 1) / parts);
            // Inventories can change or disappear between two ticks, so every part has to look them up again
            Runnable task = new CargoNetworkTask(this, part, outputs, sleepTracker);

            if (i == 0) {
                task.run();
            } else {
                Slimefun.runSync(() -> {
                    if (blockData.isPendingRemove()) {
                        Slimefun.getProfiler().cancelEntries(part.size() + 1);
                    } else {
                        task.run();
                    }
                }, i);
            }
        }
    }

    /**
     * Everything is done after half the time until the next run, so that a run is never still
     * pending when the next one starts.
     */
    private static int getAvailableTicks() {
        return Math.max(1, Slimefun.getTickerTask().getTickRate() / 2);
    }

    /**
     * In how many parts a network with this many input nodes moves its items.
     */
    private static int getParts(int inputs) {
        return Math.min(getAvailableTicks(), Math.max(1, Math.ceilDiv(inputs, MIN_INPUTS_PER_PART)));
    }

    /**
     * How many ticks this network waits before the first of its parts.
     */
    private int getDelay(int parts) {
        // Bukkit runs tasks with a delay of 0 and 1 in the same tick, so the turns start at 1
        return 1 + Math.floorMod(position, getAvailableTicks() - parts + 1);
    }

    private void mapTerminals(Map<Location, Integer> inputs, Map<Integer, List<Location>> outputs) {
        for (Location node : terminusNodes) {
            var data = StorageCacheUtils.getBlock(node);
            if (data == null || data.isPendingRemove()) {
                continue;
            }

            // A replacement node can change roles while remaining a terminus.
            switch (data.getSfId()) {
                case "CARGO_NODE_INPUT" -> {
                    int frequency = getFrequency(node, data);
                    if (isTransportChannel(frequency)) {
                        inputs.put(node, frequency);
                    }
                }
                case "CARGO_NODE_OUTPUT", "CARGO_NODE_OUTPUT_ADVANCED" -> {
                    int frequency = getFrequency(node, data);
                    if (frequency == 16 || isTransportChannel(frequency)) {
                        outputs.computeIfAbsent(frequency, ignored -> new ArrayList<>()).add(node);
                    }
                }
                default -> {}
            }
        }
    }

    /** Returns the configured frequency, or -1 when it is unavailable. */
    private static int getFrequency(@Nonnull Location node, @Nonnull SlimefunBlockData data) {
        if (!data.isDataLoaded()) {
            StorageCacheUtils.requestLoad(data);
            return -1;
        }

        String frequency = data.getData("frequency");

        if (frequency == null) {
            return -1;
        } else if (!CommonPatterns.NUMERIC.matcher(frequency).matches()) {
            Slimefun.logger()
                    .log(
                            Level.SEVERE,
                            () -> "Failed to parse a Cargo Node Frequency ("
                                    + node.getWorld().getName()
                                    + " - "
                                    + node.getBlockX()
                                    + ','
                                    + node.getBlockY()
                                    + ','
                                    + node.getBlockZ()
                                    + "): "
                                    + frequency);
            return -1;
        } else {
            return Integer.parseInt(frequency);
        }
    }
}
