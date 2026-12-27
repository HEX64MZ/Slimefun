package io.github.thebusybiscuit.slimefun4.core.networks.cargo;

import javax.annotation.Nonnull;

import org.bukkit.inventory.ItemStack;

import io.github.thebusybiscuit.slimefun4.utils.CrateKeys;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;

/**
 * Wrapping an {@link ItemStack} copies its whole meta. This does it only when needed,
 * and only once while the same stack is offered to many cargo nodes.
 */
final class WrappedStack {

    private ItemStack stack;
    private ItemStackWrapper wrapper;
    private ItemStack keyStack;
    private boolean crateKey;

    @Nonnull
    ItemStackWrapper get(@Nonnull ItemStack item) {
        if (wrapper == null || stack != item || wrapper.getAmount() != item.getAmount()) {
            wrapper = ItemStackWrapper.wrap(item);
            stack = item;
        }

        return wrapper;
    }

    boolean isCrateKey(@Nonnull ItemStack item) {
        if (keyStack != item) {
            crateKey = CrateKeys.isKey(item);
            keyStack = item;
        }

        return crateKey;
    }
}
