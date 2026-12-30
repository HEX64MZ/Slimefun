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
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.MachineProcessHolder;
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
     * Describes the items which can be taken from the target. This only looks at types and amounts,
     * since comparing anything else would cost as much as trying to move the items.
     */
    long getSourceContents() {
        DirtyChestMenu menu = getMenu();

        if (menu != null) {
            long hash = 1;

            for (int slot : menu.getPreset().getSlotsAccessedByItemTransport(menu, ItemTransportFlow.WITHDRAW, null)) {
                hash = hash * 31 + describe(menu.getItemInSlot(slot));
            }

            return hash;
        }

        Inventory source = getInventory();

        if (source == null) {
            return 0;
        }

        int[] range = CargoUtils.getOutputSlotRange(source);
        return describe(source, range[0], range[1], 2);
    }

    /**
     * Looks at the contents of the target, but only once per run. Everything that happens to it
     * afterwards counts as a change for the next run.
     */
    @Nonnull
    OutputState refreshState(@Nonnull CargoSleepTracker tracker) {
        if (state == null) {
            state = tracker.getOutput(location);
            state.update(getTarget() == null ? 0 : getOutputContents());
        }

        return state;
    }

    private long getOutputContents() {
        SlimefunBlockData data = Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(chunkKey, blockKey);
        DirtyChestMenu menu = getMenu();

        if (data != null && menu != null) {
            Inventory contents = menu.toInventory();
            long hash = contents == null ? 3 : describe(contents, 0, contents.getSize(), 3);

            /*
             * Storage blocks can have room again without any visible change in their slots, but they update their menu then.
             * Machines do that all the time to show their progress, which says nothing about their slots.
             */
            if (!(SlimefunItem.getById(data.getSfId()) instanceof MachineProcessHolder)) {
                hash = hash * 31 + menu.getUnsavedChanges();
            }

            return hash;
        }

        Inventory contents = getInventory();
        return contents == null ? 1 : describe(contents, 0, contents.getSize(), 2);
    }

    private static long describe(Inventory inventory, int from, int to, long hash) {
        for (int slot = from; slot < to; slot++) {
            hash = hash * 31 + describe(inventory.getItem(slot));
        }

        return hash;
    }

    private static long describe(@Nullable ItemStack item) {
        // The multiplication keeps neighbouring slots from cancelling each other out
        return item == null ? 0 : (item.getType().ordinal() * 128L + item.getAmount()) * 0x9E3779B97F4A7C15L;
    }
}
