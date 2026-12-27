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
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;

import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;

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
}
