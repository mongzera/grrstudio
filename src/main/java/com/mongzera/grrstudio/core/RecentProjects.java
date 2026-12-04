package com.mongzera.grrstudio.core;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Remembers recently opened project folders, most recent first.
 *
 * <p>The list is stored through the {@link Preferences} API, so it survives
 * application restarts without writing files into the project itself.</p>
 */
public class RecentProjects {

    private static final int MAX_RECENT = 10;
    private static final String COUNT_KEY = "recent.count";
    private static final String ENTRY_KEY = "recent.";

    private final Preferences preferences;
    private final List<Path> recent = new ArrayList<>();

    public RecentProjects() {
        preferences = Preferences.userNodeForPackage(RecentProjects.class);
        load();
    }

    /**
     * Returns the most recent project folder that still exists on disk,
     * so a deleted folder does not block startup.
     */
    public Optional<Path> getLastValid() {
        return recent.stream().filter(Files::isDirectory).findFirst();
    }

    /**
     * Records a folder as the most recently opened project and persists
     * the updated list.
     */
    public void add(Path path) {
        Path normalized = path.toAbsolutePath().normalize();

        recent.removeIf(existing -> existing.equals(normalized));
        recent.add(0, normalized);

        while (recent.size() > MAX_RECENT) {
            recent.remove(recent.size() - 1);
        }

        save();
    }

    private void load() {
        recent.clear();

        int count = Math.max(0, Math.min(
                preferences.getInt(COUNT_KEY, 0),
                MAX_RECENT
        ));

        for (int i = 0; i < count; i++) {
            String value = preferences.get(ENTRY_KEY + i, null);

            if (value == null || value.isBlank()) {
                continue;
            }

            try {
                recent.add(Path.of(value));
            } catch (InvalidPathException ignored) {
                // Skip malformed entries written by older versions.
            }
        }
    }

    private void save() {
        preferences.putInt(COUNT_KEY, recent.size());

        for (int i = 0; i < recent.size(); i++) {
            preferences.put(ENTRY_KEY + i, recent.get(i).toString());
        }

        try {
            preferences.flush();
        } catch (BackingStoreException ignored) {
            // Persistence is best-effort; the app still works without it.
        }
    }
}
