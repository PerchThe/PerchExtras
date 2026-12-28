package com.olziedev.realestate.utils;

import com.olziedev.olziemenu.framework.menu.FrameworkMenu;
import net.md_5.bungee.api.ChatColor; // CHANGED: Use Bungee API for Hex support
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.text.DecimalFormat;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Utils {

    // Matches formats like {#ffffff}
    private final static Pattern HEX_PATTERN = Pattern.compile("\\{#([A-Fa-f0-9]){6}}");

    public static String color(String s) {
        if (s == null || s.trim().isEmpty()) return "";

        Matcher matcher = HEX_PATTERN.matcher(s);

        while (matcher.find()) {
            String hexString = matcher.group();
            // Extracts "#fec300" from "{#fec300}"
            hexString = hexString.substring(1, hexString.length() - 1);

            // CHANGED: Use ChatColor.of() for Hex colors. valueOf() causes the crash.
            s = s.substring(0, matcher.start()) + ChatColor.of(hexString) + s.substring(matcher.end());

            matcher = HEX_PATTERN.matcher(s);
        }
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    public static void sendMessage(CommandSender sender, String s) {
        if (s == null || s.trim().isEmpty() || sender == null) return;

        s = color(s);
        if (!(sender instanceof Player)) {
            Bukkit.getServer().getConsoleSender().sendMessage(s);
            return;
        }
        sender.sendMessage(s);
    }

    public static int parseShortTime(String timestr) {
        if (timestr == null) return -1;
        String trimmed = timestr.trim();
        if (trimmed.isEmpty()) return -1;

        Matcher direct = Pattern.compile("^(\\d{1,8})\\s*([a-zA-Z]+)$").matcher(trimmed);
        if (!direct.matches()) return -1;

        long value;
        try {
            value = Long.parseLong(direct.group(1));
        } catch (NumberFormatException ex) {
            return -1;
        }
        if (value <= 0) return -1;

        String rawUnit = direct.group(2);
        String unitKey = null;
        if (rawUnit.equals("M")) {
            unitKey = "M";
        } else {
            String lowerUnit = rawUnit.toLowerCase(java.util.Locale.ROOT);
            if (lowerUnit.length() == 1 && "smhdw".indexOf(lowerUnit.charAt(0)) >= 0) {
                unitKey = lowerUnit;
            } else if (Configuration.getConfig().getConfigurationSection("settings.times") != null) {
                for (String key : Configuration.getConfig().getConfigurationSection("settings.times").getKeys(false)) {
                    for (String alias : Configuration.getConfig().getStringList("settings.times." + key)) {
                        if (lowerUnit.equals(alias.toLowerCase(java.util.Locale.ROOT))) {
                            unitKey = key;
                            break;
                        }
                    }
                    if (unitKey != null) break;
                }
            }
        }
        if (unitKey == null || unitKey.length() != 1) return -1;

        long multiplier = switch (unitKey.charAt(0)) {
            case 'M' -> 4L * 7L * 24L * 60L * 60L;
            case 'w', 'W' -> 7L * 24L * 60L * 60L;
            case 'd', 'D' -> 24L * 60L * 60L;
            case 'h', 'H' -> 60L * 60L;
            case 'm' -> 60L;
            case 's', 'S' -> 1L;
            default -> -1L;
        };
        if (multiplier <= 0) return -1;

        try {
            long total = Math.multiplyExact(value, multiplier);
            if (total > Integer.MAX_VALUE) return -1;
            return (int) total;
        } catch (ArithmeticException ex) {
            return -1;
        }
    }

    public static String formatTime(long seconds) {
        StringBuilder sb = new StringBuilder();
        seconds = addUnit(sb, seconds, 604800, w -> w + "w ");
        seconds = addUnit(sb, seconds, 86400, d -> d + "d ");
        seconds = addUnit(sb, seconds, 3600, h -> h + "h ");
        seconds = addUnit(sb, seconds, 60, m -> m + "m ");
        addUnit(sb, seconds, 1, s -> s + "s");

        String timeString = sb.toString().replaceFirst("(?s)(.*), ", "$1");
        timeString = timeString.replaceFirst("(?s)(.*),", "$1 &");
        return timeString.isEmpty() ? "0s" : timeString;
    }

    private static long addUnit(StringBuilder sb, long sec, long unit, Function<Long, String> s) {
        long n;
        if ((n = sec / unit) > 0) {
            sb.append(s.apply(n));
            sec %= (n * unit);
        }
        return sec;
    }

    public static String formatNumber(double number) {
        return new DecimalFormat(number % 1 == 0 ? "#,###.##" : "#,##0.00").format(number);
    }

    public static void sortInventory(UUID renter) {
        if (renter == null) return;
        Player player = Bukkit.getPlayer(renter);
        if (player == null) return;

        Inventory inventory = player.getOpenInventory().getTopInventory();
        if (!(inventory.getHolder() instanceof FrameworkMenu)) return;

        player.closeInventory();
    }

    public static String locationString(Location signLocation) {
        int x = (int) signLocation.getX();
        int y = (int) signLocation.getY();
        int z = (int) signLocation.getZ();
        return x + ", " + y + ", " + z;
    }
}