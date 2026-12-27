package io.github.thebusybiscuit.slimefun4.implementation.setup;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.StorageType;
import io.github.thebusybiscuit.slimefun4.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;

/**
 * Prints the HxSlime startup summary, in the same style as HxProgression and HXAC.
 * HxSlime is a display name only, the plugin itself is still called Slimefun.
 */
public final class StartupBanner {

    private static final String ACCENT = "<#5fd36a>";
    private static final String LINE = "<#4d7955>";
    private static final String LABEL = "<#b6f08a>";
    private static final String VALUE = "<#e7e5df>";

    private static final String[] LOGO = {
        "<#e4ff98>██╗  ██╗██╗  ██╗███████╗██╗     ██╗███╗   ███╗███████╗",
        "<#bff56a>██║  ██║╚██╗██╔╝██╔════╝██║     ██║████╗ ████║██╔════╝",
        "<#8fe650>███████║ ╚███╔╝ ███████╗██║     ██║██╔████╔██║█████╗",
        "<#5fd36a>██╔══██║ ██╔██╗ ╚════██║██║     ██║██║╚██╔╝██║██╔══╝",
        "<#36b86a>██║  ██║██╔╝ ██╗███████║███████╗██║██║ ╚═╝ ██║███████╗",
        "<#23865a>╚═╝  ╚═╝╚═╝  ╚═╝╚══════╝╚══════╝╚═╝╚═╝     ╚═╝╚══════╝"
    };

    private static long enableMillis;

    private StartupBanner() {}

    /**
     * Remembers how long enabling took. The summary is printed later, once all addons are loaded.
     *
     * @param started
     *            The {@link System#nanoTime()} at which enabling started
     */
    public static void enabled(long started) {
        enableMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    /**
     * Prints the summary to the console.
     *
     * @param loadStarted
     *            The {@link System#nanoTime()} at which loading the items started
     * @param failedItems
     *            The amount of items that threw an error while loading
     */
    static void print(long loadStarted, int failedItems) {
        long elapsed = enableMillis + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loadStarted);
        List<SlimefunItem> items = Slimefun.getRegistry().getEnabledSlimefunItems();
        int total = items.size();
        long core = items.stream().filter(item -> item.getAddon() instanceof Slimefun).count();
        long addons = items.stream()
                .map(SlimefunItem::getAddon)
                .filter(addon -> !(addon instanceof Slimefun))
                .map(SlimefunAddon::getJavaPlugin)
                .distinct()
                .count();
        int researches = Slimefun.getRegistry().getResearches().size();
        int categories = Slimefun.getRegistry().getAllItemGroups().size();
        String status = failedItems == 0 ? "ACTIVE" : "ACTIVE WITH ERRORS";

        if (!isEnabled("console.startup-banner")) {
            Slimefun.logger().info(status + " | " + total + " items, " + researches + " researches, " + addons
                    + " addons | " + elapsed + " ms");
            return;
        }

        List<String> rows = new ArrayList<>();
        if (isEnabled("console.startup-logo")) {
            for (String row : LOGO) {
                rows.add("   " + row);
            }
        }
        rows.add(ACCENT + "╭─ ◆  <bold><gradient:#36b86a:#d8ff7a>HxSlime</gradient></bold>  <gray>"
                + Slimefun.getVersion() + LINE + "  ──  " + LABEL + "SLIMEFUN");
        rows.add(row("Server", Bukkit.getName() + " " + Bukkit.getMinecraftVersion() + "  •  Java "
                + Runtime.version().feature()));
        rows.add(row("Items", total + " loaded  •  " + core + " core  •  " + (total - core) + " from " + addons
                + (addons == 1 ? " addon" : " addons")));
        rows.add(row("Research", researches + " researches  •  " + categories + " categories"));
        rows.add(row("Storage", "Blocks: " + name(Slimefun.getDatabaseManager().getBlockDataStorageType())
                + "  •  Players: " + name(Slimefun.getDatabaseManager().getProfileStorageType())));
        if (failedItems > 0) {
            rows.add(row("Problems", "<yellow>" + failedItems + " items failed to load, see the errors above"));
        }
        rows.add(ACCENT + "╰─ " + (failedItems == 0 ? "<#82e6aa>" : "<yellow>") + "● <bold>" + status
                + "</bold>  <gray>" + elapsed + " ms");

        for (String row : rows) {
            Bukkit.getConsoleSender().sendMessage(MiniMessage.miniMessage().deserialize(row));
        }
    }

    private static String row(String label, String value) {
        return LINE + "│  " + LABEL + String.format("%-12s", label) + VALUE + value;
    }

    /** Existing configs do not have these keys yet, so a missing key counts as enabled. */
    private static boolean isEnabled(String key) {
        var config = Slimefun.getCfg();
        return !config.contains(key) || config.getBoolean(key);
    }

    private static String name(StorageType type) {
        return switch (type) {
            case MYSQL -> "MySQL";
            case SQLITE -> "SQLite";
            case POSTGRESQL -> "PostgreSQL";
        };
    }
}
