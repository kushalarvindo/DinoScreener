package com.kushalarvindo.dinoscreener;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure semver comparison and trusted GitHub APK download URL validation. */
final class UpdatePolicy {
    private static final Pattern DOTTED_VERSION = Pattern.compile("(?:^|[^A-Za-z0-9])v?(\\d+(?:\\.\\d+)+)");
    private static final Pattern SINGLE_VERSION = Pattern.compile("(?:^|[^A-Za-z0-9])v?(\\d+)");
    private static final Pattern PRERELEASE_TAG = Pattern.compile("(?i)(?:^|[-._])(preview|alpha|beta|rc|pre|dev)(?:[-._]?(\\d+))?");

    private UpdatePolicy() {}

    static boolean isAllowedApkUrl(String rawUrl) {
        if (rawUrl == null) return false;
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return false;
        try {
            URI parsed = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(parsed.getScheme())) return false;
            if (parsed.getUserInfo() != null || parsed.getRawUserInfo() != null) return false;
            String authority = parsed.getRawAuthority();
            if (authority == null || authority.contains("@")) return false;
            String rawPath = parsed.getRawPath();
            if (rawPath == null) return false;
            String rawLower = rawPath.toLowerCase(Locale.ROOT);
            if (rawLower.contains("..") || rawLower.contains("%2e") || rawLower.contains("%2f")
                    || rawLower.contains("\\") || rawLower.contains(";")) {
                return false;
            }
            URI normalized = parsed.normalize();
            String host = normalized.getHost() == null ? "" : normalized.getHost().toLowerCase(Locale.ROOT);
            String path = normalized.getPath() == null ? "" : normalized.getPath().toLowerCase(Locale.ROOT);
            if (!path.endsWith(".apk") || path.contains("..")) return false;
            if ("github.com".equals(host)) {
                return path.startsWith("/kushalarvindo/dinoscreener/releases/download/");
            }
            return "objects.githubusercontent.com".equals(host)
                    || "release-assets.githubusercontent.com".equals(host)
                    || host.endsWith(".release-assets.githubusercontent.com");
        } catch (Exception e) {
            return false;
        }
    }

    static final class ParsedVersion {
        final List<Integer> core;
        final boolean isPrerelease;
        final int stageRank;
        final int preNumber;

        ParsedVersion(List<Integer> core, boolean isPrerelease, int stageRank, int preNumber) {
            this.core = core;
            this.isPrerelease = isPrerelease;
            this.stageRank = stageRank;
            this.preNumber = preNumber;
        }
    }

    static ParsedVersion parseVersion(String raw) {
        List<Integer> core = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return new ParsedVersion(core, false, 99, 0);
        }
        String normalized = raw.trim();
        Matcher coreMatcher = DOTTED_VERSION.matcher(normalized);
        boolean found = coreMatcher.find();
        if (!found) {
            coreMatcher = SINGLE_VERSION.matcher(normalized);
            found = coreMatcher.find();
        }
        String tail = normalized;
        if (found) {
            String[] parts = coreMatcher.group(1).split("\\.");
            for (String p : parts) {
                try {
                    core.add(Integer.parseInt(p));
                } catch (NumberFormatException ignored) {
                    core.add(0);
                }
            }
            tail = normalized.substring(coreMatcher.end());
        }
        Matcher preMatcher = PRERELEASE_TAG.matcher(tail);
        boolean isPre = false;
        int stage = 99;
        int preNum = 0;
        if (preMatcher.find()) {
            isPre = true;
            String kind = preMatcher.group(1).toLowerCase(Locale.ROOT);
            if ("preview".equals(kind) || "pre".equals(kind) || "dev".equals(kind)) stage = 0;
            else if ("alpha".equals(kind)) stage = 1;
            else if ("beta".equals(kind)) stage = 2;
            else if ("rc".equals(kind)) stage = 3;
            String numStr = preMatcher.group(2);
            if (numStr != null && !numStr.isEmpty()) {
                try {
                    preNum = Integer.parseInt(numStr);
                } catch (NumberFormatException ignored) {
                    preNum = 0;
                }
            }
        }
        return new ParsedVersion(core, isPre, stage, preNum);
    }

    static boolean isNewerVersion(String candidate, String current) {
        ParsedVersion cand = parseVersion(candidate);
        ParsedVersion cur = parseVersion(current);
        if (cand.core.isEmpty()) return false;
        int len = Math.max(cand.core.size(), cur.core.size());
        for (int i = 0; i < len; i++) {
            int a = i < cand.core.size() ? cand.core.get(i) : 0;
            int b = i < cur.core.size() ? cur.core.get(i) : 0;
            if (a > b) return true;
            if (a < b) return false;
        }
        if (cur.isPrerelease != cand.isPrerelease) {
            return cur.isPrerelease && !cand.isPrerelease;
        }
        if (cand.isPrerelease) {
            if (cand.stageRank != cur.stageRank) return cand.stageRank > cur.stageRank;
            return cand.preNumber > cur.preNumber;
        }
        return false;
    }

    static String pickNewestAndroidRelease(String[][] rows, String currentVersion) {
        boolean allowPrerelease = parseVersion(currentVersion).isPrerelease;
        String best = null;
        for (String[] row : rows) {
            String tag = row[0] == null ? "" : row[0].trim();
            boolean draft = Boolean.parseBoolean(row[1]);
            String asset = row[2];
            boolean prerelease = row.length > 3 && Boolean.parseBoolean(row[3]);
            if (draft || tag.isEmpty()) continue;
            if (prerelease && !allowPrerelease) continue;
            boolean hasApk = asset != null && asset.toLowerCase(Locale.ROOT).endsWith(".apk");
            boolean androidTag = tag.toLowerCase(Locale.ROOT).contains("android");
            if (!hasApk && !androidTag) continue;
            if (best == null || isNewerVersion(tag, best)) {
                best = tag;
            }
        }
        return best;
    }
}
