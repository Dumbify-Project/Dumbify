package org.dumbify.store;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** What is on offer, where each thing comes from, and which keys it must be signed with. The list is res/raw/apps.json. */
final class Shop {
    /** @param from "fdroid", "signal", or the address of a file its maker always keeps current
     *  @param rank which of F-Droid's files of one version is for this phone's processor, counted from the highest number */
    record App(String kind, String id, String name, int logo, String line, String from, int rank, Set<String> keys) {
        /** It has its own way to update, and its maker's address doesn't say which version it holds. */
        boolean self() { return from.startsWith("https"); }
    }
    /** @param code 0 when nobody says. @param sum the checksum its maker gives, or null */
    record Offer(String version, long code, String url, String sum) {}

    private static final String FDROID = "https://f-droid.org", SIGNAL = "https://updates.signal.org/android/latest.json";
    private static List<App> all;

    static synchronized List<App> all(Context c) {
        if (all != null) return all;
        try (InputStream in = c.getResources().openRawResource(R.raw.apps)) {
            JSONArray a = new JSONArray(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            List<App> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Set<String> keys = new java.util.HashSet<>();
                for (int k = 0; k < o.getJSONArray("keys").length(); k++) keys.add(o.getJSONArray("keys").getString(k));
                out.add(new App(o.getString("kind"), o.getString("id"), o.getString("name"), c.getResources().getIdentifier("logo_" + o.getString("id").replace('.', '_').toLowerCase(java.util.Locale.ROOT), "drawable", c.getPackageName()), o.getString("line"), o.getString("from"), o.getInt("rank"), Set.copyOf(keys)));
            }
            return all = List.copyOf(out);
        } catch (IOException | JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static App find(Context c, String id) {
        for (App a : all(c)) if (a.id.equals(id)) return a;
        return null;
    }

    // ---- What is on the phone

    static PackageInfo here(Context c, App a) {
        try {
            return c.getPackageManager().getPackageInfo(a.id, PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Signed with a key it may be signed with. The only thing that decides whether something is installed. */
    static boolean signed(App a, PackageInfo p) {
        SigningInfo s = p == null ? null : p.signingInfo;
        if (s == null || s.hasMultipleSigners() || !a.id.equals(p.packageName)) return false;
        Signature[] by = s.getApkContentsSigners();
        try {
            return by != null && by.length == 1 && a.keys.contains(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(by[0].toByteArray())));
        } catch (java.security.NoSuchAlgorithmException e) {
            return false;
        }
    }

    // ---- What its maker has

    static HttpURLConnection open(String url, long from) throws IOException {
        for (int hops = 0; hops < 6; hops++) {
            URI at = URI.create(url);
            if (!"https".equals(at.getScheme())) throw new IOException("not https");
            HttpURLConnection h = (HttpURLConnection) at.toURL().openConnection();
            h.setConnectTimeout(20_000);
            h.setReadTimeout(30_000);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("User-Agent", "Dumbify");                 // nothing about the phone
            h.setRequestProperty("Accept-Encoding", "identity");
            if (from > 0) h.setRequestProperty("Range", "bytes=" + from + "-");
            int code = h.getResponseCode();
            if (code / 100 == 3 && h.getHeaderField("Location") != null) { url = at.resolve(h.getHeaderField("Location")).toString(); h.disconnect(); continue; }
            if (code / 100 != 2) { h.disconnect(); throw new IOException("answer " + code); }
            return h;
        }
        throw new IOException("sent around in circles");
    }

    private static JSONObject ask(String url) throws IOException {
        HttpURLConnection h = open(url, 0);
        try (InputStream in = h.getInputStream()) {
            return new JSONObject(new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException(e);
        } finally {
            h.disconnect();
        }
    }

    /** The newest version. Asks only the one place this app comes from. */
    static Offer offer(App a) throws IOException {
        try {
            if (a.from.equals("signal")) {
                JSONObject o = ask(SIGNAL);
                return new Offer(o.getString("versionName"), o.getLong("versionCode"), o.getString("url"), o.getString("sha256sum"));
            }
            if (!a.from.equals("fdroid")) return new Offer(null, 0, a.from, null);
            JSONObject o = ask(FDROID + "/api/v1/packages/" + a.id);
            return pick(a, o);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** F-Droid names one file. Where a version has a file for each kind of processor, ours is always at the same place among them. */
    static Offer pick(App a, JSONObject o) throws JSONException, IOException {
        long wanted = o.getLong("suggestedVersionCode");
        JSONArray p = o.getJSONArray("packages");
        String version = null;
        for (int i = 0; i < p.length(); i++) if (p.getJSONObject(i).getLong("versionCode") == wanted) version = p.getJSONObject(i).getString("versionName");
        if (version == null) throw new IOException("no such version");
        List<Long> codes = new ArrayList<>();
        for (int i = 0; i < p.length(); i++) if (version.equals(p.getJSONObject(i).getString("versionName"))) codes.add(p.getJSONObject(i).getLong("versionCode"));
        codes.sort(java.util.Comparator.reverseOrder());
        long code = codes.get(Math.min(a.rank, codes.size() - 1));
        return new Offer(version, code, FDROID + "/repo/" + a.id + "_" + code + ".apk", null);
    }

    private Shop() {}
}
