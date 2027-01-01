/*
 * The rules behind the two rows: which shared programs become cards, in what order, which poster addresses
 * may be opened and which cached pictures make room. Plain Java with no Android imports, so it runs in JVM tests.
 */
package io.github.cleanyourtv.homerows;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Pure selection and validation rules. */
final class RowsRules {

    static final int KIND_CONTINUE = 0;
    static final int KIND_RECOMMENDED = 1;
    /** The most cards one app gets in one row. */
    static final int CARDS_PER_ROW = 20;
    private static final long MINUTE_MS = 60_000L;

    private RowsRules() {
    }

    /** One program an app shared, reduced to what a card needs. Immutable. */
    static final class Program {
        final String pkg;
        final int kind;
        final String title;
        final String poster;
        final String intent;
        /** Larger comes first: last engagement time for continue watching, weight for recommended. */
        final long rank;
        /** 0 to 100; 0 when the app gave no position. */
        final int progress;
        /** Whole minutes still to watch, rounded up; 0 when unknown. */
        final int minutesLeft;

        Program(String pkg, int kind, String title, String poster, String intent, long rank, int progress,
                int minutesLeft) {
            this.pkg = pkg;
            this.kind = kind;
            this.title = title;
            this.poster = poster;
            this.intent = intent;
            this.rank = rank;
            this.progress = progress;
            this.minutesLeft = minutesLeft;
        }
    }

    /** A cached file as the trim rule sees it. Immutable. */
    static final class CacheEntry {
        final String name;
        final long bytes;
        final long lastUsed;

        CacheEntry(String name, long bytes, long lastUsed) {
            this.name = name;
            this.bytes = bytes;
            this.lastUsed = lastUsed;
        }
    }

    /**
     * The cards to show: programs with a package and something to show (title or poster), best rank first
     * (equal ranks keep their order), no card twice, at most {@link #CARDS_PER_ROW} per app and row.
     *
     * @param all every program read; not changed.
     * @return a new list; empty when nothing qualifies.
     */
    static List<Program> select(List<Program> all) {
        List<Program> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparingLong((Program p) -> p.rank).reversed());
        Set<String> seen = new HashSet<>();
        Map<String, Integer> counts = new HashMap<>();
        List<Program> out = new ArrayList<>();
        for (Program p : sorted) {
            if (p.pkg.isEmpty() || (p.title.isEmpty() && p.poster.isEmpty())) continue;
            String row = p.pkg + '\n' + p.kind;
            int count = counts.getOrDefault(row, 0);
            if (count >= CARDS_PER_ROW || !seen.add(row + '\n' + p.title + '\n' + p.intent)) continue;
            counts.put(row, count + 1);
            out.add(p);
        }
        return out;
    }

    /** How far into the program the viewer is, 0 to 100; 0 when position or duration is missing. */
    static int progressPercent(long positionMs, long durationMs) {
        if (positionMs <= 0 || durationMs <= 0) return 0;
        return (int) Math.max(1, Math.min(100, Math.round(positionMs * 100.0 / durationMs)));
    }

    /** Whole minutes still to watch, rounded up; 0 when position or duration is missing or past the end. */
    static int minutesLeft(long positionMs, long durationMs) {
        if (positionMs <= 0 || durationMs <= positionMs) return 0;
        return (int) Math.min(Integer.MAX_VALUE, (durationMs - positionMs + MINUTE_MS - 1) / MINUTE_MS);
    }

    /**
     * Whether a poster address may be opened: https, or a picture on this TV (android.resource, content),
     * never this app's own provider. Anything else, plain http included, is refused.
     */
    static boolean isPosterAllowed(String address, String ownAuthority) {
        if (address == null) return false;
        String lower = address.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://") || lower.startsWith("android.resource://")) return true;
        if (!lower.startsWith("content://")) return false;
        String rest = lower.substring("content://".length());
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        // "user@authority" reaches the same provider, so compare what follows the last '@'.
        return !authority.substring(authority.lastIndexOf('@') + 1).equals(ownAuthority.toLowerCase(Locale.ROOT));
    }

    /**
     * The largest power of two that still leaves the picture at least as wide and tall as wanted, so a large
     * poster is decoded small. 1 for unknown sizes.
     */
    static int sampleSize(int width, int height, int wantWidth, int wantHeight) {
        if (width <= 0 || height <= 0 || wantWidth <= 0 || wantHeight <= 0) return 1;
        int sample = 1;
        while (width / (sample * 2) >= wantWidth && height / (sample * 2) >= wantHeight) sample *= 2;
        return sample;
    }

    /**
     * The cache file's name for an address: its SHA-256 in hex, so no address is readable from the file list.
     *
     * @throws IllegalStateException when the platform has no SHA-256, which Android always has.
     */
    static String cacheName(String address) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 missing", e);
        }
    }

    /**
     * The names to delete so the cache fits the limit, longest unused first.
     *
     * @param entries    the files now cached; not changed.
     * @param limitBytes the most the cache may hold.
     */
    static List<String> toEvict(List<CacheEntry> entries, long limitBytes) {
        long total = 0;
        for (CacheEntry e : entries) total += e.bytes;
        if (total <= limitBytes) return Collections.emptyList();
        List<CacheEntry> oldest = new ArrayList<>(entries);
        oldest.sort(Comparator.comparingLong(e -> e.lastUsed));
        List<String> out = new ArrayList<>();
        for (CacheEntry e : oldest) {
            if (total <= limitBytes) break;
            out.add(e.name);
            total -= e.bytes;
        }
        return out;
    }
}
