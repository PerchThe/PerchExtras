package com.olziedev.spotextras.util;

import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.Comparator;
import java.util.List;

/**
 * Sorts Paper Dialog ActionButtons from longest rendered Minecraft pixel width to shortest
 * for clean, symmetrical Evergreen menu layouts.
 */
public final class DialogSortUtil {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private DialogSortUtil() {}

    public static void sortLongestFirst(List<ActionButton> buttons) {
        if (buttons == null || buttons.size() <= 1) return;
        buttons.sort(Comparator.comparingInt((ActionButton b) -> pixelWidth(b.label())).reversed());
    }

    public static void sortSublistLongestFirst(List<ActionButton> buttons, int fromIndex, int toIndex) {
        if (buttons == null) return;
        int start = Math.max(0, fromIndex);
        int end = Math.min(buttons.size(), toIndex);
        if (end - start <= 1) return;
        buttons.subList(start, end)
                .sort(Comparator.comparingInt((ActionButton b) -> pixelWidth(b.label())).reversed());
    }

    public static int pixelWidth(Component component) {
        if (component == null) return 0;
        String plain = PLAIN.serialize(component);
        return pixelWidth(plain);
    }

    public static int pixelWidth(String plain) {
        if (plain == null || plain.isEmpty()) return 0;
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
}
