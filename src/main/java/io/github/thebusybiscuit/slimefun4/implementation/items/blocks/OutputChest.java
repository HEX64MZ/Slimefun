package io.github.thebusybiscuit.slimefun4.implementation.items.blocks;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.inventory.InvUtils;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.multiblocks.MultiBlockMachine;
import io.github.thebusybiscuit.slimefun4.core.multiblocks.PendingOutputs;
import io.github.thebusybiscuit.slimefun4.implementation.handlers.VanillaInventoryDropHandler;
import io.papermc.lib.PaperLib;
import java.util.Optional;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The {@link OutputChest} can be used to capture the output items from a {@link MultiBlockMachine}.
 *
 * @author TheBusyBiscuit
 *
 * @see MultiBlockMachine
 *
 */
public class OutputChest extends SlimefunItem {

    // @formatter:off
    private static final BlockFace[] possibleFaces = {
        BlockFace.UP, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST
    };

    // @formatter:on

    @ParametersAreNonnullByDefault
    public OutputChest(ItemGroup itemGroup, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(itemGroup, item, recipeType, recipe);

        addItemHandler(new VanillaInventoryDropHandler<>(Chest.class));
    }

    @Nonnull
    public static Optional<Inventory> findOutputChestFor(@Nonnull Block b, @Nonnull ItemStack item) {
        for (BlockFace face : possibleFaces) {
            Block potentialOutput = b.getRelative(face);

            // Check if the target block is a Chest
            if (potentialOutput.getType() == Material.CHEST) {
                SlimefunItem slimefunItem = StorageCacheUtils.getSlimefunItem(potentialOutput.getLocation());

                // Fixes #3012 - Check if the OutputChest is not disabled here.
                if (slimefunItem instanceof OutputChest && !slimefunItem.isDisabledIn(b.getWorld())) {
                    // Found the output chest! Now, let's check if we can fit the product in it.
                    BlockState state =
                            PaperLib.getBlockState(potentialOutput, false).getState();

                    if (state instanceof Chest chest) {
                        Inventory inv = chest.getInventory();

                        // Check if the Item fits into that inventory.
                        if (InvUtils.fits(inv, item)) {
                            return Optional.of(inv);
                        }
                    }
                }
            }
        }

        return Optional.empty();
    }

    /**
     * Checks whether there is an {@link OutputChest} next to the given {@link Block}, full or not.
     *
     * @param b
     *            The {@link Block} of the machine
     *
     * @return Whether an {@link OutputChest} is attached
     */
    public static boolean hasOutputChest(@Nonnull Block b) {
        for (BlockFace face : possibleFaces) {
            Block potentialOutput = b.getRelative(face);

            if (potentialOutput.getType() == Material.CHEST
                    && StorageCacheUtils.getSlimefunItem(potentialOutput.getLocation()) instanceof OutputChest chest
                    && !chest.isDisabledIn(b.getWorld())) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether the output of a machine has to go into an attached {@link OutputChest}
     * which currently has no space for it.
     *
     * @param b
     *            The {@link Block} of the machine
     * @param item
     *            The output
     *
     * @return Whether the machine should not start working
     */
    public static boolean isOutputBlocked(@Nonnull Block b, @Nonnull ItemStack item) {
        return PendingOutputs.isWaiting(b) || (hasOutputChest(b) && findOutputChestFor(b, item).isEmpty());
    }

    /**
     * Puts the output of a machine without an own inventory into an attached {@link OutputChest}.
     * If that chest is full, the item is held until there is space.
     * Without any {@link OutputChest} the item is dropped, this is how these machines work.
     *
     * @param b
     *            The {@link Block} of the machine
     * @param dropLocation
     *            Where the item is dropped if there is no {@link OutputChest}
     * @param item
     *            The output
     */
    @ParametersAreNonnullByDefault
    public static void storeOrDrop(Block b, Location dropLocation, ItemStack item) {
        if (!hasOutputChest(b)) {
            b.getWorld().dropItemNaturally(dropLocation, item);
            return;
        }

        ItemStack rest = store(b, item);

        if (rest != null) {
            PendingOutputs.hold(b, dropLocation, rest, () -> hasOutputChest(b), held -> store(b, held));
        }
    }

    private static @Nullable ItemStack store(@Nonnull Block b, @Nonnull ItemStack item) {
        Optional<Inventory> chest = findOutputChestFor(b, item);
        return chest.isPresent() ? chest.get().addItem(item).get(0) : item;
    }

    @Override
    public boolean loadDataByDefault() {
        return true;
    }
}
