package io.github.thebusybiscuit.slimefun4.api.player;

import java.util.function.Predicate;

import javax.annotation.Nonnull;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Lets a plugin which replaces the vanilla Ender Chest tell Slimefun what a {@link Player} keeps in there,
 * so that Ender Talismans keep working.
 * <p>
 * Register an implementation with the {@link org.bukkit.plugin.ServicesManager}.
 * Both methods are called on the main thread, often several times per second, and must not block.
 */
public interface EnderChestProvider {

    /**
     * @return Whether the {@link Player}'s Ender Chest currently has an item matching the filter
     */
    boolean contains(@Nonnull Player player, @Nonnull Predicate<ItemStack> filter);

    /**
     * Takes one item (not a whole stack) matching the filter out of the {@link Player}'s Ender Chest.
     *
     * @return Whether an item was removed
     */
    boolean removeOne(@Nonnull Player player, @Nonnull Predicate<ItemStack> filter);
}
