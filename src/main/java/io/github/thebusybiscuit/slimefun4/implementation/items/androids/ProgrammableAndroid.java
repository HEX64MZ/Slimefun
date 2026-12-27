package io.github.thebusybiscuit.slimefun4.implementation.items.androids;

import city.norain.slimefun4.api.menu.UniversalMenu;
import city.norain.slimefun4.api.menu.UniversalMenuPreset;
import city.norain.slimefun4.utils.TaskUtil;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunUniversalData;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.attributes.UniversalBlock;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.LocationUtils;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.bakedlibs.dough.chat.ChatInput;
import io.github.bakedlibs.dough.common.ChatColors;
import io.github.bakedlibs.dough.common.CommonPatterns;
import io.github.bakedlibs.dough.items.ItemStackFactory;
import io.github.bakedlibs.dough.items.ItemUtils;
import io.github.bakedlibs.dough.protection.Interaction;
import io.github.bakedlibs.dough.skins.PlayerHead;
import io.github.bakedlibs.dough.skins.PlayerSkin;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.RecipeDisplayItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.rotations.NotDiagonallyRotatable;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockPlaceHandler;
import io.github.thebusybiscuit.slimefun4.core.services.sounds.SoundEffect;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.SlimefunItems;
import io.github.thebusybiscuit.slimefun4.implementation.items.androids.menu.AndroidShareMenu;
import io.github.thebusybiscuit.slimefun4.utils.ChestMenuUtils;
import io.github.thebusybiscuit.slimefun4.utils.HeadTexture;
import io.github.thebusybiscuit.slimefun4.utils.NumberUtils;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import io.papermc.lib.PaperLib;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ChestMenu;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ChestMenu.AdvancedMenuClickHandler;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ClickAction;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.MachineFuel;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.interfaces.InventoryBlock;
import me.mrCookieSlime.Slimefun.Objects.handlers.BlockTicker;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;
import org.apache.commons.lang.Validate;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.Rotatable;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public class ProgrammableAndroid extends SlimefunItem
        implements InventoryBlock, RecipeDisplayItem, NotDiagonallyRotatable, UniversalBlock {

    private static final List<BlockFace> POSSIBLE_ROTATIONS =
            Arrays.asList(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
    private static final int[] BORDER = {
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 18, 24, 26, 27, 33, 35, 36, 42, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53
    };
    private static final int[] OUTPUT_BORDER = {10, 11, 12, 13, 14, 19, 23, 28, 32, 37, 38, 39, 40, 41};
    private final Set<UUID> waitingForSpace = ConcurrentHashMap.newKeySet();

    private static final String DEFAULT_SCRIPT = "START-TURN_LEFT-REPEAT";
    private static final int MAX_SCRIPT_LENGTH = 54;
    private static final int FUEL_INFO_SLOT = 34;
    private static final int FUEL_SLOT = 43;
    // One lava bucket in the fuel slot and up to fifteen more in the reserve.
    private static final int MINER_LAVA_RESERVE_CAPACITY = 15;
    private static final String MINER_LAVA_RESERVE_KEY = "miner-lava-reserve";

    protected final List<MachineFuel> fuelTypes = new ArrayList<>();
    protected final String texture;
    private final int tier;

    @ParametersAreNonnullByDefault
    public ProgrammableAndroid(
            ItemGroup itemGroup, int tier, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(itemGroup, item, recipeType, recipe);

        this.tier = tier;
        texture = item.getSkullTexture().orElse(null);
        registerDefaultFuelTypes();

        new UniversalMenuPreset(getId(), "Programmable Android") {

            @Override
            public void init() {
                constructMenu(this);
            }

            @Override
            public boolean canOpen(Block b, Player p) {
                var uniData = StorageCacheUtils.getUniversalBlock(b);

                Objects.requireNonNull(
                        uniData,
                        "Unable to get android's universal data at " + LocationUtils.locationToString(b.getLocation())
                                + "!");

                UUID owner = UUID.fromString(uniData.getData("owner"));

                boolean isOwner = p.getUniqueId().equals(owner) || p.hasPermission("slimefun.android.bypass");

                if (isOwner || AndroidShareMenu.isTrustedUser(b, p.getUniqueId())) {
                    return true;
                } else {
                    Slimefun.getLocalization().sendMessage(p, "inventory.no-access", true);
                    return false;
                }
            }

            @Override
            public void newInstance(UniversalMenu menu, Block b) {
                var uniData = StorageCacheUtils.getUniversalBlock(menu.getUuid());

                if (usesLavaReserve()) {
                    menu.addMenuClickHandler(FUEL_INFO_SLOT, (p, slot, item, action) -> {
                        withdrawLavaBucket(p, menu.getUuid());
                        return false;
                    });
                }

                menu.replaceExistingItem(
                        15, ItemStackFactory.create(HeadTexture.SCRIPT_START.getAsItemStack(), "&aStart/Continue"));
                menu.addMenuClickHandler(15, (p, slot, item, action) -> {
                    Slimefun.getLocalization().sendMessage(p, "android.started", true);
                    uniData.setData("paused", "false");
                    p.closeInventory();
                    return false;
                });

                menu.replaceExistingItem(17, ItemStackFactory.create(HeadTexture.SCRIPT_PAUSE.getAsItemStack(), "&4Pause"));
                menu.addMenuClickHandler(17, (p, slot, item, action) -> {
                    uniData.setData("paused", "true");
                    Slimefun.getLocalization().sendMessage(p, "android.stopped", true);
                    return false;
                });

                menu.replaceExistingItem(
                        16,
                        ItemStackFactory.create(
                                HeadTexture.ENERGY_REGULATOR.getAsItemStack(), "&bMemory Core", "", "&8\u21E8 &7Click to open the Script Editor"));
                menu.addMenuClickHandler(16, (p, slot, item, action) -> {
                    uniData.setData("paused", "true");
                    Slimefun.getLocalization().sendMessage(p, "android.stopped", true);
                    openScriptEditor(p, uniData);
                    return false;
                });

                menu.replaceExistingItem(
                        25,
                        ItemStackFactory.create(
                                HeadTexture.MOTOR.getAsItemStack(),
                                Slimefun.getLocalization().getMessage("android.access-manager.title"),
                                "",
                                Slimefun.getLocalization().getMessage("android.access-manager.subtitle")));
                menu.addMenuClickHandler(25, (p, slot, item, action) -> {
                    uniData.setData("paused", "true");
                    Slimefun.getLocalization().sendMessage(p, "android.stopped", true);
                    AndroidShareMenu.openShareMenu(p, b);
                    return false;
                });
            }

            @Override
            public int[] getSlotsAccessedByItemTransport(ItemTransportFlow flow) {
                return new int[0];
            }
        };

        addItemHandler(onPlace(), onBreak());
    }

    @Nonnull
    private BlockPlaceHandler onPlace() {
        return new BlockPlaceHandler(false) {

            @Override
            public void onPlayerPlace(BlockPlaceEvent e) {
                Player p = e.getPlayer();
                Block b = e.getBlock();

                var universalData = StorageCacheUtils.getUniversalBlock(b);

                universalData.setData("owner", p.getUniqueId().toString());
                universalData.setData("script", DEFAULT_SCRIPT);
                universalData.setData("index", String.valueOf(0));
                universalData.setData("fuel", String.valueOf(0));
                universalData.setData(
                        "rotation", p.getFacing().getOppositeFace().toString());
                universalData.setData("paused", String.valueOf(true));

                b.setBlockData(Material.PLAYER_HEAD.createBlockData(data -> {
                    if (data instanceof Rotatable rotatable) {
                        rotatable.setRotation(p.getFacing());
                    }
                }));

                PlayerHead.setSkin(b, PlayerSkin.fromBase64(texture), true);
            }
        };
    }

    @Nonnull
    private BlockBreakHandler onBreak() {
        return new BlockBreakHandler(false, false) {

            @Override
            public void onPlayerBreak(BlockBreakEvent e, ItemStack item, List<ItemStack> drops) {
                Block b = e.getBlock();

                var uniData = StorageCacheUtils.getUniversalBlock(b);

                if (!e.getPlayer().hasPermission("slimefun.android.bypass")
                        && !e.getPlayer().getUniqueId().toString().equals(uniData.getData("owner"))) {
                    // The Player is not allowed to break this android
                    e.setCancelled(true);
                    return;
                }

                var menu = uniData.getMenu();
                if (menu != null) {
                    menu.dropItems(b.getLocation(), FUEL_SLOT);
                    menu.dropItems(b.getLocation(), getOutputSlots());
                }

                if (usesLavaReserve()) {
                    int reserve = getLavaReserve(uniData);
                    for (int bucket = 0; bucket < reserve; bucket++) {
                        b.getWorld().dropItemNaturally(b.getLocation(), new ItemStack(Material.LAVA_BUCKET));
                    }
                }
            }
        };
    }

    /**
     * This returns the {@link AndroidType} that is associated with this {@link ProgrammableAndroid}.
     *
     * @return The type of this {@link ProgrammableAndroid}
     */
    public AndroidType getAndroidType() {
        return AndroidType.NONE;
    }

    /**
     * This returns the {@link AndroidFuelSource} for this {@link ProgrammableAndroid}.
     * It determines what kind of fuel is required to run it.
     *
     * @return The required type of fuel
     */
    public AndroidFuelSource getFuelSource() {
        return switch (getTier()) {
            case 1 -> AndroidFuelSource.SOLID;
            case 2 -> AndroidFuelSource.LIQUID;
            case 3 -> AndroidFuelSource.NUCLEAR;
            default -> throw new IllegalStateException(
                    "Cannot convert the following Android tier to a fuel type: " + getTier());
        };
    }

    @Override
    public void preRegister() {
        super.preRegister();

        addItemHandler(new BlockTicker(true) {

            @Override
            public void tick(Block b, SlimefunItem item, SlimefunUniversalData data) {
                if (b != null && data != null) {
                    ProgrammableAndroid.this.tick(b, data);
                }
            }

            @Override
            public boolean isSynchronized() {
                return true;
            }
        });
    }

    @ParametersAreNonnullByDefault
    public void openScript(Player p, SlimefunUniversalBlockData uniData, String sourceCode) {
        ChestMenu menu =
                new ChestMenu(ChatColor.DARK_AQUA + Slimefun.getLocalization().getMessage(p, "android.scripts.editor"));
        menu.setEmptySlotsClickable(false);

        menu.addItem(
                0,
                ItemStackFactory.create(
                        Instruction.START.getItem(),
                        Slimefun.getLocalization().getMessage(p, "android.scripts.instructions.START"),
                        "",
                        "&7\u21E8 &eLeft Click &7to return to the Android's interface"));
        menu.addMenuClickHandler(0, (pl, slot, item, action) -> {
            UniversalMenu inv = uniData.getMenu();
            // Fixes #2937
            if (inv != null) {
                inv.open(pl);
            } else {
                pl.closeInventory();
            }
            return false;
        });

        String[] script = CommonPatterns.DASH.split(sourceCode);

        for (int i = 1; i < script.length; i++) {
            int index = i;

            if (i == script.length - 1) {
                boolean hasFreeSlot = script.length < 54;

                if (hasFreeSlot) {
                    menu.addItem(i, ItemStackFactory.create(HeadTexture.SCRIPT_NEW.getAsItemStack(), "&7> Add new Command"));
                    menu.addMenuClickHandler(i, (pl, slot, item, action) -> {
                        editInstruction(pl, uniData, script, index);
                        return false;
                    });
                }

                int slot = i + (hasFreeSlot ? 1 : 0);
                menu.addItem(
                        slot,
                        ItemStackFactory.create(
                                Instruction.REPEAT.getItem(),
                                Slimefun.getLocalization().getMessage(p, "android.scripts.instructions.REPEAT"),
                                "",
                                "&7\u21E8 &eLeft Click &7to return to the Android's interface"));
                menu.addMenuClickHandler(slot, (pl, s, item, action) -> {
                    UniversalMenu inv = uniData.getMenu();
                    // Fixes #2937
                    if (inv != null) {
                        inv.open(pl);
                    } else {
                        pl.closeInventory();
                    }
                    return false;
                });
            } else {
                Instruction instruction = Instruction.getInstruction(script[i]);

                if (instruction == null) {
                    Slimefun.instance()
                            .getLogger()
                            .log(
                                    Level.WARNING,
                                    "Failed to parse Android instruction: {0}, maybe your server is out of date?",
                                    script[i]);
                    return;
                }

                ItemStack stack = instruction.getItem();
                menu.addItem(
                        i,
                        ItemStackFactory.create(
                                stack,
                                Slimefun.getLocalization()
                                        .getMessage(
                                                p,
                                                "android.scripts.instructions."
                                                        + Instruction.valueOf(script[i])
                                                                .name()),
                                "",
                                "&7\u21E8 &eLeft Click &7to edit", 
                                "&7\u21E8 &eRight Click &7to delete", 
                                "&7\u21E8 &eShift + Right Click &7to duplicate"));
                menu.addMenuClickHandler(i, (pl, slot, item, action) -> {
                    if (action.isRightClicked() && action.isShiftClicked()) {
                        if (script.length == 54) {
                            return false;
                        }

                        String code = duplicateInstruction(script, index);
                        setScript(uniData, code);
                        openScript(pl, uniData, code);
                    } else if (action.isRightClicked()) {
                        String code = deleteInstruction(script, index);
                        setScript(uniData, code);
                        openScript(pl, uniData, code);
                    } else {
                        editInstruction(pl, uniData, script, index);
                    }

                    return false;
                });
            }
        }

        menu.open(p);
    }

    @ParametersAreNonnullByDefault
    private String addInstruction(String[] script, int index, Instruction instruction) {
        int i = 0;
        StringBuilder builder = new StringBuilder(Instruction.START.name() + '-');

        for (String current : script) {
            if (i > 0) {
                if (i == index) {
                    builder.append(instruction).append('-');
                } else if (i < script.length - 1) {
                    builder.append(current).append('-');
                }
            }
            i++;
        }

        builder.append(Instruction.REPEAT.name());
        return builder.toString();
    }

    private String duplicateInstruction(@Nonnull String[] script, int index) {
        int i = 0;
        StringBuilder builder = new StringBuilder(Instruction.START + "-");

        for (String instruction : script) {
            if (i > 0) {
                if (i == index) {
                    builder.append(script[i]).append('-').append(script[i]).append('-');
                } else if (i < script.length - 1) {
                    builder.append(instruction).append('-');
                }
            }
            i++;
        }

        builder.append(Instruction.REPEAT.name());
        return builder.toString();
    }

    private String deleteInstruction(String[] script, int index) {
        int i = 0;
        StringBuilder builder = new StringBuilder(Instruction.START.name() + '-');

        for (String instruction : script) {
            if (i != index && i > 0 && i < script.length - 1) {
                builder.append(instruction).append('-');
            }

            i++;
        }

        builder.append(Instruction.REPEAT.name());
        return builder.toString();
    }

    private static void lockScriptMenu(ChestMenu menu, int size) {
        menu.setEmptySlotsClickable(false);
        menu.setPlayerInventoryClickable(false);
        for (int slot = 0; slot < size; slot++) {
            menu.addMenuClickHandler(slot, (player, clickedSlot, item, action) -> false);
        }
    }

    static String scriptText(Player player, String key) {
        return Slimefun.getLocalization().getMessage(player, "android.scripts.ui." + key);
    }

    protected void openScriptDownloader(Player p, SlimefunUniversalBlockData uniData, int page) {
        openScriptDownloader(p, uniData, page, false);
    }

    private void openScriptDownloader(Player p, SlimefunUniversalBlockData uniData, int requestedPage, boolean ownOnly) {
        ChestMenu menu = new ChestMenu(ownOnly ? scriptText(p, "my-title") : scriptText(p, "all-title"));

        lockScriptMenu(menu, 54);
        menu.addMenuOpeningHandler(SoundEffect.PROGRAMMABLE_ANDROID_SCRIPT_DOWNLOAD_SOUND::playFor);

        List<Script> scripts = Script.getUploadedScripts(getAndroidType());
        if (ownOnly) {
            scripts.removeIf(script -> !script.isAuthor(p));
        }
        int pages = Math.max(1, (scripts.size() + 44) / 45);
        final int page = Math.max(1, Math.min(requestedPage, pages));

        for (int i = 45; i < 54; i++) {
            menu.addItem(i, ChestMenuUtils.getBackground());
            menu.addMenuClickHandler(i, ChestMenuUtils.getEmptyClickHandler());
        }

        menu.addItem(46, ChestMenuUtils.getPreviousButton(p, page, pages));
        menu.addMenuClickHandler(46, (pl, slot, item, action) -> {
            int next = page - 1;
            if (next < 1) {
                next = pages;
            }
            if (next != page) {
                openScriptDownloader(pl, uniData, next, ownOnly);
            }
            return false;
        });

        menu.addItem(
                48,
                ItemStackFactory.create(
                        HeadTexture.SCRIPT_UP.getAsItemStack(), scriptText(p, "upload-button"), "", scriptText(p, "upload-lore"), scriptText(p, "upload-database")));
        menu.addMenuClickHandler(48, (pl, slot, item, action) -> {
            uploadScript(pl, uniData, page);
            return false;
        });

        menu.addItem(49, ItemStackFactory.create(HeadTexture.SCRIPT_NEW.getAsItemStack(),
                scriptText(p, ownOnly ? "all-button" : "my-button"), "", scriptText(p, ownOnly ? "all-lore" : "my-lore")));
        menu.addMenuClickHandler(49, (pl, slot, item, action) -> {
            openScriptDownloader(pl, uniData, 1, !ownOnly);
            return false;
        });

        if (ownOnly && scripts.isEmpty()) {
            menu.addItem(22, ItemStackFactory.create(HeadTexture.SCRIPT_NEW.getAsItemStack(), scriptText(p, "empty")));
        }

        menu.addItem(50, ChestMenuUtils.getNextButton(p, page, pages));
        menu.addMenuClickHandler(50, (pl, slot, item, action) -> {
            int next = page + 1;
            if (next > pages) {
                next = 1;
            }
            if (next != page) {
                openScriptDownloader(pl, uniData, next, ownOnly);
            }
            return false;
        });

        menu.addItem(53, ItemStackFactory.create(HeadTexture.SCRIPT_LEFT.getAsItemStack(), scriptText(p, "back"), "", scriptText(p, "back-lore")));
        menu.addMenuClickHandler(53, (pl, slot, item, action) -> {
            openScriptEditor(pl, uniData);
            return false;
        });

        int index = 0;
        int categoryIndex = 45 * (page - 1);

        for (int i = 0; i < 45; i++) {
            int target = categoryIndex + i;

            if (target >= scripts.size()) {
                break;
            } else {
                Script script = scripts.get(target);
                ItemStack display = ownOnly
                        ? ItemStackFactory.create(getItem(), "&b" + script.getName(),
                                scriptText(p, "own-upload"), "", scriptText(p, "download"), scriptText(p, "delete"))
                        : script.getAsItemStack(this, p);
                menu.addItem(index, display, (player, slot, stack, action) -> {
                    try {
                        if (!script.exists()) {
                            openScriptDownloader(player, uniData, page, ownOnly);
                            return false;
                        }
                        if (ownOnly && action.isRightClicked()) {
                            openScriptDeleteConfirmation(player, uniData, script, page);
                        } else if (action.isShiftClicked()) {
                            if (script.isAuthor(player)) {
                                Slimefun.getLocalization().sendMessage(player, "android.scripts.rating.own", true);
                            } else if (script.canRate(player)) {
                                script.rate(player, !action.isRightClicked());
                                openScriptDownloader(player, uniData, page, ownOnly);
                            } else {
                                Slimefun.getLocalization().sendMessage(player, "android.scripts.rating.already", true);
                            }
                        } else if (!action.isRightClicked()) {
                            script.download();
                            setScript(uniData, script.getSourceCode());
                            openScriptEditor(player, uniData);
                        }
                    } catch (Exception x) {
                        Slimefun.logger()
                                .log(
                                        Level.SEVERE,
                                        "An Exception was thrown when a User tried to download a Script!",
                                        x);
                    }

                    return false;
                });

                index++;
            }
        }

        menu.open(p);
    }

    private void openScriptDeleteConfirmation(Player p, SlimefunUniversalBlockData uniData, Script script, int page) {
        if (!script.isAuthor(p)) {
            return;
        }
        ChestMenu menu = new ChestMenu(scriptText(p, "delete-title"));
        lockScriptMenu(menu, 27);
        menu.addItem(11, ItemStackFactory.create(HeadTexture.SCRIPT_NEW.getAsItemStack(), scriptText(p, "confirm"),
                "&f" + script.getName(), "", scriptText(p, "delete-lore"),
                scriptText(p, "copies-lore")), (pl, slot, item, action) -> {
            try {
                if (script.delete(pl)) {
                    Slimefun.getLocalization().sendMessage(pl, "android.scripts.ui.deleted", true);
                } else {
                    Slimefun.getLocalization().sendMessage(pl, "android.scripts.ui.unavailable", true);
                }
            } catch (java.io.IOException x) {
                Slimefun.logger().log(Level.SEVERE, "Could not delete an uploaded Android script", x);
                Slimefun.getLocalization().sendMessage(pl, "android.scripts.ui.delete-failed", true);
            }
            openScriptDownloader(pl, uniData, page, true);
            return false;
        });
        menu.addItem(15, ItemStackFactory.create(HeadTexture.SCRIPT_LEFT.getAsItemStack(), scriptText(p, "cancel")),
                (pl, slot, item, action) -> {
                    openScriptDownloader(pl, uniData, page, true);
                    return false;
                });
        menu.open(p);
    }

    @ParametersAreNonnullByDefault
    private void uploadScript(Player p, SlimefunUniversalBlockData uniData, int page) {
        String code = getScript(uniData);
        int nextId = 1;

        for (Script script : Script.getUploadedScripts(getAndroidType())) {
            if (script.isAuthor(p)) {
                nextId++;
            }

            if (script.getSourceCode().equals(code)) {
                Slimefun.getLocalization().sendMessage(p, "android.scripts.already-uploaded", true);
                return;
            }
        }

        p.closeInventory();
        Slimefun.getLocalization().sendMessages(p, "android.scripts.enter-name");
        int id = nextId;

        ChatInput.waitForPlayer(Slimefun.instance(), p, msg -> {
            Script.upload(p, getAndroidType(), id, msg, code);
            Slimefun.getLocalization().sendMessages(p, "android.scripts.uploaded");
            openScriptDownloader(p, uniData, page);
        });
    }

    public void openScriptEditor(Player p, SlimefunUniversalBlockData uniData) {
        ChestMenu menu =
                new ChestMenu(ChatColor.DARK_AQUA + Slimefun.getLocalization().getMessage(p, "android.scripts.editor"));
        lockScriptMenu(menu, 9);

        menu.addItem(1, ItemStackFactory.create(HeadTexture.SCRIPT_FORWARD.getAsItemStack(), scriptText(p, "edit-button"), "", scriptText(p, "edit-lore")));
        menu.addMenuClickHandler(1, (pl, slot, item, action) -> {
            String script = getScript(uniData);
            if (CommonPatterns.DASH.split(script).length <= MAX_SCRIPT_LENGTH) {
                openScript(pl, uniData, script);
            } else {
                pl.closeInventory();
                Slimefun.getLocalization().sendMessage(pl, "android.scripts.too-long");
            }
            return false;
        });

        menu.addItem(
                3,
                ItemStackFactory.create(
                        HeadTexture.SCRIPT_NEW.getAsItemStack(), scriptText(p, "new-button"), "", scriptText(p, "new-lore"), scriptText(p, "new-blank")));
        menu.addMenuClickHandler(3, (pl, slot, item, action) -> {
            openScript(pl, uniData, DEFAULT_SCRIPT);
            return false;
        });

        menu.addItem(
                5,
                ItemStackFactory.create(
                        HeadTexture.SCRIPT_DOWN.getAsItemStack(),
                        scriptText(p, "download-button"), "", scriptText(p, "download-lore"), scriptText(p, "download-use")));
        menu.addMenuClickHandler(5, (pl, slot, item, action) -> {
            openScriptDownloader(pl, uniData, 1);
            return false;
        });

        menu.addItem(7, ItemStackFactory.create(HeadTexture.SCRIPT_NEW.getAsItemStack(),
                scriptText(p, "editor-my-button"), "", scriptText(p, "editor-my-lore")));
        menu.addMenuClickHandler(7, (pl, slot, item, action) -> {
            openScriptDownloader(pl, uniData, 1, true);
            return false;
        });

        menu.addItem(8, ItemStackFactory.create(HeadTexture.SCRIPT_LEFT.getAsItemStack(), scriptText(p, "back"), "", scriptText(p, "back-lore")));
        menu.addMenuClickHandler(8, (pl, slot, item, action) -> {
            UniversalMenu inv = uniData.getMenu();
            // Fixes #2937
            if (inv != null) {
                inv.open(pl);
            } else {
                pl.closeInventory();
            }
            return false;
        });

        menu.open(p);
    }

    @Nonnull
    protected List<Instruction> getValidScriptInstructions() {
        List<Instruction> list = new ArrayList<>();

        for (Instruction part : Instruction.valuesCache) {
            if (part == Instruction.START || part == Instruction.REPEAT) {
                continue;
            }

            if (getAndroidType().isType(part.getRequiredType())) {
                list.add(part);
            }
        }

        return list;
    }

    protected void editInstruction(Player p, SlimefunUniversalBlockData uniData, String[] script, int index) {
        ChestMenu menu =
                new ChestMenu(ChatColor.DARK_AQUA + Slimefun.getLocalization().getMessage(p, "android.scripts.editor"));
        ChestMenuUtils.drawBackground(menu, 0, 1, 2, 3, 4, 5, 6, 7, 8);

        menu.setEmptySlotsClickable(false);
        menu.addItem(
                9,
                ItemStackFactory.create(HeadTexture.SCRIPT_PAUSE.getAsItemStack(), "&fDo nothing"),
                (pl, slot, item, action) -> {
                    String code = deleteInstruction(script, index);
                    setScript(uniData, code);
                    openScript(p, uniData, code);
                    return false;
                });

        int i = 10;
        for (Instruction instruction : getValidScriptInstructions()) {
            menu.addItem(
                    i,
                    ItemStackFactory.create(
                            instruction.getItem(),
                            Slimefun.getLocalization()
                                    .getMessage(p, "android.scripts.instructions." + instruction.name())),
                    (pl, slot, item, action) -> {
                        String code = addInstruction(script, index, instruction);
                        setScript(uniData, code);
                        openScript(p, uniData, code);
                        return false;
                    });

            i++;
        }

        menu.open(p);
    }

    @Nonnull
    public String getScript(@Nonnull SlimefunUniversalBlockData ubd) {
        Validate.notNull(ubd, "SlimefunUniversalBlockData for android not specified");
        String script = ubd.getData("script");
        return script != null ? script : DEFAULT_SCRIPT;
    }

    public void setScript(@Nonnull SlimefunUniversalBlockData ubd, @Nonnull String script) {
        Validate.notNull(ubd, "SlimefunUniversalBlockData for android not specified");
        Validate.notNull(script, "No script given");
        Validate.isTrue(script.startsWith(Instruction.START.name() + '-'), "A script must begin with a 'START' token.");
        Validate.isTrue(script.endsWith('-' + Instruction.REPEAT.name()), "A script must end with a 'REPEAT' token.");
        Validate.isTrue(
                CommonPatterns.DASH.split(script).length <= MAX_SCRIPT_LENGTH,
                "Scripts may not have more than " + MAX_SCRIPT_LENGTH + " segments");

        ubd.setData("script", script);
    }

    private void registerDefaultFuelTypes() {
        switch (getFuelSource()) {
            case SOLID -> {
                registerFuelType(new MachineFuel(80, new ItemStack(Material.COAL_BLOCK)));
                registerFuelType(new MachineFuel(45, new ItemStack(Material.BLAZE_ROD)));
                registerFuelType(new MachineFuel(70, new ItemStack(Material.DRIED_KELP_BLOCK)));

                // Coal, Charcoal & Bamboo
                registerFuelType(new MachineFuel(8, new ItemStack(Material.COAL)));
                registerFuelType(new MachineFuel(8, new ItemStack(Material.CHARCOAL)));
                registerFuelType(new MachineFuel(1, new ItemStack(Material.BAMBOO)));

                // Logs
                for (Material mat : Tag.LOGS.getValues()) {
                    registerFuelType(new MachineFuel(2, new ItemStack(mat)));
                }

                // Wooden Planks
                for (Material mat : Tag.PLANKS.getValues()) {
                    registerFuelType(new MachineFuel(1, new ItemStack(mat)));
                }
            }
            case LIQUID -> {
                registerFuelType(new MachineFuel(100, new ItemStack(Material.LAVA_BUCKET)));
                registerFuelType(new MachineFuel(200, SlimefunItems.OIL_BUCKET));
                registerFuelType(new MachineFuel(500, SlimefunItems.FUEL_BUCKET));
            }
            case NUCLEAR -> {
                registerFuelType(new MachineFuel(2500, SlimefunItems.URANIUM));
                registerFuelType(new MachineFuel(1200, SlimefunItems.NEPTUNIUM));
                registerFuelType(new MachineFuel(3000, SlimefunItems.BOOSTED_URANIUM));
            }
            default -> throw new IllegalStateException("Unhandled Fuel Source: " + getFuelSource());
        }
    }

    public void registerFuelType(@Nonnull MachineFuel fuel) {
        Validate.notNull(fuel, "Cannot register null as a Fuel type");

        fuelTypes.add(fuel);
    }

    @Override
    public String getLabelLocalPath() {
        return "guide.tooltips.recipes.generator";
    }

    @Override
    public List<ItemStack> getDisplayRecipes() {
        List<ItemStack> list = new ArrayList<>();

        for (MachineFuel fuel : fuelTypes) {
            ItemStack item = fuel.getInput().clone();
            ItemMeta im = item.getItemMeta();
            List<String> lore = new ArrayList<>();
            lore.add(ChatColors.color("&8\u21E8 &7Lasts " + NumberUtils.getTimeLeft(fuel.getTicks() / 2)));
            im.setLore(lore);
            item.setItemMeta(im);
            list.add(item);
        }

        return list;
    }

    @Override
    public int[] getInputSlots() {
        return new int[0];
    }

    @Override
    public int[] getOutputSlots() {
        return new int[] {20, 21, 22, 29, 30, 31};
    }

    public int getTier() {
        return tier;
    }

    protected void tick(Block b, SlimefunUniversalData data) {
        if (b.getType() != Material.PLAYER_HEAD) {
            // The Android was destroyed or moved.
            return;
        }

        if ("false".equals(data.getData("paused"))) {
            UniversalMenu menu = data.getMenu();

            String fuelData = data.getData("fuel");
            float fuel = fuelData == null ? 0 : Float.parseFloat(fuelData);

            if (fuel < 0.001) {
                if (!consumeFuel(b, menu, data) && usesLavaReserve() && !data.isPendingRemove()) {
                    String rotation = data.getData("rotation");
                    BlockFace facing = rotation == null ? BlockFace.NORTH : BlockFace.valueOf(rotation);
                    Block target = b.getRelative(facing);
                    if (target.getWorld().isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) {
                        refuel(menu, target);
                        consumeFuel(b, menu, data);
                    }
                }
            } else {
                String code = data.getData("script");
                String[] script = CommonPatterns.DASH.split(code == null ? DEFAULT_SCRIPT : code);

                String indexData = data.getData("index");
                int index = (indexData == null ? 0 : Integer.parseInt(indexData)) + 1;

                if (index >= script.length) {
                    index = 0;
                }

                Instruction instruction = Instruction.getInstruction(script[index]);

                if (instruction == null) {
                    Slimefun.logger()
                            .log(
                                    Level.WARNING,
                                    "Failed to parse Android instruction: {0}, maybe your server is out of date?",
                                    script[index]);
                    return;
                }

                if ("false".equals(data.getData("paused"))) {
                    executeInstruction(instruction, b, menu, data, index);

                    if (waitingForSpace.remove(menu.getUuid())) {
                        /*
                         * Nothing was collected as there is no room for it, so no fuel is used either.
                         * Androids which move around must repeat this step or they would lose their way.
                         * All others carry on, this way they get to unload their items.
                         */
                        data.setData("index", String.valueOf(isMoving(script) ? index - 1 : index));
                        return;
                    }

                    data.setData("fuel", String.valueOf(fuel - 1));
                }
            }
        }
    }

    /**
     * Call this instead of collecting something which does not fit into the {@link UniversalMenu}.
     *
     * @param menu
     *            The {@link UniversalMenu} of this android
     */
    protected final void waitForSpace(@Nonnull UniversalMenu menu) {
        waitingForSpace.add(menu.getUuid());
    }

    private static boolean isMoving(@Nonnull String[] script) {
        for (String instruction : script) {
            if (instruction.startsWith("GO_") || instruction.startsWith("MOVE_")) {
                return true;
            }
        }

        return false;
    }

    @ParametersAreNonnullByDefault
    private void executeInstruction(
            Instruction instruction, Block b, UniversalMenu inv, SlimefunUniversalData data, int index) {
        if ("true".equals(data.getData("paused"))) {
            return;
        }

        if (getAndroidType().isType(instruction.getRequiredType())) {
            String rotationData = data.getData("rotation");
            BlockFace face = rotationData == null ? BlockFace.NORTH : BlockFace.valueOf(rotationData);

            switch (instruction) {
                case START:
                case WAIT:
                    // We are "waiting" here, so we only move a step forward
                    data.setData("index", String.valueOf(index));
                    break;
                case REPEAT:
                    // "repeat" just means, we reset our index
                    data.setData("index", String.valueOf(0));
                    break;
                case CHOP_TREE:
                    // We only move to the next step if we finished chopping wood
                    if (chopTree(b, inv, face)) {
                        data.setData("index", String.valueOf(index));
                    }
                    break;
                default:
                    // We set the index here in advance to fix moving android issues
                    data.setData("index", String.valueOf(index));
                    instruction.execute(this, b, inv, face);
                    break;
            }
        }
    }

    protected void rotate(Block b, SlimefunUniversalBlockData uniData, BlockFace current, int mod) {
        int index = POSSIBLE_ROTATIONS.indexOf(current) + mod;

        if (index == POSSIBLE_ROTATIONS.size()) {
            index = 0;
        } else if (index < 0) {
            index = POSSIBLE_ROTATIONS.size() - 1;
        }

        BlockFace rotation = POSSIBLE_ROTATIONS.get(index);

        b.setBlockData(Material.PLAYER_HEAD.createBlockData(data -> {
            if (data instanceof Rotatable rotatable) {
                rotatable.setRotation(rotation.getOppositeFace());
            }
        }));

        uniData.setData("rotation", rotation.name());
    }

    protected void depositItems(UniversalMenu menu, Block facedBlock) {
        if (facedBlock.getType() == Material.DISPENSER
                && StorageCacheUtils.isBlock(facedBlock.getLocation(), "ANDROID_INTERFACE_ITEMS")) {
            BlockState state = PaperLib.getBlockState(facedBlock, false).getState();

            if (state instanceof Dispenser dispenser) {
                for (int slot : getOutputSlots()) {
                    ItemStack stack = menu.getItemInSlot(slot);

                    if (stack != null) {
                        Optional<ItemStack> optional = dispenser.getInventory().addItem(stack).values().stream()
                                .findFirst();

                        if (optional.isPresent()) {
                            menu.replaceExistingItem(slot, optional.get());
                        } else {
                            menu.replaceExistingItem(slot, null);
                        }
                    }
                }
            }
        }
    }

    protected void refuel(UniversalMenu menu, Block facedBlock) {
        if (facedBlock.getType() == Material.DISPENSER
                && StorageCacheUtils.isBlock(facedBlock.getLocation(), "ANDROID_INTERFACE_FUEL")) {
            BlockState state = PaperLib.getBlockState(facedBlock, false).getState();

            if (state instanceof Dispenser dispenser) {
                Inventory inventory = dispenser.getInventory();
                SlimefunUniversalData data = usesLavaReserve() ? StorageCacheUtils.getUniversalBlock(menu.getUuid()) : null;
                if (data != null && !data.isPendingRemove()) {
                    storeLavaFuel(menu, inventory, data);
                }

                for (int slot = 0; slot < inventory.getSize(); slot++) {
                    ItemStack item = inventory.getItem(slot);
                    if (item != null) {
                        insertFuel(menu, inventory, slot, menu.getItemInSlot(FUEL_SLOT), item);
                    }
                }
            }
        }
    }

    private boolean usesLavaReserve() {
        return this instanceof MinerAndroid && getFuelSource() != AndroidFuelSource.LIQUID;
    }

    private int getLavaReserve(SlimefunUniversalData data) {
        String amount = data.getData(MINER_LAVA_RESERVE_KEY);
        return amount == null ? 0 : Integer.parseInt(amount);
    }

    private void withdrawLavaBucket(Player player, UUID androidId) {
        var data = StorageCacheUtils.getUniversalBlock(androidId);
        if (data == null || data.isPendingRemove()) {
            return;
        }

        int reserve = getLavaReserve(data);
        var inventory = player.getInventory();
        int slot = inventory.firstEmpty();
        if (reserve > 0 && slot >= 0) {
            data.setData(MINER_LAVA_RESERVE_KEY, String.valueOf(reserve - 1));
            inventory.setItem(slot, new ItemStack(Material.LAVA_BUCKET));
        }
    }

    private void storeLavaFuel(UniversalMenu menu, Inventory inventory, SlimefunUniversalData data) {
        int stored = getLavaReserve(data);
        int reserve = stored;
        ItemStack plainLava = new ItemStack(Material.LAVA_BUCKET);

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getAmount() <= 0 || !plainLava.isSimilar(item)) {
                continue;
            }

            int take = 0;
            ItemStack fuel = menu.getItemInSlot(FUEL_SLOT);
            if (fuel == null || fuel.getType().isAir()) {
                menu.replaceExistingItem(FUEL_SLOT, plainLava.clone());
                take = 1;
            }

            int toReserve = Math.min(MINER_LAVA_RESERVE_CAPACITY - reserve, item.getAmount() - take);
            reserve += toReserve;
            take += toReserve;
            if (take > 0) {
                int remaining = item.getAmount() - take;
                inventory.setItem(slot, remaining == 0 ? null : ItemStackFactory.create(item, remaining));
            }
            if (reserve == MINER_LAVA_RESERVE_CAPACITY) {
                break;
            }
        }

        if (reserve != stored) {
            data.setData(MINER_LAVA_RESERVE_KEY, String.valueOf(reserve));
        }
    }

    private boolean insertFuel(
            UniversalMenu menu, Inventory dispenser, int slot, ItemStack currentFuel, ItemStack newFuel) {
        if (currentFuel == null) {
            menu.replaceExistingItem(FUEL_SLOT, newFuel);
            dispenser.setItem(slot, null);
            return true;
        } else if (SlimefunUtils.isItemSimilar(newFuel, currentFuel, true, false)) {
            int rest = newFuel.getType().getMaxStackSize() - currentFuel.getAmount();

            if (rest > 0) {
                int amount = newFuel.getAmount() > rest ? rest : newFuel.getAmount();
                menu.replaceExistingItem(FUEL_SLOT, ItemStackFactory.create(newFuel, currentFuel.getAmount() + amount));
                ItemUtils.consumeItem(newFuel, amount, false);
            }

            return true;
        }

        return false;
    }

    @ParametersAreNonnullByDefault
    private boolean consumeFuel(Block b, UniversalMenu menu, SlimefunUniversalData data) {
        ItemStack item = menu.getItemInSlot(FUEL_SLOT);
        if (item != null && !item.getType().isAir()) {
            for (MachineFuel fuel : fuelTypes) {
                if (fuel.test(item)) {
                    return burnFuel(b, menu, data, fuel, false, 0);
                }
            }
        }

        int reserve = usesLavaReserve() ? getLavaReserve(data) : 0;
        if (reserve > 0) {
            ItemStack lava = new ItemStack(Material.LAVA_BUCKET);
            for (MachineFuel fuel : fuelTypes) {
                if (fuel.test(lava)) {
                    return burnFuel(b, menu, data, fuel, true, reserve);
                }
            }
        }
        return false;
    }

    private boolean burnFuel(Block b, UniversalMenu menu, SlimefunUniversalData data, MachineFuel fuel,
                             boolean fromReserve, int reserve) {
        ItemStack fuelOutput = fuel.getOutput();
        if (fuelOutput == null && getFuelSource() == AndroidFuelSource.LIQUID) {
            fuelOutput = new ItemStack(Material.BUCKET);
        }

        if (fuelOutput != null && !menu.fits(fuelOutput, getOutputSlots())) {
            return false;
        }

        if (fromReserve) {
            data.setData(MINER_LAVA_RESERVE_KEY, String.valueOf(reserve - 1));
        } else {
            menu.consumeItem(FUEL_SLOT);
        }

        if (fuelOutput != null) {
            menu.pushItem(fuelOutput.clone(), getOutputSlots());
        }

        StorageCacheUtils.setData(b.getLocation(), "fuel", String.valueOf(fuel.getTicks()));
        return true;
    }

    private void constructMenu(@Nonnull UniversalMenuPreset preset) {
        preset.drawBackground(BORDER);
        preset.drawBackground(ChestMenuUtils.getOutputSlotTexture(), OUTPUT_BORDER);

        for (int i : getOutputSlots()) {
            preset.addMenuClickHandler(i, new AdvancedMenuClickHandler() {

                @Override
                public boolean onClick(Player p, int slot, ItemStack cursor, ClickAction action) {
                    return false;
                }

                @Override
                public boolean onClick(
                        InventoryClickEvent e, Player p, int slot, ItemStack cursor, ClickAction action) {
                    return cursor == null || cursor.getType() == null || cursor.getType() == Material.AIR;
                }
            });
        }

        ItemStack fuelInfo = getFuelSource().getItem();
        if (usesLavaReserve()) {
            // The menu instance registers the handler with its Android UUID.
            preset.addItem(FUEL_INFO_SLOT, ItemStackFactory.create(fuelInfo, "&6Lava Bucket Reserve",
                    "&7Click to withdraw one lava bucket."));
        } else {
            preset.addItem(FUEL_INFO_SLOT, fuelInfo, ChestMenuUtils.getEmptyClickHandler());
        }
    }

    @ParametersAreNonnullByDefault
    public void addItems(Block b, ItemStack... items) {
        for (ItemStack rest : storeItems(b, items)) {
            b.getWorld().dropItemNaturally(b.getLocation(), rest);
        }
    }

    /**
     * Puts the given items into the inventory of this android.
     *
     * @param b
     *            The {@link Block} of the android
     * @param items
     *            The items to store
     *
     * @return Everything that did not fit
     */
    @ParametersAreNonnullByDefault
    public @Nonnull List<ItemStack> storeItems(Block b, ItemStack... items) {
        Validate.notNull(b, "The Block cannot be null.");

        Optional<UUID> uuid =
                TaskUtil.runSyncMethod(() -> Slimefun.getBlockDataService().getUniversalDataUUID(b));

        if (uuid.isEmpty()) {
            throw new IllegalStateException("Android missing uuid");
        }

        UniversalMenu inv = StorageCacheUtils.getUniversalMenu(uuid.get(), b.getLocation());

        List<ItemStack> leftovers = new ArrayList<>();

        for (ItemStack item : items) {
            ItemStack rest = inv == null ? item : inv.pushItem(item, getOutputSlots());

            if (rest != null) {
                leftovers.add(rest);
            }
        }

        return leftovers;
    }

    @ParametersAreNonnullByDefault
    protected void move(Block from, BlockFace face, Block to) {
        var uniData = StorageCacheUtils.getUniversalBlock(from);

        if (uniData == null) {
            throw new IllegalStateException("This android doesn't have universal data! Location at "
                    + LocationUtils.locationToString(from.getLocation()));
        }

        OfflinePlayer owner = Bukkit.getOfflinePlayer(UUID.fromString(uniData.getData("owner")));

        if (!Slimefun.getProtectionManager().hasPermission(owner, to.getLocation(), Interaction.PLACE_BLOCK)) {
            return;
        }

        if (to.getY() > to.getWorld().getMinHeight()
                && to.getY() < to.getWorld().getMaxHeight()
                && to.isEmpty()) {

            if (!to.getWorld().getWorldBorder().isInside(to.getLocation())) {
                return;
            }

            // Bro encountered a ghost 💀
            if (StorageCacheUtils.hasSlimefunBlock(to.getLocation())) {
                var data = StorageCacheUtils.getDataContainer(to.getLocation());
                if (data != null && !data.isPendingRemove()) {
                    // Since it's a ghost, we just hunt it.
                    Slimefun.getDatabaseManager().getBlockDataController().removeBlock(to.getLocation());
                }
                return;
            }

            to.setBlockData(Material.PLAYER_HEAD.createBlockData(data -> {
                if (data instanceof Rotatable rotatable) {
                    rotatable.setRotation(face.getOppositeFace());
                }
            }));

            Slimefun.getDatabaseManager().getBlockDataController().move(uniData, to.getLocation());

            Slimefun.runSync(() -> {
                PlayerSkin skin = PlayerSkin.fromBase64(texture);
                Material type = to.getType();
                // Ensure that this Block is still a Player Head
                if (type == Material.PLAYER_HEAD || type == Material.PLAYER_WALL_HEAD) {
                    PlayerHead.setSkin(to, skin, true);
                }
            });

            from.setType(Material.AIR);
        }
    }

    protected void attack(Block b, BlockFace face, Predicate<LivingEntity> predicate) {
        throw new UnsupportedOperationException("Non-butcher Android tried to butcher!");
    }

    protected void fish(Block b, UniversalMenu menu) {
        throw new UnsupportedOperationException("Non-fishing Android tried to fish!");
    }

    protected void dig(Block b, UniversalMenu menu, Block block) {
        throw new UnsupportedOperationException("Non-mining Android tried to mine!");
    }

    protected void moveAndDig(Block b, UniversalMenu menu, BlockFace face, Block block) {
        throw new UnsupportedOperationException("Non-mining Android tried to mine!");
    }

    protected boolean chopTree(Block b, UniversalMenu menu, BlockFace face) {
        throw new UnsupportedOperationException("Non-woodcutter Android tried to chop a Tree!");
    }

    protected void farm(Block b, UniversalMenu menu, Block block, boolean isAdvanced) {
        throw new UnsupportedOperationException("Non-farming Android tried to farm!");
    }
}
