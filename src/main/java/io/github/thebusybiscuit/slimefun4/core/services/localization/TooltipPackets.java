package io.github.thebusybiscuit.slimefun4.core.services.localization;

import io.github.thebusybiscuit.slimefun4.api.events.PlayerLanguageChangeEvent;
import io.github.thebusybiscuit.slimefun4.core.services.TooltipService;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Shows the tooltips of Slimefun items in the {@link Language} of whoever looks at them.
 * <p>
 * Items are passed around between players and have to stack, so the items on the server always keep
 * their english lore. Only the copy which is sent to a player is translated.
 * Bukkit has no API for this, so the packets are accessed via reflection. Players simply see the
 * english lore if that is not possible.
 */
public class TooltipPackets implements Listener {

    private static final String HANDLER = "slimefun_tooltips";
    private static final String PACKET_PACKAGE = "net.minecraft.network.protocol.game.";
    private static final List<String> PACKETS = List.of(
            "ClientboundContainerSetSlotPacket",
            "ClientboundContainerSetContentPacket",
            "ClientboundSetCursorItemPacket",
            "ClientboundSetPlayerInventoryPacket");

    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.legacySection();

    /**
     * The fields of a packet and the constructor which takes all of them in the same order.
     */
    private record PacketType(Field[] fields, Constructor<?> constructor) {}

    private final Slimefun plugin;
    private final TooltipService service;
    private final NamespacedKey originalLore;
    private final AtomicBoolean failed = new AtomicBoolean();

    private final Map<Class<?>, PacketType> packets = new HashMap<>();
    private TooltipTranslator translator;
    private Class<?> itemType;
    private Method toBukkit;
    private Method toMinecraft;

    public TooltipPackets(@Nonnull Slimefun plugin, @Nonnull TooltipService service) {
        this.plugin = plugin;
        this.service = service;
        this.originalLore = new NamespacedKey(plugin, "original_lore");
    }

    public void register() {
        translator = new TooltipTranslator();

        try {
            itemType = Class.forName("net.minecraft.world.item.ItemStack");
            Class<?> craftItem = Class.forName(Bukkit.getServer().getClass().getPackageName() + ".inventory.CraftItemStack");
            toBukkit = craftItem.getMethod("asBukkitCopy", itemType);
            toMinecraft = craftItem.getMethod("asNMSCopy", ItemStack.class);

            for (String name : PACKETS) {
                Class<?> packet = Class.forName(PACKET_PACKAGE + name);
                Field[] fields = Arrays.stream(packet.getDeclaredFields())
                        .filter(field -> !Modifier.isStatic(field.getModifiers()))
                        .toArray(Field[]::new);
                Class<?>[] types = Arrays.stream(fields).map(Field::getType).toArray(Class<?>[]::new);

                for (Field field : fields) {
                    field.setAccessible(true);
                }

                packets.put(packet, new PacketType(fields, packet.getDeclaredConstructor(types)));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            fail(x);
            return;
        }

        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        Bukkit.getOnlinePlayers()
                .forEach(p -> update(p, Slimefun.getLocalization().getLanguage(p)));
    }

    public void unregister() {
        Bukkit.getOnlinePlayers().forEach(p -> update(p, null));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        update(e.getPlayer(), Slimefun.getLocalization().getLanguage(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLanguageChange(PlayerLanguageChangeEvent e) {
        update(e.getPlayer(), e.getNewLanguage());
    }

    /**
     * Players in creative mode send their items back to the server, these need the original lore again.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCreativeClick(InventoryCreativeEvent e) {
        ItemStack item = e.getCursor();
        ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
        List<String> lore = meta == null
                ? null
                : meta.getPersistentDataContainer().get(originalLore, PersistentDataType.LIST.strings());

        if (lore != null) {
            meta.setLore(lore);
            meta.getPersistentDataContainer().remove(originalLore);
            item.setItemMeta(meta);
            e.setCursor(item);
        }
    }

    private void update(@Nonnull Player p, @Nullable Language language) {
        boolean translate = language != null && language.getId().equals(TooltipTranslator.LANGUAGE);

        try {
            ChannelPipeline pipeline = getChannel(p).pipeline();
            boolean isTranslated = pipeline.get(HANDLER) != null;

            if (translate == isTranslated) {
                return;
            }

            if (translate) {
                pipeline.addBefore("packet_handler", HANDLER, new Handler());
            } else {
                pipeline.remove(HANDLER);
            }

            resendItems(p);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            fail(x);
        }
    }

    /**
     * {@link Player#updateInventory()} only covers the open menu, which does not include worn armor.
     */
    private static void resendItems(@Nonnull Player p) throws ReflectiveOperationException {
        Object handle = p.getClass().getMethod("getHandle").invoke(p);
        Object inventory = handle.getClass().getField("inventoryMenu").get(handle);
        inventory.getClass().getMethod("sendAllDataToRemote").invoke(inventory);
        p.updateInventory();
    }

    private static @Nonnull Channel getChannel(@Nonnull Player p) throws ReflectiveOperationException {
        Object handle = p.getClass().getMethod("getHandle").invoke(p);
        Object listener = handle.getClass().getField("connection").get(handle);
        Object connection = listener.getClass().getField("connection").get(listener);
        return (Channel) connection.getClass().getField("channel").get(connection);
    }

    private @Nonnull Object translatePacket(@Nonnull Object packet) throws ReflectiveOperationException {
        PacketType type = packets.get(packet.getClass());

        if (type == null) {
            return packet;
        }

        Object[] values = new Object[type.fields.length];
        boolean changed = false;

        for (int i = 0; i < values.length; i++) {
            Object value = type.fields[i].get(packet);
            values[i] = value instanceof List<?> list ? translateItems(list) : translateItem(value);
            changed |= values[i] != value;
        }

        return changed ? type.constructor.newInstance(values) : packet;
    }

    private @Nonnull List<?> translateItems(@Nonnull List<?> items) throws ReflectiveOperationException {
        List<Object> result = new ArrayList<>(items.size());
        boolean changed = false;

        for (Object item : items) {
            Object translated = translateItem(item);
            result.add(translated);
            changed |= translated != item;
        }

        return changed ? result : items;
    }

    private @Nullable Object translateItem(@Nullable Object value) throws ReflectiveOperationException {
        if (!itemType.isInstance(value)) {
            return value;
        }

        ItemStack item = (ItemStack) toBukkit.invoke(null, value);
        ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;

        if (meta == null || !meta.hasLore() || !service.hasTooltip(meta)) {
            return value;
        }

        List<String> original = meta.getLore();
        List<Component> lore = new ArrayList<>(meta.lore());
        boolean changed = false;

        for (int i = 0; i < original.size(); i++) {
            String line = original.get(i);
            String translated = translator.translate(line);

            if (!translated.equals(line)) {
                lore.set(
                        i,
                        SERIALIZER
                                .deserialize(translated)
                                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
                changed = true;
            }
        }

        if (!changed) {
            return value;
        }

        meta.lore(lore);
        meta.getPersistentDataContainer().set(originalLore, PersistentDataType.LIST.strings(), original);
        item.setItemMeta(meta);
        return toMinecraft.invoke(null, item);
    }

    private void fail(@Nonnull Throwable x) {
        if (failed.compareAndSet(false, true)) {
            Slimefun.logger().log(Level.WARNING, "Could not translate item tooltips, they are shown in english", x);
        }
    }

    private final class Handler extends ChannelDuplexHandler {

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
            Object packet = message;

            try {
                packet = translatePacket(message);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
                fail(x);
            }

            super.write(context, packet, promise);
        }
    }
}
