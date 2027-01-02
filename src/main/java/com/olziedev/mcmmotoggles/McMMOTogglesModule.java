package com.olziedev.mcmmotoggles;

import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.preferences.PreferencesDialogModule;
import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Per-player mcMMO ability & drop toggles via Paper 26.3 Dialog (/mcmmoprefs).
 * Hooks mcMMO's cancellable Bukkit events via reflection (no mcMMO fork needed):
 * - Excavation Treasure Drops (keeps XP, skips clutter drops)
 * - Bonus Block Drops (Mining, Herbalism, Woodcutting double/triple drops)
 * - Green Thumb Auto-Replant (and Shroom Thumb)
 * - Hylian Luck Drops
 * - Fishing Treasures & Extra Drops
 * - Individual Right-Click Super Abilities (Tree Feller, Giga Drill Breaker, Super Breaker,
 *   Green Terra, Blast Mining, Combat Abilities)
 */
public class McMMOTogglesModule extends SpotPlugin implements Listener {

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    public enum AbilityPref {
        EXCAVATION_TREASURE("mcmmo_excavation_treasure", "Excavation Drops",
                "Random digging treasures (name tags, soul sand, diamonds, etc.). You still keep Excavation XP."),
        BONUS_DROPS("mcmmo_bonus_drops", "Bonus Block Drops",
                "Double & triple drops from Mining, Herbalism, and Woodcutting."),
        GREEN_THUMB("mcmmo_green_thumb", "Green Thumb",
                "Auto-replanting crops from your inventory and moss conversion."),
        HYLIAN_LUCK("mcmmo_hylian_luck", "Hylian Luck Drops",
                "Random treasure drops from breaking flowers, pots & bushes with a sword."),
        FISHING_DROPS("mcmmo_fishing_drops", "Fishing Treasures",
                "Extra fish and mcMMO treasure drops while fishing."),
        TREE_FELLER("mcmmo_tree_feller", "Tree Feller",
                "Right-click axe ability that fells whole trees at once."),
        GIGA_DRILL("mcmmo_giga_drill", "Giga Drill Breaker",
                "Right-click shovel ability for instant digging speed."),
        SUPER_BREAKER("mcmmo_super_breaker", "Super Breaker",
                "Right-click pickaxe ability for instant mining speed."),
        GREEN_TERRA("mcmmo_green_terra", "Green Terra",
                "Right-click hoe ability for bonus herbalism drops & moss."),
        BLAST_MINING("mcmmo_blast_mining", "Blast Mining",
                "Right-click TNT detonation with flint & steel."),
        COMBAT_ABILITIES("mcmmo_combat_abilities", "Combat Abilities",
                "Right-click Serrated Strikes, Skull Splitter & Berserk.");

        public final String keyName;
        public final String label;
        public final String desc;

        AbilityPref(String keyName, String label, String desc) {
            this.keyName = keyName;
            this.label = label;
            this.desc = desc;
        }
    }

    private static final String EXCAVATION_TREASURE_META = "mcMMO: Excavation Treasure Roll";

    private static volatile McMMOTogglesModule activeInstance;
    private final Listener mcmmoDummyListener = new Listener() {};
    private volatile Plugin mcmmoPlugin;
    private volatile Method mcmmoGetPlayerMethod;
    private volatile Method mcmmoGetExcavationManagerMethod;
    private volatile Method mcmmoRollTreasureDropsMethod;

    @Override
    public String getName() {
        return "McMMOToggles";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        hookMcMMOEvents();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(mcmmoDummyListener);
    }

    public static McMMOTogglesModule getInstance() {
        return activeInstance;
    }

    public boolean isEnabled(Player player, AbilityPref pref) {
        if (player == null || pref == null) return true;
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        Byte val = pdc.get(new NamespacedKey("evergreen", pref.keyName), PersistentDataType.BYTE);
        return val == null || val == (byte) 1;
    }

    public boolean toggle(Player player, AbilityPref pref) {
        boolean next = !isEnabled(player, pref);
        setEnabled(player, pref, next);
        return next;
    }

    public static AbilityPref parsePref(String name) {
        if (name == null || name.isBlank()) return null;
        try {
            return AbilityPref.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void setEnabled(Player player, AbilityPref pref, boolean enabled) {
        player.getPersistentDataContainer().set(
                new NamespacedKey("evergreen", pref.keyName),
                PersistentDataType.BYTE,
                enabled ? (byte) 1 : (byte) 0
        );
    }

    // -------------------------------------------------------------------------
    // mcMMO Event Hooks (Reflection — zero compile-time dependency)
    // -------------------------------------------------------------------------

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if ("mcMMO".equals(event.getPlugin().getName())) {
            hookMcMMOEvents();
        }
    }

    private void hookMcMMOEvents() {
        HandlerList.unregisterAll(mcmmoDummyListener);
        this.mcmmoPlugin = null;
        this.mcmmoGetPlayerMethod = null;
        this.mcmmoGetExcavationManagerMethod = null;
        this.mcmmoRollTreasureDropsMethod = null;

        Plugin mcmmo = Bukkit.getPluginManager().getPlugin("mcMMO");
        if (mcmmo == null || !mcmmo.isEnabled()) {
            getLogger().warn("[McMMOToggles] mcMMO not found; ability toggles idle.");
            return;
        }
        this.mcmmoPlugin = mcmmo;
        ClassLoader cl = mcmmo.getClass().getClassLoader();

        // Cache reflection handles for mcMMO 2.3+'s Excavation Treasure path
        // (mcMMO 2.3 attaches "mcMMO: Excavation Treasure Roll" in BlockBreakEvent MONITOR
        //  and spawns drops directly in BlockDropItemEvent LOWEST without firing McMMOItemSpawnEvent)
        try {
            Class<?> userMgrCls = Class.forName("com.gmail.nossr50.util.player.UserManager", true, cl);
            Class<?> mmoPlayerCls = Class.forName("com.gmail.nossr50.datatypes.player.McMMOPlayer", true, cl);
            Class<?> excavMgrCls = Class.forName("com.gmail.nossr50.skills.excavation.ExcavationManager", true, cl);
            this.mcmmoGetPlayerMethod = userMgrCls.getMethod("getPlayer", Player.class);
            this.mcmmoGetExcavationManagerMethod = mmoPlayerCls.getMethod("getExcavationManager");
            this.mcmmoRollTreasureDropsMethod = excavMgrCls.getMethod("rollAndCollectTreasureDrops", Block.class, Material.class);
        } catch (Throwable t) {
            getLogger().warn("[McMMOToggles] Could not cache mcMMO ExcavationManager handles (XP-only fallback disabled): " + t.getMessage());
        }

        // 0. BlockBreakEvent MONITOR (registered AFTER mcMMO's BlockListener.onBlockBreak MONITOR)
        // Strips mcMMO's "mcMMO: Excavation Treasure Roll" metadata before BlockDropItemEvent fires,
        // preventing clutter drops while still rolling & awarding Excavation treasure XP / XP orbs.
        Bukkit.getPluginManager().registerEvent(
                BlockBreakEvent.class,
                mcmmoDummyListener,
                EventPriority.MONITOR,
                (listener, event) -> {
                    if (event instanceof BlockBreakEvent bbe) {
                        handleExcavationTreasureIntercept(bbe);
                    }
                },
                this.plugin,
                true
        );

        // 1. McMMOItemSpawnEvent (Excavation treasures legacy/API path, Hylian Luck, Bonus drops, Fishing extras)
        registerMcMMOEvent(cl, "com.gmail.nossr50.events.items.McMMOItemSpawnEvent", event -> {
            Player player = invokePlayer(event, "getPlayer");
            if (player == null) return;
            Object reasonObj = invokeNoArg(event, "getItemSpawnReason");
            if (reasonObj == null) return;
            String reason = reasonObj.toString();

            AbilityPref pref = switch (reason) {
                case "EXCAVATION_TREASURE" -> AbilityPref.EXCAVATION_TREASURE;
                case "HYLIAN_LUCK_TREASURE" -> AbilityPref.HYLIAN_LUCK;
                case "BONUS_DROPS", "BLAST_MINING_ORES_BONUS_DROP" -> AbilityPref.BONUS_DROPS;
                case "FISHING_EXTRA_FISH", "FISHING_SHAKE_TREASURE" -> AbilityPref.FISHING_DROPS;
                default -> null;
            };
            if (pref != null && !isEnabled(player, pref) && event instanceof Cancellable c) {
                c.setCancelled(true);
            }
        });

        // 2. McMMOModifyBlockDropItemEvent (Mining / Herbalism / Woodcutting bonus block drops)
        registerMcMMOEvent(cl, "com.gmail.nossr50.events.items.McMMOModifyBlockDropItemEvent", event -> {
            Player player = invokePlayer(event, "getPlayer");
            if (player != null && !isEnabled(player, AbilityPref.BONUS_DROPS) && event instanceof Cancellable c) {
                c.setCancelled(true);
            }
        });

        // 3. McMMOPlayerFishingTreasureEvent (mcMMO fishing treasure loot)
        registerMcMMOEvent(cl, "com.gmail.nossr50.events.skills.fishing.McMMOPlayerFishingTreasureEvent", event -> {
            Player player = invokePlayer(event, "getPlayer");
            if (player != null && !isEnabled(player, AbilityPref.FISHING_DROPS) && event instanceof Cancellable c) {
                c.setCancelled(true);
            }
        });

        // 4. SubSkillEvent / SubSkillBlockEvent (Green Thumb & Shroom Thumb)
        registerMcMMOEvent(cl, "com.gmail.nossr50.events.skills.secondaryabilities.SubSkillEvent", event -> {
            Player player = invokePlayer(event, "getPlayer");
            if (player == null) return;
            Object subSkill = invokeNoArg(event, "getSubSkillType");
            if (subSkill == null) return;
            String name = subSkill.toString();
            if ((name.equals("HERBALISM_GREEN_THUMB") || name.equals("HERBALISM_SHROOM_THUMB"))
                    && !isEnabled(player, AbilityPref.GREEN_THUMB)
                    && event instanceof Cancellable c) {
                c.setCancelled(true);
            }
        });

        // 5. McMMOPlayerAbilityActivateEvent (Active right-click super abilities)
        registerMcMMOEvent(cl, "com.gmail.nossr50.events.skills.abilities.McMMOPlayerAbilityActivateEvent", event -> {
            Player player = invokePlayer(event, "getPlayer");
            if (player == null) return;
            Object abilityObj = invokeNoArg(event, "getAbility");
            if (abilityObj == null) return;
            String ability = abilityObj.toString();

            AbilityPref pref = switch (ability) {
                case "TREE_FELLER" -> AbilityPref.TREE_FELLER;
                case "GIGA_DRILL_BREAKER" -> AbilityPref.GIGA_DRILL;
                case "SUPER_BREAKER" -> AbilityPref.SUPER_BREAKER;
                case "GREEN_TERRA" -> AbilityPref.GREEN_TERRA;
                case "BLAST_MINING" -> AbilityPref.BLAST_MINING;
                case "SERRATED_STRIKES", "SKULL_SPLITTER", "BERSERK" -> AbilityPref.COMBAT_ABILITIES;
                default -> null;
            };
            if (pref != null && !isEnabled(player, pref) && event instanceof Cancellable c) {
                c.setCancelled(true);
            }
        });
    }

    private void handleExcavationTreasureIntercept(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (isEnabled(player, AbilityPref.EXCAVATION_TREASURE)) return;

        Block block = event.getBlock();
        if (!block.hasMetadata(EXCAVATION_TREASURE_META)) return;

        Plugin mcmmo = this.mcmmoPlugin;
        if (mcmmo == null || !mcmmo.isEnabled()) return;

        Material originalMaterial = null;
        List<MetadataValue> meta = block.getMetadata(EXCAVATION_TREASURE_META);
        if (!meta.isEmpty() && meta.get(0).value() instanceof Material mat) {
            originalMaterial = mat;
        }

        // Strip metadata before BlockDropItemEvent so mcMMO does not drop treasure items into the world.
        block.removeMetadata(EXCAVATION_TREASURE_META, mcmmo);

        // Still roll & award Excavation Archaeology treasure XP + XP orbs (discarding the returned drops).
        if (originalMaterial != null && event.isDropItems()) {
            Method getPlayer = this.mcmmoGetPlayerMethod;
            Method getExcavMgr = this.mcmmoGetExcavationManagerMethod;
            Method rollDrops = this.mcmmoRollTreasureDropsMethod;
            if (getPlayer != null && getExcavMgr != null && rollDrops != null) {
                try {
                    Object mmoPlayer = getPlayer.invoke(null, player);
                    if (mmoPlayer != null) {
                        Object excavMgr = getExcavMgr.invoke(mmoPlayer);
                        if (excavMgr != null) {
                            rollDrops.invoke(excavMgr, block, originalMaterial);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void registerMcMMOEvent(ClassLoader cl, String className, java.util.function.Consumer<Event> handler) {
        try {
            Class<? extends Event> evCls = (Class<? extends Event>) Class.forName(className, true, cl);
            EventExecutor exec = (listener, event) -> {
                if (evCls.isInstance(event)) {
                    try {
                        handler.accept(event);
                    } catch (Throwable ignored) {}
                }
            };
            Bukkit.getPluginManager().registerEvent(evCls, mcmmoDummyListener, EventPriority.HIGH, exec, this.plugin, true);
        } catch (Throwable t) {
            getLogger().warn("[McMMOToggles] Could not hook " + className + ": " + t.getMessage());
        }
    }

    private static Object invokeNoArg(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Player invokePlayer(Object target, String method) {
        Object o = invokeNoArg(target, method);
        return (o instanceof Player p) ? p : null;
    }

    // -------------------------------------------------------------------------
    // Command & Dialog
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/mcmmoprefs") || lower.equals("/mcmmotoggles")) {
            event.setCancelled(true);
            openDialog(event.getPlayer(), false, false);
        }
    }

    public void openDialog(Player player, boolean silent, boolean fromPreferences) {
        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76mcMMO &fAbility Toggles";
        int headerW = Math.min(320, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.DIAMOND_SHOVEL))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76mcMMO Abilities &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fToggle individual mcMMO drops and right-click abilities without losing XP."),
                320
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<AbilityPref> sortedPrefs = new ArrayList<>(List.of(AbilityPref.values()));
        sortedPrefs.sort((a, b) -> Integer.compare(estimateTextWidth("✔ " + b.label), estimateTextWidth("✔ " + a.label)));

        List<ActionButton> buttons = new ArrayList<>();
        for (AbilityPref pref : sortedPrefs) {
            boolean on = isEnabled(player, pref);
            String label = on
                    ? "&#98fbcb✔ &f" + pref.label
                    : "&#ffb3b3✖ &#d4d4d4" + pref.label;
            String tip = "&#48ab76" + pref.label
                    + "\n&7" + pref.desc
                    + "\n\n&fCurrently: " + (on ? "&aEnabled" : "&cDisabled")
                    + "\n\n&#7db597Click here &fto " + (on ? "&cdisable" : "&aenable") + "&f.";

            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(152)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (!(aud instanceof Player p)) return;
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            boolean next = !isEnabled(p, pref);
                            setEnabled(p, pref, next);
                            if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, next ? 1.35f : 1.05f);
                            }
                            openDialog(p, true, fromPreferences);
                        });
                    }, opts))
                    .build());
        }

        // Toggle All button (balances the 11 items into an even 12-button 2-col grid!)
        boolean anyOff = false;
        for (AbilityPref pref : AbilityPref.values()) {
            if (!isEnabled(player, pref)) {
                anyOff = true;
                break;
            }
        }
        final boolean targetAll = anyOff;
        buttons.add(ActionButton.builder(color(targetAll ? "&fEnable All" : "&#d4d4d4Disable All"))
                .tooltip(color("&#7db597Click here &fto " + (targetAll ? "&aenable" : "&cdisable") + " &fall mcMMO ability toggles."))
                .width(152)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        for (AbilityPref pref : AbilityPref.values()) {
                            setEnabled(p, pref, targetAll);
                        }
                        if (PlayerEffectsModule.isSoundEnabled(p, PlayerEffectsModule.SoundPref.MENU)) {
                            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, targetAll ? 1.35f : 1.05f);
                        }
                        openDialog(p, true, fromPreferences);
                    });
                }, opts))
                .build());

        ActionButton exitBtn = fromPreferences
                ? ActionButton.builder(color("&#b8f2d0« &fBack to Preferences"))
                        .tooltip(color("&#7db597Click here &fto return to Preferences."))
                        .width(160)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, () -> {
                                    PreferencesDialogModule prefs = PreferencesDialogModule.getInstance();
                                    if (prefs != null) prefs.openDialog(p, true);
                                    else p.closeDialog();
                                });
                            }
                        }, opts))
                        .build()
                : ActionButton.builder(color("&#ffb3b3Close"))
                        .tooltip(color("&#7db597Click here &fto close this menu."))
                        .width(120)
                        .action(DialogAction.customClick((res, aud) -> {
                            if (aud instanceof Player p) {
                                Bukkit.getScheduler().runTask(this.plugin, p::closeDialog);
                            } else {
                                aud.closeDialog();
                            }
                        }, opts))
                        .build();

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.empty())
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .build())
                .type(DialogType.multiAction(buttons, exitBtn, 2)));

        if (!silent && PlayerEffectsModule.isSoundEnabled(player, PlayerEffectsModule.SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private static ItemStack makeGlowingIcon(Material mat) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static int estimateTextWidth(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String cleaned = HEX_AMP_PATTERN.matcher(raw).replaceAll("");
        cleaned = cleaned.replaceAll("(?i)[&\u00A7][0-9a-fk-or]", "");
        String plain = PlainTextComponentSerializer.plainText().serialize(color(cleaned));
        int w = 0;
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            w += switch (c) {
                case 'i', '!', '.', ',', ':', ';', '|' -> 2;
                case '\'', 'l', '`' -> 3;
                case 'I', 't', ' ', '[', ']' -> 4;
                case '"', '*', '(', ')', '{', '}', '<', '>', 'f', 'k' -> 5;
                default -> 6;
            };
        }
        return w;
    }

    private static Component color(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.contains("<") && raw.contains(">") && !raw.contains("&")) {
            return MINI.deserialize(raw);
        }
        return LEGACY.deserialize(raw);
    }
}
