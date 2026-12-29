package io.github.thebusybiscuit.slimefun4.integrations;

import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.tasks.armor.RadiationTask;
import io.github.thebusybiscuit.slimefun4.utils.RadiationUtils;
import javax.annotation.Nonnull;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;
import org.bukkit.potion.PotionEffectType;

/**
 * This handles all integrations with Essentials.
 * Its /heal command should also clear the effects Slimefun put on a {@link Player}.
 * <p>
 * Essentials has no event of its own for /heal, it only calls an {@link EntityRegainHealthEvent}
 * with {@link RegainReason#CUSTOM}, for every healed {@link Player} and after all of its permission
 * and cooldown checks. Other plugins use that reason too, so we look at who called the event.
 */
class EssentialsIntegration implements Listener {

    private static final String HEAL_COMMAND = "com.earth2me.essentials.commands.Commandheal";

    private final Slimefun plugin;

    EssentialsIntegration(@Nonnull Slimefun plugin) {
        this.plugin = plugin;
    }

    public void register() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeal(EntityRegainHealthEvent e) {
        if (e.getRegainReason() == RegainReason.CUSTOM && e.getEntity() instanceof Player p && isHealCommand()) {
            clearEffects(p);
        }
    }

    private boolean isHealCommand() {
        return StackWalker.getInstance()
                .walk(frames -> frames.anyMatch(frame -> frame.getClassName().equals(HEAL_COMMAND)));
    }

    /**
     * Essentials removes potion effects itself (unless "remove-effects-on-heal" is turned off),
     * so this only covers what it does not know about.
     */
    private void clearEffects(@Nonnull Player p) {
        if (RadiationUtils.getExposure(p) > 0) {
            RadiationUtils.clearExposure(p);
            p.removePotionEffect(PotionEffectType.POISON);
        }

        // Radioactive items would bring the radiation back within a second otherwise
        RadiationTask.addGracePeriod(p);

        // Icy Bow
        p.setFreezeTicks(0);
    }
}
