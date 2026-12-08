package io.github.mbero.mb2e.adapter.in.web;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lists every spelling under which a local folder can appear in an error text: as configured, as an absolute
 * path, and as the real path behind a symbolic link. The temporary folder of the JVM is always included.
 */
public final class LocalPaths {

    private LocalPaths() {
    }

    /** Returns the spellings of {@code folders} and of the temporary folder of the JVM, longest first. */
    public static List<String> spellings(List<String> folders) {
        return spellings(folders, System.getProperty("java.io.tmpdir"));
    }

    /** Returns the spellings of {@code folders} and of {@code temporaryFolder}, longest first. */
    public static List<String> spellings(List<String> folders, String temporaryFolder) {
        List<String> all = new ArrayList<>(folders);
        all.add(temporaryFolder);
        Set<String> out = new LinkedHashSet<>();
        for (String folder : all) {
            if (folder == null || folder.isBlank()) {
                continue;
            }
            add(out, folder);
            try {
                Path path = Path.of(folder);
                add(out, path.toAbsolutePath().normalize().toString());
                add(out, path.toRealPath().toString());
            } catch (IOException | InvalidPathException | SecurityException missing) {
                // A folder that does not exist yet has no real path; the other spellings still count.
            }
        }
        return out.stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
    }

    private static void add(Set<String> out, String path) {
        String trimmed = path;
        while (trimmed.length() > 1 && (trimmed.endsWith("/") || trimmed.endsWith("\\"))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.length() > 1) {
            out.add(trimmed);
        }
    }
}
