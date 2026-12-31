package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import io.papermc.lib.PaperLib;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.LocationUtils;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.core.networks.cargo.CargoSleepTracker.OutputState;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;

import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;

/**
 * A cargo node and the block it is attached to, for a single run of the {@link CargoNetworkTask}.
 * In a large network every node is visited thousands of times per run, so everything that cannot
 * change during a run is only looked up once. The menu and its contents are never remembered.
 */
final class CargoEndpoint {

    private final AbstractItemNetwork network;
    private final Map<Location, Inventory> inventories;
    private final Location location;
    private final Block node;

    private boolean attached;
    private Block target;
    private Location targetLocation;
    private String chunkKey;
    private String blockKey;
    private Inventory inventory;
    private ItemFilter filter;
    /** Only set for outputs whose contents were looked at in this run */
    private OutputState state;
    private int seenDeliveries;

    CargoEndpoint(@Nonnull AbstractItemNetwork network, @Nonnull Map<Location, Inventory> inventories, @Nonnull Location location) {
        this.network = network;
        this.inventories = inventories;
        this.location = location;
        this.node = location.getBlock();
    }

    @Nonnull
    Location getLocation() {
        return location;
    }

    @Nonnull
    Block getNode() {
        return node;
    }

    /**
     * @return The block this node is attached to, or null if there is none
     */
    @Nullable
    Block getTarget() {
        if (!attached) {
            target = network.getAttachedBlock(location).orElse(null);
            attached = true;

            if (target != null) {
                targetLocation = target.getLocation();
                chunkKey = LocationUtils.getChunkKey(targetLocation);
                blockKey = LocationUtils.getLocKey(targetLocation);
            }
        }

        return target;
    }

    /**
     * @return The current menu of the target, see {@link StorageCacheUtils#getMenu(Location)}
     */
    @Nullable
    DirtyChestMenu getMenu() {
        SlimefunBlockData data = Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(chunkKey, blockKey);

        if (data == null) {
            return null;
        }

        if (!data.isDataLoaded()) {
            StorageCacheUtils.requestLoad(data);
            return null;
        }

        return data.getBlockMenu();
    }

    /**
     * @return The inventory of the target if it is a vanilla container, or null
     */
    @Nullable
    Inventory getInventory() {
        if (inventory == null && CargoUtils.hasInventory(target)) {
            inventory = inventories.get(targetLocation);

            if (inventory == null) {
                BlockState state = PaperLib.getBlockState(target, false).getState();

                if (state instanceof InventoryHolder holder) {
                    inventory = holder.getInventory();
                    inventories.put(targetLocation, inventory);
                }
            }
        }

        return inventory;
    }

    boolean matchesFilter(@Nullable ItemStack item, @Nonnull WrappedStack wrapped) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }

        if (filter == null || filter.isDirty()) {
            filter = network.getItemFilter(node);
        }

        return filter.test(item, wrapped);
    }

    /**
     * @return Whether the last answer of the filter was final, it rejects everything while its data is loading
     */
    boolean isFilterReady() {
        return filter == null || !filter.isDirty();
    }

    /**
     * Whether an item of the given type may pass the filter of this node. Faster than {@link #matchesFilter}.
     */
    boolean mayAccept(@Nonnull Material type) {
        ItemFilter current = network.getItemFilter(node);
        return current.isDirty() || current.mayAccept(type);
    }

    /**
     * @return The items which can be taken from the target, see {@link CargoSleepTracker#describe(ItemStack)}
     */
    @Nonnull
    int[] getSourceContents() {
        DirtyChestMenu menu = getMenu();

        if (menu != null) {
            int[] slots = menu.getPreset().getSlotsAccessedByItemTransport(menu, ItemTransportFlow.WITHDRAW, null);
            int[] contents = new int[slots.length];

            for (int i = 0; i < slots.length; i++) {
                contents[i] = CargoSleepTracker.describe(menu.getItemInSlot(slots[i]));
            }

            return contents;
        }

        Inventory source = getInventory();

        if (source == null) {
            return new int[0];
        }

        int[] range = CargoUtils.getOutputSlotRange(source);
        return describe(source, range[0], range[1]);
    }

    /**
     * Tells the tracker about the contents of the target. This looks at them once per run,
     * and again if this network delivered something to it in the meantime.
     *
     * @param deliveries
     *            How often something was delivered in this run, for every target
     */
    @Nonnull
    OutputState refreshState(@Nonnull CargoSleepTracker tracker, @Nonnull Map<Location, Integer> deliveries) {
        int current = getTarget() == null ? 0 : deliveries.getOrDefault(targetLocation, 0);

        if (state == null || seenDeliveries != current) {
            state = tracker.getOutput(location);
            seenDeliveries = current;
            state.update(target == null ? new int[0] : getOutputContents());
        }

        return state;
    }

    void countDelivery(@Nonnull Map<Location, Integer> deliveries) {
        deliveries.merge(targetLocation, 1, Integer::sum);
    }

    private int[] getOutputContents() {
        DirtyChestMenu menu = getMenu();
        Inventory contents = menu != null ? menu.toInventory() : getInventory();
        return contents == null ? new int[0] : describe(contents, 0, contents.getSize());
    }

    private static int[] describe(Inventory inventory, int from, int to) {
        int[] contents = new int[to - from];

        for (int slot = from; slot < to; slot++) {
            contents[slot - from] = CargoSleepTracker.describe(inventory.getItem(slot));
        }

        return contents;
    }
}
