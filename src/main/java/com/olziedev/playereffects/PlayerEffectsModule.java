package com.olziedev.playereffects;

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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Central player polish & preferences module:
 * - Sound Effects Dialog (/soundprefs) with per-feature toggles (Teleport, Menu Clicks, DM Chime, Durability, Celebrations, Restart Chimes)
 * - Particle Effects Dialog (/particleprefs) with per-feature toggles (Teleport Sparkles, Milestone Fireworks, Others' /pp Particles, Own /pp Particles)
 * - Soft DM / Whisper chime via EssentialsX PrivateMessageSentEvent
 * - Low Durability actionbar + soft warning tick (toggleable via evergreen.durability.disabled in /preferences)
 * - First-Join cozy welcome chime & actionbar
 */
public class PlayerEffectsModule extends SpotPlugin implements Listener {

    public static final String DURABILITY_DISABLED_PERM = "evergreen.durability.disabled";
    private static final long DURABILITY_COOLDOWN_MS = 15_000L;
    private static final double FIRST_JOIN_MOVE_BLOCKS = 5.0;
    private static final float MIN_LOOK_YAW_DEG = 20.0f;
    private static final float MIN_LOOK_PITCH_DEG = 15.0f;
    private static final double MIN_JUMP_DY = 0.3;

    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    public enum SoundPref {
        TELEPORT("sound_teleport", "Teleport Chime", "Soft amethyst chime when teleporting."),
        MENU("sound_menu", "Menu Click Sounds", "Subtle click sound when clicking GUI menu items."),
        DM("sound_dm", "DM / Whisper Chime", "Soft bell chime when you receive a private message."),
        DURABILITY("sound_durability", "Low Durability Tick", "Quiet warning tick when valuable gear is nearly broken."),
        CELEBRATION("sound_celebration", "Milestone Celebrations", "Gentle chime & twinkle on rank-ups and Level 100."),
        RESTART("sound_restart", "Restart Countdown Chimes", "Soft chimes during the final 5 seconds before a restart.");

        public final String keyName;
        public final String label;
        public final String desc;

        SoundPref(String keyName, String label, String desc) {
            this.keyName = keyName;
            this.label = label;
            this.desc = desc;
        }
    }

    public enum ParticlePref {
        TELEPORT("particle_teleport", "Teleport Sparkles", "Gentle foot-level sparkles when teleporting."),
        CELEBRATION("particle_celebration", "Milestone Fireworks", "Colorful quiet particle fireworks on rank-ups & Level 100.");

        public final String keyName;
        public final String label;
        public final String desc;

        ParticlePref(String keyName, String label, String desc) {
            this.keyName = keyName;
            this.label = label;
            this.desc = desc;
        }
    }

    private static volatile PlayerEffectsModule activeInstance;

    private final Listener essDummyListener = new Listener() {};
    private final Map<String, Long> durabilityCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, PendingFirstJoinWelcome> pendingFirstJoinWelcome = new ConcurrentHashMap<>();

    private static final class PendingFirstJoinWelcome {
        volatile Location origin;
        volatile boolean ready;

        PendingFirstJoinWelcome(Location origin) {
            this.origin = origin;
            this.ready = false;
        }
    }

    @Override
    public String getName() {
        return "PlayerEffects";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        hookEssentialsPrivateMessageEvent();
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        HandlerList.unregisterAll(this);
        HandlerList.unregisterAll(essDummyListener);
        durabilityCooldowns.clear();
        pendingFirstJoinWelcome.clear();
    }

    // -------------------------------------------------------------------------
    // Public Static Preference Checks (used by TeleportEffects, MenuSounds, etc.)
    // -------------------------------------------------------------------------

    public static PlayerEffectsModule getInstance() {
        return activeInstance;
    }

    public static boolean isSoundEnabled(Player player, SoundPref pref) {
        if (player == null || pref == null) return true;
        PlayerEffectsModule inst = activeInstance;
        if (inst == null) return true;
        return inst.readBoolPref(player, pref.keyName, true);
    }

    public static boolean isParticleEnabled(Player player, ParticlePref pref) {
        if (player == null || pref == null) return true;
        PlayerEffectsModule inst = activeInstance;
        if (inst == null) return true;
        return inst.readBoolPref(player, pref.keyName, true);
    }

    private NamespacedKey prefKey(String keyName) {
        return new NamespacedKey("evergreen", keyName);
    }

    private boolean readBoolPref(Player player, String keyName, boolean def) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        Byte val = pdc.get(prefKey(keyName), PersistentDataType.BYTE);
        if (val == null) return def;
        return val == (byte) 1;
    }

    private void writeBoolPref(Player player, String keyName, boolean enabled) {
        player.getPersistentDataContainer().set(prefKey(keyName), PersistentDataType.BYTE, enabled ? (byte) 1 : (byte) 0);
    }

    // -------------------------------------------------------------------------
    // Commands: /soundprefs & /particleprefs
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String lower = event.getMessage().trim().toLowerCase(Locale.ROOT);
        if (lower.equals("/soundprefs") || lower.equals("/sounds")) {
            event.setCancelled(true);
            openSoundPrefsDialog(event.getPlayer(), false);
        } else if (lower.equals("/particleprefs")) {
            event.setCancelled(true);
            openParticlePrefsDialog(event.getPlayer(), false);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingFirstJoinWelcome.remove(uuid);
        String prefix = uuid + ":";
        durabilityCooldowns.keySet().removeIf(k -> k.startsWith(prefix));
    }

    // -------------------------------------------------------------------------
    // 1. Sound Effects Dialog (/soundprefs)
    // -------------------------------------------------------------------------

    public void openSoundPrefsDialog(Player player, boolean silent) {
        openSoundPrefsDialog(player, silent, false);
    }

    public void openSoundPrefsDialog(Player player, boolean silent, boolean fromPreferences) {
        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Sound &fPreferences";
        int headerW = Math.min(320, Math.max(130, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.NOTE_BLOCK))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Sound Effects &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fChoose which sound effects you want to hear."),
                310
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<SoundPref> sortedSounds = new ArrayList<>(List.of(SoundPref.values()));
        sortedSounds.sort((a, b) -> Integer.compare(estimateTextWidth("✔ " + b.label), estimateTextWidth("✔ " + a.label)));

        List<ActionButton> buttons = new ArrayList<>();
        for (SoundPref pref : sortedSounds) {
            boolean on = readBoolPref(player, pref.keyName, true);
            String label = on
                    ? "&#98fbcb✔ &f" + pref.label
                    : "&#ffb3b3✖ &#d4d4d4" + pref.label;
            String tip = "&#48ab76" + pref.label
                    + "\n&7" + pref.desc
                    + "\n\n&fCurrently: " + (on ? "&aEnabled" : "&cDisabled")
                    + "\n\n&#7db597Click here &fto " + (on ? "&cdisable" : "&aenable") + "&f.";

            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(260)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (!(aud instanceof Player p)) return;
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            boolean next = !readBoolPref(p, pref.keyName, true);
                            writeBoolPref(p, pref.keyName, next);
                            if (next) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.25f, 1.35f);
                            }
                            openSoundPrefsDialog(p, true, fromPreferences);
                        });
                    }, opts))
                    .build());
        }

        // Quick Toggle All button
        boolean anyOn = false;
        for (SoundPref pref : SoundPref.values()) {
            if (readBoolPref(player, pref.keyName, true)) {
                anyOn = true;
                break;
            }
        }
        final boolean targetAll = !anyOn;
        buttons.add(ActionButton.builder(color(targetAll ? "&fEnable All Sounds" : "&#d4d4d4Mute All Sounds"))
                .tooltip(color("&#7db597Click here &fto " + (targetAll ? "&aenable" : "&cmute") + " &fall sound effects."))
                .width(260)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        for (SoundPref pref : SoundPref.values()) {
                            writeBoolPref(p, pref.keyName, targetAll);
                        }
                        if (targetAll) {
                            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.25f, 1.35f);
                        }
                        openSoundPrefsDialog(p, true, fromPreferences);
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
                .type(DialogType.multiAction(buttons, exitBtn, 1)));

        if (!silent && isSoundEnabled(player, SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // 2. Particle Effects Dialog (/particleprefs)
    // -------------------------------------------------------------------------

    public void openParticlePrefsDialog(Player player, boolean silent) {
        openParticlePrefsDialog(player, silent, false);
    }

    public void openParticlePrefsDialog(Player player, boolean silent, boolean fromPreferences) {
        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Particle &fPreferences";
        int headerW = Math.min(320, Math.max(130, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.AMETHYST_SHARD))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());
        bodies.add(DialogBody.plainMessage(color("&8• &#48ab76Particle Effects &8•"), 320));

        bodies.add(DialogBody.plainMessage(
                color("&fChoose which particle effects you want to see."),
                310
        ));

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        List<ParticlePref> sortedParticles = new ArrayList<>(List.of(ParticlePref.values()));
        sortedParticles.sort((a, b) -> Integer.compare(estimateTextWidth("✔ " + b.label), estimateTextWidth("✔ " + a.label)));

        List<ActionButton> buttons = new ArrayList<>();

        for (ParticlePref pref : sortedParticles) {
            boolean on = readBoolPref(player, pref.keyName, true);
            String label = on
                    ? "&#98fbcb✔ &f" + pref.label
                    : "&#ffb3b3✖ &#d4d4d4" + pref.label;
            String tip = "&#48ab76" + pref.label
                    + "\n&7" + pref.desc
                    + "\n\n&fCurrently: " + (on ? "&aVisible" : "&cHidden")
                    + "\n\n&#7db597Click here &fto " + (on ? "&chide" : "&ashow") + "&f.";

            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(260)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (!(aud instanceof Player p)) return;
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            boolean next = !readBoolPref(p, pref.keyName, true);
                            writeBoolPref(p, pref.keyName, next);
                            if (isSoundEnabled(p, SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.35f);
                            }
                            openParticlePrefsDialog(p, true, fromPreferences);
                        });
                    }, opts))
                    .build());
        }

        // PlayerParticles integration: Others' /pp particles & Own /pp particles
        Boolean canSeeOthers = getPlayerParticlesVisibility(player, false);
        if (canSeeOthers != null) {
            boolean on = canSeeOthers;
            String label = on
                    ? "&#98fbcb✔ &fOthers' Player Particles (/pp)"
                    : "&#ffb3b3✖ &#d4d4d4Others' Player Particles (/pp)";
            String tip = "&#48ab76Others' Player Particles"
                    + "\n&7Controls whether you see other players' /pp particle effects."
                    + "\n\n&fCurrently: " + (on ? "&aVisible" : "&cHidden")
                    + "\n\n&#7db597Click here &fto " + (on ? "&chide" : "&ashow") + "&f.";
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(260)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (!(aud instanceof Player p)) return;
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            togglePlayerParticlesVisibility(p, false);
                            if (isSoundEnabled(p, SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.35f);
                            }
                            openParticlePrefsDialog(p, true, fromPreferences);
                        });
                    }, opts))
                    .build());
        }

        Boolean canSeeSelf = getPlayerParticlesVisibility(player, true);
        if (canSeeSelf != null) {
            boolean on = canSeeSelf;
            String label = on
                    ? "&#98fbcb✔ &fYour Own Player Particles (/pp)"
                    : "&#ffb3b3✖ &#d4d4d4Your Own Player Particles (/pp)";
            String tip = "&#48ab76Your Own Player Particles"
                    + "\n&7Controls whether you see your own /pp effects (others still see them)."
                    + "\n\n&fCurrently: " + (on ? "&aVisible" : "&cHidden")
                    + "\n\n&#7db597Click here &fto " + (on ? "&chide" : "&ashow") + "&f.";
            buttons.add(ActionButton.builder(color(label))
                    .tooltip(color(tip))
                    .width(260)
                    .action(DialogAction.customClick((res, aud) -> {
                        if (!(aud instanceof Player p)) return;
                        Bukkit.getScheduler().runTask(this.plugin, () -> {
                            togglePlayerParticlesVisibility(p, true);
                            if (isSoundEnabled(p, SoundPref.MENU)) {
                                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.35f);
                            }
                            openParticlePrefsDialog(p, true, fromPreferences);
                        });
                    }, opts))
                    .build());
        }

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
                .type(DialogType.multiAction(buttons, exitBtn, 1)));

        if (!silent && isSoundEnabled(player, SoundPref.MENU)) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.3f);
        }
        player.showDialog(dialog);
    }

    private Boolean getPlayerParticlesVisibility(Player player, boolean self) {
        try {
            Plugin pp = Bukkit.getPluginManager().getPlugin("PlayerParticles");
            if (pp == null || !pp.isEnabled()) return null;
            Class<?> apiCls = Class.forName("dev.esophose.playerparticles.api.PlayerParticlesAPI", true, pp.getClass().getClassLoader());
            Object api = apiCls.getMethod("getInstance").invoke(null);
            if (api == null) return null;
            Object pPlayer = apiCls.getMethod("getPPlayer", Player.class).invoke(api, player);
            if (pPlayer == null) return null;
            String method = self ? "canSeeOwnParticles" : "canSeeParticles";
            return (Boolean) pPlayer.getClass().getMethod(method).invoke(pPlayer);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void togglePlayerParticlesVisibility(Player player, boolean self) {
        try {
            Plugin pp = Bukkit.getPluginManager().getPlugin("PlayerParticles");
            if (pp == null || !pp.isEnabled()) return;
            Class<?> apiCls = Class.forName("dev.esophose.playerparticles.api.PlayerParticlesAPI", true, pp.getClass().getClassLoader());
            Object api = apiCls.getMethod("getInstance").invoke(null);
            if (api == null) return;
            Object pPlayer = apiCls.getMethod("getPPlayer", Player.class).invoke(api, player);
            if (pPlayer == null) return;

            String getterName = self ? "canSeeOwnParticles" : "canSeeParticles";
            boolean currentlyVisible = (Boolean) pPlayer.getClass().getMethod(getterName).invoke(pPlayer);
            // PlayerParticlesAPI boolean parameter means `hidden` (true = hide, false = show)
            boolean setHidden = currentlyVisible;

            String toggleMethodName = self ? "togglePlayerParticleSelfVisibility" : "togglePlayerParticleVisibility";
            Method toggle = apiCls.getMethod(toggleMethodName, Player.class, boolean.class);
            toggle.invoke(api, player, setHidden);
        } catch (Throwable t) {
            getLogger().warn("[PlayerEffects] Failed toggling PlayerParticles visibility: " + t.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // 3. Soft DM / Whisper Chime (EssentialsX PrivateMessageSentEvent)
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void hookEssentialsPrivateMessageEvent() {
        try {
            Plugin ess = Bukkit.getPluginManager().getPlugin("Essentials");
            if (ess == null || !ess.isEnabled()) return;
            Class<? extends Event> evCls = (Class<? extends Event>) Class.forName(
                    "net.ess3.api.events.PrivateMessageSentEvent", true, ess.getClass().getClassLoader());

            EventExecutor executor = (listener, event) -> {
                if (!evCls.isInstance(event)) return;
                try {
                    Object resp = evCls.getMethod("getResponse").invoke(event);
                    if (resp == null || !resp.toString().equals("SUCCESS")) return;

                    Object sender = evCls.getMethod("getSender").invoke(event);
                    Object recipient = evCls.getMethod("getRecipient").invoke(event);
                    if (recipient == null) return;

                    UUID senderUuid = extractRecipientUuid(sender);
                    UUID recipientUuid = extractRecipientUuid(recipient);
                    if (recipientUuid == null || recipientUuid.equals(senderUuid)) return;

                    Player target = Bukkit.getPlayer(recipientUuid);
                    if (target == null || !target.isOnline()) return;
                    if (!isSoundEnabled(target, SoundPref.DM)) return;

                    target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.22f, 1.35f);
                } catch (Throwable ignored) {}
            };

            Bukkit.getPluginManager().registerEvent(evCls, essDummyListener, EventPriority.MONITOR, executor, this.plugin, true);
        } catch (Throwable t) {
            getLogger().warn("[PlayerEffects] Could not hook Essentials PrivateMessageSentEvent: " + t.getMessage());
        }
    }

    private static UUID extractRecipientUuid(Object recipient) {
        if (recipient == null) return null;
        try {
            Object uuid = recipient.getClass().getMethod("getUUID").invoke(recipient);
            if (uuid instanceof UUID u) return u;
        } catch (Throwable ignored) {}
        try {
            Object base = recipient.getClass().getMethod("getBase").invoke(recipient);
            if (base instanceof Player p) return p.getUniqueId();
        } catch (Throwable ignored) {}
        return null;
    }

    // -------------------------------------------------------------------------
    // 4. Low Durability Warning (Toggleable via /preferences)
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemDamage(PlayerItemDamageEvent event) {
        Player player = event.getPlayer();
        if (player.isPermissionSet(DURABILITY_DISABLED_PERM) && player.hasPermission(DURABILITY_DISABLED_PERM)) {
            return;
        }

        ItemStack item = event.getItem();
        if (!isValuableGear(item)) return;

        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof Damageable damageable) || meta.isUnbreakable()) return;

        int maxDurability = damageable.hasMaxDamage()
                ? damageable.getMaxDamage()
                : item.getType().getMaxDurability();
        if (maxDurability <= 0) return;

        int newDamage = damageable.getDamage() + event.getDamage();
        int remaining = maxDurability - newDamage;
        if (remaining <= 0) return;

        double pct = (double) remaining / (double) maxDurability;
        if (pct > 0.10 && remaining > 15) return;

        String cdKey = player.getUniqueId() + ":" + item.getType().name();
        long now = System.currentTimeMillis();
        Long last = durabilityCooldowns.get(cdKey);
        if (last != null && (now - last) < DURABILITY_COOLDOWN_MS && remaining > 5) {
            return;
        }
        durabilityCooldowns.put(cdKey, now);

        String itemName = formatItemName(item);
        String colorCode = remaining <= 10 ? "&#ff5555" : "&#ffaa55";
        player.sendActionBar(color("&8» " + colorCode + "Low Durability! &f" + itemName + " &7(" + colorCode + remaining + "&7 left)"));

        if (isSoundEnabled(player, SoundPref.DURABILITY)) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.22f, remaining <= 10 ? 0.6f : 0.75f);
        }
    }

    private static boolean isValuableGear(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        String name = item.getType().name();
        if (name.startsWith("NETHERITE_") || name.startsWith("DIAMOND_")) return true;
        if (item.getType() == Material.ELYTRA || item.getType() == Material.TRIDENT || item.getType() == Material.MACE) {
            return true;
        }
        // Enchanted bows, crossbows, fishing rods, shears, brush, shield
        if (item.hasItemMeta() && item.getItemMeta().hasEnchants()) {
            return name.equals("BOW") || name.equals("CROSSBOW") || name.equals("FISHING_ROD")
                    || name.equals("SHEARS") || name.equals("SHIELD") || name.equals("BRUSH");
        }
        return false;
    }

    private static String formatItemName(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().displayName());
            if (plain != null && !plain.isBlank()) return plain.trim();
        }
        String[] parts = item.getType().name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // 5. First-Join Cozy Welcome (triggers after moving 5 blocks from spawn)
    // -------------------------------------------------------------------------

    @EventHandler
    public void onFirstJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.hasPlayedBefore()) return;
        UUID uuid = player.getUniqueId();

        // Anchor origin 10 ticks after join so any spawn teleport settles before tracking movement
        PendingFirstJoinWelcome pending = new PendingFirstJoinWelcome(player.getLocation().clone());
        pendingFirstJoinWelcome.put(uuid, pending);
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            PendingFirstJoinWelcome cur = pendingFirstJoinWelcome.get(uuid);
            if (cur == pending && player.isOnline()) {
                cur.origin = player.getLocation().clone();
                cur.ready = true;
            }
        }, 10L);
    }

    private void triggerPendingCozyWelcome(Player player) {
        if (player == null || pendingFirstJoinWelcome.isEmpty()) return;
        PendingFirstJoinWelcome pending = pendingFirstJoinWelcome.remove(player.getUniqueId());
        if (pending != null && player.isOnline()) {
            sendCozyWelcome(player);
        }
    }

    private static float wrappedAngleDelta(float a, float b) {
        float diff = Math.abs(a - b) % 360.0f;
        return diff > 180.0f ? 360.0f - diff : diff;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFirstJoinMove(PlayerMoveEvent event) {
        if (pendingFirstJoinWelcome.isEmpty()) return;
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        PendingFirstJoinWelcome pending = pendingFirstJoinWelcome.get(uuid);
        if (pending == null || !pending.ready) return;

        Location to = event.getTo();
        if (to == null) return;
        Location from = event.getFrom();
        Location origin = pending.origin;

        boolean verified = false;
        if (origin == null || origin.getWorld() != to.getWorld()) {
            verified = true;
        } else {
            double dx = to.getX() - origin.getX();
            double dz = to.getZ() - origin.getZ();
            if ((dx * dx + dz * dz) >= (FIRST_JOIN_MOVE_BLOCKS * FIRST_JOIN_MOVE_BLOCKS)) {
                verified = true;
            }
            if (!verified) {
                float dYaw = wrappedAngleDelta(to.getYaw(), origin.getYaw());
                float dPitch = Math.abs(to.getPitch() - origin.getPitch());
                if (dYaw >= MIN_LOOK_YAW_DEG || dPitch >= MIN_LOOK_PITCH_DEG) {
                    verified = true;
                }
            }
            if (!verified && (to.getY() - from.getY()) > MIN_JUMP_DY) {
                verified = true;
            }
        }

        if (verified && pendingFirstJoinWelcome.remove(uuid, pending)) {
            sendCozyWelcome(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFirstJoinChat(AsyncPlayerChatEvent event) {
        if (pendingFirstJoinWelcome.isEmpty()) return;
        UUID uuid = event.getPlayer().getUniqueId();
        if (!pendingFirstJoinWelcome.containsKey(uuid)) return;
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) triggerPendingCozyWelcome(p);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFirstJoinCommand(PlayerCommandPreprocessEvent event) {
        if (pendingFirstJoinWelcome.isEmpty()) return;
        triggerPendingCozyWelcome(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFirstJoinInteract(PlayerInteractEvent event) {
        if (pendingFirstJoinWelcome.isEmpty() || event.getAction() == Action.PHYSICAL) return;
        triggerPendingCozyWelcome(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFirstJoinSneak(PlayerToggleSneakEvent event) {
        if (pendingFirstJoinWelcome.isEmpty() || !event.isSneaking()) return;
        triggerPendingCozyWelcome(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFirstJoinHotbar(PlayerItemHeldEvent event) {
        if (pendingFirstJoinWelcome.isEmpty()) return;
        triggerPendingCozyWelcome(event.getPlayer());
    }

    private void sendCozyWelcome(Player p) {
        UUID uuid = p.getUniqueId();
        Component bar = color("&#48ab76Welcome to Evergreen! &fUse &#7db597/guide &fto get started");
        p.sendActionBar(bar);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.45f, 1.0f);

        // Second soft harmony note 5 ticks later
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p2 = Bukkit.getPlayer(uuid);
            if (p2 != null && p2.isOnline()) {
                p2.playSound(p2.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.4f, 1.25f);
            }
        }, 5L);

        // Refresh actionbar once 2s later so it stays legible for ~4.5s total
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            Player p3 = Bukkit.getPlayer(uuid);
            if (p3 != null && p3.isOnline()) {
                p3.sendActionBar(bar);
            }
        }, 40L);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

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
