package com.xzavier0722.mc.plugin.slimefun4.storage.controller;

import io.github.bakedlibs.dough.blocks.BlockPosition;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Finds the cached {@link SlimefunUniversalBlockData} at a location without going through all of them.
 * Most lookups are for locations which have none, so scanning every entry for each of them was expensive.
 */
final class UniversalBlockIndex {

    private record Key(UUID world, int x, int y, int z) {}

    private final Map<Key, List<SlimefunUniversalBlockData>> byLocation = new ConcurrentHashMap<>();
    /** Entries whose location is not known yet. It may still be read from their stored data. */
    private final Set<SlimefunUniversalBlockData> unlocated = ConcurrentHashMap.newKeySet();
    /** The current key of every indexed entry, null if it has no usable location. Guarded by this. */
    private final Map<SlimefunUniversalBlockData, Key> keys = new IdentityHashMap<>();

    synchronized void add(@Nonnull SlimefunUniversalBlockData data) {
        if (!keys.containsKey(data)) {
            keys.put(data, null);
            unlocated.add(data);
        }

        update(data);
    }

    /** Must be called whenever the location of an entry changes. Ignores entries which are not indexed. */
    synchronized void update(@Nonnull SlimefunUniversalBlockData data) {
        BlockPosition position = data.peekLastPresent();

        if (position == null || !keys.containsKey(data)) {
            return;
        }

        Key newKey = toKey(position);
        Key oldKey = keys.put(data, newKey);

        if (newKey == null || !newKey.equals(oldKey)) {
            // Add it to the new location first, so that it can be found at any time
            if (newKey != null) {
                byLocation.merge(newKey, List.of(data), UniversalBlockIndex::concat);
            }

            removeFrom(oldKey, data);
        }

        unlocated.remove(data);
    }

    synchronized void remove(@Nonnull SlimefunUniversalBlockData data) {
        removeFrom(keys.remove(data), data);
        unlocated.remove(data);
    }

    /**
     * @return All entries which may be at this location. The caller has to check their current state.
     */
    @Nonnull
    List<SlimefunUniversalBlockData> find(@Nonnull Location l) {
        if (!unlocated.isEmpty()) {
            for (SlimefunUniversalBlockData data : unlocated) {
                // This restores the location from the stored data where possible, and updates this index
                data.getLastPresent();
            }
        }

        World world = l.getWorld();

        if (world == null) {
            return List.of();
        }

        return byLocation.getOrDefault(
                new Key(world.getUID(), l.getBlockX(), l.getBlockY(), l.getBlockZ()), List.of());
    }

    private void removeFrom(@Nullable Key key, @Nonnull SlimefunUniversalBlockData data) {
        if (key != null) {
            byLocation.computeIfPresent(key, (k, list) -> {
                List<SlimefunUniversalBlockData> rest = new ArrayList<>(list);
                rest.remove(data);
                return rest.isEmpty() ? null : List.copyOf(rest);
            });
        }
    }

    @Nonnull
    private static List<SlimefunUniversalBlockData> concat(
            @Nonnull List<SlimefunUniversalBlockData> a, @Nonnull List<SlimefunUniversalBlockData> b) {
        List<SlimefunUniversalBlockData> all = new ArrayList<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }

    @Nullable private static Key toKey(@Nonnull BlockPosition position) {
        try {
            return new Key(position.getWorld().getUID(), position.getX(), position.getY(), position.getZ());
        } catch (IllegalStateException x) {
            // The world is not loaded
            return null;
        }
    }
}
