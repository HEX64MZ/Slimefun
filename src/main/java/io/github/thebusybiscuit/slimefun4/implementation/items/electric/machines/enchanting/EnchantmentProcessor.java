package io.github.thebusybiscuit.slimefun4.implementation.items.electric.machines.enchanting;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.blocks.BlockPosition;
import io.github.thebusybiscuit.slimefun4.core.machines.MachineProcessor;
import io.github.thebusybiscuit.slimefun4.implementation.operations.CraftingOperation;
import java.util.Arrays;
import java.util.Base64;
import org.bukkit.inventory.ItemStack;

/** Saves the accepted recipe, including addon-generated results, alongside the machine's block data. */
final class EnchantmentProcessor extends MachineProcessor<CraftingOperation> {
    private static final String RECIPE = "enchantment-recipe-v1";
    static final String PROGRESS = "enchantment-progress";
    // Each database value must fit in a MySQL TEXT column, including large custom items.
    private static final int PART_SIZE = 48000;

    EnchantmentProcessor(AbstractEnchantmentMachine owner) {
        super(owner);
    }

    @Override
    public boolean startOperation(BlockPosition pos, CraftingOperation operation) {
        var data = StorageCacheUtils.getBlock(pos.toLocation());
        if (data == null || !data.isDataLoaded() || data.isPendingRemove()) return false;
        synchronized (data) {
            if (data.getData(RECIPE) != null || super.getOperation(pos) != null) return false;
            var inputs = operation.getIngredients();
            var outputs = operation.getResults();
            var items = Arrays.copyOf(inputs, inputs.length + outputs.length);
            System.arraycopy(outputs, 0, items, inputs.length, outputs.length);
            String encoded = Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(items));
            int parts = Math.ceilDiv(encoded.length(), PART_SIZE);
            for (int i = 0; i < parts; i++) {
                int start = i * PART_SIZE;
                data.setData(RECIPE + "-" + i, encoded.substring(start, Math.min(start + PART_SIZE, encoded.length())));
            }
            data.setData(PROGRESS, Integer.toString(operation.getProgress()));
            data.setData(RECIPE, operation.getTotalTicks() + ":" + inputs.length + ":" + parts);
            return super.startOperation(pos, operation);
        }
    }

    @Override
    public CraftingOperation getOperation(BlockPosition pos) {
        var active = super.getOperation(pos);
        if (active != null) return active;
        var data = StorageCacheUtils.getBlock(pos.toLocation());
        if (data == null || !data.isDataLoaded() || data.isPendingRemove()) return null;
        synchronized (data) {
            active = super.getOperation(pos);
            if (active != null) return active;
            String recipe = data.getData(RECIPE);
            if (recipe == null) return null;
            var fields = recipe.split(":");
            int ticks = Integer.parseInt(fields[0]);
            int inputs = Integer.parseInt(fields[1]);
            int parts = Integer.parseInt(fields[2]);
            var encoded = new StringBuilder();
            for (int i = 0; i < parts; i++) {
                String part = data.getData(RECIPE + "-" + i);
                if (part == null) throw new IllegalStateException("Incomplete enchanting recipe at " + pos);
                encoded.append(part);
            }
            var items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(encoded.toString()));
            active = new CraftingOperation(Arrays.copyOf(items, inputs), Arrays.copyOfRange(items, inputs, items.length), ticks);
            int progress = Integer.parseInt(data.getData(PROGRESS));
            if (progress > 0) active.addProgress(progress);
            super.startOperation(pos, active);
            return active;
        }
    }

    @Override
    public boolean endOperation(BlockPosition pos) {
        SlimefunBlockData data = StorageCacheUtils.getBlock(pos.toLocation());
        if (data != null && data.isDataLoaded()) {
            synchronized (data) {
                String recipe = data.getData(RECIPE);
                if (recipe != null) {
                    int parts = Integer.parseInt(recipe.substring(recipe.lastIndexOf(':') + 1));
                    data.removeData(RECIPE);
                    data.removeData(PROGRESS);
                    for (int i = 0; i < parts; i++) data.removeData(RECIPE + "-" + i);
                }
            }
        }
        return super.endOperation(pos);
    }
}
