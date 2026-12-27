package io.github.thebusybiscuit.slimefun4.core.services;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.machines.ActionTime;
import io.github.thebusybiscuit.slimefun4.core.machines.TimedMachine;
import io.github.thebusybiscuit.slimefun4.core.multiblocks.MultiBlockMachine;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.items.VanillaItem;
import io.github.thebusybiscuit.slimefun4.utils.TooltipLayout;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.MachineRecipe;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Applies the {@link TooltipLayout} to every {@link SlimefunItem} and updates items which were
 * created with an older tooltip, as items with different tooltips would not stack.
 */
public class TooltipService {

    private record Tooltip(String category, String time, List<String> original, List<String> current, List<String> former, List<String> formerArranged) {

        /**
         * The former text could have been arranged already.
         */
        private boolean isFormer(@Nonnull List<String> lore) {
            return !former.isEmpty()
                    && (TooltipLayout.isOriginal(former, lore)
                            || TooltipLayout.hasSameText(formerArranged, lore));
        }
    }

    private final FileConfiguration formerLores = YamlConfiguration.loadConfiguration(
            new InputStreamReader(TooltipService.class.getResourceAsStream("/former-lores.yml"), StandardCharsets.UTF_8));
    private final Map<String, Tooltip> tooltips = new ConcurrentHashMap<>();
    private final TooltipColors colors = new TooltipColors();

    /**
     * Applies the layout to all enabled items. The recipes of all machines must be known by now.
     */
    public void applyAll() {
        List<SlimefunItem> items = Slimefun.getRegistry().getEnabledSlimefunItems();
        // The text can mention any other item, so all names have to be known first
        Slimefun.getRegistry().getAllSlimefunItems().forEach(this::addName);
        items.forEach(this::apply);

        // Recipes hold copies of items which were made before the layout was applied
        for (SlimefunItem item : items) {
            refresh(item.getRecipe());

            if (item instanceof AContainer machine) {
                for (MachineRecipe recipe : machine.getMachineRecipes()) {
                    refresh(recipe.getInput());
                    refresh(recipe.getOutput());
                }
            } else if (item instanceof MultiBlockMachine machine) {
                machine.getRecipes().forEach(this::refresh);
            }
        }
    }

    private void addName(@Nonnull SlimefunItem item) {
        if (!(item instanceof VanillaItem)) {
            colors.add(item);
        }
    }

    /**
     * Colors a line of text: white, except for the names of items.
     */
    public @Nonnull String paint(@Nonnull String line) {
        return colors.paint(line);
    }

    /**
     * Applies the layout to a single item. Mocks of vanilla items are left alone.
     */
    public void apply(@Nonnull SlimefunItem item) {
        if (item instanceof VanillaItem || tooltips.containsKey(item.getId())) {
            return;
        }

        try {
            String category = item.getItemGroup().getUnlocalizedName();
            ActionTime actionTime = item instanceof TimedMachine machine ? machine.getActionTime() : null;
            String time = actionTime == null
                    ? null
                    : actionTime.format(Slimefun.getTickerTask().getTickRate());

            ItemMeta meta = item.getItem().getItemMeta();
            List<String> original = getLore(meta);
            List<String> current = TooltipLayout.arrange(category, original, time, this::paint);
            current = setLore(meta, current);
            item.updateLore(current);

            List<String> former = formerLores.getStringList(item.getId());
            former.replaceAll(line -> ChatColor.translateAlternateColorCodes('&', line));
            former = setLore(meta, former);
            List<String> formerArranged = setLore(meta, TooltipLayout.arrange(category, former, time, this::paint));
            tooltips.put(
                    item.getId(), new Tooltip(category, time, original, current, former, formerArranged));
        } catch (Exception | LinkageError x) {
            item.error("Failed to update the tooltip of this Item", x);
        }
    }

    /**
     * Updates an outdated tooltip. The item is changed in place and only its lore is touched.
     * Items whose lore was customized are left alone.
     *
     * @param item
     *            The item, can be null
     *
     * @return Whether the item was changed
     */
    public boolean refresh(@Nullable ItemStack item) {
        if (item == null || item instanceof ItemStackWrapper || !item.hasItemMeta()) {
            return false;
        }

        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);
        Tooltip tooltip = id == null ? null : tooltips.get(id);

        if (tooltip == null) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();
        List<String> lore = getLore(meta);

        if (TooltipLayout.isOriginal(tooltip.current, lore)) {
            return false;
        } else if (TooltipLayout.isOriginal(tooltip.original, lore)) {
            lore = TooltipLayout.arrange(tooltip.category, lore, tooltip.time, this::paint);
        } else if (TooltipLayout.hasSameText(tooltip.current, lore)) {
            lore = TooltipLayout.recolor(tooltip.current, lore);
        } else if (TooltipLayout.differsOnlyInTime(tooltip.current, lore)) {
            lore = tooltip.current;
        } else if (tooltip.isFormer(lore)) {
            List<String> addedLines = TooltipLayout.getAddedLines(lore);
            lore = new ArrayList<>(tooltip.current);
            lore.addAll(addedLines);
        } else {
            return false;
        }

        setLore(meta, lore);
        item.setItemMeta(meta);
        return true;
    }

    /**
     * Checks whether the tooltip of this item is managed by this service.
     */
    public boolean hasTooltip(@Nonnull ItemMeta meta) {
        return Slimefun.getItemDataService()
                .getItemData(meta)
                .map(tooltips::containsKey)
                .orElse(false);
    }

    /**
     * Arranges a lore which was just written by an addon, for an item whose text can change.
     *
     * @param id
     *            The id of the {@link SlimefunItem}
     * @param meta
     *            The meta which holds the new lore, it is changed in place
     */
    public void arrange(@Nonnull String id, @Nonnull ItemMeta meta) {
        Tooltip tooltip = tooltips.get(id);

        if (tooltip != null) {
            setLore(meta, TooltipLayout.arrange(tooltip.category, getLore(meta), tooltip.time, this::paint));
        }
    }

    public void refresh(@Nonnull Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            refresh(inventory.getItem(slot));
        }
    }

    private void refresh(@Nonnull ItemStack[] items) {
        for (ItemStack item : items) {
            refresh(item);
        }
    }

    /**
     * The server removes redundant colors once a lore is read. Items only stack if their lore was
     * written the same way, so it is always written without them.
     */
    private static @Nonnull List<String> setLore(@Nonnull ItemMeta meta, @Nonnull List<String> lore) {
        meta.setLore(lore);
        List<String> result = getLore(meta);
        meta.setLore(result);
        return result;
    }

    private static @Nonnull List<String> getLore(@Nonnull ItemMeta meta) {
        List<String> lore = meta.getLore();
        return lore == null ? List.of() : List.copyOf(lore);
    }
}
