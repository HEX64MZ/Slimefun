package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import io.github.bakedlibs.dough.blocks.BlockPosition;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.items.ItemSpawnReason;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.networks.NetworkManager;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.SlimefunItems;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import me.mrCookieSlime.CSCoreLibPlugin.Configuration.Config;
import me.mrCookieSlime.Slimefun.api.BlockStorage;

/**
 * The {@link CargoNetworkTask} is the actual {@link Runnable} responsible for moving {@link ItemStack ItemStacks}
 * around the {@link CargoNet}.
 *
 * Inbefore this was just a method in the {@link CargoNet} class.
 * However for aesthetic reasons but mainly to prevent the Cargo Task from showing up as
 * "lambda:xyz-123" in timing reports... this was moved.
 *
 * @see CargoNet
 * @see CargoUtils
 * @see AbstractItemNetwork
 *
 */
class CargoNetworkTask implements Runnable {

    private static final Comparator<Location> NODE_ORDER = Comparator.comparingInt(Location::getBlockY)
            .thenComparingInt(Location::getBlockX)
            .thenComparingInt(Location::getBlockZ);

    private final NetworkManager manager;
    private final CargoNet network;
    private final Map<Location, Inventory> inventories = new HashMap<>();

    private final Map<Location, Integer> inputs;
    private final Map<Integer, List<Location>> outputs;
    /** The output nodes of every frequency, which are shared by all input nodes. */
    private final Map<Integer, List<CargoEndpoint>> endpoints = new HashMap<>();

    @ParametersAreNonnullByDefault
    CargoNetworkTask(CargoNet network, Map<Location, Integer> inputs, Map<Integer, List<Location>> outputs) {
        this.network = network;
        this.manager = Slimefun.getNetworkManager();

        this.inputs = inputs;
        this.outputs = outputs;
    }

    @Override
    public void run() {
        long timestamp = System.nanoTime();

        try {
            /**
             * All operations happen here: Everything gets iterated from the Input Nodes.
             * (Apart from ChestTerminal Buses)
             */
            SlimefunItem inputNode = SlimefunItems.CARGO_INPUT_NODE.getItem();
            for (Map.Entry<Location, Integer> entry : inputs.entrySet()) {
                long nodeTimestamp = System.nanoTime();
                Location input = entry.getKey();

                CargoEndpoint endpoint = new CargoEndpoint(network, inventories, input);
                if (endpoint.getTarget() != null) {
                    routeItems(endpoint, entry.getValue());
                }

                // This will prevent this timings from showing up for the Cargo Manager
                timestamp += Slimefun.getProfiler().closeEntry(entry.getKey(), inputNode, nodeTimestamp);
            }
        } catch (Exception | LinkageError x) {
            Slimefun.logger()
                    .log(
                            Level.SEVERE,
                            x,
                            () -> "An Exception was caught while ticking a Cargo network @ "
                                    + new BlockPosition(network.getRegulator()));
        }

        // Submit a timings report
        Slimefun.getProfiler().closeEntry(network.getRegulator(), SlimefunItems.CARGO_MANAGER.getItem(), timestamp);
    }

    @ParametersAreNonnullByDefault
    private void routeItems(CargoEndpoint input, int frequency) {
        List<CargoEndpoint> destinations = endpoints.computeIfAbsent(frequency, this::createEndpoints);
        if (destinations.isEmpty()) {
            return;
        }

        CargoUtils.transferItems(
                input,
                Slimefun.getConfigManager().isCargoSkippingBlockedItems(),
                stack -> distributeItem(stack, input.getLocation(), destinations),
                (rest, slot) -> insertItem(input.getTarget(), slot, rest));
    }

    private List<CargoEndpoint> createEndpoints(int frequency) {
        List<CargoEndpoint> list = new ArrayList<>();

        for (Location output : outputs.getOrDefault(frequency, List.of())) {
            list.add(new CargoEndpoint(network, inventories, output));
        }

        return list;
    }

    @ParametersAreNonnullByDefault
    private void insertItem(Block inputTarget, int previousSlot, ItemStack item) {
        Inventory inv = inventories.get(inputTarget.getLocation());

        if (inv != null) {
            // Check if the original slot hasn't been occupied in the meantime
            if (inv.getItem(previousSlot) == null) {
                inv.setItem(previousSlot, item);
            } else {
                // Try to add the item into another available slot then
                ItemStack rest = inv.addItem(item).get(0);

                if (rest != null && !manager.isItemDeletionEnabled()) {
                    // If the item still couldn't be inserted, simply drop it on the ground
                    SlimefunUtils.spawnItem(
                            inputTarget.getLocation().add(0, 1, 0), rest, ItemSpawnReason.CARGO_OVERFLOW);
                }
            }
        }
    }

    @Nullable @ParametersAreNonnullByDefault
    private ItemStack distributeItem(ItemStack stack, Location inputNode, List<CargoEndpoint> destinations) {
        var blockData = StorageCacheUtils.getBlock(inputNode);
        boolean smartFill = Objects.equals(blockData.getData("smart-fill"), "true");

        if (Objects.equals(blockData.getData("round-robin"), "true")) {
            return distributeEvenly(stack, inputNode, destinations, smartFill);
        }

        ItemStack item = stack;
        WrappedStack wrapped = new WrappedStack();

        for (CargoEndpoint output : destinations) {
            if (output.getTarget() != null) {
                item = CargoUtils.insert(output, smartFill, item, wrapped);

                if (item == null) {
                    break;
                }
            }
        }

        return item;
    }

    /**
     * Splits the stack evenly between all output nodes that accept it. Items which cannot be split evenly
     * go to the outputs whose turn it is. Every type of item has its own turn, otherwise different items
     * or filtered outputs would push each other out of order.
     */
    @Nullable @ParametersAreNonnullByDefault
    private ItemStack distributeEvenly(ItemStack stack, Location inputNode, List<CargoEndpoint> destinations, boolean smartFill) {
        WrappedStack wrapped = new WrappedStack();
        List<CargoEndpoint> candidates = new ArrayList<>();

        for (CargoEndpoint output : destinations) {
            if (output.getTarget() != null && output.matchesFilter(stack, wrapped)) {
                candidates.add(output);
            }
        }

        if (candidates.isEmpty()) {
            return stack;
        }

        // The nodes come from a HashSet, sort them so that the turns follow the way they were built
        candidates.sort(Comparator.comparing(CargoEndpoint::getLocation, NODE_ORDER));

        Map<String, Location> turns = network.roundRobin.computeIfAbsent(inputNode, k -> new HashMap<>());
        String type = Slimefun.getItemDataService().getItemData(stack).orElseGet(() -> stack.getType().name());
        Location next = turns.get(type);

        if (next != null) {
            int start = 0;
            while (start < candidates.size() && NODE_ORDER.compare(candidates.get(start).getLocation(), next) < 0) {
                start++;
            }
            Collections.rotate(candidates, -start);
        }

        int remaining = stack.getAmount();

        // Whatever a full output refuses is split between the others again
        while (remaining > 0 && !candidates.isEmpty()) {
            int share = remaining / candidates.size();
            int extra = remaining % candidates.size();
            int first = 0;
            List<CargoEndpoint> accepting = new ArrayList<>(candidates.size());

            for (int i = 0; i < candidates.size(); i++) {
                CargoEndpoint output = candidates.get(i);
                int offered = i < extra ? share + 1 : share;
                int refused = offered == 0 ? 0 : insertAll(output, smartFill, stack.asQuantity(offered), wrapped);

                remaining -= offered - refused;

                if (refused == 0) {
                    accepting.add(output);

                    if (i < extra) {
                        // This output got one more than the others, so the one after it is next
                        first = accepting.size();
                    }
                }
            }

            Collections.rotate(accepting, -first);
            candidates = accepting;
        }

        if (!candidates.isEmpty()) {
            turns.put(type, candidates.get(0).getLocation());
        }

        return remaining > 0 ? stack.asQuantity(remaining) : null;
    }

    /**
     * {@link CargoUtils#insert} only fills up a single slot at a time.
     *
     * @return How many items did not fit
     */
    @ParametersAreNonnullByDefault
    private int insertAll(CargoEndpoint output, boolean smartFill, ItemStack share, WrappedStack wrapped) {
        ItemStack rest = share;
        int before;

        do {
            before = rest.getAmount();
            rest = CargoUtils.insert(output, smartFill, rest, wrapped);
        } while (rest != null && rest.getAmount() < before);

        return rest == null ? 0 : rest.getAmount();
    }
}
