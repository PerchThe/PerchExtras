package com.olziedev.discordverify;

import com.olziedev.spotextras.api.SpotPlugin;
import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.dependencies.jda.api.EmbedBuilder;
import github.scarsz.discordsrv.dependencies.jda.api.JDA;
import github.scarsz.discordsrv.dependencies.jda.api.entities.Emoji;
import github.scarsz.discordsrv.dependencies.jda.api.entities.Member;
import github.scarsz.discordsrv.dependencies.jda.api.entities.TextChannel;
import github.scarsz.discordsrv.dependencies.jda.api.entities.User;
import github.scarsz.discordsrv.dependencies.jda.api.events.interaction.ButtonClickEvent;
import github.scarsz.discordsrv.dependencies.jda.api.events.interaction.SelectionMenuEvent;
import github.scarsz.discordsrv.dependencies.jda.api.hooks.ListenerAdapter;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.InteractionHook;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.ActionRow;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.Button;
import github.scarsz.discordsrv.dependencies.jda.api.interactions.components.selections.SelectionMenu;
import github.scarsz.discordsrv.objects.managers.AccountLinkManager;
import github.scarsz.discordsrv.util.DiscordUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1-Click Discord <-> Minecraft Verification via DiscordSRV + Paper 26.3 Dialogs.
 * - Posts an Evergreen embed with a "Link Minecraft Account" button in #verify.
 * - Auto-matches if Discord username/nickname matches an online unlinked player (true 1-click),
 *   or shows an ephemeral dropdown of online unlinked players (2 clicks, zero typing/codes).
 * - Pops up a native Paper 26.3 Confirmation Dialog in-game (Confirm Link / Deny).
 * - Calls DiscordSRV AccountLinkManager.link() on Confirm (syncs roles, ranks, & rewards).
 */
public class DiscordVerifyModule extends SpotPlugin {

    private static final String FALLBACK_VERIFY_CHANNEL_ID = "1093879678487494656";
    private static final String BTN_START_ID = "evergreen_verify:start";
    private static final String MENU_PICK_ID = "evergreen_verify:pick";

    private static final long COOLDOWN_MS = 20_000L;
    private static final long DENY_BLOCK_MS = 5L * 60_000L;
    private static final long REQUEST_TTL_MS = 60_000L;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static volatile DiscordVerifyModule instance;

    private final Map<String, Long> discordCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> targetCooldowns = new ConcurrentHashMap<>();
    private final Map<String, Long> denyBlocks = new ConcurrentHashMap<>();
    private final Map<UUID, PendingLink> pendingByTarget = new ConcurrentHashMap<>();

    private final AtomicBoolean jdaHooked = new AtomicBoolean(false);
    private volatile JDA hookedJda;
    private volatile ListenerAdapter jdaListener;
    private BukkitTask hookRetryTask;

    private record PendingLink(
            String discordId,
            String discordTag,
            String discordDisplay,
            UUID targetUuid,
            String targetName,
            long expiresAtMs,
            @Nullable InteractionHook hook
    ) {}

    public static @Nullable DiscordVerifyModule getInstance() {
        return instance;
    }

    @Override
    public String getName() {
        return "DiscordVerify";
    }

    @Override
    public void onEnable() {
        instance = this;
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) {
            getLogger().warn("[DiscordVerify] DiscordSRV not enabled; 1-click verification inactive.");
            return;
        }
        tryAttachJda();
        if (!jdaHooked.get()) {
            this.hookRetryTask = Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
                if (tryAttachJda() && hookRetryTask != null) {
                    hookRetryTask.cancel();
                    hookRetryTask = null;
                }
            }, 20L, 40L);
        }
    }

    @Override
    public void onDisable() {
        if (hookRetryTask != null) {
            hookRetryTask.cancel();
            hookRetryTask = null;
        }
        if (hookedJda != null && jdaListener != null) {
            try {
                hookedJda.removeEventListener(jdaListener);
            } catch (Throwable ignored) {}
        }
        hookedJda = null;
        jdaListener = null;
        jdaHooked.set(false);
        pendingByTarget.clear();
        discordCooldowns.clear();
        targetCooldowns.clear();
        denyBlocks.clear();
        if (instance == this) {
            instance = null;
        }
    }

    private boolean tryAttachJda() {
        if (jdaHooked.get()) return true;
        try {
            DiscordSRV srv = DiscordSRV.getPlugin();
            if (srv == null) return false;
            JDA jda = srv.getJda();
            if (jda == null) return false;

            ListenerAdapter listener = new VerifyJdaListener();
            jda.addEventListener(listener);
            this.hookedJda = jda;
            this.jdaListener = listener;
            this.jdaHooked.set(true);
            getLogger().info("[DiscordVerify] Hooked into DiscordSRV JDA for 1-click verification.");
            return true;
        } catch (Throwable t) {
            getLogger().warn("[DiscordVerify] Could not hook DiscordSRV JDA yet: " + t.getMessage());
            return false;
        }
    }

    public boolean sendVerifyPanel(@Nullable String explicitChannelId) {
        if (!Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) return false;
        try {
            TextChannel channel = resolveVerifyChannel(explicitChannelId);
            if (channel == null) {
                getLogger().warn("[DiscordVerify] Could not find verification channel.");
                return false;
            }

            EmbedBuilder embed = new EmbedBuilder();
            embed.setColor(new Color(0x48AB76));
            embed.setTitle("\uD83C\uDF32 Verification");
            embed.setDescription(
                    "Welcome to **Evergreen's Discord**!\n"
                            + "Link your Minecraft account to unlock all channels and automatically sync your ranks.\n\n"
                            + "**How to verify (no code needed!):**\n"
                            + "1. Open Minecraft and log onto **`evergreen.you`**\n"
                            + "2. Click **Link Minecraft Account** below\n"
                            + "3. Click **Confirm Link** on the popup in Minecraft, and you're all set!\n\n"
                            + "*Prefer using a code? Running `/verify` in-game and sending the 4-digit code here still works too.*"
            );

            Button btn = Button.success(BTN_START_ID, "Link Minecraft Account")
                    .withEmoji(Emoji.fromUnicode("\uD83D\uDD17"));

            if (explicitChannelId != null && explicitChannelId.startsWith("edit:")) {
                String msgId = explicitChannelId.substring("edit:".length()).trim();
                TextChannel ch = resolveVerifyChannel(null);
                if (ch == null) return false;
                ch.editMessageEmbedsById(msgId, embed.build())
                        .setActionRows(ActionRow.of(btn))
                        .queue(
                                msg -> getLogger().info("[DiscordVerify] Updated verification panel in #" + ch.getName() + " (id=" + msg.getId() + ")."),
                                err -> getLogger().warn("[DiscordVerify] Failed updating verification panel: " + err.getMessage())
                        );
                return true;
            }

            channel.sendMessageEmbeds(embed.build())
                    .setActionRows(ActionRow.of(btn))
                    .queue(
                            msg -> getLogger().info("[DiscordVerify] Sent 1-click verification panel to #" + channel.getName() + " (id=" + msg.getId() + ")."),
                            err -> getLogger().warn("[DiscordVerify] Failed sending verification panel: " + err.getMessage())
                    );
            return true;
        } catch (Throwable t) {
            getLogger().warn("[DiscordVerify] Error sending verification panel: " + t.getMessage());
            return false;
        }
    }

    private @Nullable TextChannel resolveVerifyChannel(@Nullable String explicitChannelId) {
        if (explicitChannelId != null && !explicitChannelId.isBlank() && !explicitChannelId.startsWith("edit:")) {
            return DiscordUtil.getTextChannelById(explicitChannelId.trim());
        }
        try {
            DiscordSRV srv = DiscordSRV.getPlugin();
            if (srv != null) {
                TextChannel linked = srv.getDestinationTextChannelForGameChannelName("link");
                if (linked != null) return linked;
            }
        } catch (Throwable ignored) {}
        return DiscordUtil.getTextChannelById(FALLBACK_VERIFY_CHANNEL_ID);
    }

    private final class VerifyJdaListener extends ListenerAdapter {

        @Override
        public void onButtonClick(@NotNull ButtonClickEvent event) {
            if (!BTN_START_ID.equals(event.getComponentId())) return;

            User user = event.getUser();
            Member member = event.getMember();
            String discordId = user.getId();
            String discordTag = user.getName();
            String discordDisplay = member != null ? member.getEffectiveName() : user.getName();

            AccountLinkManager alm = getAccountLinkManager();
            if (alm == null) {
                event.reply("❌ Verification is temporarily unavailable. Please try `/verify` in-game.")
                        .setEphemeral(true).queue();
                return;
            }

            UUID existingUuid = alm.getUuid(discordId);
            if (existingUuid != null) {
                OfflinePlayer off = Bukkit.getOfflinePlayer(existingUuid);
                String name = off.getName() != null ? off.getName() : existingUuid.toString();
                event.reply("✅ Your Discord account is already linked to **" + escapeMd(name) + "**!")
                        .setEphemeral(true).queue();
                return;
            }

            long now = System.currentTimeMillis();
            Long cd = discordCooldowns.get(discordId);
            if (cd != null && now < cd) {
                long left = Math.max(1L, (cd - now) / 1000L);
                event.reply("⏳ Please wait **" + left + "s** before trying again.")
                        .setEphemeral(true).queue();
                return;
            }

            // Defer ephemerally so we can inspect online players on the Bukkit main thread safely
            event.deferReply(true).queue(hook -> Bukkit.getScheduler().runTask(plugin, () -> {
                List<Player> unlinkedOnline = collectUnlinkedOnlinePlayers(alm);
                if (unlinkedOnline.isEmpty()) {
                    hook.editOriginal(
                            "❌ You don't appear to be online on **`evergreen.you`** right now!\n"
                                    + "Log into Minecraft first, then click **Link Minecraft Account** again."
                    ).queue();
                    return;
                }

                // True 1-click auto-match if their Discord username or server nickname matches an online unlinked player
                Player autoMatch = findNameMatch(unlinkedOnline, discordTag, discordDisplay);
                if (autoMatch != null) {
                    sendInGameConfirmRequest(discordId, discordTag, discordDisplay, autoMatch, hook);
                    return;
                }

                // Otherwise show an instant ephemeral dropdown of online unlinked players (up to 25)
                SelectionMenu.Builder menu = SelectionMenu.create(MENU_PICK_ID)
                        .setPlaceholder("Select your Minecraft username...");
                int added = 0;
                for (Player p : unlinkedOnline) {
                    if (added >= 25) break;
                    menu.addOption(p.getName(), p.getUniqueId().toString(), "Click to send confirmation popup in-game");
                    added++;
                }

                String extra = unlinkedOnline.size() > 25
                        ? "\n*(Don't see your name? Run `/verify` in-game for a 4-digit code!)*"
                        : "";

                hook.editOriginal("Pick your **Minecraft username** below to receive a 1-click confirmation popup in-game:" + extra)
                        .setActionRows(ActionRow.of(menu.build()))
                        .queue();
            }));
        }

        @Override
        public void onSelectionMenu(@NotNull SelectionMenuEvent event) {
            if (!MENU_PICK_ID.equals(event.getComponentId())) return;
            if (event.getValues().isEmpty()) return;

            User user = event.getUser();
            Member member = event.getMember();
            String discordId = user.getId();
            String discordTag = user.getName();
            String discordDisplay = member != null ? member.getEffectiveName() : user.getName();

            UUID targetUuid;
            try {
                targetUuid = UUID.fromString(event.getValues().get(0));
            } catch (IllegalArgumentException e) {
                event.reply("❌ Invalid selection. Please click **Link Minecraft Account** again.")
                        .setEphemeral(true).queue();
                return;
            }

            event.deferReply(true).queue(hook -> Bukkit.getScheduler().runTask(plugin, () -> {
                AccountLinkManager alm = getAccountLinkManager();
                if (alm == null) {
                    hook.editOriginal("❌ Verification is temporarily unavailable. Please try `/verify` in-game.").queue();
                    return;
                }
                if (alm.getUuid(discordId) != null) {
                    hook.editOriginal("✅ Your Discord account is already linked!").queue();
                    return;
                }
                Player target = Bukkit.getPlayer(targetUuid);
                if (target == null || !target.isOnline()) {
                    hook.editOriginal("❌ That Minecraft account is no longer online. Join **`evergreen.you`** and try again!").queue();
                    return;
                }
                if (alm.getDiscordId(targetUuid) != null) {
                    hook.editOriginal("❌ That Minecraft account is already linked to another Discord account.").queue();
                    return;
                }
                sendInGameConfirmRequest(discordId, discordTag, discordDisplay, target, hook);
            }));
        }
    }

    private void sendInGameConfirmRequest(
            String discordId,
            String discordTag,
            String discordDisplay,
            Player target,
            InteractionHook hook
    ) {
        UUID targetUuid = target.getUniqueId();
        long now = System.currentTimeMillis();

        String denyKey = discordId + ":" + targetUuid;
        Long denyUntil = denyBlocks.get(denyKey);
        if (denyUntil != null && now < denyUntil) {
            hook.editOriginal("❌ That player recently denied a link request from you. Please wait a few minutes.").queue();
            return;
        }

        Long discCd = discordCooldowns.get(discordId);
        if (discCd != null && now < discCd) {
            long left = Math.max(1L, (discCd - now) / 1000L);
            hook.editOriginal("⏳ Please wait **" + left + "s** before sending another request.").queue();
            return;
        }

        Long targetCd = targetCooldowns.get(targetUuid);
        if (targetCd != null && now < targetCd) {
            hook.editOriginal("⏳ **" + escapeMd(target.getName()) + "** already has a link popup open. Check Minecraft or wait a few seconds!").queue();
            return;
        }

        discordCooldowns.put(discordId, now + COOLDOWN_MS);
        targetCooldowns.put(targetUuid, now + COOLDOWN_MS);

        PendingLink req = new PendingLink(
                discordId,
                discordTag,
                discordDisplay,
                targetUuid,
                target.getName(),
                now + REQUEST_TTL_MS,
                hook
        );
        pendingByTarget.put(targetUuid, req);

        hook.editOriginal(
                "\uD83D\uDCE8 Sent a confirmation popup to **" + escapeMd(target.getName()) + "** in Minecraft!\n"
                        + "Switch to Minecraft and click **Confirm Link** within 60 seconds."
        ).queue();

        openConfirmDialog(target, req);
    }

    private void openConfirmDialog(Player player, PendingLink req) {
        try {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.2f);
        } catch (Throwable ignored) {}

        String displaySuffix = req.discordDisplay.equalsIgnoreCase(req.discordTag)
                ? ""
                : " &7(" + req.discordDisplay + ")";

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(color("&8• &#48ab76Link Discord Account &8•")),
                DialogBody.plainMessage(color("&fDiscord account &#7db597@" + req.discordTag + displaySuffix)),
                DialogBody.plainMessage(color("&fDo you want to link with your Minecraft account?")),
                DialogBody.plainMessage(color("&7Click Confirm if this is you."))
        );

        ActionButton confirmBtn = ActionButton.create(
                color("&#48ab76\u2714 Confirm Link"),
                color("&fLink your Minecraft account to &#7db597@" + req.discordTag),
                160,
                DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        Bukkit.getScheduler().runTask(plugin, () -> handleConfirm(p, req));
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(65)).build())
        );

        ActionButton denyBtn = ActionButton.create(
                color("&c\u2716 Deny"),
                color("&7Decline this Discord link request"),
                120,
                DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        Bukkit.getScheduler().runTask(plugin, () -> handleDeny(p, req));
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(65)).build())
        );

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.empty())
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, denyBtn))
        );

        player.showDialog(dialog);
    }

    private void handleConfirm(Player player, PendingLink req) {
        if (!pendingByTarget.remove(player.getUniqueId(), req)) {
            player.sendMessage(color("&8» &cThat link request has already expired."));
            return;
        }
        if (System.currentTimeMillis() > req.expiresAtMs) {
            player.sendMessage(color("&8» &cThat link request expired. Please click the button in Discord again."));
            editHookSafe(req.hook, "⏳ That link request expired. Click **Link Minecraft Account** to try again!");
            return;
        }

        AccountLinkManager alm = getAccountLinkManager();
        if (alm == null) {
            player.sendMessage(color("&8» &cDiscord linking is temporarily unavailable."));
            editHookSafe(req.hook, "❌ Discord linking is temporarily unavailable. Please try `/verify` in-game.");
            return;
        }

        if (alm.getUuid(req.discordId) != null || alm.getDiscordId(player.getUniqueId()) != null) {
            player.sendMessage(color("&8» &cOne of these accounts is already linked."));
            editHookSafe(req.hook, "❌ One of these accounts is already linked.");
            return;
        }

        // Link asynchronously (DiscordSRV's link() updates storage + Discord roles + fires AccountLinkedEvent)
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                alm.link(req.discordId, player.getUniqueId());
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
                        player.sendMessage(color("&8» &#48ab76\u2714 &fLinked your Minecraft account to Discord (&#7db597@" + req.discordTag + "&f)!"));
                    }
                });
                editHookSafe(req.hook, "\uD83C\uDF89 **Verified!** Your Discord account is now linked to **" + escapeMd(player.getName()) + "**. Happy to have you around! \uD83D\uDC9A");
            } catch (Throwable t) {
                getLogger().warn("[DiscordVerify] Failed linking " + req.discordId + " <-> " + player.getName() + ": " + t.getMessage());
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.sendMessage(color("&8» &cFailed to link Discord account. Please try /verify instead."));
                    }
                });
                editHookSafe(req.hook, "❌ Failed to link accounts. Please try `/verify` in-game.");
            }
        });
    }

    private void handleDeny(Player player, PendingLink req) {
        pendingByTarget.remove(player.getUniqueId(), req);
        denyBlocks.put(req.discordId + ":" + player.getUniqueId(), System.currentTimeMillis() + DENY_BLOCK_MS);
        player.sendMessage(color("&8» &7Denied Discord link request from &f@" + req.discordTag + "&7."));
        editHookSafe(req.hook, "❌ **" + escapeMd(player.getName()) + "** denied the link request in Minecraft.");
    }

    private List<Player> collectUnlinkedOnlinePlayers(AccountLinkManager alm) {
        List<Player> list = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (alm.getDiscordId(p.getUniqueId()) == null) {
                list.add(p);
            }
        }
        list.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    private @Nullable Player findNameMatch(List<Player> unlinked, String discordTag, String discordDisplay) {
        String normTag = normalizeName(discordTag);
        String normDisp = normalizeName(discordDisplay);
        for (Player p : unlinked) {
            String mc = p.getName();
            if (mc.equalsIgnoreCase(discordTag) || mc.equalsIgnoreCase(discordDisplay)) {
                return p;
            }
            String normMc = normalizeName(mc);
            if (!normMc.isEmpty() && (normMc.equals(normTag) || normMc.equals(normDisp))) {
                return p;
            }
        }
        return null;
    }

    private static String normalizeName(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static @Nullable AccountLinkManager getAccountLinkManager() {
        try {
            DiscordSRV srv = DiscordSRV.getPlugin();
            return srv != null ? srv.getAccountLinkManager() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void editHookSafe(@Nullable InteractionHook hook, String message) {
        if (hook == null) return;
        try {
            hook.editOriginal(message).setActionRows().queue(null, err -> {});
        } catch (Throwable ignored) {}
    }

    private static Component color(String raw) {
        return LEGACY.deserialize(raw);
    }

    private static String escapeMd(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("_", "\\_").replace("*", "\\*").replace("`", "\\`");
    }
}
