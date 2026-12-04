package com.mongzera.grrstudio.lang.grrts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves GRR-TS import specifiers to keys in the virtual project filesystem.
 */
public final class GrrTsImportResolver {

    /**
     * The web compiler ships some stdlib modules; this desktop port does not
     * assume any, so projects must provide their own imported files.
     */
    public static final Map<String, String> DEFAULT_STDLIB_MODULES = Map.of();

    private GrrTsImportResolver() {
    }

    public static String deriveAliasFromPath(String rawPath) {
        String[] parts = rawPath.split("/");
        String filename = parts.length == 0 ? "mod" : parts[parts.length - 1];

        String base = filename
                .replaceAll("(?i)\\.(grrts|ts|grr)$", "")
                .replaceAll("[^a-zA-Z0-9_]", "_");

        return base.isEmpty() ? "mod" : base;
    }

    public static String normalizePath(String path) {
        return path.replaceFirst("^\\./", "")
                .replaceFirst("^/", "")
                .trim();
    }

    public static String resolveImportFilePath(
            String importPath,
            String fromFilePath,
            Map<String, String> projectFiles,
            Map<String, String> stdlibFiles
    ) {
        Map<String, String> allFiles = new LinkedHashMap<>();

        allFiles.putAll(DEFAULT_STDLIB_MODULES);

        if (stdlibFiles != null) {
            allFiles.putAll(stdlibFiles);
        }

        allFiles.putAll(projectFiles);

        List<String> availablePaths = new ArrayList<>(allFiles.keySet());
        String cleanImport = normalizePath(importPath);

        if (cleanImport.startsWith("@std/")) {
            cleanImport = "std/" + cleanImport.substring(5);
        }

        if (allFiles.containsKey(cleanImport)) {
            return cleanImport;
        }

        for (String extension : new String[]{"", ".ts", ".grrts"}) {
            if (allFiles.containsKey(cleanImport + extension)) {
                return cleanImport + extension;
            }
        }

        List<String> fromDirParts = new ArrayList<>(
                List.of(normalizePath(fromFilePath).split("/"))
        );

        if (!fromDirParts.isEmpty()) {
            fromDirParts.remove(fromDirParts.size() - 1);
        }

        List<String> rawSegments = new ArrayList<>(fromDirParts);
        rawSegments.addAll(List.of(cleanImport.split("/")));

        List<String> resolvedSegments = new ArrayList<>();

        for (String segment : rawSegments) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }

            if (segment.equals("..")) {
                if (!resolvedSegments.isEmpty()) {
                    resolvedSegments.remove(resolvedSegments.size() - 1);
                }
            } else {
                resolvedSegments.add(segment);
            }
        }

        String relativeCandidate = String.join("/", resolvedSegments);

        for (String extension : new String[]{"", ".ts", ".grrts"}) {
            if (allFiles.containsKey(relativeCandidate + extension)) {
                return relativeCandidate + extension;
            }
        }

        String targetBase = cleanImport
                .replaceAll("(?i)\\.(ts|grrts)$", "")
                .toLowerCase(Locale.ROOT);

        for (String candidate : availablePaths) {
            String candidateNoExtension = normalizePath(candidate)
                    .replaceAll("(?i)\\.(ts|grrts)$", "")
                    .toLowerCase(Locale.ROOT);

            if (candidateNoExtension.equals(targetBase)
                    || candidateNoExtension.endsWith("/" + targetBase)) {
                return candidate;
            }
        }

        return null;
    }
}
