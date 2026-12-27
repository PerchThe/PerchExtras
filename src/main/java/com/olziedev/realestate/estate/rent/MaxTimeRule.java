package com.olziedev.realestate.estate.rent;

import com.olziedev.realestate.utils.Utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record MaxTimeRule(long millis) {

    public static boolean isRequested(String input, String tag) {
        if (input == null || tag == null || tag.isBlank()) return false;
        return Pattern.compile("(?:^|\\s)" + Pattern.quote(tag) + "(?:\\s|$)", Pattern.CASE_INSENSITIVE)
                .matcher(input)
                .find();
    }

    public static MaxTimeRule parse(String input, String tag) {
        if (input == null || tag == null || tag.isBlank()) return null;

        Matcher matcher = Pattern.compile(
                "(?:^|\\s)" + Pattern.quote(tag) + "\\s+(\\S+)(?=\\s|$)",
                Pattern.CASE_INSENSITIVE
        ).matcher(input);
        if (!matcher.find()) return null;

        long seconds = Utils.parseShortTime(matcher.group(1));
        if (seconds <= 0L) return null;
        return new MaxTimeRule(seconds * 1000L);
    }
}
