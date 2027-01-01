package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.TextClock;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;

/**
 * Where the dock, the clock and the shades over the wallpaper sit in each state of the scenic home. Everything
 * moves by scaling and shifting views, so nothing is laid out again and no layout position changes.
 */
final class ScenicLook {

    private static final int SHOWN = 6;
    private static final float SMALL = 0.483f, CLOCK_GROWTH = 2.3f, GREETING_GROWTH = 2f;
    /** The folded and the raised dock's middle, as parts of the screen's height. */
    private static final float REST_CENTER = 505f / 540f, ROWS_CENTER = 155f / 540f;
    private static final long MOVE_MS = 420L;

    private final FrameLayout root;
    private final RecyclerView grid;
    private final AppAdapter adapter;
    private final DockDecoration dock;
    private final boolean animate;
    private final float density;
    private final TextView greeting, hint;
    private final View clock, ampm, divider, dateColumn, header, hero, glass;
    private final View restShade, openShade, rowsShade;
    private final TextClock restDate;
    private final PathInterpolator ease = new PathInterpolator(0.34f, 1.3f, 0.64f, 1f);
    private final ViewTreeObserver.OnGlobalLayoutListener relayout = this::refresh;
    private final Runnable reveal = this::revealFocus;
    private final Runnable settle = this::refresh;
    private ScenicHome.State state = ScenicHome.State.OPEN;
    private long movingUntil;
    private int first, count, marked = -1;

    /**
     * @param rows    the rows' layer, placed under the header.
     * @param animate false moves everything at once (animations off or reduced motion).
     */
    ScenicLook(Activity activity, RecyclerView grid, AppAdapter adapter, DockDecoration dock, View rows,
               boolean animate) {
        this.grid = grid;
        this.adapter = adapter;
        this.dock = dock;
        this.animate = animate;
        this.density = activity.getResources().getDisplayMetrics().density;
        root = activity.findViewById(R.id.root);
        greeting = activity.findViewById(R.id.greeting);
        clock = activity.findViewById(R.id.clock);
        ampm = activity.findViewById(R.id.ampm);
        divider = activity.findViewById(R.id.clockDivider);
        TextView date = activity.findViewById(R.id.date);
        dateColumn = (View) date.getParent();
        header = activity.findViewById(R.id.leftBlock);
        hero = activity.findViewById(R.id.hero);
        glass = activity.findViewById(R.id.glass);
        for (View moved : new View[] {clock, greeting, grid}) unclip(moved);
        for (View grown : new View[] {clock, greeting}) {
            grown.setPivotX(0f);
            grown.setPivotY(0f);
        }
        restShade = shade(corner());
        openShade = shade(fall(0x1F05070C, 0x4005070C, 0x9E05070C));
        rowsShade = shade(fall(0x4005070C, 0xD105070C, 0xD105070C));
        root.addView(rows, root.indexOfChild(glass));
        restDate = restDate(activity, date);
        hint = hint(activity);
        // The row may draw outside itself, so the apps past the dock's ends showed beside the glass. Cut at the
        // sides only; the room above and below is for the focused tile and the raised dock's outline.
        grid.addOnLayoutChangeListener((view, left, top, right, bottom, l, t, r, b) ->
                view.setClipBounds(new Rect(0, top - bottom, right - left, 2 * (bottom - top))));
        grid.getViewTreeObserver().addOnGlobalLayoutListener(relayout);
    }

    /**
     * Moves everything to a state.
     *
     * @param marked the app outlined on the raised dock, or -1.
     * @param moving whether to travel there rather than jump.
     */
    void show(ScenicHome.State next, int markedPosition, boolean moving) {
        state = next;
        marked = markedPosition;
        long ms = moving && animate ? MOVE_MS : 0;
        movingUntil = SystemClock.uptimeMillis() + ms;
        poseDock(ms);
        poseHeader(ms);
        fade(restShade, state == ScenicHome.State.REST, ms);
        fade(openShade, state != ScenicHome.State.REST, ms);
        fade(rowsShade, state == ScenicHome.State.ROWS, ms);
        root.removeCallbacks(reveal);
        glass.setVisibility(View.INVISIBLE);
        if (hero.getVisibility() != View.GONE) hero.setVisibility(View.INVISIBLE);
        if (state == ScenicHome.State.OPEN) root.postDelayed(reveal, ms);
        else hint.setAlpha(0f);
    }

    /** The line under the open dock that says Down has something to show; empty hides it. */
    void hint(String text) {
        hint.setText(text);
        hint.setAlpha(state == ScenicHome.State.OPEN && !text.isEmpty() ? 1f : 0f);
    }

    /** Whether a tile is outside the few the folded or raised dock shows. */
    boolean hides(int position) {
        return count > 0 && position >= 0 && (position < first || position >= first + count);
    }

    /** Gives the frosted dock its picture, a softened copy of the wallpaper. */
    void wallpaper(File picture) {
        dock.setFrost(softened(picture));
        grid.invalidate();
    }

    /**
     * The picture averaged down to about 60 pixels across, then doubled three times: each filtered doubling rounds
     * off the blocks that one big stretch shows. Null when it cannot be read.
     */
    private static Bitmap softened(File picture) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 8;   // as far as the decoder averages; beyond it, it skips pixels
        Bitmap soft = BitmapFactory.decodeFile(picture.getPath(), options);
        if (soft == null) return null;
        for (float by : new float[] {0.5f, 0.5f, 2f, 2f, 2f}) {
            soft = Bitmap.createScaledBitmap(soft, Math.max(1, Math.round(soft.getWidth() * by)),
                    Math.max(1, Math.round(soft.getHeight() * by)), true);
        }
        return soft;
    }

    void destroy() {
        root.removeCallbacks(reveal);
        root.removeCallbacks(settle);
        ViewTreeObserver tree = grid.getViewTreeObserver();
        if (tree.isAlive()) tree.removeOnGlobalLayoutListener(relayout);
    }

    /** A layout pass can move the tiles or resize the clock: fit the folded and raised poses again. */
    private void refresh() {
        if (state == ScenicHome.State.OPEN) return;
        long wait = movingUntil - SystemClock.uptimeMillis();
        if (wait > 0) {
            // Do not cut a move short: fit the pose once it has ended.
            root.removeCallbacks(settle);
            root.postDelayed(settle, wait);
            return;
        }
        poseDock(0);
        poseHeader(0);
    }

    private void revealFocus() {
        if (state != ScenicHome.State.OPEN) return;
        glass.setVisibility(View.VISIBLE);
        if (hero.getVisibility() != View.GONE) hero.setVisibility(View.VISIBLE);
    }

    private void poseDock(long ms) {
        boolean full = state == ScenicHome.State.OPEN;
        int shown = full ? 0 : Math.min(SHOWN, adapter.appCount());
        LinearLayoutManager layout = (LinearLayoutManager) grid.getLayoutManager();
        int onScreen = layout == null ? 0 : Math.max(0, layout.findFirstCompletelyVisibleItemPosition());
        window(shown == 0 ? 0 : ScenicRules.windowStart(onScreen, adapter.appCount(), shown), shown, ms);
        if (full) {
            moveGrid(1f, 0f, 0f, ms);
            return;
        }
        RectF band = windowBounds();
        if (band == null) return;   // not laid out yet: the layout listener comes back
        Rect at = bounds(grid);
        grid.setPivotX(band.centerX() - at.left);
        grid.setPivotY(band.centerY() - at.top);
        float middle = root.getHeight() * (state == ScenicHome.State.REST ? REST_CENTER : ROWS_CENTER);
        moveGrid(SMALL, root.getWidth() / 2f - band.centerX(), middle - band.centerY(), ms);
    }

    private void window(int start, int shown, long ms) {
        first = start;
        count = shown;
        dock.show(first, count, marked);
        for (int i = 0; i < grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            tile.animate().alpha(hides(grid.getChildAdapterPosition(tile)) ? 0f : 1f).setDuration(ms).start();
        }
        grid.invalidate();
    }

    /** The shown tiles' rectangle in root coordinates, ignoring any scale; null before they are laid out. */
    private RectF windowBounds() {
        RectF union = null;
        for (int position = first; position < first + count; position++) {
            RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(position);
            View card = holder == null ? null : holder.itemView.findViewById(R.id.card);
            if (card == null || card.getWidth() == 0) continue;
            RectF tile = new RectF(bounds(card));
            if (union == null) union = tile;
            else union.union(tile);
        }
        return union;
    }

    private Rect bounds(View view) {
        Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
        root.offsetDescendantRectToMyCoords(view, rect);
        return rect;
    }

    private void moveGrid(float scale, float x, float y, long ms) {
        grid.animate().setUpdateListener(animation -> grid.invalidate());   // the frost follows the dock
        move(grid, scale, x, y, ms);
        if (ms == 0) grid.invalidate();
    }

    private void move(View view, float scale, float x, float y, long ms) {
        view.animate().cancel();
        if (ms == 0) {
            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setTranslationX(x);
            view.setTranslationY(y);
            return;
        }
        view.animate().scaleX(scale).scaleY(scale).translationX(x).translationY(y).setDuration(ms)
                .setInterpolator(ease).start();
    }

    /** At rest the greeting and clock grow into the top-left corner, with the date on two lines below them. */
    private void poseHeader(long ms) {
        boolean rest = state == ScenicHome.State.REST;
        float grow = rest ? greetingGrowth() : 1f;
        float nudge = rest ? -16 * density : 0f;
        float clockGrow = rest ? CLOCK_GROWTH : 1f;
        float drop = rest ? greeting.getHeight() * (grow - 1f) + 4 * density : 0f;
        move(greeting, grow, nudge, rest ? 4 * density : 0f, ms);
        move(clock, clockGrow, nudge, drop, ms);
        move(ampm, 1f, rest ? clock.getWidth() * (clockGrow - 1f) + nudge : 0f,
                rest ? drop + clock.getHeight() * (clockGrow - 1f) : 0f, ms);
        fade(divider, !rest, ms);
        fade(dateColumn, !rest, ms);
        if (rest) {
            Rect at = bounds(clock);
            restDate.setX(at.left + nudge);
            restDate.setY(at.top + drop + clock.getHeight() * CLOCK_GROWTH + 6 * density);
        }
        restDate.setVisibility(header.getVisibility());   // both stay hidden until the TV knows the time
        fade(restDate, rest, ms);
    }

    /** Twice the size, less for a long greeting, so it never reaches into the pills' half of the screen. */
    private float greetingGrowth() {
        Layout layout = greeting.getLayout();
        float width = layout == null || layout.getLineCount() == 0 ? 0f : layout.getLineWidth(0);
        if (width <= 0f) return GREETING_GROWTH;
        return Math.max(1f, Math.min(GREETING_GROWTH, 275 * density / width));
    }

    private static void fade(View view, boolean shown, long ms) {
        view.animate().alpha(shown ? 1f : 0f).setDuration(ms).start();
    }

    private static void unclip(View view) {
        for (ViewParent parent = view.getParent(); parent instanceof ViewGroup; parent = parent.getParent()) {
            ((ViewGroup) parent).setClipChildren(false);
        }
    }

    private View shade(GradientDrawable look) {
        View view = new View(root.getContext());
        view.setBackground(look);
        view.setAlpha(0f);
        root.addView(view, root.indexOfChild(hero));
        return view;
    }

    private static GradientDrawable fall(int top, int middle, int bottom) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, middle, bottom});
    }

    private GradientDrawable corner() {
        GradientDrawable look = new GradientDrawable();
        look.setColors(new int[] {0x6B000000, 0});
        look.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        look.setGradientCenter(0f, 0f);
        look.setGradientRadius(500 * density);
        return look;
    }

    private TextClock restDate(Activity activity, TextView like) {
        TextClock text = new TextClock(activity);
        String pattern = "EEEE\n" + DateFormat.getBestDateTimePattern(
                activity.getResources().getConfiguration().getLocales().get(0), "dMMMM");
        text.setFormat12Hour(pattern);
        text.setFormat24Hour(pattern);
        text.setTypeface(like.getTypeface());
        text.setTextSize(28);
        text.setTextColor(0xEBFFFFFF);
        text.setLetterSpacing(0.14f);
        text.setAllCaps(true);
        text.setShadowLayer(8 * density, 0, density, 0x8C000000);
        text.setAlpha(0f);
        root.addView(text, root.indexOfChild(glass), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return text;
    }

    private TextView hint(Activity activity) {
        TextView text = new TextView(activity);
        text.setTextSize(11);
        text.setTextColor(Color.WHITE);
        text.setShadowLayer(6 * density, 0, density, 0xE6000000);
        text.setAlpha(0f);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        place.bottomMargin = Math.round(6 * density);
        root.addView(text, root.indexOfChild(glass), place);
        return text;
    }
}
