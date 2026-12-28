package io.github.thebusybiscuit.slimefun4.utils;

import io.github.thebusybiscuit.slimefun4.core.attributes.MachineTier;
import io.github.thebusybiscuit.slimefun4.core.attributes.MachineType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Arranges the lore of Slimefun items: the category first, then every paragraph behind a green bar.
 * This class only works on already colored text ({@literal §}) and never changes the wording.
 */
public final class TooltipLayout {

    private static final String BAR_START = "§a§l| ";
    private static final String BAR = BAR_START + "§f";

    // The bold bar and the bold space are 3 + 5 pixels wide, exactly as wide as two regular spaces
    private static final String INDENT_START = "  ";
    private static final String INDENT = INDENT_START + "§f";

    private static final String TIME_PREFIX = "§8⇨ §7Takes §b";
    private static final String MODE_PREFIX = "⇨ Mode:";
    private static final String SOULBOUND = "Soulbound";

    // Black text is a hidden value, see the Tome of Knowledge Sharing
    private static final String HIDDEN = "§0";

    private static final Pattern NUMBER = Pattern.compile("[\\d.,]+");
    private static final Pattern COLORS = Pattern.compile("§.");

    /**
     * Stats and values which are read or rewritten by other code have to keep their exact line.
     */
    private static final Pattern VALUE = Pattern.compile("(⇨|Size:|ID:|Owner:|[Tt]ype:|Uses left:|Usage:|Multiplier:|Auto-sell:).*");

    private static final Set<String> MACHINE_TYPES = new HashSet<>();

    static {
        for (MachineTier tier : MachineTier.values()) {
            for (MachineType type : MachineType.values()) {
                MACHINE_TYPES.add(strip(LoreBuilder.machine(tier, type).replace('&', '§')));
            }
        }
    }

    private TooltipLayout() {}

    /**
     * Builds the new lore.
     *
     * @param category
     *            The name of the category, without colors
     * @param lore
     *            The original lore
     * @param time
     *            The text to show after "Takes", or null if this item has no timed action
     * @param painter
     *            Sets the colors of a line of text, values keep their own colors
     *
     * @return The arranged lore
     */
    public static @Nonnull List<String> arrange(
            @Nonnull String category,
            @Nonnull List<String> lore,
            @Nullable String time,
            @Nonnull UnaryOperator<String> painter) {
        List<String> body = new ArrayList<>();
        boolean insideParagraph = false;
        boolean timeAdded = time == null;

        for (String line : lore) {
            String text = strip(line).trim();

            if (text.isEmpty()) {
                if (!body.isEmpty() && !body.get(body.size() - 1).isEmpty()) {
                    body.add("");
                }

                insideParagraph = false;
            } else if (MACHINE_TYPES.contains(text)) {
                body.add(BAR + text);
                insideParagraph = false;

                if (!timeAdded) {
                    body.add(timeLine(time));
                    timeAdded = true;
                }
            } else if (isValue(line)) {
                body.add(line);
                insideParagraph = false;
            } else {
                body.add((insideParagraph ? INDENT : BAR) + painter.apply(line));
                insideParagraph = true;
            }
        }

        if (!body.isEmpty() && body.get(body.size() - 1).isEmpty()) {
            body.remove(body.size() - 1);
        }

        if (!timeAdded) {
            if (!body.isEmpty() && !isValue(body.get(body.size() - 1))) {
                body.add("");
            }

            body.add(timeLine(time));
        }

        List<String> result = new ArrayList<>(body.size() + 2);
        result.add("§7(" + strip(category).trim() + ")");

        if (!body.isEmpty()) {
            result.add("");
            result.addAll(body);
        }

        return result;
    }

    /**
     * Returns the bar or the indentation in front of an arranged line, or an empty text.
     * The white color behind it is not included, the server removes it if another color follows.
     */
    public static @Nonnull String getLineStart(@Nonnull String line) {
        if (line.startsWith(BAR_START)) {
            return BAR_START;
        } else {
            return line.startsWith(INDENT_START) ? INDENT_START : "";
        }
    }

    private static @Nonnull String timeLine(@Nonnull String time) {
        // "2s to craft" -> only the time itself is highlighted
        int end = time.indexOf("s ") + 1;
        return TIME_PREFIX + time.substring(0, end) + "§7" + time.substring(end);
    }

    /**
     * Checks whether this line was added by {@link #arrange}, so it is not part of the original lore.
     */
    public static boolean isTimeLine(@Nonnull String line) {
        return strip(line).startsWith(strip(TIME_PREFIX));
    }

    /**
     * Checks whether this line was added to an item later on, for example by a Soulbound Rune.
     */
    public static boolean isAddedLine(@Nonnull String line) {
        String text = strip(line);
        return text.startsWith(MODE_PREFIX) || text.equals(SOULBOUND);
    }

    /**
     * Returns the wording of a lore: no colors, no bars, no empty lines and no stored values.
     */
    public static @Nonnull List<String> getText(@Nonnull List<String> lore) {
        List<String> result = new ArrayList<>();

        for (String line : lore) {
            String text = strip(line.substring(getLineStart(line).length())).trim();

            if (!text.isEmpty() && !isValue(line)) {
                result.add(text);
            }
        }

        return result;
    }

    /**
     * Replaces the default value in a lore, such as {@literal <Type>} or an empty charge, with a stored one.
     * Values which this lore does not have are left out.
     */
    public static void putValue(@Nonnull List<String> lore, @Nonnull String value) {
        String label = getLabel(value);

        for (int i = 0; i < lore.size(); i++) {
            String line = lore.get(i);

            if (value.startsWith(HIDDEN)) {
                // The Tome of Knowledge Sharing hides the id of its owner below their name
                if (strip(line).startsWith("Owner:") && i + 1 < lore.size()) {
                    lore.set(i + 1, value);
                    return;
                }
            } else if (isValue(line) && getLabel(line).equals(label)) {
                if (!strip(line).equals(strip(value))) {
                    lore.set(i, value);
                }

                return;
            }
        }
    }

    /**
     * "⇨ ⚡ 5 / 50 J" and "⇨ ⚡ 0 / 50 J" are the same value, "⇨ ⚡ 16 J/s" is another one.
     */
    private static @Nonnull String getLabel(@Nonnull String line) {
        String text = strip(line).trim();
        int colon = text.indexOf(':');
        return colon > 0 && !text.startsWith("⇨") ? text.substring(0, colon) : NUMBER.matcher(text).replaceAll("#");
    }

    /**
     * Checks whether this line holds a value, so it can be different for every item.
     */
    public static boolean isValue(@Nonnull String line) {
        String text = strip(line);
        return line.startsWith(HIDDEN) || text.equals(SOULBOUND) || VALUE.matcher(text).matches();
    }

    public static @Nonnull String strip(@Nonnull String text) {
        return COLORS.matcher(text).replaceAll("");
    }
}
