package com.lionlev.tv.capacity;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import static org.junit.Assert.*;

public class PanelLogicTest {
    private static final float WIDTH = 744, HEIGHT = 444, GAP = 16;

    private static float[] sizes(int count) {
        float[] diameters = new float[count];
        for (int i = 0; i < count; i++) diameters[i] = 208 - i * 14;
        return diameters;
    }

    @Test public void bubblesStayInsideAndApartForEveryCountAndSeed() {
        for (int count = 1; count <= 8; count++) {
            for (int seed = 0; seed < 200; seed++) {
                List<BubbleLayout.Circle> spots =
                        BubbleLayout.scatter(sizes(count), WIDTH, HEIGHT, GAP, new Random(seed));
                assertEquals(count, spots.size());
                for (int i = 0; i < count; i++) {
                    BubbleLayout.Circle a = spots.get(i);
                    assertTrue(a.x - a.r >= 0 && a.x + a.r <= WIDTH && a.y - a.r >= 0 && a.y + a.r <= HEIGHT);
                    for (int j = i + 1; j < count; j++) {
                        BubbleLayout.Circle b = spots.get(j);
                        assertTrue("overlap, count " + count + " seed " + seed,
                                Math.hypot(a.x - b.x, a.y - b.y) > a.r + b.r);
                    }
                }
            }
        }
    }

    @Test public void eachScatterIsDifferent() {
        List<BubbleLayout.Circle> first = BubbleLayout.scatter(sizes(5), WIDTH, HEIGHT, GAP, new Random(1));
        List<BubbleLayout.Circle> second = BubbleLayout.scatter(sizes(5), WIDTH, HEIGHT, GAP, new Random(2));
        assertNotEquals(first.get(0).x, second.get(0).x, 0.5f);
    }

    @Test public void impossibleSizesStillGiveOneSpotEach() {
        assertEquals(6, BubbleLayout.scatter(sizes(6), 100, 60, GAP, new Random(3)).size());
    }

    @Test public void leftAndRightStepInOrderAndUpAndDownGoToTheClosest() {
        // Two bubbles high and low on the left, one on the right, and two buttons underneath.
        List<float[]> points = Arrays.asList(new float[]{0, 0}, new float[]{100, 80}, new float[]{220, 0},
                new float[]{150, 200}, new float[]{300, 200});
        assertEquals(1, BubbleLayout.next(points, 3, 0, 1, 0));
        assertEquals(2, BubbleLayout.next(points, 3, 1, 1, 0));
        assertEquals(-1, BubbleLayout.next(points, 3, 2, 1, 0));
        assertEquals(0, BubbleLayout.next(points, 3, 1, -1, 0));
        assertEquals(4, BubbleLayout.next(points, 3, 3, 1, 0));
        assertEquals(1, BubbleLayout.next(points, 3, 0, 0, 1));
        assertEquals(3, BubbleLayout.next(points, 3, 1, 0, 1));
        assertEquals(1, BubbleLayout.next(points, 3, 3, 0, -1));
        assertEquals(-1, BubbleLayout.next(points, 3, 0, 0, -1));
    }

    /** Every bubble and button must be reachable from Pop all, however the bubbles land. */
    @Test public void everyBubbleAndButtonCanBeReachedWithTheDpad() {
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int count = 1; count <= 8; count++) {
            for (int seed = 0; seed < 500; seed++) {
                List<float[]> points = new ArrayList<>();
                for (BubbleLayout.Circle c : BubbleLayout.scatter(sizes(count), WIDTH, HEIGHT, GAP, new Random(seed))) {
                    points.add(new float[]{c.x, c.y});
                }
                points.add(new float[]{520, 560});
                points.add(new float[]{680, 560});
                Set<Integer> seen = new HashSet<>(Collections.singleton(count));
                List<Integer> queue = new ArrayList<>(seen);
                for (int head = 0; head < queue.size(); head++) {
                    for (int[] step : steps) {
                        int to = BubbleLayout.next(points, count, queue.get(head), step[0], step[1]);
                        if (to >= 0 && seen.add(to)) queue.add(to);
                    }
                }
                assertEquals("unreachable, count " + count + " seed " + seed, points.size(), seen.size());
            }
        }
    }

    @Test public void cpuLoadComesFromTwoSamples() {
        CpuLoad.Sample before = CpuLoad.fromStat("cpu  100 0 100 700 100 0 0 0");
        CpuLoad.Sample after = CpuLoad.fromStat("cpu  200 0 200 1300 100 0 0 0");
        assertEquals(25, CpuLoad.busyPercent(before, after));
        assertEquals(CpuLoad.UNKNOWN, CpuLoad.busyPercent(null, after));
        assertEquals(CpuLoad.UNKNOWN, CpuLoad.busyPercent(after, after));
        assertNull(CpuLoad.fromStat("cpu0 1 2 3 4"));
        assertNull(CpuLoad.fromStat("cpu  1 two 3 4"));
        assertNull(CpuLoad.fromStat(null));
    }

    @Test public void usedPercentNeedsBothFigures() {
        assertEquals(75, StatsCapacity.usedPercent(250, 1000));
        assertEquals(-1, StatsCapacity.usedPercent(-1, 1000));
        assertEquals(-1, StatsCapacity.usedPercent(10, 0));
    }

    @Test public void memoryAddsUpEveryProcessOfAPackage() {
        List<ProcessMemory.Entry> processes = Arrays.asList(
                new ProcessMemory.Entry(1, "com.netflix.ninja", 100, 0),
                new ProcessMemory.Entry(2, "com.netflix.ninja:remote", 50, 0),
                new ProcessMemory.Entry(3, "org.videolan.vlc", -1, 0));
        Map<String, Long> bytes = RunningApps.pssByPackage(processes);
        assertEquals(Long.valueOf(150), bytes.get("com.netflix.ninja"));
        assertFalse(bytes.containsKey("org.videolan.vlc"));
    }

    @Test public void vendorAndPlatformAppsNeverBecomeBubbles() {
        for (String name : new String[]{"com.hisense.tv.dlna", "com.jamdeo.tv.mediacenter",
                "com.mediatek.wwtv.tvcenter", "com.mstar.netflixobserver", "com.google.android.katniss",
                "com.google.android.tvrecommendations", "com.android.vending"}) {
            assertTrue(name, CleanupPolicy.protectedApp(name, "self", Collections.emptySet()));
        }
        for (String name : new String[]{"com.netflix.ninja", "com.google.android.youtube.tv", "in.startv.hotstar"}) {
            assertFalse(name, CleanupPolicy.protectedApp(name, "self", Collections.emptySet()));
        }
    }

    @Test public void reportOnlyClaimsWhatWasMeasured() {
        assertEquals(40, PanelActivity.gainMb(300, 340));
        assertEquals(0, PanelActivity.gainMb(340, 300));
        assertEquals(0, PanelActivity.gainMb(-1, 300));
        Map<String, String> asked = new LinkedHashMap<>();
        asked.put("a", "Alpha");
        asked.put("b", "Beta");
        assertEquals(Collections.singletonList("Beta"),
                PanelActivity.stillRunning(asked, Collections.singleton("b")));
    }

    @Test public void biggerAppsGetBiggerBubblesWithinLimits() {
        assertTrue(BubbleField.diameter(400L << 20) >= BubbleField.diameter(50L << 20));
        assertEquals(104f, BubbleField.diameter(4L << 30), 0.01f);
        assertEquals(70f, BubbleField.diameter(0), 0.01f);
    }
}
