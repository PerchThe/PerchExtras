package com.olziedev.survey;

import github.scarsz.discordsrv.dependencies.jda.api.EmbedBuilder;
import github.scarsz.discordsrv.dependencies.jda.api.entities.MessageEmbed;
import github.scarsz.discordsrv.dependencies.jda.api.entities.TextChannel;
import github.scarsz.discordsrv.util.DiscordUtil;
import org.apache.logging.log4j.Logger;

import java.awt.Color;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Isolated DiscordSRV bridge so SurveyModule never fails to load if DiscordSRV is absent.
 */
final class SurveyDiscordBridge {

    record FieldEntry(String label, String value, boolean inline) {}

    record RecapSubmission(
            UUID uuid,
            String playerName,
            String playtime,
            long epochMillis,
            boolean manual,
            List<FieldEntry> answers
    ) {}

    record RecapSkip(
            UUID uuid,
            String playerName,
            String playtime,
            String rank,
            long epochMillis
    ) {}

    private static final DateTimeFormatter MONTH_TITLE_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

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
            TextChannel channel = resolveChannel(channelId, logger);
            if (channel == null) return false;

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

    static boolean sendSkipEmbed(
            String channelId,
            String playerName,
            UUID playerUuid,
            String playtimeFormatted,
            String rankPlain,
            Logger logger
    ) {
        try {
            TextChannel channel = resolveChannel(channelId, logger);
            if (channel == null) return false;

            EmbedBuilder embed = new EmbedBuilder();
            embed.setColor(new Color(0x9AA5B1));
            embed.setTitle("New Player Survey Skipped - " + playerName);
            embed.setThumbnail("https://mc-heads.net/avatar/" + playerName + "/128");

            StringBuilder desc = new StringBuilder();
            desc.append("**Player:** ").append(escapeMarkdown(playerName));
            if (playtimeFormatted != null && !playtimeFormatted.isBlank()) {
                desc.append("  •  **Playtime:** ").append(playtimeFormatted);
            }
            if (rankPlain != null && !rankPlain.isBlank()) {
                desc.append("  •  **Rank:** ").append(escapeMarkdown(rankPlain));
            }
            desc.append("\n*Chose to permanently skip the New Player Survey.*");
            embed.setDescription(desc.toString());

            embed.setFooter("UUID: " + playerUuid);
            embed.setTimestamp(Instant.now());

            channel.sendMessageEmbeds(embed.build()).queue(
                    null,
                    err -> logger.warn("[Survey] Failed to send skip embed to Discord channel " + channelId + ": " + err.getMessage())
            );
            return true;
        } catch (Throwable t) {
            logger.warn("[Survey] Error dispatching skip embed: " + t.getMessage());
            return false;
        }
    }

    static boolean sendMonthlyRecap(
            String channelId,
            YearMonth month,
            ZoneId zone,
            List<RecapSubmission> submissions,
            List<RecapSkip> skips,
            boolean manualTrigger,
            Logger logger
    ) {
        try {
            TextChannel channel = resolveChannel(channelId, logger);
            if (channel == null) return false;

            String monthLabel = month.format(MONTH_TITLE_FMT);
            int completedCount = submissions.size();
            int skippedCount = skips.size();
            int totalResponded = completedCount + skippedCount;
            String rateStr = totalResponded == 0
                    ? "N/A"
                    : String.format(Locale.US, "%.1f%%", (completedCount * 100.0) / totalResponded);

            List<MessageEmbed> embeds = new ArrayList<>();

            // 1. Overview Embed
            EmbedBuilder summary = new EmbedBuilder();
            summary.setColor(new Color(0x48AB76));
            summary.setTitle("New Player Survey Monthly Recap - " + monthLabel);
            StringBuilder summaryDesc = new StringBuilder();
            if (totalResponded == 0) {
                summaryDesc.append("No survey submissions or skips were recorded during **").append(monthLabel).append("**.");
            } else {
                summaryDesc.append("Here is the complete overview of all New Player Survey responses and skips for **")
                        .append(monthLabel).append("**.");
            }
            if (manualTrigger) {
                summaryDesc.append("\n*Triggered manually*");
            }
            summary.setDescription(summaryDesc.toString());
            summary.addField("Completed", String.valueOf(completedCount), true);
            summary.addField("Skipped", String.valueOf(skippedCount), true);
            summary.addField("Completion Rate", rateStr, true);

            if (!skips.isEmpty()) {
                StringBuilder skipList = new StringBuilder();
                for (RecapSkip sk : skips) {
                    String dateStr = Instant.ofEpochMilli(sk.epochMillis()).atZone(zone).format(SHORT_DATE_FMT);
                    String line = "• **" + escapeMarkdown(sk.playerName()) + "** (" + sk.playtime() + ", " + dateStr + ")";
                    if (skipList.length() + line.length() + 1 > 1000) {
                        skipList.append("\n*...and more*");
                        break;
                    }
                    if (!skipList.isEmpty()) skipList.append("\n");
                    skipList.append(line);
                }
                summary.addField("Skipped Players", skipList.toString(), false);
            }

            summary.setFooter("Evergreen Survey Recap • " + month);
            summary.setTimestamp(Instant.now());
            embeds.add(summary.build());

            // 2. Individual submission embeds (full answers for every response in that month)
            for (int i = 0; i < submissions.size(); i++) {
                RecapSubmission sub = submissions.get(i);
                String dateStr = Instant.ofEpochMilli(sub.epochMillis()).atZone(zone).format(SHORT_DATE_FMT);

                EmbedBuilder subEmbed = new EmbedBuilder();
                subEmbed.setColor(new Color(0x7DB597));
                subEmbed.setTitle("#" + (i + 1) + " - " + sub.playerName() + " (" + dateStr + ")");
                subEmbed.setThumbnail("https://mc-heads.net/avatar/" + sub.playerName() + "/128");

                StringBuilder d = new StringBuilder();
                d.append("**Playtime:** ").append(sub.playtime());
                if (sub.manual()) {
                    d.append("  •  *Manual trigger*");
                }
                subEmbed.setDescription(d.toString());

                for (FieldEntry f : sub.answers()) {
                    String name = clamp(f.label(), 256);
                    String val = f.value() == null || f.value().isBlank() ? "*(No response)*" : clamp(f.value(), 1024);
                    subEmbed.addField(name, val, false);
                }

                subEmbed.setFooter("UUID: " + sub.uuid());
                subEmbed.setTimestamp(Instant.ofEpochMilli(sub.epochMillis()));
                embeds.add(subEmbed.build());
            }

            // Pack into Discord-safe message batches (max 10 embeds & <= 5,500 chars per message)
            List<MessageEmbed> batch = new ArrayList<>();
            int batchChars = 0;
            for (MessageEmbed emb : embeds) {
                int len = emb.getLength();
                if (!batch.isEmpty() && (batch.size() >= 10 || batchChars + len > 5500)) {
                    List<MessageEmbed> toSend = new ArrayList<>(batch);
                    channel.sendMessageEmbeds(toSend).queue(
                            null,
                            err -> logger.warn("[Survey] Failed to send monthly recap batch: " + err.getMessage())
                    );
                    batch.clear();
                    batchChars = 0;
                }
                batch.add(emb);
                batchChars += len;
            }
            if (!batch.isEmpty()) {
                List<MessageEmbed> toSend = new ArrayList<>(batch);
                channel.sendMessageEmbeds(toSend).queue(
                        null,
                        err -> logger.warn("[Survey] Failed to send monthly recap batch: " + err.getMessage())
                );
            }
            return true;
        } catch (Throwable t) {
            logger.warn("[Survey] Error dispatching monthly recap: " + t.getMessage());
            return false;
        }
    }

    private static TextChannel resolveChannel(String channelId, Logger logger) {
        if (channelId == null || channelId.isBlank()) {
            logger.warn("[Survey] Discord channel ID is empty; skipping Discord post.");
            return null;
        }
        TextChannel channel = DiscordUtil.getTextChannelById(channelId.trim());
        if (channel == null) {
            logger.warn("[Survey] Could not find Discord text channel with ID: " + channelId);
            return null;
        }
        return channel;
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
