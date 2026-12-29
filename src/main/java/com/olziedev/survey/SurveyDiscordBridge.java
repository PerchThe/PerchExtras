package com.olziedev.survey;

import github.scarsz.discordsrv.dependencies.jda.api.EmbedBuilder;
import github.scarsz.discordsrv.dependencies.jda.api.entities.TextChannel;
import github.scarsz.discordsrv.util.DiscordUtil;
import org.apache.logging.log4j.Logger;

import java.awt.Color;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Isolated DiscordSRV bridge so SurveyModule never fails to load if DiscordSRV is absent.
 */
final class SurveyDiscordBridge {

    record FieldEntry(String label, String value, boolean inline) {}

    private SurveyDiscordBridge() {}

    static boolean sendSurveyEmbed(
            String channelId,
            String embedTitle,
            String playerName,
            UUID playerUuid,
            String playtimeFormatted,
            String rankPlain,
            boolean manualTrigger,
            List<FieldEntry> fields,
            Logger logger
    ) {
        try {
            if (channelId == null || channelId.isBlank()) {
                logger.warn("[Survey] Discord channel ID is empty; skipping Discord post.");
                return false;
            }
            TextChannel channel = DiscordUtil.getTextChannelById(channelId.trim());
            if (channel == null) {
                logger.warn("[Survey] Could not find Discord text channel with ID: " + channelId);
                return false;
            }

            EmbedBuilder embed = new EmbedBuilder();
            embed.setColor(new Color(0x48AB76));
            embed.setTitle(embedTitle.replace("%player%", playerName));
            embed.setThumbnail("https://mc-heads.net/avatar/" + playerName + "/128");

            StringBuilder desc = new StringBuilder();
            desc.append("**Player:** ").append(escapeMarkdown(playerName));
            if (playtimeFormatted != null && !playtimeFormatted.isBlank()) {
                desc.append("  •  **Playtime:** ").append(playtimeFormatted);
            }
            if (rankPlain != null && !rankPlain.isBlank()) {
                desc.append("  •  **Rank:** ").append(escapeMarkdown(rankPlain));
            }
            if (manualTrigger) {
                desc.append("\n*Triggered manually*");
            }
            embed.setDescription(desc.toString());

            for (FieldEntry f : fields) {
                String name = clamp(f.label(), 256);
                String val = f.value() == null || f.value().isBlank() ? "*(No response)*" : clamp(f.value(), 1024);
                embed.addField(name, val, f.inline());
            }

            embed.setFooter("UUID: " + playerUuid);
            embed.setTimestamp(Instant.now());

            channel.sendMessageEmbeds(embed.build()).queue(
                    null,
                    err -> logger.warn("[Survey] Failed to send survey embed to Discord channel " + channelId + ": " + err.getMessage())
            );
            return true;
        } catch (Throwable t) {
            logger.warn("[Survey] Error dispatching Discord embed: " + t.getMessage());
            return false;
        }
    }

    private static String clamp(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static String escapeMarkdown(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("_", "\\_")
                .replace("*", "\\*")
                .replace("~", "\\~")
                .replace("`", "\\`");
    }
}
