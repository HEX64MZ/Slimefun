package io.github.thebusybiscuit.slimefun4.core.services.localization;

import com.google.common.cache.CacheBuilder;
import io.github.thebusybiscuit.slimefun4.api.events.PlayerLanguageChangeEvent;
import io.github.thebusybiscuit.slimefun4.core.services.TooltipService;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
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
import org.bukkit.persistence.PersistentDataType;

/**
 * Shows the tooltips of Slimefun items, in the {@link Language} of whoever looks at them.
 * <p>
 * Items are passed around between players and have to stack, so the items on the server always keep
 * their original lore. Only the copy which is sent to a player is arranged and translated.
 * Bukkit has no API for this, so the packets are accessed via reflection. Players simply see the
 * original lore if that is not possible.
 */
public class TooltipPackets implements Listener {

    private static final String HANDLER = "slimefun_tooltips";
    private static final String PACKET_PACKAGE = "net.minecraft.network.protocol.game.";
    private static final List<String> PACKETS = List.of(
            "ClientboundContainerSetSlotPacket",
            "ClientboundContainerSetContentPacket",
            "ClientboundSetCursorItemPacket",
            "ClientboundSetPlayerInventoryPacket");
    private static final List<String> CHAT_PACKETS = List.of(
            "ClientboundSystemChatPacket", "ClientboundPlayerChatPacket", "ClientboundDisguisedChatPacket");

    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.legacySection();

    /**
     * The fields of a packet and the constructor which takes all of them in the same order.
     */
    private record PacketType(Field[] fields, Constructor<?> constructor) {}

    private final Slimefun plugin;
    private final TooltipService service;
    private final NamespacedKey originalLore;
    private final AtomicBoolean failed = new AtomicBoolean();
    private final AtomicBoolean failedChat = new AtomicBoolean();

    private final Map<Class<?>, PacketType> packets = new HashMap<>();
    private final Map<List<String>, ItemLore> english = createCache();
    private final Map<List<String>, ItemLore> czech = createCache();
    private TooltipTranslator translator;
    private volatile ChatItems chatItems;
    private Class<?> itemType;
    private Method toBukkit;
    private Method toBukkitView;
    private Method toMinecraft;

    public TooltipPackets(@Nonnull Slimefun plugin, @Nonnull TooltipService service) {
        this.plugin = plugin;
        this.service = service;
        this.originalLore = new NamespacedKey(plugin, "original_lore");
    }

    private static @Nonnull Map<List<String>, ItemLore> createCache() {
        return CacheBuilder.newBuilder().maximumSize(4096).<List<String>, ItemLore>build().asMap();
    }

    public void register() {
        translator = new TooltipTranslator();

        try {
            itemType = Class.forName("net.minecraft.world.item.ItemStack");
            Class<?> craftItem = Class.forName(Bukkit.getServer().getClass().getPackageName() + ".inventory.CraftItemStack");
            toBukkit = craftItem.getMethod("asBukkitCopy", itemType);
            toBukkitView = craftItem.getMethod("asCraftMirror", itemType);
            toMinecraft = craftItem.getMethod("asNMSCopy", ItemStack.class);

            addPackets(PACKETS);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            fail(x);
            return;
        }

        try {
            chatItems = new ChatItems(itemType);
            addPackets(CHAT_PACKETS);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
            failChat(x);
        }

        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        Bukkit.getOnlinePlayers()
                .forEach(p -> update(p, Slimefun.getLocalization().getLanguage(p)));
    }

    private void addPackets(@Nonnull List<String> names) throws ReflectiveOperationException {
        for (String name : names) {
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
        List<String> lore = item.getPersistentDataContainer().get(originalLore, PersistentDataType.LIST.strings());

        if (lore != null) {
            item.editPersistentDataContainer(data -> data.remove(originalLore));
            service.setLore(item, lore);
            e.setCursor(item);
        }
    }

    private void update(@Nonnull Player p, @Nullable Language language) {
        boolean translate = language != null && language.getId().equals(TooltipTranslator.LANGUAGE);

        try {
            ChannelPipeline pipeline = getChannel(p).pipeline();
            Handler handler = (Handler) pipeline.get(HANDLER);

            if (language == null) {
                if (handler == null) {
                    return;
                }

                pipeline.remove(HANDLER);
            } else if (handler == null) {
                pipeline.addBefore("packet_handler", HANDLER, new Handler(translate));
            } else if (handler.translate == translate) {
                return;
            } else {
                handler.translate = translate;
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

    private @Nonnull Object rewritePacket(@Nonnull Object packet, boolean translate) throws ReflectiveOperationException {
        PacketType type = packets.get(packet.getClass());

        if (type == null) {
            return packet;
        }

        Object[] values = new Object[type.fields.length];
        boolean changed = false;

        for (int i = 0; i < values.length; i++) {
            Object value = type.fields[i].get(packet);
            values[i] = rewriteValue(value, translate);
            changed |= values[i] != value;
        }

        return changed ? type.constructor.newInstance(values) : packet;
    }

    private @Nullable Object rewriteValue(@Nullable Object value, boolean translate) throws ReflectiveOperationException {
        ChatItems chat = chatItems;

        if (value instanceof List<?> list) {
            return rewriteItems(list, translate);
        } else if (chat != null && chat.isText(value)) {
            try {
                return chat.rewrite(value, item -> rewriteItem(item, translate));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
                failChat(x);
                return value;
            }
        } else {
            return rewriteItem(value, translate);
        }
    }

    private @Nonnull List<?> rewriteItems(@Nonnull List<?> items, boolean translate) throws ReflectiveOperationException {
        List<Object> result = new ArrayList<>(items.size());
        boolean changed = false;

        for (Object item : items) {
            Object rewritten = rewriteItem(item, translate);
            result.add(rewritten);
            changed |= rewritten != item;
        }

        return changed ? result : items;
    }

    private @Nullable Object rewriteItem(@Nullable Object value, boolean translate) throws ReflectiveOperationException {
        if (!itemType.isInstance(value)) {
            return value;
        }

        // Most items are not from Slimefun, so this only looks at them without a copy
        List<String> tooltip = service.getTooltip((ItemStack) toBukkitView.invoke(null, value));

        if (tooltip == null) {
            return value;
        }

        ItemStack item = (ItemStack) toBukkit.invoke(null, value);
        List<String> original = service.getLines(item);
        item.setData(DataComponentTypes.LORE, (translate ? czech : english).computeIfAbsent(tooltip, lines -> write(lines, translate)));
        item.editPersistentDataContainer(data -> data.set(originalLore, PersistentDataType.LIST.strings(), original));
        return toMinecraft.invoke(null, item);
    }

    private @Nonnull ItemLore write(@Nonnull List<String> tooltip, boolean translate) {
        List<Component> lines = new ArrayList<>();

        for (String line : tooltip) {
            lines.add(SERIALIZER
                    .deserialize(translate ? translator.translate(line) : line)
                    .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }

        return ItemLore.lore(lines);
    }

    private void fail(@Nonnull Throwable x) {
        if (failed.compareAndSet(false, true)) {
            Slimefun.logger().log(Level.WARNING, "Could not change the tooltips of items, their original lore is shown", x);
        }
    }

    private void failChat(@Nonnull Throwable x) {
        if (failedChat.compareAndSet(false, true)) {
            Slimefun.logger().log(Level.WARNING, "Could not change the tooltips of items in the chat, their original lore is shown", x);
        }
    }

    private final class Handler extends ChannelDuplexHandler {

        private volatile boolean translate;

        private Handler(boolean translate) {
            this.translate = translate;
        }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
            Object packet = message;

            try {
                packet = rewritePacket(message, translate);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError x) {
                fail(x);
            }

            super.write(context, packet, promise);
        }
    }
}
