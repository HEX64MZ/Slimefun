package io.github.thebusybiscuit.slimefun4.core.machines;

import java.math.BigDecimal;
import javax.annotation.Nonnull;

/**
 * The time a machine needs for one action, measured in Slimefun ticks.
 *
 * @param minTicks
 *            The ticks of the fastest action
 * @param maxTicks
 *            The ticks of the slowest action
 * @param action
 *            What is done in this time, for example "to craft"
 *
 * @see TimedMachine
 */
public record ActionTime(int minTicks, int maxTicks, @Nonnull String action) {

    public ActionTime {
        // Nothing can be faster than a single tick
        minTicks = Math.max(1, minTicks);
        maxTicks = Math.max(minTicks, maxTicks);
    }

    public static @Nonnull ActionTime ofTicks(int ticks, @Nonnull String action) {
        return new ActionTime(ticks, ticks, action);
    }

    /**
     * Recipes are defined in seconds, with two Slimefun ticks per second.
     */
    public static @Nonnull ActionTime ofRecipeSeconds(int seconds, @Nonnull String action) {
        return ofTicks(seconds * 2, action);
    }

    /**
     * @param tickDelay
     *            The amount of server ticks between two Slimefun ticks
     *
     * @return A text like "2s to craft" or "2-5s to craft"
     */
    public @Nonnull String format(int tickDelay) {
        String min = seconds(minTicks, tickDelay);
        String max = seconds(maxTicks, tickDelay);
        return (min.equals(max) ? min : min + "-" + max) + "s " + action;
    }

    private static @Nonnull String seconds(int ticks, int tickDelay) {
        return BigDecimal.valueOf((long) ticks * tickDelay)
                .divide(BigDecimal.valueOf(20))
                .stripTrailingZeros()
                .toPlainString();
    }
}
