package io.github.thebusybiscuit.slimefun4.implementation.listeners;

import java.util.Arrays;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.events.MultiBlockInteractEvent;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.utils.CrateKeys;

import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ChestMenu;

/**
 * Keeps CrazyCrates keys out of every Slimefun machine. Keys can always be taken out again.
 * Cargo, the Ancient Altar and blocks which are fed by hand check for keys themselves.
 */
public class CrateKeyListener implements Listener {

    public CrateKeyListener(@Nonnull Slimefun plugin) {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (isInsertingKey(e) && isMachine(e.getView().getTopInventory())) {
            e.setCancelled(true);
            CrateKeys.sendWarning((Player) e.getWhoClicked());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();

        if (CrateKeys.isKey(e.getOldCursor())
                && e.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())
                && isMachine(top)) {
            e.setCancelled(true);
            CrateKeys.sendWarning((Player) e.getWhoClicked());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent e) {
        if (CrateKeys.isKey(e.getItem()) && isMachine(e.getDestination())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent e) {
        if (CrateKeys.isKey(e.getItem().getItemStack()) && isMachine(e.getInventory())) {
            e.setCancelled(true);
        }
    }

    /**
     * Covers keys which were already inside before the structure was complete,
     * and multiblocks which take the item from the player's hand.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMultiBlock(MultiBlockInteractEvent e) {
        Material[] structure = e.getMultiBlock().getStructure();
        boolean usesDispenser = Arrays.asList(structure).contains(Material.DISPENSER);

        boolean hasKey = usesDispenser
                ? hasKeyInDispenser(e.getClickedBlock().getRelative(e.getMultiBlock().getTriggerBlock()))
                : CrateKeys.isKey(e.getPlayer().getInventory().getItemInMainHand());

        if (hasKey) {
            e.setCancelled(true);
            CrateKeys.sendWarning(e.getPlayer());
        }
    }

    private static boolean hasKeyInDispenser(@Nonnull Block center) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    Block b = center.getRelative(x, y, z);

                    if (b.getType() == Material.DISPENSER
                            && b.getState(false) instanceof InventoryHolder holder
                            && CrateKeys.containsKey(holder.getInventory())
                            && MultiBlockListener.isPartOfMultiBlock(b)) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    /**
     * @return Whether this click would move a crate key into the upper inventory
     */
    public static boolean isInsertingKey(@Nonnull InventoryClickEvent e) {
        if (e.getClickedInventory() == null || e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            return false;
        }

        if (e.getRawSlot() >= e.getView().getTopInventory().getSize()) {
            return e.isShiftClick() && CrateKeys.isKey(e.getCurrentItem());
        }

        ItemStack item;

        if (e.getClick() == ClickType.NUMBER_KEY) {
            item = e.getWhoClicked().getInventory().getItem(e.getHotbarButton());
        } else if (e.getClick() == ClickType.SWAP_OFFHAND) {
            item = e.getWhoClicked().getInventory().getItemInOffHand();
        } else {
            item = e.getCursor();
        }

        return CrateKeys.isKey(item);
    }

    private static boolean isMachine(@Nonnull Inventory inv) {
        return isMachine(inv.getHolder(false));
    }

    private static boolean isMachine(@Nullable InventoryHolder holder) {
        if (holder instanceof ChestMenu) {
            return true;
        } else if (holder instanceof DoubleChest chest) {
            return isMachine(chest.getLeftSide(false)) || isMachine(chest.getRightSide(false));
        } else {
            return holder instanceof BlockInventoryHolder blockHolder && isMachine(blockHolder.getBlock());
        }
    }

    /**
     * @return Whether this {@link Block} is a Slimefun block or belongs to a complete multiblock machine
     */
    public static boolean isMachine(@Nonnull Block b) {
        return StorageCacheUtils.getSlimefunItem(b.getLocation()) != null || MultiBlockListener.isPartOfMultiBlock(b);
    }
}
