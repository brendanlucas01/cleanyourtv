package com.gathin.tvhome;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The scenic home's rules: which keys open it, the greeting's picture, the rows and the folded dock. */
public class ScenicRulesTest {

    private static ScenicRules.Card card(String pkg, int kind, String title) {
        return new ScenicRules.Card(pkg, kind, title, "", "", 0, 0);
    }

    @Test
    public void arrowsAndOkOpenTheDockAndOtherKeysKeepTheirJobs() {
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER}) {
            assertTrue(ScenicRules.wakes(code));
        }
        for (int code : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_MENU}) {
            assertFalse(ScenicRules.wakes(code));
        }
    }

    @Test
    public void theGreetingsPictureFollowsThePartOfTheDay() {
        String night = ScenicRules.emoji(0);
        String morning = ScenicRules.emoji(5);
        String afternoon = ScenicRules.emoji(12);
        String evening = ScenicRules.emoji(17);
        assertEquals(4, new java.util.HashSet<>(Arrays.asList(night, morning, afternoon, evening)).size());
        assertEquals(night, ScenicRules.emoji(4));
        assertEquals(morning, ScenicRules.emoji(11));
        assertEquals(afternoon, ScenicRules.emoji(16));
        assertEquals(evening, ScenicRules.emoji(21));
        assertEquals(night, ScenicRules.emoji(22));
        assertEquals(night, ScenicRules.emoji(-1));
    }

    @Test
    public void eachAppGetsContinueWatchingFirstAndNoEmptyRow() {
        Map<String, List<List<ScenicRules.Card>>> rows = ScenicRules.byApp(Arrays.asList(
                card("a", 1, "r1"), card("a", 0, "c1"), card("b", 1, "r2"), card("a", 1, "r3")));
        assertEquals(2, rows.get("a").size());
        assertEquals("c1", rows.get("a").get(0).get(0).title);
        assertEquals("r3", rows.get("a").get(1).get(1).title);
        assertEquals(1, rows.get("b").size());
        assertEquals(1, rows.get("b").get(0).get(0).kind);
    }

    @Test
    public void aRowHoldsAtMostTwentyCardsAndUnknownKindsAreDropped() {
        List<ScenicRules.Card> cards = new ArrayList<>();
        for (int i = 0; i < 25; i++) cards.add(card("a", 1, "r" + i));
        cards.add(card("b", 7, "odd"));
        cards.add(card("b", -1, "odd"));
        Map<String, List<List<ScenicRules.Card>>> rows = ScenicRules.byApp(cards);
        assertEquals(ScenicRules.CARDS_PER_ROW, rows.get("a").get(0).size());
        assertFalse(rows.containsKey("b"));
    }

    @Test(expected = UnsupportedOperationException.class)
    public void theRowsCannotBeChanged() {
        ScenicRules.byApp(Arrays.asList(card("a", 1, "r1"))).get("a").get(0).clear();
    }

    @Test
    public void choosingTheSecondRowMovesBothUp() {
        assertEquals(235, ScenicRules.rowTopDp(0, 0));
        assertEquals(445, ScenicRules.rowTopDp(1, 0));
        assertEquals(200, ScenicRules.rowTopDp(0, 1));
        assertEquals(370, ScenicRules.rowTopDp(1, 1));
    }

    @Test
    public void theFoldedDockNeverRunsPastTheLastApp() {
        assertEquals(0, ScenicRules.windowStart(0, 12, 6));
        assertEquals(6, ScenicRules.windowStart(9, 12, 6));
        assertEquals(3, ScenicRules.windowStart(3, 12, 6));
        assertEquals(0, ScenicRules.windowStart(2, 4, 4));
    }
}
