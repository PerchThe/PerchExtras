package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Allows players to send a message with a slash at the start by escaping it with backslash
 * (\/command that will appear as /command in chat).
 */
public class EscapeCommandSlashModule implements PurpurExtrasModule, Listener {

    protected EscapeCommandSlashModule() {}

    @Override
    public void enable() {
        PurpurExtras.registerListener(this);
    }

    @Override
    public boolean shouldEnable() {
        return PurpurExtras.getPurpurConfig().getBoolean("settings.chat.escape-commands", false);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCommandEscape(AsyncChatEvent event) {
        String message = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (!message.startsWith("\\/")) return;

        Component component = event.message().replaceText(
                TextReplacementConfig.builder()
                        .matchLiteral("\\/")
                        .replacement(Component.text("/"))
                        .once()
                        .build());
        event.message(component);
    }
}
