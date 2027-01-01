/* JVM tests for the rules behind the two rows: selection, progress, poster addresses and the cache. */
package io.github.cleanyourtv.homerows;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class RowsRulesTest {

    private static final String OWN = "io.github.cleanyourtv.homerows";

    private static RowsRules.Program program(String pkg, int kind, String title, long rank) {
        return new RowsRules.Program(pkg, kind, title, "", "intent:" + title, rank, 0, 0);
    }

    private static List<String> titles(List<RowsRules.Program> programs) {
        List<String> out = new ArrayList<>();
        for (RowsRules.Program p : programs) out.add(p.title);
        return out;
    }

    @Test
    public void bestRankComesFirstAndEqualRanksKeepTheirOrder() {
        List<RowsRules.Program> out = RowsRules.select(Arrays.asList(
                program("a", 1, "first", 0), program("a", 1, "second", 0), program("a", 1, "top", 5)));
        assertEquals(Arrays.asList("top", "first", "second"), titles(out));
    }

    @Test
    public void aRowStopsAtTwentyCardsAndEachRowCountsOnItsOwn() {
        List<RowsRules.Program> all = new ArrayList<>();
        for (int i = 0; i < 120; i++) all.add(program("a", RowsRules.KIND_RECOMMENDED, "r" + i, 0));
        all.add(program("a", RowsRules.KIND_CONTINUE, "c", 0));
        all.add(program("b", RowsRules.KIND_RECOMMENDED, "other", 0));
        List<RowsRules.Program> out = RowsRules.select(all);
        assertEquals(RowsRules.CARDS_PER_ROW + 2, out.size());
        assertEquals("r19", out.get(19).title);
    }

    @Test
    public void aRepeatedCardIsShownOnce() {
        List<RowsRules.Program> out = RowsRules.select(Arrays.asList(
                program("a", 1, "same", 2), program("a", 1, "same", 1), program("a", 0, "same", 1)));
        assertEquals(2, out.size());
    }

    @Test
    public void aProgramWithoutAnAppOrAnythingToShowIsDropped() {
        List<RowsRules.Program> out = RowsRules.select(Arrays.asList(
                program("", 1, "no app", 0), program("a", 1, "", 0),
                new RowsRules.Program("a", 1, "", "https://x/p.jpg", "", 0, 0, 0)));
        assertEquals(1, out.size());
    }

    @Test
    public void selectLeavesItsInputAlone() {
        List<RowsRules.Program> all = Arrays.asList(program("a", 1, "low", 1), program("a", 1, "high", 9));
        RowsRules.select(all);
        assertEquals("low", all.get(0).title);
    }

    @Test
    public void progressIsAWholePercentAndZeroWhenUnknown() {
        assertEquals(0, RowsRules.progressPercent(0, 1000));
        assertEquals(0, RowsRules.progressPercent(500, 0));
        assertEquals(1, RowsRules.progressPercent(1, 1_000_000));
        assertEquals(50, RowsRules.progressPercent(500, 1000));
        assertEquals(100, RowsRules.progressPercent(2000, 1000));
    }

    @Test
    public void timeLeftIsRoundedUpAndZeroWhenUnknownOrFinished() {
        assertEquals(0, RowsRules.minutesLeft(0, 60_000));
        assertEquals(0, RowsRules.minutesLeft(60_000, 60_000));
        assertEquals(1, RowsRules.minutesLeft(59_000, 60_000));
        assertEquals(12, RowsRules.minutesLeft(60_000, 60_000 + 11 * 60_000 + 1));
    }

    @Test
    public void postersComeOverHttpsOrFromThisTvOnly() {
        assertTrue(RowsRules.isPosterAllowed("https://example.test/p.jpg", OWN));
        assertTrue(RowsRules.isPosterAllowed("android.resource://pkg/drawable/p", OWN));
        assertTrue(RowsRules.isPosterAllowed("content://other.provider/p", OWN));
        assertFalse(RowsRules.isPosterAllowed("http://example.test/p.jpg", OWN));
        assertFalse(RowsRules.isPosterAllowed("file:///data/secret", OWN));
        assertFalse(RowsRules.isPosterAllowed("", OWN));
        assertFalse(RowsRules.isPosterAllowed(null, OWN));
    }

    @Test
    public void aPosterAddressCannotPointBackAtThisApp() {
        assertFalse(RowsRules.isPosterAllowed("content://" + OWN + "/rows", OWN));
        assertFalse(RowsRules.isPosterAllowed("content://" + OWN, OWN));
        assertFalse(RowsRules.isPosterAllowed("content://0@" + OWN + "/rows", OWN));
    }

    @Test
    public void aLargePictureIsSampledDownButNeverBelowTheCard() {
        assertEquals(1, RowsRules.sampleSize(360, 202, 360, 202));
        assertEquals(4, RowsRules.sampleSize(1920, 1080, 360, 202));
        assertEquals(1, RowsRules.sampleSize(200, 300, 360, 202));
        assertEquals(1, RowsRules.sampleSize(0, 0, 360, 202));
    }

    @Test
    public void cacheNamesAreStableAndHideTheAddress() {
        String name = RowsRules.cacheName("https://example.test/p.jpg");
        assertEquals(64, name.length());
        assertEquals(name, RowsRules.cacheName("https://example.test/p.jpg"));
        assertNotEquals(name, RowsRules.cacheName("https://example.test/q.jpg"));
        assertFalse(name.contains("example"));
    }

    @Test
    public void theLongestUnusedPicturesMakeRoom() {
        List<RowsRules.CacheEntry> entries = Arrays.asList(new RowsRules.CacheEntry("new", 10, 3),
                new RowsRules.CacheEntry("old", 10, 1), new RowsRules.CacheEntry("mid", 10, 2));
        assertEquals(Arrays.asList("old", "mid"), RowsRules.toEvict(entries, 15));
        assertEquals(Collections.emptyList(), RowsRules.toEvict(entries, 30));
    }
}
