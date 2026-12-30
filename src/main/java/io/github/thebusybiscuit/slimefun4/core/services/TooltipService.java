package io.github.thebusybiscuit.slimefun4.core.services;

import io.github.bakedlibs.dough.common.ChatColors;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerBackpack;
import io.github.thebusybiscuit.slimefun4.core.attributes.Rechargeable;
import io.github.thebusybiscuit.slimefun4.core.machines.ActionTime;
import io.github.thebusybiscuit.slimefun4.core.machines.TimedMachine;
import io.github.thebusybiscuit.slimefun4.core.multiblocks.MultiBlockMachine;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.items.LimitedUseItem;
import io.github.thebusybiscuit.slimefun4.implementation.items.VanillaItem;
import io.github.thebusybiscuit.slimefun4.implementation.items.altar.AltarRecipe;
import io.github.thebusybiscuit.slimefun4.implementation.items.altar.AncientAltar;
import io.github.thebusybiscuit.slimefun4.implementation.items.altar.AncientPedestal;
import io.github.thebusybiscuit.slimefun4.implementation.items.blocks.AbstractMonsterSpawner;
import io.github.thebusybiscuit.slimefun4.implementation.items.electric.AbstractEnergyProvider;
import io.github.thebusybiscuit.slimefun4.utils.ChargeUtils;
import io.github.thebusybiscuit.slimefun4.utils.ChatUtils;
import io.github.thebusybiscuit.slimefun4.utils.LoreBuilder;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import io.github.thebusybiscuit.slimefun4.utils.TooltipLayout;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BundleContents;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.MachineFuel;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.MachineRecipe;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Knows how the tooltip of every {@link SlimefunItem} should look like, see {@link TooltipLayout}.
 * <p>
 * New items have this tooltip as their lore. Items with a different lore do not stack, so whenever a
 * tooltip changes, all stored items have to be updated with {@link #refresh(ItemStack)}.
 * Czech is not stored, see {@link io.github.thebusybiscuit.slimefun4.core.services.localization.TooltipPackets}.
 * <p>
 * This knows the original lore of every item and the ones that earlier builds have written.
 */
public class TooltipService {

    private static final int MAX_CACHE_SIZE = 8192;
    // Boxes cannot be put into each other, but bundles can
    private static final int MAX_DEPTH = 4;

    /**
     * @param lore
     *            The lore of a new item
     * @param shown
     *            The lore which is arranged as the tooltip, it can have another wording
     */
    private record Tooltip(String category, String time, ItemLore lore, List<String> lines, List<String> shown) {

        private boolean isArranged(@Nonnull List<String> other) {
            return !other.isEmpty() && TooltipLayout.strip(other.get(0)).equals("(" + category + ")");
        }
    }

    private record CacheKey(String id, ItemLore lore) {}

    private final FileConfiguration texts = YamlConfiguration.loadConfiguration(
            new InputStreamReader(TooltipService.class.getResourceAsStream("/tooltip-texts.yml"), StandardCharsets.UTF_8));
    private final Map<String, Tooltip> layouts = new ConcurrentHashMap<>();
    private final Map<ItemLore, List<String>> lines = new ConcurrentHashMap<>();
    private final Map<CacheKey, Optional<ItemLore>> originals = new ConcurrentHashMap<>();
    private final Map<CacheKey, List<String>> arranged = new ConcurrentHashMap<>();
    private final Map<CacheKey, ItemLore> stored = new ConcurrentHashMap<>();
    private final Set<String> changingItems = ConcurrentHashMap.newKeySet();
    private final TooltipColors colors = new TooltipColors();

    /**
     * Prepares the tooltips of all enabled items. The recipes of all machines must be known by now.
     */
    public void applyAll() {
        // The text can mention any other item, so all names have to be known first
        for (SlimefunItem item : Slimefun.getRegistry().getAllSlimefunItems()) {
            if (!(item instanceof VanillaItem)) {
                colors.add(item);
            }
        }

        List<SlimefunItem> items = List.copyOf(Slimefun.getRegistry().getEnabledSlimefunItems());
        items.forEach(this::apply);

        // New items have the tooltip from the start, the same goes for everything that recipes give out
        items.forEach(this::refreshTemplate);
        items.forEach(this::refreshRecipes);

        refreshDrops(Slimefun.getRegistry().getBarteringDrops());
        Slimefun.getRegistry().getMobDrops().values().forEach(this::refreshDrops);
    }

    /**
     * Prepares the tooltip of an item which is registered while the server is running already, and gives
     * it to the item itself. This has to happen before its recipe is added to any machine.
     */
    public void applyLate(@Nonnull SlimefunItem item) {
        if (!(item instanceof VanillaItem)) {
            colors.add(item);
        }

        apply(item);
        refreshTemplate(item);
    }

    private void refreshTemplate(@Nonnull SlimefunItem item) {
        ItemStack template = item.getItem();

        if (!(item instanceof VanillaItem) && refresh(template)) {
            item.updateLore(getLines(template));
        }

        // This is a separate copy if an item is crafted more than once at a time, Auto Crafters use it
        ItemStack output = item.getRecipeOutput();

        if (refresh(output)) {
            item.setRecipeOutput(output);
        }
    }

    /**
     * Updates everything that this item can give out, if it is a machine.
     */
    public void refreshRecipes(@Nonnull SlimefunItem item) {
        refresh(item.getRecipe());

        if (item instanceof AContainer machine) {
            for (MachineRecipe recipe : machine.getMachineRecipes()) {
                refresh(recipe.getInput());
                refresh(recipe.getOutput());
            }
        } else if (item instanceof MultiBlockMachine machine) {
            machine.getRecipes().forEach(this::refresh);
        } else if (item instanceof AncientAltar altar) {
            for (AltarRecipe recipe : altar.getRecipes()) {
                refresh(recipe.getCatalyst());
                refresh(recipe.getInput(), 0);
                refresh(recipe.getOutput());
            }
        } else if (item instanceof AbstractEnergyProvider generator) {
            for (MachineFuel fuel : generator.getFuelTypes()) {
                refresh(fuel.getOutput());
            }
        }
    }

    private void refreshDrops(@Nonnull Set<ItemStack> drops) {
        // The hash of an item depends on its lore
        List<ItemStack> items = new ArrayList<>(drops);

        if (refresh(items, 0)) {
            drops.clear();
            drops.addAll(items);
        }
    }

    /**
     * Returns a copy of this item with its current lore. This is for items which are given to players
     * but were created before the tooltips were known, or by another plugin.
     */
    public @Nonnull ItemStack copy(@Nonnull ItemStack item) {
        ItemStack copy = item.clone();
        refresh(copy);
        return copy;
    }

    /**
     * Colors a line of text: white, except for the names of items.
     */
    public @Nonnull String paint(@Nonnull String line) {
        return colors.paint(line);
    }

    /**
     * Prepares the tooltip of a single item. Mocks of vanilla items are left alone.
     */
    public void apply(@Nonnull SlimefunItem item) {
        if (item instanceof VanillaItem || layouts.containsKey(item.getId())) {
            return;
        }

        try {
            String category = TooltipLayout.strip(item.getItemGroup().getUnlocalizedName()).trim();
            ActionTime actionTime = item instanceof TimedMachine machine ? machine.getActionTime() : null;
            String time = actionTime == null
                    ? null
                    : actionTime.format(Slimefun.getTickerTask().getTickRate());

            ItemLore lore = getLore(item.getItem());
            List<String> lines = toLines(lore);
            List<String> shown = texts.getStringList(item.getId());
            shown.replaceAll(line -> ChatColor.translateAlternateColorCodes('&', line));

            if (shown.isEmpty()) {
                shown = lines;
            }

            layouts.put(item.getId(), new Tooltip(category, time, lore, lines, shown));
        } catch (Exception | LinkageError x) {
            item.error("Failed to prepare the tooltip of this Item", x);
        }
    }

    /**
     * Checks whether the tooltips are known already.
     */
    public boolean isReady() {
        return !layouts.isEmpty();
    }

    /**
     * Returns the lore a player should see for this item.
     *
     * @param item
     *            The item, it is not changed
     *
     * @return The arranged lore, or null if the lore of this item should be shown the way it is
     */
    public @Nullable List<String> getTooltip(@Nonnull ItemStack item) {
        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);
        Tooltip tooltip = id == null ? null : layouts.get(id);

        if (tooltip == null) {
            return null;
        }

        CacheKey key = new CacheKey(id, getLore(item));
        List<String> result = arranged.get(key);

        if (result == null) {
            List<String> lore = toLines(key.lore);
            result = tooltip.isArranged(lore) ? lore : arrange(id, tooltip, lore);
            put(arranged, key, result);
        }

        return result.isEmpty() ? null : result;
    }

    private @Nonnull List<String> arrange(@Nonnull String id, @Nonnull Tooltip tooltip, @Nonnull List<String> lore) {
        if (changingItems.contains(id)) {
            return arrange(tooltip, lore);
        }

        int size = tooltip.lines.size();

        if (!startsWith(lore, tooltip.lines)) {
            // The lore of this item was customized
            return List.of();
        }

        List<String> result = new ArrayList<>(tooltip.shown);
        lore.subList(0, size).stream().filter(TooltipLayout::isValue).forEach(value -> TooltipLayout.putValue(result, value));
        List<String> extra = lore.subList(size, lore.size());

        if (extra.stream().allMatch(TooltipLayout::isValue)) {
            result.addAll(extra);
            return arrange(tooltip, result);
        }

        // Menus add their own lines, for example how to click
        List<String> withExtra = arrange(tooltip, result);
        withExtra.addAll(extra);
        return withExtra;
    }

    private @Nonnull List<String> arrange(@Nonnull Tooltip tooltip, @Nonnull List<String> lore) {
        return TooltipLayout.arrange(tooltip.category, lore, tooltip.time, this::paint);
    }

    private static boolean startsWith(@Nonnull List<String> lore, @Nonnull List<String> start) {
        if (lore.size() < start.size()) {
            return false;
        }

        for (int i = 0; i < start.size(); i++) {
            String expected = start.get(i);
            String actual = lore.get(i);
            // The Tome of Knowledge Sharing stores its owner in an empty line
            boolean isValue = (expected.isEmpty() || TooltipLayout.isValue(expected)) && TooltipLayout.isValue(actual);

            if (!isValue && !TooltipLayout.strip(expected).equals(TooltipLayout.strip(actual))) {
                return false;
            }
        }

        return true;
    }

    /**
     * Arranges the lore of an item whose text changes, whatever it says.
     *
     * @param id
     *            The id of the {@link SlimefunItem}
     * @param meta
     *            The meta which holds the new lore
     */
    public void arrange(@Nonnull String id, @Nonnull ItemMeta meta) {
        if (changingItems.add(id)) {
            arranged.keySet().removeIf(key -> key.id.equals(id));
            stored.keySet().removeIf(key -> key.id.equals(id));
        }

        Tooltip tooltip = layouts.get(id);

        if (tooltip != null && meta.hasLore()) {
            List<String> lore = toLines(toLore(meta.getLore()));

            if (!tooltip.isArranged(lore)) {
                meta.setLore(toLines(toLore(arrange(tooltip, lore))));
            }
        }
    }

    /**
     * Gives an item its current lore, if it has the original one, the one of an earlier build, or if it
     * was removed.
     * This includes everything that is stored inside of the item. The item is changed in place.
     *
     * @param item
     *            The item, can be null
     *
     * @return Whether the item was changed
     */
    public boolean refresh(@Nullable ItemStack item) {
        return refresh(item, 0);
    }

    private boolean refresh(@Nullable ItemStack item, int depth) {
        if (item == null || item instanceof ItemStackWrapper || item.isEmpty() || !item.hasItemMeta()) {
            return false;
        }

        boolean changed = refreshLore(item);

        if (depth < MAX_DEPTH) {
            ItemContainerContents container = item.getData(DataComponentTypes.CONTAINER);

            if (container != null) {
                List<ItemStack> contents = new ArrayList<>(container.contents());

                if (refresh(contents, depth + 1)) {
                    item.setData(DataComponentTypes.CONTAINER, ItemContainerContents.containerContents(contents));
                    changed = true;
                }
            }

            BundleContents bundle = item.getData(DataComponentTypes.BUNDLE_CONTENTS);

            if (bundle != null) {
                List<ItemStack> contents = new ArrayList<>(bundle.contents());

                if (refresh(contents, depth + 1)) {
                    item.setData(DataComponentTypes.BUNDLE_CONTENTS, BundleContents.bundleContents(contents));
                    changed = true;
                }
            }
        }

        return changed;
    }

    private boolean refresh(@Nonnull List<ItemStack> items, int depth) {
        boolean changed = false;

        for (ItemStack item : items) {
            changed |= refresh(item, depth);
        }

        return changed;
    }

    /**
     * Writes the current tooltip into an item, whichever version of its lore it has.
     */
    private boolean refreshLore(@Nonnull ItemStack item) {
        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);

        if (id == null || !layouts.containsKey(id)) {
            return false;
        }

        ItemLore lore = getLore(item);
        CacheKey key = new CacheKey(id, lore);
        ItemLore target = stored.get(key);

        if (target == null) {
            ItemStack copy = item.asOne();
            revertLore(copy);
            List<String> tooltip = getTooltip(copy);
            target = tooltip == null ? getLore(copy) : toLore(toLines(toLore(tooltip)));

            // Without a lore, the result depends on the other data of the item
            if (!lore.lines().isEmpty()) {
                put(stored, key, target);
            }
        }

        if (target.equals(lore)) {
            return false;
        }

        setLore(item, target);
        return true;
    }

    private boolean revertLore(@Nonnull ItemStack item) {
        ItemLore lore = getLore(item);

        if (lore.lines().isEmpty()) {
            return restoreLore(item);
        }

        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);
        Tooltip tooltip = id == null ? null : layouts.get(id);

        if (tooltip == null || lore.equals(tooltip.lore)) {
            return false;
        }

        CacheKey key = new CacheKey(id, lore);
        Optional<ItemLore> original = originals.get(key);

        if (original == null) {
            original = Optional.ofNullable(getOriginal(tooltip, toLines(lore)));
            put(originals, key, original);
        }

        original.ifPresent(value -> setLore(item, value));
        return original.isPresent();
    }

    /**
     * Gives an item its lore back after it was removed, which the {@link AncientPedestal} has always done.
     * Everything that the lore said about this single item is taken from its other data.
     */
    private boolean restoreLore(@Nonnull ItemStack item) {
        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);
        Tooltip tooltip = id == null ? null : layouts.get(id);

        if (tooltip == null || changingItems.contains(id)) {
            return false;
        }

        boolean soulbound = item.getPersistentDataContainer()
                .has(Slimefun.getRegistry().getSoulboundDataKey(), PersistentDataType.BYTE);

        if (tooltip.lines.isEmpty() && !soulbound) {
            // Most items never had a lore, such as dusts
            return false;
        }

        SlimefunItem slimefunItem = SlimefunItem.getById(id);
        ItemMeta meta = item.getItemMeta();
        List<String> lore = new ArrayList<>(tooltip.lines);

        if (slimefunItem instanceof LimitedUseItem limitedItem) {
            limitedItem.getUsesLeft(meta).ifPresent(uses ->
                    TooltipLayout.putValue(lore, ChatColors.color(LoreBuilder.usesLeft(uses))));
        }

        if (slimefunItem instanceof AbstractMonsterSpawner
                && meta instanceof BlockStateMeta stateMeta
                && stateMeta.hasBlockState()
                && stateMeta.getBlockState() instanceof CreatureSpawner spawner
                && spawner.getSpawnedType() != null) {
            String type = ChatUtils.humanize(spawner.getSpawnedType().name());
            lore.replaceAll(text -> text.replace("<Type>", type));
        }

        if (soulbound) {
            lore.add(SlimefunUtils.SOULBOUND_LORE);
        }

        meta.setLore(lore);

        if (slimefunItem instanceof Rechargeable rechargeable
                && item.getPersistentDataContainer().has(Slimefun.getRegistry().getItemChargeDataKey(), PersistentDataType.FLOAT)) {
            float capacity = rechargeable.getMaxItemCharge(item);
            ChargeUtils.setCharge(meta, Math.min(ChargeUtils.getCharge(meta), capacity), capacity);
        }

        List<String> result = meta.getLore();

        // Icons in menus have another name and no lore on purpose, but none of the data that players' items have
        if (result.equals(tooltip.lines)
                && !hasOriginalName(slimefunItem, meta)
                && PlayerBackpack.getBackpackUUID(meta).isEmpty()) {
            return false;
        }

        setLore(item, result.equals(tooltip.lines) ? tooltip.lore : toLore(result));
        return true;
    }

    private static boolean hasOriginalName(@Nonnull SlimefunItem slimefunItem, @Nonnull ItemMeta meta) {
        return meta.hasDisplayName()
                && TooltipLayout.strip(meta.getDisplayName()).equals(TooltipLayout.strip(slimefunItem.getItemName()));
    }

    /**
     * Returns the lore an item had before its tooltip was written into it, or null if that never happened.
     */
    private @Nullable ItemLore getOriginal(@Nonnull Tooltip tooltip, @Nonnull List<String> lore) {
        boolean isArranged = tooltip.isArranged(lore);
        List<String> values = new ArrayList<>();
        List<String> added = new ArrayList<>();
        List<String> text = new ArrayList<>();

        for (String line : lore.subList(isArranged ? 1 : 0, lore.size())) {
            if (TooltipLayout.isTimeLine(line)) {
                continue;
            } else if (TooltipLayout.isAddedLine(line)) {
                added.add(line);
            } else if (TooltipLayout.isValue(line)) {
                values.add(line);
            } else {
                text.add(line);
            }
        }

        text = TooltipLayout.getText(text);
        List<String> originalText = TooltipLayout.getText(tooltip.lines);

        // Machines could still give out the new wording without the layout
        if (!text.equals(TooltipLayout.getText(tooltip.shown)) && !(isArranged && text.equals(originalText))
                || !isArranged && text.equals(originalText)) {
            return null;
        }

        List<String> result = new ArrayList<>(tooltip.lines);
        values.forEach(value -> TooltipLayout.putValue(result, value));
        result.addAll(added);
        return result.equals(tooltip.lines) ? tooltip.lore : toLore(result);
    }

    /**
     * Updates all items in this inventory.
     *
     * @see #refresh(ItemStack)
     */
    public void refresh(@Nonnull Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            refresh(inventory.getItem(slot));
        }
    }

    /**
     * Updates all items in this array, it can contain null.
     *
     * @see #refresh(ItemStack)
     */
    public void refresh(@Nonnull ItemStack[] items) {
        for (ItemStack item : items) {
            refresh(item);
        }
    }

    /**
     * Writes a lore which was read from an item before. The result stacks with new items if it is the same.
     */
    public void setLore(@Nonnull ItemStack item, @Nonnull List<String> lines) {
        String id = Slimefun.getItemDataService().getItemData(item).orElse(null);
        Tooltip tooltip = id == null ? null : layouts.get(id);
        setLore(item, tooltip != null && tooltip.lines.equals(lines) ? tooltip.lore : toLore(lines));
    }

    private static void setLore(@Nonnull ItemStack item, @Nonnull ItemLore lore) {
        // The other data is not touched, so other threads never see an incomplete item
        if (lore.lines().isEmpty()) {
            item.resetData(DataComponentTypes.LORE);
        } else {
            item.setData(DataComponentTypes.LORE, lore);
        }
    }

    private static @Nonnull ItemLore getLore(@Nonnull ItemStack item) {
        ItemLore lore = item.getData(DataComponentTypes.LORE);
        return lore == null ? ItemLore.lore(List.of()) : lore;
    }

    /**
     * Returns the lore of an item as text.
     */
    public @Nonnull List<String> getLines(@Nonnull ItemStack item) {
        return toLines(getLore(item));
    }

    private @Nonnull List<String> toLines(@Nonnull ItemLore lore) {
        if (lore.lines().isEmpty()) {
            return List.of();
        }

        List<String> result = lines.get(lore);

        if (result == null) {
            ItemStack item = new ItemStack(Material.STONE);
            setLore(item, lore);
            result = List.copyOf(item.getItemMeta().getLore());
            put(lines, lore, result);
        }

        return result;
    }

    /**
     * Uses the server to write the lore, as every other plugin does. The same text could be written in
     * different ways otherwise, which would not stack.
     */
    private static @Nonnull ItemLore toLore(@Nonnull List<String> lines) {
        ItemStack item = new ItemStack(Material.STONE);
        ItemMeta meta = item.getItemMeta();
        meta.setLore(lines);
        item.setItemMeta(meta);
        return getLore(item);
    }

    private static <K, V> void put(@Nonnull Map<K, V> cache, @Nonnull K key, @Nonnull V value) {
        if (cache.size() >= MAX_CACHE_SIZE) {
            cache.clear();
        }

        cache.put(key, value);
    }
}
