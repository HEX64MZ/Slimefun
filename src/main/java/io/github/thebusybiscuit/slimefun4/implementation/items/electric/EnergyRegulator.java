package io.github.thebusybiscuit.slimefun4.implementation.items.electric;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.protection.Interaction;
import io.github.thebusybiscuit.slimefun4.api.events.PlayerRightClickEvent;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.EnergyNetComponent;
import io.github.thebusybiscuit.slimefun4.core.attributes.HologramOwner;
import io.github.thebusybiscuit.slimefun4.core.attributes.rotations.NotRotatable;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockPlaceHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockUseHandler;
import io.github.thebusybiscuit.slimefun4.core.networks.energy.EnergyNet;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.handlers.SimpleBlockBreakHandler;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import me.mrCookieSlime.Slimefun.Objects.handlers.BlockTicker;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The {@link EnergyRegulator} is a special type of {@link SlimefunItem} which serves as the heart of every
 * {@link EnergyNet}.
 *
 * @author TheBusyBiscuit
 *
 * @see EnergyNet
 * @see EnergyNetComponent
 *
 */
public class EnergyRegulator extends SlimefunItem implements HologramOwner, NotRotatable {

    @ParametersAreNonnullByDefault
    public EnergyRegulator(ItemGroup itemGroup, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(itemGroup, item, recipeType, recipe);

        addItemHandler(onBreak());
    }

    @Nonnull
    private BlockBreakHandler onBreak() {
        return new SimpleBlockBreakHandler() {

            @Override
            public void onBlockBreak(@Nonnull Block b) {
                removeHologram(b);
            }
        };
    }

    @Nonnull
    private BlockPlaceHandler onPlace() {
        return new BlockPlaceHandler(false) {

            @Override
            public void onPlayerPlace(BlockPlaceEvent e) {
                updateHologram(e.getBlock(), "&7Connecting...");
            }
        };
    }

    @Override
    public void preRegister() {
        addItemHandler(onPlace(), (BlockUseHandler) this::toggleVisualizer);

        addItemHandler(new BlockTicker() {

            @Override
            public boolean isSynchronized() {
                return true;    // hologram updates must be on main thread
            }

            @Override
            public void tick(Block b, SlimefunItem item, SlimefunBlockData data) {
                EnergyRegulator.this.tick(b, data);
            }
        });
    }

    private void toggleVisualizer(PlayerRightClickEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        var block = event.getClickedBlock().orElse(null);
        if (block == null) {
            return;
        }

        var location = block.getLocation();
        var data = StorageCacheUtils.getBlock(location);
        if (data == null || data.isPendingRemove() || !getId().equals(data.getSfId())) {
            return;
        }

        var player = event.getPlayer();
        if (!Slimefun.getProtectionManager().hasPermission(player, location, Interaction.INTERACT_BLOCK)) {
            Slimefun.getLocalization().sendMessage(player, "inventory.no-access", true);
            return;
        }

        if (!Slimefun.getNetworkManager().isVisualizerEnabled()) {
            player.sendMessage(Component.text("Network visualizers are disabled in the Slimefun config.", NamedTextColor.YELLOW));
            return;
        }

        if (!data.isDataLoaded()) {
            StorageCacheUtils.requestLoad(data);
            player.sendMessage(Component.text("Energy Regulator data is loading. Try again in a moment.", NamedTextColor.YELLOW));
            return;
        }

        boolean enabled = "disabled".equals(data.getData("visualizer"));
        if (enabled) {
            data.removeData("visualizer");
        } else {
            data.setData("visualizer", "disabled");
        }

        player.sendMessage(Component.text("Energy Net Visualizer: ", NamedTextColor.GREEN)
                .append(Component.text(enabled ? "✔" : "✘", enabled ? NamedTextColor.DARK_GREEN : NamedTextColor.DARK_RED)));
    }

    private void tick(@Nonnull Block b, SlimefunBlockData blockData) {
        EnergyNet network = EnergyNet.getNetworkFromLocationOrCreate(b.getLocation());
        network.tick(b, blockData);
    }
}
