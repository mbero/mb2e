package io.github.mbero.mb2e.domain.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the flat {@code video.*} keys of a front matter block and checks their values.
 * <p>It is separate from the site's front matter parser, so the site output never depends on it.
 */
final class VideoSettings {

    private static final Pattern KEY = Pattern.compile("^(video\\.[A-Za-z0-9_.-]+)\\s*:\\s*(.*)$");
    private static final Set<String> KNOWN = Set.of("video.lang", "video.length", "video.voice", "video.revision");
    private static final Pattern REVISION = Pattern.compile("[1-9][0-9]{0,8}");
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}(-[A-Z]{2})?");
    private static final int MAX_VOICE = 64;

    /** The settings of one note; {@code problem} is null when they are valid, and a missing text is empty. */
    record Read(String lang, String length, String voice, int revision, String problem) {

        static Read invalid(String problem) {
            return new Read("", "", "", 0, problem);
        }
    }

    private VideoSettings() {
    }

    /** Reads the settings of a note text whose line breaks are already line feeds. */
    static Read read(String text) {
        Map<String, String> values = new HashMap<>();
        for (String line : frontMatter(text)) {
            Matcher key = KEY.matcher(line);
            if (!key.find()) {
                continue;
            }
            String name = key.group(1);
            if (!KNOWN.contains(name)) {
                return Read.invalid(name + " is not a video setting");
            }
            if (values.put(name, unquote(Js.trim(key.group(2)))) != null) {
                return Read.invalid(name + " appears twice");
            }
        }
        return check(values);
    }

    private static Read check(Map<String, String> values) {
        String revision = values.getOrDefault("video.revision", "");
        if (revision.isEmpty()) {
            return Read.invalid("video.revision is missing");
        }
        if (!REVISION.matcher(revision).matches()) {
            return Read.invalid("video.revision must be a positive whole number, not '" + revision + "'");
        }
        String length = values.getOrDefault("video.length", "");
        if (!length.isEmpty() && !length.equals("short") && !length.equals("standard")) {
            return Read.invalid("video.length must be short or standard, not '" + length + "'");
        }
        String lang = values.getOrDefault("video.lang", "");
        if (!lang.isEmpty() && !LANGUAGE.matcher(lang).matches()) {
            return Read.invalid("video.lang must be a language code such as en or pl, not '" + lang + "'");
        }
        String voice = values.getOrDefault("video.voice", "");
        if (voice.length() > MAX_VOICE) {
            return Read.invalid("video.voice must be at most " + MAX_VOICE + " characters");
        }
        return new Read(lang, length, voice, Integer.parseInt(revision), null);
    }

    /** The lines between the opening and the closing {@code ---}; none when the block is absent or open. */
    private static String[] frontMatter(String text) {
        String[] lines = text.split("\n", -1);
        if (!Js.trim(lines[0]).equals("---")) {
            return new String[0];
        }
        for (int end = 1; end < lines.length; end++) {
            if (Js.trim(lines[end]).equals("---")) {
                String[] block = new String[end - 1];
                System.arraycopy(lines, 1, block, 0, end - 1);
                return block;
            }
        }
        return new String[0];
    }

    private static String unquote(String value) {
        boolean quoted = value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"));
        return quoted ? Js.trim(value.substring(1, value.length() - 1)) : value;
    }
}
