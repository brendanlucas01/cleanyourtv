package com.lionlev.tv.capacity;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

/** The play area: one drifting bubble per open app, scattered differently each time, that pops away. */
final class BubbleField extends FrameLayout {
    private static final int FILL = 0xFF26272B, INK = 0xFFF4EFE9, FOCUS_FILL = 0xFFF2F2F4, FOCUS_INK = 0xFF111214;
    private static final int[] RINGS = {0xFF7F77DD, 0xFFE24B4A, 0xFF378ADD, 0xFFD85A30, 0xFFBA7517, 0xFF1D9E75};
    private static final float MIN_DP = 58, MAX_DP = 104, DEFAULT_DP = 70, BYTES_PER_DP = 4f * 1024 * 1024;
    private static final float GAP_DP = 8, DRIFT_DP = 4, RING_DP = 2, TEXT_SP = 11, PAD_DP = 4;
    private static final float FOCUS_SCALE = 1.12f, POP_SCALE = 1.45f;
    private static final float DOT_DP = 6, SPREAD_DP = 16;
    private static final int DOTS = 8;
    private static final long POP_MS = 220, SPARK_MS = 420, DRIFT_MIN_MS = 1300, DRIFT_SPAN_MS = 900;

    /** A bubble on screen with what it needs to drift and pop. */
    private static final class Bubble {
        final TextView view;
        final int ring;
        final List<ObjectAnimator> drift = new ArrayList<>();
        Bubble(TextView view, int ring) { this.view = view; this.ring = ring; }
    }

    private final Map<String, Bubble> bubbles = new LinkedHashMap<>();
    private final Random random = new Random();
    private final float density;

    BubbleField(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClipChildren(false);
    }

    /** Replaces the bubbles with these apps, scattered anew inside width x height pixels. */
    void show(List<RunningApps.App> apps, int width, int height, Consumer<RunningApps.App> onPop) {
        clear();
        float[] diameters = new float[apps.size()];
        for (int i = 0; i < diameters.length; i++) diameters[i] = diameter(apps.get(i).pssBytes) * density;
        List<BubbleLayout.Circle> spots = BubbleLayout.scatter(diameters, width, height, GAP_DP * density, random);
        for (int i = 0; i < spots.size(); i++) add(apps.get(i), spots.get(i), RINGS[i % RINGS.length], onPop);
    }

    /** Removes every bubble and stops its animation. */
    void clear() {
        for (Bubble bubble : bubbles.values()) stop(bubble);
        bubbles.clear();
        removeAllViews();
    }

    /** A bubble's size in dp from the memory the app holds. */
    static float diameter(long pssBytes) {
        if (pssBytes <= 0) return DEFAULT_DP;
        return Math.max(MIN_DP, Math.min(MAX_DP, MIN_DP + pssBytes / BYTES_PER_DP));
    }

    /** Puts one bubble on its spot and sets it drifting. */
    private void add(RunningApps.App app, BubbleLayout.Circle spot, int ring, Consumer<RunningApps.App> onPop) {
        TextView view = bubbleView(app, ring);
        LayoutParams params = new LayoutParams(Math.round(2 * spot.r), Math.round(2 * spot.r));
        params.leftMargin = Math.round(spot.x - spot.r);
        params.topMargin = Math.round(spot.y - spot.r);
        view.setOnClickListener(v -> onPop.accept(app));
        Bubble bubble = new Bubble(view, ring);
        bubbles.put(app.pkg, bubble);
        addView(view, params);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        bubble.drift.add(drift(view, View.TRANSLATION_X));
        bubble.drift.add(drift(view, View.TRANSLATION_Y));
    }

    /** The round, focusable label: the app and the memory it holds. */
    private TextView bubbleView(RunningApps.App app, int ring) {
        TextView view = new TextView(getContext());
        String size = app.pssBytes > 0
                ? "\n" + getResources().getString(R.string.panel_size, Math.round(app.pssBytes / 1048576f)) : "";
        view.setText(app.label.concat(size));
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        int pad = Math.round(PAD_DP * density);
        view.setPadding(pad, pad, pad, pad);
        view.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{FOCUS_INK, INK}));
        view.setBackground(circle(ring));
        view.setFocusable(true);
        view.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? FOCUS_SCALE : 1f)
                .scaleY(focused ? FOCUS_SCALE : 1f).setDuration(POP_MS / 2).start());
        return view;
    }

    /** A ringed circle, filled light while focused. */
    private StateListDrawable circle(int ring) {
        GradientDrawable resting = new GradientDrawable();
        resting.setShape(GradientDrawable.OVAL);
        resting.setColor(FILL);
        resting.setStroke(Math.round(RING_DP * density), ring);
        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.OVAL);
        focused.setColor(FOCUS_FILL);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[0], resting);
        return states;
    }

    /** An endless slow sway along one axis, out of step with its neighbours. */
    private ObjectAnimator drift(View view, android.util.Property<View, Float> axis) {
        float reach = DRIFT_DP * density * (random.nextBoolean() ? 1 : -1);
        ObjectAnimator sway = ObjectAnimator.ofFloat(view, axis, -reach, reach);
        sway.setDuration(DRIFT_MIN_MS + random.nextInt((int) DRIFT_SPAN_MS));
        sway.setRepeatCount(ValueAnimator.INFINITE);
        sway.setRepeatMode(ValueAnimator.REVERSE);
        sway.start();
        return sway;
    }

    /** Ends this bubble's drift. */
    private static void stop(Bubble bubble) {
        for (ObjectAnimator sway : bubble.drift) sway.cancel();
        bubble.drift.clear();
    }

    /** Every bubble that can still be popped. */
    List<View> targets() {
        List<View> views = new ArrayList<>();
        for (Bubble bubble : bubbles.values()) views.add(bubble.view);
        return views;
    }

    /** The bubble of this package, or null when it has none. */
    View bubbleOf(String pkg) {
        Bubble bubble = bubbles.get(pkg);
        return bubble == null ? null : bubble.view;
    }

    /** Bursts this package's bubble and takes it off the field; does nothing when it has none. */
    void pop(String pkg) {
        Bubble bubble = bubbles.remove(pkg);
        if (bubble == null) return;
        stop(bubble);
        TextView view = bubble.view;
        // The focus listener animates this view too: left in place it would cancel the burst when focus leaves.
        view.setOnFocusChangeListener(null);
        view.setClickable(false);
        view.setFocusable(false);
        if (!ValueAnimator.areAnimatorsEnabled()) {
            removeView(view);
            return;
        }
        spark(view, bubble.ring);
        view.animate().scaleX(POP_SCALE).scaleY(POP_SCALE).alpha(0).setDuration(POP_MS)
                .withEndAction(() -> removeView(view)).start();
    }

    /** A few dots flying out from the bubble that just burst. */
    private void spark(View from, int color) {
        LayoutParams spot = (LayoutParams) from.getLayoutParams();
        float centreX = spot.leftMargin + spot.width / 2f, centreY = spot.topMargin + spot.height / 2f;
        float reach = spot.width / 2f + SPREAD_DP * density;
        int size = Math.round(DOT_DP * density);
        for (int i = 0; i < DOTS; i++) {
            View dot = new View(getContext());
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(color);
            dot.setBackground(fill);
            LayoutParams params = new LayoutParams(size, size);
            params.leftMargin = Math.round(centreX - size / 2f);
            params.topMargin = Math.round(centreY - size / 2f);
            addView(dot, params);
            double angle = 2 * Math.PI * i / DOTS;
            dot.animate().translationX((float) Math.cos(angle) * reach).translationY((float) Math.sin(angle) * reach)
                    .alpha(0).setDuration(SPARK_MS).withEndAction(() -> removeView(dot)).start();
        }
    }
}
