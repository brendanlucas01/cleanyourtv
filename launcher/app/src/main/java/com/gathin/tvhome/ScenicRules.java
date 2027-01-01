package com.gathin.tvhome;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The rules of the scenic home (scenic_home) that need no screen, so JVM tests can run them. */
final class ScenicRules {

    /** How long the open dock or the rows stay after the last key before folding away. */
    static final long IDLE_FOLD_MS = 30_000L;

    private ScenicRules() {
    }

    /** Whether a key opens the resting dock: the arrows and OK. Volume, Back, Home and the rest keep their jobs. */
    static boolean wakes(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return true;
            default:
                return false;
        }
    }

    /**
     * The picture that goes with the greeting.
     *
     * @param hour 0 to 23; anything outside counts as night.
     */
    static String emoji(int hour) {
        if (hour < 5 || hour >= 22) return "\uD83C\uDF19";        // crescent moon
        if (hour < 12) return "\u2600\uFE0F";                      // sun
        if (hour < 17) return "\uD83C\uDF24\uFE0F";                // sun behind a small cloud
        return "\uD83C\uDF07";                                     // sunset
    }

    /**
     * Where a row of cards sits, in dp from the top of a 540 dp screen, as in the approved mock-up. With the first
     * row chosen the second one peeks in from below; choosing the second moves both up so its cards fit.
     *
     * @param row    the row placed, 0 or 1.
     * @param chosen the row that holds focus, 0 or 1.
     */
    static int rowTopDp(int row, int chosen) {
        if (chosen == 0) return row == 0 ? 235 : 445;
        return row == 0 ? 200 : 370;
    }

    /** One program an app shared, as a card. Immutable. */
    static final class Card {
        /** 0 is continue watching, 1 is recommended. */
        final int kind;
        final String pkg, title, poster, intent;
        /** 0 to 100, and whole minutes still to watch; 0 when unknown. */
        final int progress, minutesLeft;

        Card(String pkg, int kind, String title, String poster, String intent, int progress, int minutesLeft) {
            this.pkg = pkg;
            this.kind = kind;
            this.title = title;
            this.poster = poster;
            this.intent = intent;
            this.progress = progress;
            this.minutesLeft = minutesLeft;
        }
    }

    /** The most cards a row holds, whatever it is given. */
    static final int CARDS_PER_ROW = 20;

    /**
     * Cards grouped into each app's rows: continue watching before recommended, empty rows left out, order kept,
     * unknown kinds dropped, at most {@link #CARDS_PER_ROW} cards a row.
     *
     * @param cards not changed.
     * @return package name to its one or two rows; unmodifiable.
     */
    static Map<String, List<List<Card>>> byApp(List<Card> cards) {
        Map<String, List<List<Card>>> sorted = new HashMap<>();
        for (Card card : cards) {
            if (card.kind < 0 || card.kind > 1) continue;
            List<List<Card>> rows = sorted.computeIfAbsent(card.pkg,
                    pkg -> Arrays.asList(new ArrayList<>(), new ArrayList<>()));
            if (rows.get(card.kind).size() < CARDS_PER_ROW) rows.get(card.kind).add(card);
        }
        Map<String, List<List<Card>>> out = new HashMap<>();
        for (Map.Entry<String, List<List<Card>>> app : sorted.entrySet()) {
            List<List<Card>> rows = new ArrayList<>(2);
            for (List<Card> row : app.getValue()) {
                if (!row.isEmpty()) rows.add(Collections.unmodifiableList(row));
            }
            out.put(app.getKey(), Collections.unmodifiableList(rows));
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * The first of the tiles the folded dock shows: the window of {@code shown} that starts at the first tile on
     * screen, pulled back so it never runs past the last app.
     */
    static int windowStart(int firstOnScreen, int apps, int shown) {
        return Math.max(0, Math.min(firstOnScreen, apps - shown));
    }
}
