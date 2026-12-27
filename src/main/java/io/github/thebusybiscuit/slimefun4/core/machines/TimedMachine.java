package io.github.thebusybiscuit.slimefun4.core.machines;

import javax.annotation.Nullable;

/**
 * Implemented by machines which show in their tooltip how long one action takes.
 *
 * @see ActionTime
 */
public interface TimedMachine {

    /**
     * @return The time for one action, or null if there is nothing to show
     */
    @Nullable ActionTime getActionTime();
}
