package com.olziedev.perchvouchers;

import com.destroystokyo.paper.MaterialTags;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

/**
 * 1:1 consolidated replacement for standalone PerchVouchers.
 * Preserves exact legacy PDC keys ("perchvouchers:itemtype", "perchvouchers:generateduuid", "perchvouchers:guidebook"),
 * /perchvouchers (plus /evergreenvouchers alias), perchvouchers.use permission, and auto-migrates /plugins/PerchVouchers/config.yml.
 */
public class PerchVouchers extends SpotPlugin implements Listener {

    // Exact legacy NamespacedKeys (Bukkit's NamespacedKey(Plugin, String) lowercased both namespace and key)
    public static final NamespacedKey KEY_UUID = new NamespacedKey("perchvouchers", "generateduuid");
    public static final NamespacedKey KEY_GUIDE_BOOK = new NamespacedKey("perchvouchers", "guidebook");
    public static final NamespacedKey KEY_ITEM_TYPE = new NamespacedKey("perchvouchers", "itemtype");

    private static volatile PerchVouchers instance;

    private File configFile;
    private String armorItemName = "";
    private List<?> armorItemLore = Collections.emptyList();
    private List<?> armorItemList = Collections.emptyList();

    private String toolItemName = "";
    private List<?> toolItemLore = Collections.emptyList();
    private List<?> toolItemList = Collections.emptyList();

    private List<String> guideBookCommands = Collections.emptyList();

    private static final List<String> AMOUNT_SUGGESTIONS = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9");
    private static final SuggestionProvider<CommandSourceStack> AMOUNT_SUGGESTIONS_PROVIDER = (ctx, builder) -> {
        AMOUNT_SUGGESTIONS.stream()
                .filter(amount -> amount.startsWith(builder.getRemaining()))
                .forEach(builder::suggest);
        return builder.buildFuture();
    };

    @SuppressWarnings("UnstableApiUsage")
    public static void registerCommandsOnLoad(JavaPlugin owner) {
        owner.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        constructCommand(),
                        "gives voucher",
                        List.of("evergreenvouchers")
                )
        );
    }

    @Override
    public String getName() {
        return "PerchVouchers";
    }

    @Override
    public void onEnable() {
        instance = this;
        loadConfig();
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        instance = null;
    }

    public void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");

        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "PerchVouchers/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                    getLogger().info("Migrated PerchVouchers config.yml into PerchExtras/PerchVouchers.");
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate PerchVouchers config.yml: " + e.getMessage());
                }
            }
        }

        if (!configFile.exists()) {
            try {
                saveResource("PerchVouchers/config.yml", false);
            } catch (IllegalArgumentException e) {
                getLogger().warn("Default PerchVouchers/config.yml resource not found: " + e.getMessage());
            }
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        this.armorItemName = config.getString("armor.name", "");
        List<?> aLore = config.getList("armor.lore");
        this.armorItemLore = aLore != null ? aLore : Collections.emptyList();
        List<?> aList = config.getList("armor.itemlist");
        this.armorItemList = aList != null ? aList : Collections.emptyList();

        this.toolItemName = config.getString("tools.name", "");
        List<?> tLore = config.getList("tools.lore");
        this.toolItemLore = tLore != null ? tLore : Collections.emptyList();
        List<?> tList = config.getList("tools.itemlist");
        this.toolItemList = tList != null ? tList : Collections.emptyList();

        this.guideBookCommands = config.getStringList("guidebook.commands");
    }

    private static Component formatMM(String s) {
        if (s == null) return Component.empty();
        return MiniMessage.miniMessage().deserialize(s)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private ItemStack buildVoucherItem(String displayName, List<?> loreLines, String itemType) {
        ItemStack itemStack = new ItemStack(Material.PAPER);
        ItemMeta meta = itemStack.getItemMeta();
        if (meta != null) {
            meta.displayName(formatMM(displayName));
            List<Component> lore = new ArrayList<>();
            if (loreLines != null) {
                for (Object line : loreLines) {
                    lore.add(formatMM(String.valueOf(line)));
                }
            }
            meta.lore(lore);
            PersistentDataContainer container = meta.getPersistentDataContainer();
            container.set(KEY_ITEM_TYPE, PersistentDataType.STRING, itemType);
            itemStack.setItemMeta(meta);
        }
        return itemStack;
    }

    // -------------------------------------------------------------------------
    // Brigadier Command (/perchvouchers, alias /evergreenvouchers)
    // -------------------------------------------------------------------------

    @SuppressWarnings({"UnstableApiUsage", "SameReturnValue"})
    private static LiteralCommandNode<CommandSourceStack> constructCommand() {
        return Commands.literal("perchvouchers")
                .requires(source -> source.getSender().hasPermission("perchvouchers.use")
                        || source.getSender().hasPermission("evergreenvouchers.use"))
                .then(Commands.literal("give")
                        .then(Commands.argument("player", ArgumentTypes.player())
                                .then(Commands.literal("tool")
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                                .suggests(AMOUNT_SUGGESTIONS_PROVIDER)
                                                .executes(PerchVouchers::giveTool)
                                        )
                                )
                                .then(Commands.literal("armor")
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                                .suggests(AMOUNT_SUGGESTIONS_PROVIDER)
                                                .executes(PerchVouchers::giveArmor)
                                        )
                                )
                        )
                )
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            PerchVouchers mod = instance;
                            if (mod != null) {
                                mod.loadConfig();
                                ctx.getSource().getSender().sendMessage(formatMM("<green>Reloading config..."));
                            }
                            return Command.SINGLE_SUCCESS;
                        })
                )
                .then(Commands.literal("set")
                        .requires(source -> source.getExecutor() instanceof Player)
                        .then(Commands.literal("guidebook")
                                .executes(PerchVouchers::setGuideBook)
                        )
                        .then(Commands.literal("unbreakable")
                                .executes(PerchVouchers::setUnbreakable)
                                .then(Commands.literal("false")
                                        .executes(PerchVouchers::setBreakable)
                                )
                        )
                )
                .build();
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int setGuideBook(final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        final CommandSender sender = ctx.getSource().getSender();
        if (!(ctx.getSource().getExecutor() instanceof Player player)) {
            return Command.SINGLE_SUCCESS;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType() != Material.BOOK) {
            final Message message = MessageComponentSerializer.message().serialize(Component.text("You must be holding a Book to set a guidebook!"));
            throw new CommandSyntaxException(new SimpleCommandExceptionType(message), message);
        }
        boolean success = held.editPersistentDataContainer(container -> {
            if (container.has(KEY_GUIDE_BOOK, PersistentDataType.BOOLEAN)) {
                sender.sendMessage(formatMM("<red>This item is already a guide!"));
            } else {
                container.set(KEY_GUIDE_BOOK, PersistentDataType.BOOLEAN, true);
                sender.sendMessage(formatMM("<green>Successfully set this book as a guidebook!"));
            }
        });
        if (!success) {
            final Message message = MessageComponentSerializer.message().serialize(Component.text("You are not holding a valid item!"));
            throw new CommandSyntaxException(new SimpleCommandExceptionType(message), message);
        }
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int giveTool(final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        PerchVouchers mod = instance;
        if (mod == null) return Command.SINGLE_SUCCESS;
        final CommandSender sender = ctx.getSource().getSender();
        final Player player = ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
        final int amount = IntegerArgumentType.getInteger(ctx, "amount");

        for (int i = 0; i < amount; i++) {
            ItemStack tool = mod.buildVoucherItem(mod.toolItemName, mod.toolItemLore, "tool");
            HashMap<Integer, ItemStack> hashMap = player.getInventory().addItem(tool);
            if (!hashMap.isEmpty()) {
                player.getWorld().dropItem(player.getLocation(), tool);
            }
        }
        sender.sendMessage(formatMM(String.format("<green>Successfully gave %s %s %s voucher(s)", player.getName(), amount, "tool")));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int giveArmor(final CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        PerchVouchers mod = instance;
        if (mod == null) return Command.SINGLE_SUCCESS;
        final CommandSender sender = ctx.getSource().getSender();
        final Player player = ctx.getArgument("player", PlayerSelectorArgumentResolver.class).resolve(ctx.getSource()).getFirst();
        final int amount = IntegerArgumentType.getInteger(ctx, "amount");

        for (int i = 0; i < amount; i++) {
            ItemStack armor = mod.buildVoucherItem(mod.armorItemName, mod.armorItemLore, "armor");
            HashMap<Integer, ItemStack> hashMap = player.getInventory().addItem(armor);
            if (!hashMap.isEmpty()) {
                player.getWorld().dropItem(player.getLocation(), armor);
            }
        }
        sender.sendMessage(formatMM(String.format("<green>Successfully gave %s %s %s voucher(s)", player.getName(), amount, "armor")));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int setUnbreakable(final CommandContext<CommandSourceStack> ctx) {
        final CommandSender sender = ctx.getSource().getSender();
        if (!(ctx.getSource().getExecutor() instanceof Player player)) {
            return Command.SINGLE_SUCCESS;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            sender.sendMessage(formatMM("<red>You are not holding a valid item!"));
            return Command.SINGLE_SUCCESS;
        }
        if (meta.isUnbreakable()) {
            sender.sendMessage(formatMM("<red>This item is already unbreakable!"));
            return Command.SINGLE_SUCCESS;
        }
        meta.setUnbreakable(true);
        item.setItemMeta(meta);
        sender.sendMessage(formatMM("<green>Successfully made item unbreakable!"));
        return Command.SINGLE_SUCCESS;
    }

    @SuppressWarnings("UnstableApiUsage")
    private static int setBreakable(final CommandContext<CommandSourceStack> ctx) {
        final CommandSender sender = ctx.getSource().getSender();
        if (!(ctx.getSource().getExecutor() instanceof Player player)) {
            return Command.SINGLE_SUCCESS;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            sender.sendMessage(formatMM("<red>You are not holding a valid item!"));
            return Command.SINGLE_SUCCESS;
        }
        if (!meta.isUnbreakable()) {
            sender.sendMessage(formatMM("<red>This item is already breakable!"));
            return Command.SINGLE_SUCCESS;
        }
        meta.setUnbreakable(false);
        item.setItemMeta(meta);
        sender.sendMessage(formatMM("<green>Successfully made item breakable!"));
        return Command.SINGLE_SUCCESS;
    }

    // -------------------------------------------------------------------------
    // Listeners (InventoryClick + PlayerInteract)
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getClickedInventory() instanceof PlayerInventory)) {
            return;
        }
        if (event.getSlotType() == InventoryType.SlotType.RESULT || event.getSlotType() == InventoryType.SlotType.OUTSIDE) {
            return;
        }

        ItemStack cursorItem = event.getCursor();
        ItemStack currentItem = event.getCurrentItem();

        stripLegacyUuid(cursorItem);
        stripLegacyUuid(currentItem);

        if (!isCustomItem(cursorItem) || currentItem == null || currentItem.getType().isAir() || currentItem.getAmount() != 1) {
            return;
        }

        if (isArmor(currentItem) && isArmorVoucher(cursorItem)) {
            handleUnbreakable(event);
            event.setCancelled(true);
            return;
        }

        if (isTool(currentItem) && isToolVoucher(cursorItem)) {
            handleUnbreakable(event);
            event.setCancelled(true);
        }
    }

    private void stripLegacyUuid(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.has(KEY_ITEM_TYPE, PersistentDataType.STRING) && pdc.has(KEY_UUID, PersistentDataType.STRING)) {
            pdc.remove(KEY_UUID);
            item.setItemMeta(meta);
        }
    }

    private boolean isArmor(ItemStack item) {
        return item != null && (MaterialTags.ARMOR.isTagged(item.getType())
                || (armorItemList != null && armorItemList.contains(item.getType().toString())));
    }

    private boolean isTool(ItemStack item) {
        if (item == null) return false;
        return (toolItemList != null && toolItemList.contains(item.getType().toString()))
                || MaterialTags.WOODEN_TOOLS.isTagged(item.getType())
                || MaterialTags.STONE_TOOLS.isTagged(item.getType())
                || MaterialTags.IRON_TOOLS.isTagged(item.getType())
                || MaterialTags.GOLDEN_TOOLS.isTagged(item.getType())
                || MaterialTags.DIAMOND_TOOLS.isTagged(item.getType())
                || MaterialTags.NETHERITE_TOOLS.isTagged(item.getType());
    }

    private boolean isCustomItem(ItemStack item) {
        return item != null
                && item.getItemMeta() != null
                && item.getItemMeta().getPersistentDataContainer().has(KEY_ITEM_TYPE, PersistentDataType.STRING);
    }

    private boolean isArmorVoucher(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        String val = meta.getPersistentDataContainer().get(KEY_ITEM_TYPE, PersistentDataType.STRING);
        return val != null && val.equalsIgnoreCase("armor");
    }

    private boolean isToolVoucher(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        String val = meta.getPersistentDataContainer().get(KEY_ITEM_TYPE, PersistentDataType.STRING);
        return val != null && val.equalsIgnoreCase("tool");
    }

    private void handleUnbreakable(InventoryClickEvent event) {
        ItemStack itemPiece = event.getCurrentItem();
        if (itemPiece == null) return;
        ItemMeta meta = itemPiece.getItemMeta();
        if (meta == null) return;
        if (meta.isUnbreakable()) {
            event.getWhoClicked().sendMessage(formatMM("<red>This item is already unbreakable!"));
            return;
        }
        meta.setUnbreakable(true);
        itemPiece.setItemMeta(meta);
        event.getWhoClicked().sendMessage(formatMM("<green>Successfully made item unbreakable!"));
        event.getCursor().setAmount(event.getCursor().getAmount() - 1);
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.BOOK) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.getPersistentDataContainer().has(KEY_GUIDE_BOOK, PersistentDataType.BOOLEAN)) {
            return;
        }
        for (String command : guideBookCommands) {
            if (command.startsWith("[message]")) {
                player.sendMessage(formatMM(command.replace("[message] ", "")));
            } else {
                this.plugin.getServer().dispatchCommand(
                        this.plugin.getServer().getConsoleSender(),
                        command.replace("{PLAYER}", player.getName())
                );
            }
        }
    }
}
