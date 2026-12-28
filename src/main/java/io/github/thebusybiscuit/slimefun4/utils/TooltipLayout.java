package io.github.thebusybiscuit.slimefun4.utils;

import io.github.thebusybiscuit.slimefun4.core.attributes.MachineTier;
import io.github.thebusybiscuit.slimefun4.core.attributes.MachineType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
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

    /**
     * Checks whether a lore is the given original lore, ignoring stored values such as the charge.
     */
    public static boolean isOriginal(@Nonnull List<String> original, @Nonnull List<String> lore) {
        return matches(original, lore, false);
    }

    /**
     * The same as {@link #isOriginal(List, List)}, but the colors can be different too.
     */
    public static boolean hasSameText(@Nonnull List<String> original, @Nonnull List<String> lore) {
        return matches(original, lore, true);
    }

    /**
     * Gives a lore with the same text the colors of the current one. Stored values and added lines are kept.
     */
    public static @Nonnull List<String> recolor(@Nonnull List<String> current, @Nonnull List<String> lore) {
        Iterator<String> lines = withoutAddedLines(current).iterator();
        List<String> result = new ArrayList<>(lore.size());

        for (String line : lore) {
            if (isAddedLine(line)) {
                result.add(line);
            } else {
                String currentLine = lines.next();
                result.add(isValue(line) ? line : currentLine);
            }
        }

        return result;
    }

    /**
     * Copies a lore and fills in its placeholders, such as {@literal <Type>}, with the values of an older lore.
     */
    public static @Nonnull List<String> fillPlaceholders(@Nonnull List<String> current, @Nonnull List<String> lore) {
        List<String> result = new ArrayList<>(current);

        result.replaceAll(line -> {
            int placeholder = line.indexOf('<');

            if (placeholder < 0 || !isValue(line)) {
                return line;
            }

            String label = line.substring(0, placeholder);
            return lore.stream().filter(value -> value.startsWith(label)).findFirst().orElse(line);
        });

        return result;
    }

    private static boolean matches(
            @Nonnull List<String> original, @Nonnull List<String> lore, boolean ignoreColors) {
        List<String> expected = withoutAddedLines(original);
        List<String> actual = withoutAddedLines(lore);

        if (expected.size() != actual.size()) {
            return false;
        }

        for (int i = 0; i < expected.size(); i++) {
            String a = expected.get(i);
            String b = actual.get(i);

            // The Tome of Knowledge Sharing stores its owner in an empty line
            boolean isValue = (isValue(a) || a.isEmpty()) && isValue(b);

            boolean isSame = ignoreColors ? strip(a).equals(strip(b)) : a.equals(b);

            if (!isSame && !isValue) {
                return false;
            }
        }

        return true;
    }

    /**
     * Checks whether two arranged lores only differ in the time they show and in their colors.
     */
    public static boolean differsOnlyInTime(@Nonnull List<String> first, @Nonnull List<String> second) {
        return !first.equals(second) && withoutTime(first).equals(withoutTime(second));
    }

    private static @Nonnull String timeLine(@Nonnull String time) {
        // "2s to craft" -> only the time itself is highlighted
        int end = time.indexOf("s ") + 1;
        return TIME_PREFIX + time.substring(0, end) + "§7" + time.substring(end);
    }

    private static @Nonnull List<String> withoutTime(@Nonnull List<String> lore) {
        String prefix = strip(TIME_PREFIX);
        List<String> lines = new ArrayList<>(lore);
        lines.removeIf(line -> strip(line).startsWith(prefix));
        lines.replaceAll(TooltipLayout::strip);
        return lines;
    }

    private static @Nonnull List<String> withoutAddedLines(@Nonnull List<String> lore) {
        List<String> lines = new ArrayList<>(lore);
        lines.removeIf(TooltipLayout::isAddedLine);
        return lines;
    }

    private static boolean isAddedLine(@Nonnull String line) {
        String text = strip(line);
        return text.startsWith(MODE_PREFIX) || text.equals(SOULBOUND);
    }

    /**
     * Returns the lines which were added to an item later on, for example by a Soulbound Rune.
     */
    public static @Nonnull List<String> getAddedLines(@Nonnull List<String> lore) {
        List<String> lines = new ArrayList<>(lore);
        lines.removeAll(withoutAddedLines(lore));
        return lines;
    }

    private static boolean isValue(@Nonnull String line) {
        String text = strip(line);
        // Black text is a hidden value, see the Tome of Knowledge Sharing
        return line.startsWith("§0") || text.equals(SOULBOUND) || VALUE.matcher(text).matches();
    }

    private static @Nonnull String strip(@Nonnull String text) {
        return COLORS.matcher(text).replaceAll("");
    }
}
