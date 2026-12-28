package io.github.thebusybiscuit.slimefun4.implementation.listeners;

import io.github.thebusybiscuit.slimefun4.core.services.TooltipService;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;
import org.bukkit.persistence.PersistentDataType;

/**
 * Gives items their original lore back if an earlier build has written the tooltip into them or removed it.
 * They have to stack with all other items, even if no player ever looks at them. So every chunk is
 * searched once, a bit per tick as there can be thousands of filled shulker boxes in a single one.
 *
 * @see TooltipService
 */
public class TooltipListener implements Listener {

    private static final long MAX_NANOS_PER_TICK = 2_000_000L;

    private final TooltipService service;
    private final NamespacedKey searchedKey;

    // Returns whether the task is done, otherwise it is continued
    private final Queue<BooleanSupplier> tasks = new ArrayDeque<>();

    public TooltipListener(@Nonnull Slimefun plugin, @Nonnull TooltipService service) {
        this.service = service;
        this.searchedKey = new NamespacedKey(plugin, "restored_lores");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        // The tooltips are known after the first tick
        Bukkit.getScheduler().runTaskLater(plugin, this::searchLoadedChunks, 2);
        Bukkit.getScheduler().runTaskTimer(plugin, this::work, 3, 1);
    }

    private void searchLoadedChunks() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                search(chunk);
            }

            world.getEntities().forEach(this::refresh);
        }
    }

    private void work() {
        long start = System.nanoTime();

        while (!tasks.isEmpty() && System.nanoTime() - start < MAX_NANOS_PER_TICK) {
            boolean done = true;

            try {
                done = tasks.element().getAsBoolean();
            } catch (RuntimeException | LinkageError x) {
                Slimefun.logger().log(Level.WARNING, "Could not restore the lore of a stored item", x);
            }

            if (done) {
                tasks.remove();
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        if (!e.isNewChunk() && service.isReady()) {
            search(e.getChunk());
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        e.getEntities().forEach(this::refresh);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        service.refresh(e.getPlayer().getInventory());
        service.refresh(e.getPlayer().getEnderChest());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        service.refresh(e.getInventory());
        service.refresh(e.getPlayer().getInventory());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        refresh(e.getItem());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent e) {
        refresh(e.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemMove(InventoryMoveItemEvent e) {
        ItemStack item = e.getItem();

        if (service.refresh(item)) {
            e.setItem(item);
        }
    }

    private void refresh(@Nonnull Entity entity) {
        if (entity instanceof Item drop) {
            ItemStack item = drop.getItemStack();

            if (service.refresh(item)) {
                drop.setItemStack(item);
            }
        } else if (entity instanceof InventoryHolder holder && !(entity instanceof Player) && !isUnopenedLoot(entity)) {
            service.refresh(holder.getInventory());
        }
    }

    private void search(@Nonnull Chunk chunk) {
        if (chunk.getPersistentDataContainer().has(searchedKey, PersistentDataType.BYTE)) {
            return;
        }

        World world = chunk.getWorld();
        int x = chunk.getX();
        int z = chunk.getZ();
        Queue<Location> containers = new ArrayDeque<>();
        boolean[] started = {false};
        int[] slot = {0};

        tasks.add(() -> {
            if (!world.isChunkLoaded(x, z)) {
                // It is searched again once it is loaded the next time
                return true;
            }

            if (!started[0]) {
                started[0] = true;

                for (BlockState state : world.getChunkAt(x, z).getTileEntities(false)) {
                    if (state instanceof InventoryHolder) {
                        containers.add(state.getLocation());
                    }
                }
            } else if (!containers.isEmpty()) {
                // Containers can be broken in the meantime, so they are looked up for every slot
                Inventory inventory = getInventory(containers.element().getBlock().getState(false));

                if (inventory == null || slot[0] >= inventory.getSize()) {
                    containers.remove();
                    slot[0] = 0;
                } else {
                    refresh(inventory, slot[0]++);
                }
            } else {
                world.getChunkAt(x, z).getPersistentDataContainer().set(searchedKey, PersistentDataType.BYTE, (byte) 1);
                return true;
            }

            return false;
        });
    }

    private void refresh(@Nonnull Inventory inventory, int slot) {
        ItemStack item = inventory.getItem(slot);

        if (service.refresh(item)) {
            // The item was changed in place already, but this makes sure that the chunk is saved
            inventory.setItem(slot, item);
        }
    }

    private static @Nullable Inventory getInventory(@Nonnull BlockState state) {
        if (!(state instanceof InventoryHolder holder) || isUnopenedLoot(state)) {
            return null;
        }

        // The other half of a double chest can be in another chunk
        return state instanceof Chest chest ? chest.getBlockInventory() : holder.getInventory();
    }

    /**
     * Reading the content of an unopened loot chest would already generate its loot.
     */
    private static boolean isUnopenedLoot(@Nonnull Object holder) {
        return holder instanceof Lootable lootable && lootable.getLootTable() != null;
    }
}
