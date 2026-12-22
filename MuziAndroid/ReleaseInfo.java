package com.songsbank.muzi;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class ReleaseInfo {
    static final String REPO = "songsbank3129/MusicApp3129";
    static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final Pattern PACKAGE = Pattern.compile("(?m)^Android package: ([a-zA-Z0-9._]+)\\r?$");
    private static final Pattern CODE = Pattern.compile("(?m)^Android versionCode: ([0-9]{1,10})\\r?$");
    final String tag, digest;
    final URL url;
    final long size;

    private ReleaseInfo(String tag, URL url, long size, String digest) {
        this.tag = tag;
        this.url = url;
        this.size = size;
        this.digest = digest;
    }

    // A workflow code also distinguishes re-builds tagged with the same version name.
    static ReleaseInfo newer(JSONObject release, String packageName, String installed, long installedCode)
            throws JSONException, IOException {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null;
        String tag = release.getString("tag_name");
        String notes = release.optString("body", "");
        Matcher pkg = PACKAGE.matcher(notes);
        boolean marked = pkg.find();
        boolean studio = "com.songsbank.muzistudio".equals(packageName);
        if (!studio && marked && !packageName.equals(pkg.group(1))) return null;
        Matcher code = CODE.matcher(notes);
        if (!studio && marked && code.find()) {
            if (Long.parseLong(code.group(1)) <= installedCode) return null;
        } else if (!newerName(tag, installed)) return null;

        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name");
            if (!name.toLowerCase(Locale.ROOT).endsWith(".apk")) continue;
            // The separate Studio publisher uses Muzi-v<version>.apk in this repository.
            if (studio != name.equals("Muzi-" + tag + ".apk")) continue;
            if (!studio && marked && !"Muzi.apk".equals(name)) continue;
            URL url = new URL(asset.getString("browser_download_url"));
            String path = "/" + REPO + "/releases/download/" + tag + "/";
            if (!safeUrl(url) || !"github.com".equalsIgnoreCase(url.getHost())
                    || !url.getPath().equals(path + name) || url.getPath().contains("/../")
                    || !url.getPath().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                throw new IOException("Unexpected release URL");
            }
            long size = asset.getLong("size");
            if (size <= 0 || size > 512L * 1024 * 1024) throw new IOException("Invalid APK size");
            String digest = asset.isNull("digest") ? "" : asset.optString("digest", "");
            if (!digest.isEmpty() && !digest.matches("sha256:[a-fA-F0-9]{64}"))
                throw new IOException("Invalid APK checksum");
            return new ReleaseInfo(tag, url, size, digest);
        }
        return null;
    }

    static boolean safeUrl(URL url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return "https".equalsIgnoreCase(url.getProtocol()) && url.getUserInfo() == null
                && (url.getPort() == -1 || url.getPort() == 443)
                && (host.equals("github.com") || host.equals("api.github.com")
                    || host.endsWith(".githubusercontent.com"));
    }

    static boolean newerName(String tag, String installed) {
        if (installed == null) return false;
        String a = tag.replaceFirst("^[vV]", "");
        String b = installed.replaceFirst("^[vV]", "");
        String numeric = "[0-9]{1,9}(?:\\.[0-9]{1,9}){0,3}";
        if (!a.matches(numeric) || !b.matches(numeric)) return false;
        String[] left = a.split("\\."), right = b.split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int x = i < left.length ? Integer.parseInt(left[i]) : 0;
            int y = i < right.length ? Integer.parseInt(right[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
}
