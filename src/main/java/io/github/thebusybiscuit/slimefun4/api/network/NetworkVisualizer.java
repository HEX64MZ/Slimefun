package io.github.thebusybiscuit.slimefun4.api.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apache.commons.lang.Validate;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle.DustOptions;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import io.github.thebusybiscuit.slimefun4.core.networks.cargo.CargoNet;
import io.github.thebusybiscuit.slimefun4.core.networks.energy.EnergyNet;
import io.github.thebusybiscuit.slimefun4.utils.compatibility.VersionedParticle;

/**
 * This class represents the visualizer task of a given {@link Network}.
 *
 * @author TheBusyBiscuit
 *
 */
class NetworkVisualizer implements Runnable {

    private static final int SIGNAL_LENGTH = 5;
    /** Particles are only sent to players within 32 blocks. This leaves room for the length of a signal. */
    private static final int VIEW_DISTANCE = 48;
    private static final float SIGNAL_SIZE = 0.65F;
    private static final DustOptions CARGO = new DustOptions(Color.RED, SIGNAL_SIZE);
    private static final DustOptions ENERGY = new DustOptions(Color.LIME, SIGNAL_SIZE);
    private static final DustOptions END = new DustOptions(Color.BLACK, SIGNAL_SIZE);
    private static final BlockFace[] DIRECTIONS = {
        BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN, BlockFace.SOUTH, BlockFace.NORTH
    };

    private final DustOptions particleOptions;
    private final boolean showSignals;
    private final int detectionRange;
    private final Set<Location> regulators;
    private final Set<Location> connectors;
    private final Set<Location> terminals;

    /**
     * This creates a new {@link NetworkVisualizer} for the given {@link Network}.
     *
     * @param network
     *            The {@link Network} to visualize
     */
    NetworkVisualizer(@Nonnull Network network, @Nonnull Color color) {
        Validate.notNull(network, "The network should not be null.");
        Validate.notNull(color, "The color cannot be null.");

        if (network instanceof CargoNet) {
            particleOptions = CARGO;
        } else if (network instanceof EnergyNet) {
            particleOptions = ENERGY;
        } else {
            particleOptions = new DustOptions(color, 3F);
        }
        showSignals = particleOptions == CARGO || particleOptions == ENERGY;
        detectionRange = showSignals ? network.getRange() + 1 : 0;
        // Capture the ticker's node sets before the visualizer runs on the server thread.
        regulators = showSignals ? Set.copyOf(network.regulatorNodes) : Set.of();
        connectors = Set.copyOf(network.connectorNodes);
        terminals = Set.copyOf(network.terminusNodes);
    }

    @Override
    public void run() {
        if (!showSignals) {
            connectors.forEach(l -> spawnParticle(l, particleOptions, BlockFace.SELF, null));
            terminals.forEach(l -> spawnParticle(l, particleOptions, BlockFace.SELF, null));
            return;
        }

        // All nodes of a network are in the same world
        Set<Location> sources = regulators.isEmpty() ? connectors : regulators;
        if (sources.isEmpty()) {
            return;
        }

        Map<Player, Location> players = new HashMap<>();
        sources.iterator().next().getWorld().getPlayers().forEach(p -> players.put(p, p.getLocation()));

        Map<Location, BlockFace> particles = new HashMap<>();
        Set<Player> viewers = new HashSet<>();
        for (Location regulator : regulators) {
            if (isVisible(regulator, players, viewers)) {
                collectSignals(regulator, particles);
            }
        }
        for (Location connector : connectors) {
            if (isVisible(connector, players, viewers)) {
                collectSignals(connector, particles);
            }
        }
        if (particles.isEmpty()) {
            return;
        }

        // Otherwise the server compares every particle with every player
        List<Player> receivers = List.copyOf(viewers);
        particles.forEach((location, endFace) -> {
            if (endFace == null) {
                spawnParticle(location, particleOptions, BlockFace.SELF, receivers);
            } else {
                spawnParticle(location, END, endFace, receivers);
            }
        });
    }

    private static boolean isVisible(Location source, Map<Player, Location> players, Set<Player> viewers) {
        boolean visible = false;
        for (Map.Entry<Player, Location> entry : players.entrySet()) {
            Location player = entry.getValue();
            double x = player.getX() - source.getX();
            double y = player.getY() - source.getY();
            double z = player.getZ() - source.getZ();

            if (x * x + y * y + z * z <= VIEW_DISTANCE * VIEW_DISTANCE) {
                viewers.add(entry.getKey());
                visible = true;
            }
        }
        return visible;
    }

    private void collectSignals(Location source, Map<Location, BlockFace> particles) {
        Location target = source.clone();
        boolean fromConnector = connectors.contains(source);
        for (BlockFace direction : DIRECTIONS) {
            target.setX(source.getX());
            target.setY(source.getY());
            target.setZ(source.getZ());
            int x = direction.getModX();
            int y = direction.getModY();
            int z = direction.getModZ();
            for (int distance = 1; distance <= detectionRange; distance++) {
                target.add(x, y, z);
                if (regulators.contains(target)) {
                    break;
                }
                boolean toConnector = connectors.contains(target);
                if (toConnector || terminals.contains(target)) {
                    // Draw a link between two connectors only once.
                    if (!fromConnector || !toConnector || x + y + z > 0) {
                        int length = Math.min(distance, SIGNAL_LENGTH);
                        Location point = source.clone();
                        for (int step = 1; step < length; step++) {
                            particles.putIfAbsent(point.clone().add(x * step, y * step, z * step), null);
                        }
                        point.add(x * length, y * length, z * length);
                        particles.put(point, distance == length ? direction.getOppositeFace() : BlockFace.SELF);
                    }
                    break;
                }
            }
        }
    }

    private void spawnParticle(Location l, DustOptions options, BlockFace face, @Nullable List<Player> receivers) {
        // A detected block can be solid, so place its end marker just outside the facing surface.
        double offset = 0.52;
        l.getWorld()
                .spawnParticle(
                        VersionedParticle.DUST,
                        receivers,
                        null,
                        l.getX() + 0.5 + face.getModX() * offset,
                        l.getY() + 0.5 + face.getModY() * offset,
                        l.getZ() + 0.5 + face.getModZ() * offset,
                        1,
                        0,
                        0,
                        0,
                        1,
                        options,
                        false);
    }
}
