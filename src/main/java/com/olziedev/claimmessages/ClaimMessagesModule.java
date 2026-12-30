package com.olziedev.claimmessages;

import com.olziedev.spotextras.api.SpotPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Paper 26.3 Dialog editor for GriefPrevention/GPFlags claim enter & exit messages.
 * Handles /claimmessages, /claim entermessage [msg|off], and /claim exitmessage [msg|off]
 * directly via GPFlags so special characters (?, !, ..., colors, etc.) work cleanly.
 */
public class ClaimMessagesModule extends SpotPlugin implements Listener {

    private static final int MAX_MESSAGE_LEN = 180;
    private static final Pattern HEX_AMP_PATTERN = Pattern.compile("(?i)(?:&|§)?#([0-9a-f]{6})");
    private static final Pattern LEGACY_CODE_PATTERN = Pattern.compile("(?i)[&§]([0-9a-fk-or])");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    @Override
    public String getName() {
        return "ClaimMessages";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        Player player = event.getPlayer();

        if (lower.equals("/claimmessages") || lower.equals("/claimmsg")) {
            event.setCancelled(true);
            openDialogForCurrentClaim(player, null, null, false);
            return;
        }

        if (lower.startsWith("/claim ")) {
            String rest = raw.substring(7).trim();
            String restLower = rest.toLowerCase(Locale.ROOT);

            if (restLower.equals("entermessage") || restLower.startsWith("entermessage ")) {
                event.setCancelled(true);
                String arg = rest.length() > 12 ? rest.substring(12).trim() : "";
                if (arg.isEmpty()) {
                    openDialogForCurrentClaim(player, null, null, false);
                } else {
                    handleDirectFlagUpdate(player, "EnterMessage", "Enter message", arg);
                }
                return;
            }

            if (restLower.equals("exitmessage") || restLower.startsWith("exitmessage ")) {
                event.setCancelled(true);
                String arg = rest.length() > 11 ? rest.substring(11).trim() : "";
                if (arg.isEmpty()) {
                    openDialogForCurrentClaim(player, null, null, false);
                } else {
                    handleDirectFlagUpdate(player, "ExitMessage", "Exit message", arg);
                }
            }
        }
    }

    private void handleDirectFlagUpdate(Player player, String flagName, String label, String value) {
        Claim claim = resolveEditableClaim(player);
        if (claim == null) return;

        String claimId = claimIdOf(claim);
        if (claimId == null) {
            player.sendMessage(color("&8» &cCould not resolve this claim's ID."));
            return;
        }

        if (value.equalsIgnoreCase("off") || value.equalsIgnoreCase("clear") || value.equalsIgnoreCase("none")) {
            if (applyFlag(claimId, flagName, null)) {
                player.sendMessage(color("&8» &#48ab76" + label + " &fdisabled for this claim."));
            } else {
                player.sendMessage(color("&8» &cFailed to clear " + label.toLowerCase(Locale.ROOT) + "."));
            }
            return;
        }

        if (value.length() > MAX_MESSAGE_LEN) {
            player.sendMessage(color("&8» &cMessage is too long (max " + MAX_MESSAGE_LEN + " characters)."));
            return;
        }

        if (applyFlag(claimId, flagName, value)) {
            player.sendMessage(color("&8» &#48ab76" + label + " &fset! &7Use &#7db597/claim " + flagName.toLowerCase(Locale.ROOT) + " off &7to disable."));
            player.sendMessage(color("  &8• &7Preview: ").append(renderClaimMessage(value, player, claim)));
        } else {
            player.sendMessage(color("&8» &cFailed to update " + label.toLowerCase(Locale.ROOT) + "."));
        }
    }

    public void openDialogForCurrentClaim(Player player, String draftEnter, String draftExit, boolean isPreview) {
        Claim claim = resolveEditableClaim(player);
        if (claim == null) return;

        String claimId = claimIdOf(claim);
        if (claimId == null) {
            player.sendMessage(color("&8» &cCould not resolve this claim's ID."));
            return;
        }

        String currentEnter = draftEnter != null ? draftEnter : readFlagParameters(claimId, "EnterMessage");
        String currentExit = draftExit != null ? draftExit : readFlagParameters(claimId, "ExitMessage");

        List<DialogBody> bodies = new ArrayList<>();

        String headerLine = "&#48ab76Claim #" + claimId + "  &8•  &fEnter & Exit Messages";
        int headerW = Math.min(340, Math.max(150, estimateTextWidth(headerLine) + 16));
        bodies.add(DialogBody.item(makeGlowingIcon(Material.OAK_SIGN))
                .description(DialogBody.plainMessage(color(headerLine), headerW))
                .showDecorations(false)
                .showTooltip(false)
                .width(20)
                .height(20)
                .build());

        bodies.add(DialogBody.plainMessage(
                color("&fSet custom messages shown when players enter or leave this claim."),
                320
        ));
        bodies.add(DialogBody.plainMessage(
                color("&7Supports colors (&#7db597&a&7, &#7db597&#48ab76&7), punctuation (&#7db597?&7, &#7db597...&7), &#7db597%owner%&7, and &#7db597%name%&7."),
                320
        ));
        bodies.add(DialogBody.plainMessage(
                color("<gradient:#48ab76:#7db597>⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯</gradient>"),
                320
        ));

        // Live preview lines
        Component enterPrev = currentEnter.isBlank()
                ? color("&8• &7Enter: &8(Disabled)")
                : color("&8• &7Enter: ").append(renderClaimMessage(currentEnter, player, claim));
        Component exitPrev = currentExit.isBlank()
                ? color("&8• &7Exit: &8(Disabled)")
                : color("&8• &7Exit: ").append(renderClaimMessage(currentExit, player, claim));
        bodies.add(DialogBody.plainMessage(enterPrev.append(Component.newline()).append(exitPrev), 320));

        TextDialogInput enterInput = DialogInput.text("enter_msg", color("&#48ab76Enter Message &7(leave blank to disable)"))
                .width(300)
                .maxLength(MAX_MESSAGE_LEN)
                .initial(currentEnter)
                .build();

        TextDialogInput exitInput = DialogInput.text("exit_msg", color("&#48ab76Exit Message &7(leave blank to disable)"))
                .width(300)
                .maxLength(MAX_MESSAGE_LEN)
                .initial(currentExit)
                .build();

        ClickCallback.Options opts = ClickCallback.Options.builder()
                .uses(ClickCallback.UNLIMITED_USES)
                .lifetime(Duration.ofMinutes(30))
                .build();

        ActionButton saveBtn = ActionButton.builder(color("&#48ab76Save Messages"))
                .tooltip(color("&#48ab76Save Messages\n\n&#7db597Click here &fto save both claim messages."))
                .width(146)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String newEnter = safeTrim(res.getText("enter_msg"));
                    String newExit = safeTrim(res.getText("exit_msg"));
                    Bukkit.getScheduler().runTask(this.plugin, () -> {
                        p.closeDialog();
                        Claim liveClaim = resolveEditableClaim(p);
                        if (liveClaim == null) return;
                        String liveId = claimIdOf(liveClaim);
                        if (liveId == null) return;

                        applyFlag(liveId, "EnterMessage", newEnter.isEmpty() ? null : newEnter);
                        applyFlag(liveId, "ExitMessage", newExit.isEmpty() ? null : newExit);

                        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
                        p.sendMessage(color("&8» &#48ab76Updated claim messages for Claim #" + liveId + "!"));
                        if (!newEnter.isEmpty()) {
                            p.sendMessage(color("  &8• &7Enter: ").append(renderClaimMessage(newEnter, p, liveClaim)));
                        } else {
                            p.sendMessage(color("  &8• &7Enter: &8Disabled"));
                        }
                        if (!newExit.isEmpty()) {
                            p.sendMessage(color("  &8• &7Exit: ").append(renderClaimMessage(newExit, p, liveClaim)));
                        } else {
                            p.sendMessage(color("  &8• &7Exit: &8Disabled"));
                        }
                    });
                }, opts))
                .build();

        ActionButton previewBtn = ActionButton.builder(color("&#7db597Preview"))
                .tooltip(color("&#48ab76Live Preview\n\n&#7db597Click here &fto preview your messages above."))
                .width(146)
                .action(DialogAction.customClick((res, aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String draftIn = safeTrim(res.getText("enter_msg"));
                    String draftOut = safeTrim(res.getText("exit_msg"));
                    Bukkit.getScheduler().runTask(this.plugin, () -> openDialogForCurrentClaim(p, draftIn, draftOut, true));
                }, opts))
                .build();

        ActionButton closeBtn = ActionButton.builder(color("&cClose"))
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
                .base(DialogBase.builder(color("&8• &#48ab76Claim Messages &8•"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(bodies)
                        .inputs(List.of(enterInput, exitInput))
                        .build())
                .type(DialogType.multiAction(List.of(saveBtn, previewBtn), closeBtn, 2)));

        if (!isPreview) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.15f);
        }
        player.showDialog(dialog);
    }

    // -------------------------------------------------------------------------
    // GriefPrevention & GPFlags Integration
    // -------------------------------------------------------------------------

    private Claim resolveEditableClaim(Player player) {
        if (GriefPrevention.instance == null || GriefPrevention.instance.dataStore == null) {
            player.sendMessage(color("&8» &cGriefPrevention is not available."));
            return null;
        }
        PlayerData pd = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        Claim claim = getInnermostClaimAt(player.getLocation(), pd != null ? pd.lastClaim : null);
        if (claim == null) {
            player.sendMessage(color("&8» &cYou must be standing inside a claim to edit claim messages."));
            return null;
        }
        boolean canEdit = isClaimEditableBy(claim, player);
        if (!canEdit) {
            player.sendMessage(color("&8» &cYou do not have permission to edit messages in this claim."));
            return null;
        }
        return claim;
    }

    private boolean isClaimEditableBy(Claim claim, Player player) {
        if (player.hasPermission("gpflags.admin") || player.hasPermission("griefprevention.adminclaims")) {
            return true;
        }
        if (claim.getOwnerID() != null && claim.getOwnerID().equals(player.getUniqueId())) {
            return true;
        }
        if (claim.parent != null && claim.parent.getOwnerID() != null && claim.parent.getOwnerID().equals(player.getUniqueId())) {
            return true;
        }
        return claim.allowEdit(player) == null || claim.allowGrantPermission(player) == null;
    }

    private Claim getInnermostClaimAt(Location loc, Claim cache) {
        Claim base = GriefPrevention.instance.dataStore.getClaimAt(loc, false, cache);
        if (base == null) return null;
        Claim current = base;
        while (true) {
            Claim childHit = null;
            if (current.children != null && !current.children.isEmpty()) {
                for (Claim child : current.children) {
                    if (child != null && child.inDataStore && child.contains(loc, false, false)) {
                        childHit = child;
                        break;
                    }
                }
            }
            if (childHit == null) break;
            current = childHit;
        }
        return current;
    }

    private static String claimIdOf(Claim claim) {
        if (claim == null) return null;
        if (claim.getID() != null) return claim.getID().toString();
        if (claim.parent != null && claim.parent.getID() != null) return claim.parent.getID().toString();
        return null;
    }

    private String readFlagParameters(String claimId, String flagName) {
        try {
            Plugin gpFlags = Bukkit.getPluginManager().getPlugin("GPFlags");
            if (gpFlags == null || !gpFlags.isEnabled()) return "";
            Object fm = gpFlags.getClass().getMethod("getFlagManager").invoke(gpFlags);
            if (fm == null) return "";
            Method getFlag = fm.getClass().getMethod("getFlag", String.class, String.class);
            Object flag = getFlag.invoke(fm, claimId, flagName);
            if (flag == null) return "";
            Field setField = flag.getClass().getField("set");
            if (!setField.getBoolean(flag)) return "";
            Field paramsField = flag.getClass().getField("parameters");
            Object val = paramsField.get(flag);
            return val != null ? String.valueOf(val) : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private boolean applyFlag(String claimId, String flagName, String valueOrNull) {
        try {
            Plugin gpFlags = Bukkit.getPluginManager().getPlugin("GPFlags");
            if (gpFlags == null || !gpFlags.isEnabled()) return false;
            Object fm = gpFlags.getClass().getMethod("getFlagManager").invoke(gpFlags);
            if (fm == null) return false;
            Object def = fm.getClass().getMethod("getFlagDefinitionByName", String.class).invoke(fm, flagName);
            if (def == null) return false;

            Class<?> defClass = Class.forName("me.ryanhamshire.GPFlags.flags.FlagDefinition", true, gpFlags.getClass().getClassLoader());
            Method setFlag = fm.getClass().getMethod("setFlag", String.class, defClass, boolean.class, CommandSender.class, String[].class);

            Object result;
            if (valueOrNull == null || valueOrNull.isBlank()) {
                result = setFlag.invoke(fm, claimId, def, false, Bukkit.getConsoleSender(), new String[0]);
            } else {
                result = setFlag.invoke(fm, claimId, def, true, Bukkit.getConsoleSender(), new String[]{valueOrNull});
            }
            boolean ok = result != null && (boolean) result.getClass().getMethod("isSuccess").invoke(result);
            if (ok) {
                fm.getClass().getMethod("save").invoke(fm);
            }
            return ok;
        } catch (Throwable t) {
            getLogger().warn("[ClaimMessages] Failed updating GPFlags " + flagName + " on claim " + claimId + ": " + t.getMessage());
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // Formatting Helpers
    // -------------------------------------------------------------------------

    private static Component renderClaimMessage(String raw, Player player, Claim claim) {
        String s = raw == null ? "" : raw;
        if (claim != null && claim.getOwnerName() != null) {
            s = s.replace("%owner%", claim.getOwnerName());
        }
        if (player != null) {
            s = s.replace("%name%", player.getName());
        }
        // Convert hex & legacy to MiniMessage so both legacy (&a / &#48ab76) and MiniMessage (<gradient:...>) preview accurately
        String mm = toMiniMessage(s);
        try {
            return MINI.deserialize(mm);
        } catch (Exception ignored) {
            return LEGACY.deserialize(s);
        }
    }

    private static String toMiniMessage(String input) {
        if (input == null) return "";
        String out = HEX_AMP_PATTERN.matcher(input).replaceAll("<#$1>");
        Matcher m = LEGACY_CODE_PATTERN.matcher(out);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String rep = switch (Character.toLowerCase(m.group(1).charAt(0))) {
                case '0' -> "<black>";
                case '1' -> "<dark_blue>";
                case '2' -> "<dark_green>";
                case '3' -> "<dark_aqua>";
                case '4' -> "<dark_red>";
                case '5' -> "<dark_purple>";
                case '6' -> "<gold>";
                case '7' -> "<gray>";
                case '8' -> "<dark_gray>";
                case '9' -> "<blue>";
                case 'a' -> "<green>";
                case 'b' -> "<aqua>";
                case 'c' -> "<red>";
                case 'd' -> "<light_purple>";
                case 'e' -> "<yellow>";
                case 'f' -> "<white>";
                case 'l' -> "<bold>";
                case 'o' -> "<italic>";
                case 'n' -> "<underlined>";
                case 'm' -> "<strikethrough>";
                case 'k' -> "<obfuscated>";
                case 'r' -> "<reset>";
                default -> "";
            };
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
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

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static int estimateTextWidth(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String cleaned = HEX_AMP_PATTERN.matcher(raw).replaceAll("");
        cleaned = LEGACY_CODE_PATTERN.matcher(cleaned).replaceAll("");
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
