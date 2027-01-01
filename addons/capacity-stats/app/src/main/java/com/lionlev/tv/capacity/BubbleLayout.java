package com.lionlev.tv.capacity;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Where the panel's bubbles go, and which one a D-pad press reaches. Plain Java, so it is unit tested. */
final class BubbleLayout {
    private static final int LAYOUT_ATTEMPTS = 600;
    private static final int PLACE_ATTEMPTS = 80;
    private static final int ATTEMPTS_PER_SIZE = 60;
    private static final float SHRINK = 0.95f;
    private static final float SIDE_PENALTY = 2f;
    private static final float MIN_STEP = 1f;

    private BubbleLayout() { }

    /** A bubble's centre and radius, in pixels. */
    static final class Circle {
        final float x, y, r;
        Circle(float x, float y, float r) { this.x = x; this.y = y; this.r = r; }
    }

    /**
     * Scatters one circle per diameter inside width x height, at least gap apart, shrinking them all a little
     * whenever they will not fit. Falls back to a plain grid if no scatter is found, so it always returns one
     * circle per diameter. Pass the largest first: they are the hardest to place.
     */
    static List<Circle> scatter(float[] diameters, float width, float height, float gap, Random random) {
        float scale = 1f;
        for (int attempt = 1; attempt <= LAYOUT_ATTEMPTS; attempt++) {
            List<Circle> placed = tryScatter(diameters, scale, width, height, gap, random);
            if (placed != null) return placed;
            if (attempt % ATTEMPTS_PER_SIZE == 0) scale *= SHRINK;
        }
        return grid(diameters.length, width, height);
    }

    /** One random placement at this scale, or null when a circle found no free spot. */
    private static List<Circle> tryScatter(float[] diameters, float scale, float width, float height, float gap,
            Random random) {
        List<Circle> placed = new ArrayList<>();
        for (float diameter : diameters) {
            Circle circle = place(placed, diameter * scale / 2, width, height, gap, random);
            if (circle == null) return null;
            placed.add(circle);
        }
        return placed;
    }

    /** A random spot for a circle of radius r that keeps clear of the placed ones, or null. */
    private static Circle place(List<Circle> placed, float r, float width, float height, float gap, Random random) {
        if (width < 2 * r + 2 * gap || height < 2 * r + 2 * gap) return null;
        for (int i = 0; i < PLACE_ATTEMPTS; i++) {
            float x = r + gap + random.nextFloat() * (width - 2 * (r + gap));
            float y = r + gap + random.nextFloat() * (height - 2 * (r + gap));
            if (isClear(placed, x, y, r + gap)) return new Circle(x, y, r);
        }
        return null;
    }

    /** True when a circle of this reach around (x, y) touches none of the placed ones. */
    private static boolean isClear(List<Circle> placed, float x, float y, float reach) {
        for (Circle other : placed) {
            if (Math.hypot(other.x - x, other.y - y) <= other.r + reach) return false;
        }
        return true;
    }

    /** The fallback: rows of equal circles that fill the area without overlapping. */
    private static List<Circle> grid(int count, float width, float height) {
        int columns = Math.max(1, (int) Math.ceil(Math.sqrt(count)));
        int rows = Math.max(1, (int) Math.ceil(count / (double) columns));
        float cellW = width / columns, cellH = height / rows;
        float r = Math.min(cellW, cellH) * 0.45f;
        List<Circle> placed = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            placed.add(new Circle(cellW * (i % columns + 0.5f), cellH * (i / columns + 0.5f), r));
        }
        return placed;
    }

    /**
     * Where a D-pad press goes from points[from], with (dx, dy) one of (±1, 0) or (0, ±1), or -1 to stay.
     * points holds the bubbles first and then the buttons, each as {x, y}. Left and right step through their own
     * group from left to right, so every bubble can be reached; up and down go to the closest one that way.
     */
    static int next(List<float[]> points, int bubbles, int from, int dx, int dy) {
        if (dx == 0) return nearest(points, from, dy);
        boolean onBubble = from < bubbles;
        int end = onBubble ? bubbles : points.size();
        int best = -1;
        for (int i = onBubble ? 0 : bubbles; i < end; i++) {
            if (order(points, i, from) * dx <= 0) continue;
            if (best < 0 || order(points, i, best) * dx < 0) best = i;
        }
        return best;
    }

    /** Negative when points[a] comes before points[b] from left to right; ties break on height, then index. */
    private static int order(List<float[]> points, int a, int b) {
        int x = Float.compare(points.get(a)[0], points.get(b)[0]);
        if (x != 0) return x;
        int y = Float.compare(points.get(a)[1], points.get(b)[1]);
        return y != 0 ? y : Integer.compare(a, b);
    }

    /** The closest point above (dy -1) or below (dy 1), counting sideways distance double; -1 when none is. */
    private static int nearest(List<float[]> points, int from, int dy) {
        float[] here = points.get(from);
        int best = -1;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            float ahead = (points.get(i)[1] - here[1]) * dy;
            float score = ahead + SIDE_PENALTY * Math.abs(points.get(i)[0] - here[0]);
            if (ahead < MIN_STEP || score >= bestScore) continue;
            best = i;
            bestScore = score;
        }
        return best;
    }
}
