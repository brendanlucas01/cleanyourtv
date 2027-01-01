package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * scenic_home: Home rests as a large clock and a small dock. The first arrow or OK opens the dock; Down on an app
 * that shares something raises the dock and shows its rows. Back folds one step, and Home, a return from an app
 * or 30 idle seconds fold it all.
 */
final class ScenicHome {

    /** What Home shows: the folded dock, the open dock, or an app's rows. */
    enum State { REST, OPEN, ROWS }

    /** What the launcher does for this class. */
    interface Host {
        void focusTile(int position);

        int lastFocused();

        /** A popup, the app library or reorder mode holds the remote: nothing folds under it. */
        boolean busy();

        /** Starts an activity, telling the viewer if that fails. */
        void open(Intent intent);
    }

    private static final String TAG = "TvHome.Scenic";
    private static final long ROWS_FRESH_MS = 60_000L;

    private final Activity activity;
    private final RecyclerView grid;
    private final AppAdapter adapter;
    private final Host host;
    private final WallpaperPlayer wallpapers;
    private final ViewGroup pills;
    private final View catcher;
    private final ScenicRows rows;
    private final ScenicLook look;
    private final int gridFocus, pillFocus;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Runnable fold = this::idleFold;
    private Map<String, List<List<ScenicRules.Card>>> shared = Collections.emptyMap();
    private State state = State.REST;
    private long loadedAt;
    /** The key that opened the dock: its repeats and its release do nothing more. */
    private int swallowed;
    private int rowsApp;

    /**
     * @param dock    the single row's band, which also draws the frost and the raised dock's outline.
     * @param animate false for animations off or reduced motion.
     */
    ScenicHome(Activity activity, RecyclerView grid, AppAdapter adapter, DockDecoration dock,
               WallpaperPlayer wallpapers, boolean animate, Host host) {
        this.activity = activity;
        this.wallpapers = wallpapers;
        this.grid = grid;
        this.adapter = adapter;
        this.host = host;
        rows = new ScenicRows(activity, animate, this::pick);
        look = new ScenicLook(activity, grid, adapter, dock, rows.layer, animate);
        pills = activity.findViewById(R.id.topButtons);
        for (int id : new int[] {R.id.btnInputs, R.id.btnRam, R.id.btnWifi, R.id.btnSettings}) {
            BubblePills.attach((TextView) activity.findViewById(id));
        }
        // Something must hold focus while the dock rests, or Android would light up the first button.
        catcher = new View(activity);
        catcher.setDefaultFocusHighlightEnabled(false);
        ((ViewGroup) activity.findViewById(R.id.root)).addView(catcher, 0, new ViewGroup.LayoutParams(1, 1));
        gridFocus = grid.getDescendantFocusability();
        pillFocus = pills.getDescendantFocusability();
        rest(false);
        wallpapers.onShown(look::wallpaper);
    }

    /** @return whether the key was used up here; the launcher handles the rest as always. */
    boolean handleKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (state != State.REST) restartIdle();
        if (code == swallowed && !(down && event.getRepeatCount() == 0)) {
            if (!down) swallowed = 0;
            return true;
        }
        if (state == State.REST && down && ScenicRules.wakes(code)) {
            swallowed = code;
            open();
            return true;
        }
        return state == State.ROWS && rowsKey(code, down);
    }

    /** Down on a dock tile. Does nothing for an app that shares nothing. */
    void openRows(int position) {
        List<List<ScenicRules.Card>> found = shared.get(adapter.packageAt(position));
        if (state != State.OPEN || found == null) return;
        state = State.ROWS;
        rowsApp = position;
        wallpapers.scrolledAway(true);   // the caption would lie across the raised dock
        look.show(state, position, true);
        rows.open(found, adapter.labelAt(position), adapter.ambientColorAt(position));
        Log.i(TAG, "event=rows_open rows=" + found.size());
    }

    /** @return whether Back folded something. */
    boolean back() {
        if (state == State.ROWS) closeRows();
        else if (state == State.OPEN) rest(true);
        else return false;
        return true;
    }

    /** Folds everything away. */
    void rest(boolean moving) {
        main.removeCallbacks(fold);
        state = State.REST;
        catcher.setFocusable(true);
        catcher.requestFocus();
        grid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        pills.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        rows.close();
        wallpapers.scrolledAway(false);
        look.show(state, -1, moving);
    }

    /** Opens the dock if it rests, for a change that needs the tiles (reorder mode from Launcher settings). */
    void wake() {
        if (state == State.REST) open();
    }

    void tileFocused(int position) {
        if (state == State.OPEN) updateHint(position);
    }

    boolean hides(int position) {
        return look.hides(position);
    }

    void destroy() {
        main.removeCallbacksAndMessages(null);
        loader.shutdownNow();
        rows.destroy();
        look.destroy();
    }

    private boolean rowsKey(int code, boolean down) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down && !rows.moveRow(-1)) closeRows();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) rows.moveRow(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return rows.atEdge(true);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return rows.atEdge(false);
            default:
                return false;
        }
    }

    private void open() {
        state = State.OPEN;
        grid.setDescendantFocusability(gridFocus);
        pills.setDescendantFocusability(pillFocus);
        look.show(state, -1, true);
        host.focusTile(host.lastFocused());
        // Only once focus has moved: taking it from the catcher first would send it to a top button.
        main.post(() -> {
            if (state != State.REST) catcher.setFocusable(false);
        });
        loadRows();
        restartIdle();
    }

    private void closeRows() {
        state = State.OPEN;
        look.show(state, -1, true);
        host.focusTile(rowsApp);
        rows.close();
        wallpapers.scrolledAway(false);
        updateHint(rowsApp);
    }

    /** Reads the rows off the main thread, at most once a minute. */
    private void loadRows() {
        if (loadedAt != 0 && SystemClock.uptimeMillis() - loadedAt < ROWS_FRESH_MS) {
            updateHint(host.lastFocused());
            return;
        }
        loadedAt = SystemClock.uptimeMillis();
        loader.execute(() -> {
            Map<String, List<List<ScenicRules.Card>>> found = HomeRowsClient.load(activity.getApplicationContext());
            main.post(() -> {
                shared = found;
                if (state == State.OPEN) updateHint(host.lastFocused());
            });
        });
    }

    private void updateHint(int position) {
        List<List<ScenicRules.Card>> found = shared.get(adapter.packageAt(position));
        look.hint(found == null ? "" : activity.getString(found.get(0).get(0).kind == 0
                ? R.string.rows_hint_continue : R.string.rows_hint_recommended));
    }

    /** OK on a card: open it in its app, or the app itself when the card's link cannot be used. */
    private void pick(ScenicRules.Card card) {
        if (HomeRowsClient.open(activity, card)) return;
        Intent app = activity.getPackageManager().getLeanbackLaunchIntentForPackage(card.pkg);
        if (app != null) host.open(app);
        else Toast.makeText(activity, R.string.not_available, Toast.LENGTH_SHORT).show();
    }

    private void idleFold() {
        if (host.busy() || !activity.hasWindowFocus()) restartIdle();
        else rest(true);
    }

    private void restartIdle() {
        main.removeCallbacks(fold);
        main.postDelayed(fold, ScenicRules.IDLE_FOLD_MS);
    }
}
