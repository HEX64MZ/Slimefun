package io.github.thebusybiscuit.slimefun4.core.services.localization;

import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.utils.TooltipLayout;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import org.bukkit.ChatColor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Translates the tooltips of Slimefun items, line by line.
 */
public class TooltipTranslator {

    /**
     * The only language with translated tooltips.
     */
    public static final String LANGUAGE = "cs";

    // Digits which belong to a color code are not part of a number
    private static final Pattern NUMBER = Pattern.compile("(?<![&§])\\d+(?:\\.\\d+)?");

    private final Map<String, String> lines = new HashMap<>();
    // Text behind the bar is colored by the TooltipService, so only its wording matters
    private final Map<String, String> texts = new HashMap<>();
    private final Map<String, String> prefixes = new LinkedHashMap<>();

    public TooltipTranslator() {
        String path = "/languages/" + LANGUAGE + "/tooltips.yml";

        try (InputStream stream = TooltipTranslator.class.getResourceAsStream(path)) {
            YamlConfiguration config = new YamlConfiguration();
            // The keys are sentences, they must not be split at a dot
            config.options().pathSeparator('\0');
            config.load(new InputStreamReader(stream, StandardCharsets.UTF_8));

            for (String key : config.getKeys(false)) {
                add(key, config.getString(key));
            }
        } catch (IOException | InvalidConfigurationException x) {
            Slimefun.logger().log(Level.SEVERE, x, () -> "Failed to load tooltip translations: \"" + path + "\"");
        }
    }

    private void add(@Nonnull String english, @Nonnull String translation) {
        String value = color(translation);

        if (english.endsWith("*")) {
            String prefix = color(english.substring(0, english.length() - 1));
            prefixes.put(prefix, value.substring(0, value.length() - 1));
        } else {
            lines.put(simplify(color(english)), value);
            texts.put(withoutColors(color(english)), value);
        }
    }

    private static @Nonnull String color(@Nonnull String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    /**
     * Translates a single line. Lines without a translation stay the way they are.
     */
    public @Nonnull String translate(@Nonnull String line) {
        String start = TooltipLayout.getLineStart(line);
        String text = line.substring(start.length());

        boolean isText = !start.isEmpty();

        String translation = lines.get(simplify(text));

        if (translation == null && isText) {
            translation = texts.get(withoutColors(text));
        }

        if (translation != null) {
            Matcher numbers = NUMBER.matcher(text);
            StringBuilder builder = new StringBuilder();

            for (char c : translation.toCharArray()) {
                if (c == '#' && numbers.find()) {
                    builder.append(numbers.group());
                } else {
                    builder.append(c);
                }
            }

            return isText ? paint(start, builder.toString()) : builder.toString();
        }

        for (Map.Entry<String, String> entry : prefixes.entrySet()) {
            if (text.startsWith(entry.getKey())) {
                return entry.getValue() + text.substring(entry.getKey().length());
            }

            String plain = ChatColor.stripColor(text);
            String prefix = ChatColor.stripColor(entry.getKey());

            if (isText && plain.startsWith(prefix)) {
                return paint(start, entry.getValue() + plain.substring(prefix.length()));
            }
        }

        return line;
    }

    private static @Nonnull String paint(@Nonnull String start, @Nonnull String text) {
        // Text behind the bar is white by default
        return start + "§f" + Slimefun.getTooltipService().paint(text);
    }

    private static @Nonnull String withoutColors(@Nonnull String text) {
        return NUMBER.matcher(ChatColor.stripColor(text)).replaceAll("#");
    }

    /**
     * The same colors can be written in different ways, for example {@literal §7§e} and {@literal §e}.
     * Text without a color is white.
     * This also replaces all numbers with a placeholder.
     */
    private static @Nonnull String simplify(@Nonnull String line) {
        String text = NUMBER.matcher(line).replaceAll("#");
        StringBuilder builder = new StringBuilder();
        String current = "§f";
        String written = "";

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            if (c == '§' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(++i));
                boolean isFormat = code >= 'k' && code <= 'o';

                if (!isFormat) {
                    current = "§" + code;
                } else if (current.indexOf(code) < 0) {
                    current += "§" + code;
                }
            } else {
                if (!current.equals(written)) {
                    builder.append(current);
                    written = current;
                }

                builder.append(c);
            }
        }

        return builder.toString();
    }
}
