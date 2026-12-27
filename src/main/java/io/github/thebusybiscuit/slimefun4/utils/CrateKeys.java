package io.github.thebusybiscuit.slimefun4.utils;

import javax.annotation.Nullable;

import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;

import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;

/**
 * Recognizes physical CrazyCrates keys, so that machines can refuse them.
 * CrazyCrates identifies its keys by this tag too, so renamed keys are recognized as well.
 */
public final class CrateKeys {

    private static final NamespacedKey TAG = new NamespacedKey("crazycrates", "crazycrates_crate_key");

    private CrateKeys() {}

    /**
     * @return Whether this item is a crate key, or a bundle which contains one
     */
    public static boolean isKey(@Nullable ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }

        if (item.getPersistentDataContainer().has(TAG)) {
            return true;
        }

        return Tag.ITEMS_BUNDLES.isTagged(item.getType())
                && item.getItemMeta() instanceof BundleMeta bundle
                && bundle.getItems().stream().anyMatch(CrateKeys::isKey);
    }

    public static boolean containsKey(Inventory inv) {
        for (ItemStack item : inv.getContents()) {
            if (isKey(item)) {
                return true;
            }
        }

        return false;
    }

    public static void sendWarning(Player p) {
        Slimefun.getLocalization().sendMessage(p, "machines.no-crate-keys", true);
    }
}
