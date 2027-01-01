package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The two rows under an app (scenic_home), built in code and laid over Home: a title and a sideways strip of
 * cards for each. Pictures load off the main thread; a card without one shows its title.
 */
final class ScenicRows {

    private static final int CARD_DP = 180, ART_DP = 101, GAP_DP = 12, LEFT_DP = 78, SHOWN = 4;
    private static final int POSTERS_KEPT = 48;
    private static final long MOVE_MS = 380L;

    private final Context context;
    private final float density;
    private final long moveMs;
    private final Consumer<ScenicRules.Card> onPick;
    /** Holds both rows; invisible while they are closed. */
    final FrameLayout layer;
    private final LinearLayout[] boxes = new LinearLayout[2];
    private final TextView[] titles = new TextView[2];
    private final RecyclerView[] strips = new RecyclerView[2];
    private final int[] at = new int[2];
    private final LruCache<String, Bitmap> posters = new LruCache<>(POSTERS_KEPT);
    private final Set<String> missing = new HashSet<>();
    private final ExecutorService loader = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private int count, chosen, accent;

    /**
     * @param animate false places the rows without sliding them.
     * @param onPick  OK on a card.
     */
    ScenicRows(Context context, boolean animate, Consumer<ScenicRules.Card> onPick) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
        this.moveMs = animate ? MOVE_MS : 0;
        this.onPick = onPick;
        layer = new FrameLayout(context);
        layer.setClipChildren(false);
        layer.setVisibility(View.INVISIBLE);
        for (int row = 0; row < 2; row++) addRow(row);
    }

    /**
     * Shows an app's one or two rows and puts focus on the first card.
     *
     * @param rows    non-empty lists of cards, continue watching first.
     * @param appName the app's name, for the row titles.
     * @param color   the app's colour, for the focused card's glow and the progress bars.
     */
    void open(List<List<ScenicRules.Card>> rows, String appName, int color) {
        count = Math.min(2, rows.size());
        chosen = 0;
        missing.clear();   // a picture that failed last time gets another try
        accent = color;
        layer.setVisibility(View.VISIBLE);
        for (int row = 0; row < 2; row++) {
            boxes[row].setVisibility(row < count ? View.VISIBLE : View.GONE);
            if (row >= count) continue;
            int title = rows.get(row).get(0).kind == 0 ? R.string.rows_continue : R.string.rows_recommended;
            titles[row].setText(context.getString(title, appName));
            strips[row].setAdapter(new Cards(rows.get(row), row));
            at[row] = 0;
            boxes[row].setTranslationY(screenHeight() + row * 40 * density);
            boxes[row].setAlpha(0f);
        }
        arrange();
        focus(strips[0], 0, 10);
    }

    void close() {
        if (layer.getVisibility() != View.VISIBLE) return;
        layer.setVisibility(View.INVISIBLE);
        for (RecyclerView strip : strips) strip.setAdapter(null);
    }

    /** @return false when asked to go above the first row, which closes the rows. */
    boolean moveRow(int step) {
        int target = chosen + step;
        if (target < 0) return false;
        if (target < count) {
            chosen = target;
            arrange();
            focus(strips[chosen], at[chosen], 10);
        }
        return true;
    }

    /** Whether focus is on the chosen row's first (left) or last card, where the arrow must go nowhere. */
    boolean atEdge(boolean left) {
        View card = strips[chosen].getFocusedChild();
        RecyclerView.Adapter<?> adapter = strips[chosen].getAdapter();
        if (card == null || adapter == null) return true;
        int position = strips[chosen].getChildAdapterPosition(card);
        return left ? position <= 0 : position >= adapter.getItemCount() - 1;
    }

    void destroy() {
        loader.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private void addRow(int row) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        TextView title = label(16);
        title.setPadding(dp(LEFT_DP), 0, dp(LEFT_DP), 0);
        box.addView(title);
        RecyclerView strip = new RecyclerView(context);
        strip.setLayoutManager(new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false));
        strip.setItemAnimator(null);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);
        // The end padding keeps the focused card within the first four places: the strip moves from the fifth on.
        int shownWidth = dp(SHOWN * (CARD_DP + GAP_DP) - GAP_DP);
        int end = Math.max(0, context.getResources().getDisplayMetrics().widthPixels - dp(LEFT_DP) - shownWidth);
        strip.setPadding(dp(LEFT_DP), dp(8), end, dp(8));
        box.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        layer.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        boxes[row] = box;
        titles[row] = title;
        strips[row] = strip;
    }

    private void arrange() {
        for (int row = 0; row < count; row++) {
            float top = screenHeight() * ScenicRules.rowTopDp(row, chosen) / 540f;
            boxes[row].animate().translationY(top).alpha(row == chosen ? 1f : 0.4f).setDuration(moveMs).start();
        }
    }

    /** Focuses a card once the strip has laid it out, waiting at most {@code frames} frames. */
    private void focus(RecyclerView strip, int position, int frames) {
        if (frames == 10) strip.scrollToPosition(position);
        RecyclerView.ViewHolder holder = strip.findViewHolderForAdapterPosition(position);
        if (holder != null) holder.itemView.requestFocus();
        else if (frames > 0) strip.postOnAnimation(() -> focus(strip, position, frames - 1));
    }

    private float screenHeight() {
        return context.getResources().getDisplayMetrics().heightPixels;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private TextView label(int sp) {
        TextView text = new TextView(context);
        text.setTextSize(sp);
        text.setTextColor(Color.WHITE);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setShadowLayer(6 * density, 0, density, 0xE6000000);
        return text;
    }

    private GradientDrawable shape(int fill, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(9 * density);
        if (stroke > 0) shape.setStroke(stroke, Color.WHITE);
        return shape;
    }

    /** One card's views. */
    private final class Holder extends RecyclerView.ViewHolder {
        final FrameLayout frame = new FrameLayout(context);
        final ImageView art = new ImageView(context);
        final TextView title = label(14);
        final View progress = new View(context);
        final TextView caption = label(11);

        Holder(LinearLayout card) {
            super(card);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setDefaultFocusHighlightEnabled(false);
            card.setClipChildren(false);
            RecyclerView.LayoutParams size = new RecyclerView.LayoutParams(dp(CARD_DP),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            size.setMarginEnd(dp(GAP_DP));
            card.setLayoutParams(size);
            frame.setBackground(shape(0xFF1C1D21, 0));
            frame.setClipToOutline(true);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(art);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setPadding(dp(9), dp(9), dp(9), dp(9));
            frame.addView(title);
            frame.addView(progress, new FrameLayout.LayoutParams(0, dp(4), Gravity.BOTTOM | Gravity.LEFT));
            card.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ART_DP)));
            caption.setPadding(dp(2), dp(8), 0, 0);
            caption.setAlpha(0f);
            card.addView(caption);
        }

        void bind(ScenicRules.Card card, int row) {
            title.setText(card.title);
            title.setGravity(Gravity.CENTER);
            String left = card.minutesLeft > 0
                    ? context.getString(R.string.rows_minutes_left, card.minutesLeft) : "";
            caption.setText(card.kind == 0 ? left : context.getString(R.string.rows_suggested));
            progress.getLayoutParams().width = dp(CARD_DP) * Math.max(0, Math.min(100, card.progress)) / 100;
            progress.setBackgroundColor(accent);
            progress.requestLayout();
            art.setImageDrawable(null);
            art.setTag(card.poster);
            highlight(itemView.hasFocus());
            itemView.setOnClickListener(v -> onPick.accept(card));
            itemView.setOnFocusChangeListener((v, focused) -> {
                highlight(focused);
                if (focused) at[row] = Math.max(0, getBindingAdapterPosition());
            });
            loadPoster(this, card.poster);
        }

        private void highlight(boolean focused) {
            float scale = focused ? 1.08f : 1f;
            frame.animate().scaleX(scale).scaleY(scale).setDuration(moveMs / 2).start();
            frame.setForeground(focused ? shape(Color.TRANSPARENT, dp(2)) : null);
            frame.setElevation(focused ? 10 * density : 0f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                frame.setOutlineSpotShadowColor(accent);
                frame.setOutlineAmbientShadowColor(accent);
            }
            caption.setAlpha(focused ? 1f : 0f);
        }

        void show(Bitmap poster) {
            art.setImageBitmap(poster);
            title.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        }
    }

    private void loadPoster(Holder holder, String address) {
        if (address.isEmpty() || missing.contains(address)) return;
        Bitmap kept = posters.get(address);
        if (kept != null) {
            holder.show(kept);
            return;
        }
        loader.execute(() -> {
            Bitmap loaded = HomeRowsClient.poster(context.getContentResolver(), address);
            main.post(() -> {
                if (loaded == null) {
                    missing.add(address);
                    return;
                }
                posters.put(address, loaded);
                if (address.equals(holder.art.getTag())) holder.show(loaded);
            });
        });
    }

    private final class Cards extends RecyclerView.Adapter<Holder> {
        private final List<ScenicRules.Card> cards;
        private final int row;

        Cards(List<ScenicRules.Card> cards, int row) {
            this.cards = cards;
            this.row = row;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Holder(new LinearLayout(context));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.bind(cards.get(position), row);
        }

        @Override
        public int getItemCount() {
            return cards.size();
        }
    }
}
