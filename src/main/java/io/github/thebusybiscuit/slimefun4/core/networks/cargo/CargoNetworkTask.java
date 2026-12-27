package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.ArrayList;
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
        ItemStack item = stack;

        var blockData = StorageCacheUtils.getBlock(inputNode);
        boolean roundrobin = Objects.equals(blockData.getData("round-robin"), "true");
        boolean smartFill = Objects.equals(blockData.getData("smart-fill"), "true");

        int size = destinations.size();
        // The current round-robin index, at which to start searching for valid output nodes
        int index = roundrobin ? network.roundRobin.getOrDefault(inputNode, 0) : 0;
        int start = index < size ? index : 0;
        WrappedStack wrapped = new WrappedStack();

        for (int i = 0; i < size; i++) {
            CargoEndpoint output = destinations.get((start + i) % size);

            if (output.getTarget() != null) {
                item = CargoUtils.insert(output, smartFill, item, wrapped);

                if (item == null) {
                    if (roundrobin) {
                        // The output was valid, set the round robin index to the node after this one
                        network.roundRobin.put(inputNode, (index + 1) % size);
                    }
                    break;
                }
            }
            index++;
        }

        return item;
    }
}
