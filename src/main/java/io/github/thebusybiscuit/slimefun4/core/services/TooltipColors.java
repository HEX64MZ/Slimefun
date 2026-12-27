package io.github.thebusybiscuit.slimefun4.core.services;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Colors the text of tooltips: everything is white, except for the names of items.
 * These look the same as on the item itself.
 */
class TooltipColors {

    private static final String TEXT = "§f";
    private static final Pattern CODES = Pattern.compile("§.");

    /**
     * Stats like "Range: 16 blocks" with a highlighted value and labels like "[Christmas Edition]".
     */
    private static final Pattern COLORED_LINE = Pattern.compile("[^:]+:\\s*§.*|(?:§.)*\\[.*");

    /**
     * "Barrel - Small" and "Cargo Node (Input)" are also just called "Barrel" and "Cargo Node".
     */
    private static final Pattern VARIANT = Pattern.compile(" (?:- |\\(|\\[).*");

    // The plain name and how it is written
    private final Map<String, String> names = new ConcurrentHashMap<>();
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private volatile Pattern pattern;

    TooltipColors() {
        YamlConfiguration config = new YamlConfiguration();
        config.options().pathSeparator('\0');

        try (InputStreamReader reader = new InputStreamReader(
                TooltipColors.class.getResourceAsStream("/tooltip-colors.yml"), StandardCharsets.UTF_8)) {
            config.load(reader);
        } catch (Exception x) {
            throw new IllegalStateException("Could not read tooltip-colors.yml", x);
        }

        for (String name : config.getKeys(false)) {
            names.put(name, ChatColor.translateAlternateColorCodes('&', config.getString(name)));
        }
    }

    void add(@Nonnull SlimefunItem item) {
        String colored = item.getItemName();
        String name = strip(colored);

        if (name.isBlank()) {
            return;
        }

        names.putIfAbsent(name, colored);
        String shortName = VARIANT.matcher(name).replaceFirst("");

        if (!shortName.equals(name) && !shortName.isBlank()) {
            Matcher color = Pattern.compile("^(?:§.)*").matcher(colored);
            names.putIfAbsent(shortName, (color.find() ? color.group() : "") + shortName);
        }

        pattern = null;
        cache.clear();
    }

    /**
     * Colors a single line of text.
     */
    @Nonnull
    String paint(@Nonnull String line) {
        if (COLORED_LINE.matcher(line).matches()) {
            return line;
        }

        return cache.computeIfAbsent(strip(line), this::paintText);
    }

    private @Nonnull String paintText(@Nonnull String text) {
        Matcher matcher = getPattern().matcher(text);
        StringBuilder builder = new StringBuilder(TEXT);
        int end = 0;

        while (matcher.find()) {
            builder.append(text, end, matcher.start())
                    .append(names.get(matcher.group(1)))
                    .append(matcher.group(2))
                    .append(TEXT);
            end = matcher.end();
        }

        return builder.append(text.substring(end)).toString();
    }

    private @Nonnull Pattern getPattern() {
        Pattern current = pattern;

        if (current == null) {
            // The longest name wins, a few letters can follow: "Stone Chunks", "v Ancient Altaru"
            String alternatives = names.keySet().stream()
                    .sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()))
                    .map(Pattern::quote)
                    .collect(Collectors.joining("|"));
            current = Pattern.compile("(?<![\\p{L}\\d])(" + alternatives + ")(\\p{L}{0,3})(?![\\p{L}\\d])");
            pattern = current;
        }

        return current;
    }

    private static @Nonnull String strip(@Nonnull String text) {
        return CODES.matcher(text).replaceAll("");
    }
}
