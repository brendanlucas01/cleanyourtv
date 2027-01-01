package com.lionlev.tv.capacity;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The panel that drops down over the home screen from the launcher's RAM pill: CPU, RAM and storage dials, and the
 * open apps as bubbles that pop to close. It reports only what it measured. Back closes it.
 */
public final class PanelActivity extends Activity {
    private static final int SCRIM = 0x73000000, PANEL = 0xFF161719, EDGE = 0xFF3A3B40;
    private static final int INK = 0xFFF4EFE9, MUTED = 0xFFA5A7AD, FOCUS_INK = 0xFF111214;
    private static final float WIDTH_DP = 400, TOP_DP = 100, SIDE_DP = 40, PAD_DP = 14, RADIUS_DP = 18;
    private static final float AREA_MAX_DP = 222, AREA_MIN_DP = 130, CHROME_DP = 310, BUTTON_DP = 34;
    private static final int MAX_BUBBLES = 8, TEXT_SP = 12;
    private static final long DIAL_MS = 2000, SETTLE_MS = 1500, POP_ALL_GAP_MS = 180;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CpuLoad cpu = new CpuLoad();
    /** Packages popped and not yet reported, with their names. */
    private final Map<String, String> popped = new LinkedHashMap<>();
    /** Open apps not popped yet, largest first; only the first MAX_BUBBLES are on the field. */
    private final List<RunningApps.App> open = new ArrayList<>();
    private final Runnable report = this::report;
    private HandlerThread worker;
    private volatile Handler background;
    private DiagnosticSource source;
    private DialView cpuDial, ramDial, storageDial;
    private BubbleField field;
    private TextView notice, message;
    private Button popAll, details;
    private long freeBeforeMb = -1;
    private int areaWidth, areaHeight;

    /** Sizes the bubble area to the screen and puts the panel in the top corner, under the pill. */
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        float screenDp = getResources().getDisplayMetrics().heightPixels / getResources().getDisplayMetrics().density;
        areaWidth = dp(WIDTH_DP - 2 * PAD_DP);
        areaHeight = dp(Math.max(AREA_MIN_DP, Math.min(AREA_MAX_DP, screenDp - CHROME_DP)));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(SCRIM);
        root.setClipChildren(false);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(WIDTH_DP), -2, Gravity.TOP | Gravity.END);
        corner.topMargin = dp(TOP_DP);
        corner.setMarginEnd(dp(SIDE_DP));
        root.addView(buildPanel(), corner);
        setContentView(root);
        popAll.requestFocus();
    }

    /** Starts the worker that reads the dials and looks for open apps. */
    @Override public void onResume() {
        super.onResume();
        Log.i(RunningApps.TAG, "event=panel_open");
        worker = new HandlerThread("capacity-panel");
        worker.start();
        background = new Handler(worker.getLooper());
        source = new DiagnosticSource();
        readDials(background);
        scan();
    }

    /** Stops all reading and animation: nothing runs while the panel is not in front. */
    @Override public void onPause() {
        background = null;
        ui.removeCallbacksAndMessages(null);
        if (source != null) source.close();
        source = null;
        if (worker != null) worker.quitSafely();
        worker = null;
        popped.clear();
        field.clear();
        super.onPause();
    }

    /** The D-pad finds its own way among the bubbles, wherever the scatter put them (BubbleLayout.next). */
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int dx = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1
                : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 0;
        int dy = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? 1
                : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0;
        if (dx == 0 && dy == 0) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN) move(dx, dy);
        return true;
    }

    /** Moves the focus one D-pad step, or onto the first target when nothing has it. */
    private void move(int dx, int dy) {
        List<View> targets = targets();
        int from = targets.indexOf(getCurrentFocus());
        if (from < 0) {
            targets.get(0).requestFocus();
            return;
        }
        List<float[]> points = new ArrayList<>();
        for (View target : targets) points.add(centre(target));
        int to = BubbleLayout.next(points, field.targets().size(), from, dx, dy);
        if (to >= 0) targets.get(to).requestFocus();
    }

    /** Everything the D-pad can reach: the bubbles, then the two buttons. */
    private List<View> targets() {
        List<View> views = field.targets();
        views.add(popAll);
        views.add(details);
        return views;
    }

    /** The middle of a view, {x, y}, in window pixels. */
    private static float[] centre(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return new float[]{at[0] + view.getWidth() / 2f, at[1] + view.getHeight() / 2f};
    }

    /** The card: dials, a divider, the bubble area, two lines of text and the buttons. */
    private LinearLayout buildPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClipChildren(false);
        panel.setPadding(dp(PAD_DP), dp(PAD_DP), dp(PAD_DP), dp(PAD_DP));
        GradientDrawable card = new GradientDrawable();
        card.setColor(PANEL);
        card.setCornerRadius(dp(RADIUS_DP));
        card.setStroke(dp(1), EDGE);
        panel.setBackground(card);
        panel.addView(buildDials());
        View line = new View(this);
        line.setBackgroundColor(EDGE);
        panel.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        panel.addView(buildArea(), new LinearLayout.LayoutParams(-1, areaHeight));
        message = text(MUTED);
        message.setMinLines(2);
        message.setMaxLines(2);
        panel.addView(message);
        panel.addView(buildButtons());
        return panel;
    }

    /** CPU, RAM and storage side by side. */
    private LinearLayout buildDials() {
        LinearLayout row = new LinearLayout(this);
        cpuDial = new DialView(this, getString(R.string.panel_cpu));
        ramDial = new DialView(this, getString(R.string.panel_ram));
        storageDial = new DialView(this, getString(R.string.panel_storage));
        for (DialView dial : new DialView[]{cpuDial, ramDial, storageDial}) {
            row.addView(dial, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return row;
    }

    /** The bubble field over the text shown when there is nothing to pop. */
    private FrameLayout buildArea() {
        FrameLayout area = new FrameLayout(this);
        area.setClipChildren(false);
        notice = text(INK);
        notice.setGravity(Gravity.CENTER);
        area.addView(notice, new FrameLayout.LayoutParams(-1, -1));
        field = new BubbleField(this);
        area.addView(field, new FrameLayout.LayoutParams(areaWidth, areaHeight));
        return area;
    }

    /** Pop all, and Details, which opens the full readings screen. */
    private LinearLayout buildButtons() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        popAll = button(R.string.panel_pop_all);
        popAll.setOnClickListener(v -> popAll());
        details = button(R.string.panel_details);
        details.setOnClickListener(v -> {
            startActivity(new Intent(this, StatsActivity.class));
            finish();
        });
        row.addView(popAll, new LinearLayout.LayoutParams(-2, dp(BUTTON_DP)));
        LinearLayout.LayoutParams spaced = new LinearLayout.LayoutParams(-2, dp(BUTTON_DP));
        spaced.setMarginStart(dp(PAD_DP));
        row.addView(details, spaced);
        return row;
    }

    /** A rounded button that turns light when focused. */
    private Button button(int label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(TEXT_SP);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        button.setPadding(dp(PAD_DP), 0, dp(PAD_DP), 0);
        button.setBackgroundResource(R.drawable.panel_button);
        button.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{FOCUS_INK, INK}));
        return button;
    }

    /** A line of panel text in this colour. */
    private TextView text(int color) {
        TextView view = new TextView(this);
        view.setTextColor(color);
        view.setTextSize(TEXT_SP);
        return view;
    }

    /** dp to pixels on this screen. */
    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Refreshes the three dials every DIAL_MS while this run's loop is the current one. */
    private void readDials(Handler loop) {
        loop.post(new Runnable() {
            @Override public void run() {
                if (background != loop) return;
                int load = cpu.percent(SystemClock.elapsedRealtimeNanos() / 1000);
                long[] memory = memoryMb();
                File data = Environment.getDataDirectory();
                int ram = StatsCapacity.usedPercent(memory[0], memory[1]);
                int storage = StatsCapacity.usedPercent(data.getUsableSpace(), data.getTotalSpace());
                ui.post(() -> {
                    if (background != loop) return;
                    cpuDial.set(load);
                    ramDial.set(ram);
                    storageDial.set(storage);
                });
                loop.postDelayed(this, DIAL_MS);
            }
        });
    }

    /** {available, total} RAM in MB, -1 for what cannot be read. */
    private static long[] memoryMb() {
        try (FileReader input = new FileReader("/proc/meminfo")) {
            return MemoryCapacity.readMb(input);
        } catch (IOException unreadable) {
            Log.w(RunningApps.TAG, "event=meminfo_unreadable");
            return new long[]{-1, -1};
        }
    }

    /** Looks for open apps off the main thread. */
    private void scan() {
        Handler loop = background;
        DiagnosticSource diagnostic = source;
        notice.setText(R.string.panel_scanning);
        loop.post(() -> {
            RunningApps.Result result = RunningApps.scan(this, diagnostic);
            ui.post(() -> {
                if (background == loop) showScan(result);
            });
        });
    }

    /** Draws what the scan found, or says why there is nothing. */
    private void showScan(RunningApps.Result result) {
        open.clear();
        if (result.status != RunningApps.Status.OK) {
            notice.setText(result.status == RunningApps.Status.NO_PERMISSION
                    ? R.string.permission_needed : R.string.unavailable);
            return;
        }
        open.addAll(result.apps);
        drawBubbles();
        message.setText(open.size() > MAX_BUBBLES
                ? getString(R.string.panel_count_shown, MAX_BUBBLES, open.size())
                : getString(R.string.panel_count, open.size()));
    }

    /** Scatters the next MAX_BUBBLES open apps and puts the focus on the biggest. */
    private void drawBubbles() {
        field.show(open.subList(0, Math.min(open.size(), MAX_BUBBLES)), areaWidth, areaHeight, this::pop);
        notice.setText(open.isEmpty() ? getString(R.string.panel_clear) : "");
        List<View> bubbles = field.targets();
        // Posted: a view cannot take focus before it has a size.
        if (!bubbles.isEmpty()) field.post(() -> bubbles.get(0).requestFocus());
    }

    private void popAll() {
        if (soundPlaying()) return;
        List<RunningApps.App> all = new ArrayList<>(open);
        Collections.shuffle(all);
        for (int i = 0; i < all.size(); i++) {
            RunningApps.App app = all.get(i);
            ui.postDelayed(() -> pop(app), i * POP_ALL_GAP_MS);
        }
    }

    /** Asks Android to close one app, bursts its bubble, and reports once the popping pauses. */
    private void pop(RunningApps.App app) {
        if (!open.contains(app) || soundPlaying()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            openAppInfo(app.pkg);   // Android 14 lets an app close only itself
            return;
        }
        if (popped.isEmpty()) freeBeforeMb = memoryMb()[0];
        if (!RunningApps.close(this, app.pkg)) {
            message.setText(getString(R.string.panel_refused, app.label));
            return;
        }
        popped.put(app.pkg, app.label);
        open.remove(app);
        moveFocusFrom(field.bubbleOf(app.pkg));
        field.pop(app.pkg);
        if (open.isEmpty()) notice.setText(R.string.panel_clear);
        ui.removeCallbacks(report);
        ui.postDelayed(report, SETTLE_MS);
    }

    /** Hands the focus of a bubble about to burst to the closest one left, or to Pop all. */
    private void moveFocusFrom(View leaving) {
        if (leaving == null || !leaving.hasFocus()) return;
        float[] from = centre(leaving);
        View next = popAll;
        double closest = Double.MAX_VALUE;
        for (View bubble : field.targets()) {
            float[] to = centre(bubble);
            double distance = Math.hypot(to[0] - from[0], to[1] - from[1]);
            if (bubble != leaving && distance < closest) {
                next = bubble;
                closest = distance;
            }
        }
        next.requestFocus();
    }

    /** Closing apps while something plays could stop it, so nothing is closed then. */
    private boolean soundPlaying() {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null || !audio.isMusicActive()) return false;
        message.setText(R.string.cleanup_playing);
        return true;
    }

    private void openAppInfo(String pkg) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
        } catch (ActivityNotFoundException missing) {
            message.setText(R.string.settings_missing);
        }
    }

    /** Looks again after the pops and says what changed: the free RAM measured, and what is still running. */
    private void report() {
        Handler loop = background;
        DiagnosticSource diagnostic = source;
        if (loop == null) return;
        Map<String, String> asked = new LinkedHashMap<>(popped);
        popped.clear();
        long before = freeBeforeMb;
        loop.post(() -> {
            RunningApps.Result now = RunningApps.scan(this, diagnostic);
            long after = memoryMb()[0];
            ui.post(() -> {
                if (background == loop) showReport(asked, gainMb(before, after), now.running);
            });
        });
    }

    /** Writes the one-line result of the pops. */
    private void showReport(Map<String, String> asked, long gainMb, Set<String> running) {
        if (field.targets().isEmpty() && !open.isEmpty()) drawBubbles();   // the next batch of a long list
        List<String> still = stillRunning(asked, running);
        String what = asked.size() == 1 ? asked.values().iterator().next()
                : getString(R.string.panel_many, asked.size());
        String line = gainMb > 0 ? getString(R.string.panel_popped, what, gainMb)
                : getString(R.string.panel_popped_flat, what);
        if (!still.isEmpty()) line += "\n" + getString(R.string.panel_still_running, String.join(", ", still));
        message.setText(line);
        Log.i(RunningApps.TAG, "event=report popped=" + asked.size() + " gain_mb=" + gainMb + " still=" + still.size());
    }

    /** How much more RAM is free than before, 0 when it did not grow or either reading is missing. */
    static long gainMb(long before, long after) {
        return before < 0 || after < 0 ? 0 : Math.max(0, after - before);
    }

    /** The names of the popped apps that have a process again, or still. */
    static List<String> stillRunning(Map<String, String> asked, Set<String> running) {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, String> app : asked.entrySet()) {
            if (running.contains(app.getKey())) names.add(app.getValue());
        }
        return names;
    }
}
