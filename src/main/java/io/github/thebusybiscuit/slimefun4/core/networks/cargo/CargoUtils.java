package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ObjIntConsumer;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import io.papermc.lib.PaperLib;

import io.github.bakedlibs.dough.inventory.InvUtils;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.xzavier0722.mc.plugin.slimefuncomplib.event.cargo.CargoInsertEvent;
import com.xzavier0722.mc.plugin.slimefuncomplib.event.cargo.CargoWithdrawEvent;
import io.github.thebusybiscuit.slimefun4.core.debug.Debug;
import io.github.thebusybiscuit.slimefun4.core.debug.TestCase;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.listeners.CrateKeyListener;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import io.github.thebusybiscuit.slimefun4.utils.tags.SlimefunTag;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import me.mrCookieSlime.Slimefun.api.inventory.DirtyChestMenu;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;

/**
 * This is a helper class for the {@link CargoNet} which provides
 * a free static utility methods to let the {@link CargoNet} interact with
 * an {@link Inventory} or {@link BlockMenu}.
 *
 * @author TheBusyBiscuit
 * @author Walshy
 * @author DNx5
 *
 */
final class CargoUtils {

    /**
     * These are the slots where our filter items sit.
     */
    private static final int[] FILTER_SLOTS = { 19, 20, 21, 28, 29, 30, 37, 38, 39 };

    /**
     * This is a utility class and should not be instantiated.
     * Therefore we just hide the public constructor.
     */
    private CargoUtils() {}

    /**
     * This is a performance-saving shortcut to quickly test whether a given
     * {@link Block} might be an {@link InventoryHolder} or not.
     *
     * @param block
     *            The {@link Block} to check
     *
     * @return Whether this {@link Block} represents a {@link BlockState} that is an {@link InventoryHolder}
     */
    static boolean hasInventory(@Nullable Block block) {
        if (block == null) {
            // No block, no inventory
            return false;
        }

        Material type = block.getType();
        return SlimefunTag.CARGO_SUPPORTED_STORAGE_BLOCKS.isTagged(type);
    }

    @Nonnull
    static int[] getInputSlotRange(@Nonnull Inventory inv, @Nullable ItemStack item) {
        if (inv instanceof FurnaceInventory) {
            if (item != null && item.getType().isFuel()) {
                if (isSmeltable(item, true)) {
                    // Any non-smeltable items should not land in the upper slot
                    return new int[] { 0, 2 };
                } else {
                    return new int[] { 1, 2 };
                }
            } else {
                return new int[] { 0, 1 };
            }
        } else if (inv instanceof BrewerInventory) {
            if (isPotion(item)) {
                // Slots for potions
                return new int[] { 0, 3 };
            } else if (item != null && item.getType() == Material.BLAZE_POWDER) {
                // Blaze Powder slot
                return new int[] { 4, 5 };
            } else {
                // Input slot
                return new int[] { 3, 4 };
            }
        } else {
            // Slot 0-size
            return new int[] { 0, inv.getSize() };
        }
    }

    @Nonnull
    static int[] getOutputSlotRange(@Nonnull Inventory inv) {
        if (inv instanceof FurnaceInventory) {
            // Slot 2-3
            return new int[] { 2, 3 };
        } else if (inv instanceof BrewerInventory) {
            // Slot 0-3
            return new int[] { 0, 3 };
        } else {
            // Slot 0-size
            return new int[] { 0, inv.getSize() };
        }
    }

    @Nullable
    static ItemStack withdraw(AbstractItemNetwork network, Map<Location, Inventory> inventories, Block node, Block target, ItemStack template) {
        DirtyChestMenu menu = getChestMenu(target);

        if (menu == null) {
            if (hasInventory(target)) {
                Inventory inventory = inventories.get(target.getLocation());

                if (inventory != null) {
                    return withdrawFromVanillaInventory(network, node, template, inventory);
                }

                BlockState state = PaperLib.getBlockState(target, false).getState();

                if (state instanceof InventoryHolder inventoryHolder) {
                    inventory = inventoryHolder.getInventory();
                    inventories.put(target.getLocation(), inventory);
                    return withdrawFromVanillaInventory(network, node, template, inventory);
                }
            }

            return null;
        }

        ItemStackWrapper wrapperTemplate = ItemStackWrapper.wrap(template);

        for (int slot : menu.getPreset().getSlotsAccessedByItemTransport(menu, ItemTransportFlow.WITHDRAW, null)) {
            ItemStack is = menu.getItemInSlot(slot);
            if (is == null || is.getType().isAir()) {
                continue;   // avoid wrapping on null
            }
            if (is.getType() != template.getType()) {
                continue;   // check short-circuit before the hard comparasion
            }
            ItemStackWrapper wrapperItemInSlot = ItemStackWrapper.wrap(is);

            if (SlimefunUtils.isItemSimilar(wrapperItemInSlot, wrapperTemplate, true)
                    && matchesFilter(network, node, wrapperItemInSlot)) {
                if (is.getAmount() > template.getAmount()) {
                    is.setAmount(is.getAmount() - template.getAmount());
                    menu.replaceExistingItem(slot, is);
                    return template;
                } else {
                    menu.replaceExistingItem(slot, null);
                    return is;
                }
            }
        }

        return null;
    }

    @Nullable
    static ItemStack withdrawFromVanillaInventory(AbstractItemNetwork network, Block node, ItemStack template, Inventory inv) {
        ItemStack[] contents = inv.getContents();
        int[] range = getOutputSlotRange(inv);
        int minSlot = range[0];
        int maxSlot = range[1];

        ItemStackWrapper wrapper = ItemStackWrapper.wrap(template);

        for (int slot = minSlot; slot < maxSlot; slot++) {
            // Explicitly commit changed stacks; returned items may be live mirrors or detached copies.
            ItemStack itemInSlot = contents[slot];
            if (itemInSlot == null || itemInSlot.getType().isAir()) {
                continue;
            }

            if (itemInSlot.getType() != template.getType()) {
                continue;
            }

            ItemStackWrapper wrapperInSlot = ItemStackWrapper.wrap(itemInSlot);
            if (SlimefunUtils.isItemSimilar(wrapperInSlot, wrapper, true, false)
                    && matchesFilter(network, node, wrapperInSlot)) {
                if (itemInSlot.getAmount() > template.getAmount()) {
                    itemInSlot.setAmount(itemInSlot.getAmount() - template.getAmount());
                    inv.setItem(slot, itemInSlot);
                    return template;
                } else {
                    ItemStack clone = itemInSlot.clone();
                    inv.setItem(slot, null);
                    return clone;
                }
            }
        }

        return null;
    }

    /**
     * Offers the first stack that matches the filter.
     * If it cannot be delivered, then the next stack is tried, or nothing else until the next run.
     * Some farms rely on a blocked item holding back everything behind it, so this is configurable.
     *
     * @param skipBlocked
     *            Whether to try the next stack if nothing of the current one could be delivered
     * @param deliver
     *            Delivers the given stack and returns what did not fit, or null
     * @param restore
     *            Puts a remainder back into the given slot of a vanilla inventory
     *
     * @return Whether at least one item was delivered
     */
    static boolean transferItems(CargoEndpoint input, boolean skipBlocked, UnaryOperator<ItemStack> deliver, ObjIntConsumer<ItemStack> restore) {
        DirtyChestMenu menu = input.getMenu();

        if (menu != null) {
            if (hasListeners(CargoWithdrawEvent.getHandlerList())) {
                var event = new CargoWithdrawEvent(input.getNode(), input.getTarget(), menu.toInventory());
                Bukkit.getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    return false;
                }
            }

            List<ItemStack> refused = new ArrayList<>();

            for (int slot : menu.getPreset().getSlotsAccessedByItemTransport(menu, ItemTransportFlow.WITHDRAW, null)) {
                ItemStack is = menu.getItemInSlot(slot);

                if (!containsEqual(refused, is) && input.matchesFilter(is, new WrappedStack())) {
                    /*
                     * Machines tick on another thread. If we emptied the slot before knowing whether
                     * the item can be delivered, the machine could refill it in the meantime and the
                     * item would have nowhere to go back to. So only take what has been delivered.
                     */
                    int offered = is.getAmount();
                    ItemStack rest = deliver.apply(is.clone());
                    int delivered = offered - (rest == null ? 0 : rest.getAmount());

                    if (delivered > 0) {
                        takeFromSlot(menu, slot, delivered);
                    }

                    if (delivered > 0 || !skipBlocked) {
                        return delivered > 0;
                    }

                    refused.add(rest);
                }
            }

            return false;
        } else {
            Inventory inventory = input.getInventory();

            if (inventory == null) {
                return false;
            }

            if (hasListeners(CargoWithdrawEvent.getHandlerList())) {
                var event = new CargoWithdrawEvent(input.getNode(), input.getTarget(), inventory);
                Bukkit.getPluginManager().callEvent(event);
                if (event.isCancelled()) {
                    return false;
                }
            }

            return withdrawFromVanillaInventory(input, inventory, skipBlocked, deliver, restore);
        }
    }

    private static boolean hasListeners(@Nonnull HandlerList handlers) {
        return handlers.getRegisteredListeners().length > 0;
    }

    /**
     * If no destination took any of a stack, then offering the very same stack from another slot
     * right after that is pointless. This matters for full networks, where nothing can be moved.
     */
    private static boolean containsEqual(@Nonnull List<ItemStack> refused, @Nullable ItemStack item) {
        if (item == null) {
            return false;
        }

        for (ItemStack other : refused) {
            if (other.getAmount() == item.getAmount() && other.getType() == item.getType() && other.isSimilar(item)) {
                return true;
            }
        }

        return false;
    }

    private static void takeFromSlot(DirtyChestMenu menu, int slot, int amount) {
        // Read the slot again, its amount may have changed since the item was offered
        ItemStack current = menu.getItemInSlot(slot);

        if (current == null || current.getAmount() <= amount) {
            menu.replaceExistingItem(slot, null);
        } else {
            current.setAmount(current.getAmount() - amount);
            menu.replaceExistingItem(slot, current);
        }
    }

    private static boolean withdrawFromVanillaInventory(CargoEndpoint input, Inventory inv, boolean skipBlocked, UnaryOperator<ItemStack> deliver, ObjIntConsumer<ItemStack> restore) {
        int[] range = getOutputSlotRange(inv);
        int minSlot = range[0];
        int maxSlot = range[1];

        List<ItemStack> refused = new ArrayList<>();

        for (int slot = minSlot; slot < maxSlot; slot++) {
            ItemStack item = inv.getItem(slot);

            if (!containsEqual(refused, item) && input.matchesFilter(item, new WrappedStack())) {
                int offered = item.getAmount();
                inv.setItem(slot, null);
                ItemStack rest = deliver.apply(item);

                if (rest == null) {
                    return true;
                }

                boolean transferred = rest.getAmount() < offered;
                refused.add(rest.clone());
                restore.accept(rest, slot);

                if (transferred || !skipBlocked) {
                    return transferred;
                }
            }
        }

        return false;
    }

    /**
     * The filter of the output has to be checked before.
     */
    @Nullable
    static ItemStack insert(CargoEndpoint output, boolean smartFill, ItemStack stack, WrappedStack wrapped) {
        Debug.log(TestCase.CARGO_INPUT_TESTING, "CargoUtils#insert");
        DirtyChestMenu menu = output.getMenu();

        // Crate keys may be moved between chests, but not into machines
        if (wrapped.isCrateKey(stack) && (menu != null || CrateKeyListener.isMachine(output.getTarget()))) {
            return stack;
        }

        Inventory inventory = menu != null ? menu.toInventory() : output.getInventory();

        if (menu == null && inventory == null) {
            return stack;
        }

        if (hasListeners(CargoInsertEvent.getHandlerList())) {
            var event = new CargoInsertEvent(output.getNode(), output.getTarget(), inventory);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return stack;
            }
        }

        if (menu == null) {
            return insertIntoVanillaInventory(stack, wrapped, smartFill, inventory);
        }

        ItemStackWrapper wrapper = wrapped.get(stack);

        for (int slot : menu.getPreset().getSlotsAccessedByItemTransport(menu, ItemTransportFlow.INSERT, wrapper)) {
            ItemStack itemInSlot = menu.getItemInSlot(slot);

            if (itemInSlot == null) {
                menu.replaceExistingItem(slot, stack);
                return null;
            }

            int maxStackSize = itemInSlot.getType().getMaxStackSize();
            int currentAmount = itemInSlot.getAmount();

            if (!smartFill && currentAmount == maxStackSize) {
                // Skip full stacks - Performance optimization for non-smartfill nodes
                continue;
            }

            if (SlimefunUtils.isItemSimilar(itemInSlot, wrapper, true, false)) {
                if (currentAmount < maxStackSize) {
                    int amount = currentAmount + stack.getAmount();

                    itemInSlot.setAmount(Math.min(amount, maxStackSize));
                    if (amount > maxStackSize) {
                        stack.setAmount(amount - maxStackSize);
                    } else {
                        stack = null;
                    }

                    menu.replaceExistingItem(slot, itemInSlot);
                    return stack;
                } else if (smartFill) {
                    return stack;
                }
            }
        }

        return stack;
    }

    @Nullable
    private static ItemStack insertIntoVanillaInventory(@Nonnull ItemStack stack, @Nonnull WrappedStack wrapped, boolean smartFill, @Nonnull Inventory inv) {
        /*
         * If the Inventory does not accept this Item Type, bounce the item back.
         * Example: Shulker boxes within shulker boxes (fixes #2662)
         */
        if (!InvUtils.isItemAllowed(stack.getType(), inv.getType())) {
            return stack;
        }

        int[] range = getInputSlotRange(inv, stack);
        int minSlot = range[0];
        int maxSlot = range[1];

        for (int slot = minSlot; slot < maxSlot; slot++) {
            ItemStack itemInSlot = inv.getItem(slot);

            if (itemInSlot == null) {
                inv.setItem(slot, stack);
                return null;
            }

            if (itemInSlot.getType() != stack.getType()) {
                continue;
            }

            int currentAmount = itemInSlot.getAmount();
            int maxStackSize = itemInSlot.getType().getMaxStackSize();

            if (!smartFill && currentAmount == maxStackSize) {
                continue;
            }

            if (SlimefunUtils.isItemSimilar(itemInSlot, wrapped.get(stack), true, false)) {
                if (currentAmount < maxStackSize) {
                    int amount = currentAmount + stack.getAmount();

                    if (amount > maxStackSize) {
                        stack.setAmount(amount - maxStackSize);
                        itemInSlot.setAmount(maxStackSize);
                        // Commit through the inventory API: mark the container dirty and notify comparators.
                        inv.setItem(slot, itemInSlot);
                        return stack;
                    } else {
                        itemInSlot.setAmount(amount);
                        inv.setItem(slot, itemInSlot);
                        return null;
                    }
                } else if (smartFill) {
                    return stack;
                }
            }
        }

        return stack;
    }

    @Nullable
    static DirtyChestMenu getChestMenu(@Nonnull Block block) {
        return StorageCacheUtils.getMenu(block.getLocation());
    }

    static boolean matchesFilter(@Nonnull AbstractItemNetwork network, @Nonnull Block node, @Nullable ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }

        return network.getItemFilter(node).test(item);
    }

    /**
     * This method checks if a given {@link ItemStack} is smeltable or not.
     * The lazy-option is a performance-saver since actually calculating this can be quite expensive.
     * For the current applicational purposes a quick check for any wooden logs is sufficient.
     * Otherwise the "lazyness" can be turned off in the future.
     *
     * @param stack
     *            The {@link ItemStack} to test
     * @param lazy
     *            Whether or not to perform a "lazy" but performance-saving check
     *
     * @return Whether the given {@link ItemStack} can be smelted or not
     */
    private static boolean isSmeltable(@Nullable ItemStack stack, boolean lazy) {
        if (lazy) {
            return stack != null && Tag.LOGS.isTagged(stack.getType());
        } else {
            return Slimefun.getMinecraftRecipeService().isSmeltable(stack);
        }
    }

    private static boolean isPotion(@Nullable ItemStack item) {
        if (item != null) {
            Material type = item.getType();
            return type == Material.POTION || type == Material.SPLASH_POTION || type == Material.LINGERING_POTION;
        } else {
            return false;
        }
    }

    /**
     * Gets the {@link ItemFilter} slots for a Cargo Node. If you wish to access the items
     * in the cargo (without hardcoding the slots in case of change) then you can use this method.
     *
     * @return The slots where the {@link ItemFilter} section for a cargo node sits
     */
    @Nonnull
    public static int[] getFilteringSlots() {
        return FILTER_SLOTS;
    }
}
