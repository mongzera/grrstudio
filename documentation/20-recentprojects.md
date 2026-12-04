# RecentProjects

`com.mongzera.grrstudio.core.RecentProjects` persists recently opened project
folders so the last one can be restored on startup.

## Storage

Uses the Java `Preferences` API under the package node for
`RecentProjects` (`Preferences.userNodeForPackage`), so nothing is written into
the project itself. On Linux this is under `~/.java/.userPrefs`; on Windows it
uses the registry.

Keys:

- `recent.count` — number of stored entries.
- `recent.0`, `recent.1`, … — absolute, normalized paths, most recent first.

## Behavior

- Maximum of 10 entries.
- `add(Path)` normalizes to an absolute path, removes an existing duplicate,
  inserts at the front, trims to the maximum, and flushes the preferences.
- `getLastValid()` returns the first stored folder that still exists on disk.
  Deleted or moved projects are skipped, so a stale entry does not block
  startup.
- Malformed stored paths are ignored while loading.
- Persistence is best-effort: a `BackingStoreException` during flush is ignored
  and the application continues to work without saved recents.
