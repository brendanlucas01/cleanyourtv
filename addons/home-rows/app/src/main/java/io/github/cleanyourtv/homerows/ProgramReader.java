/*
 * Reads the programs other apps share with the home screen: the TV provider's watch-next table (continue
 * watching) and preview-program table (recommended). Needs READ_TV_LISTINGS; without it the provider returns
 * only this app's own rows, which are none.
 */
package io.github.cleanyourtv.homerows;

import android.content.ContentResolver;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** Turns TV provider rows into {@link RowsRules.Program} values. */
final class ProgramReader {

    private static final String TAG = "HomeRows";

    private static final String PACKAGE = TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME;
    private static final String TITLE = TvContract.PreviewPrograms.COLUMN_TITLE;
    private static final String EPISODE_TITLE = TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE;
    private static final String POSTER = TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI;
    private static final String INTENT = TvContract.PreviewPrograms.COLUMN_INTENT_URI;
    private static final String BROWSABLE = TvContract.PreviewPrograms.COLUMN_BROWSABLE;
    private static final String POSITION = TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS;
    private static final String DURATION = TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS;
    private static final String WEIGHT = TvContract.PreviewPrograms.COLUMN_WEIGHT;
    private static final String ENGAGED = TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS;

    /** A firmware that lacks an optional column still answers these. */
    private static final String[] MINIMAL = {PACKAGE, TITLE, POSTER, INTENT};

    private ProgramReader() {
    }

    /**
     * Every shared program this app may see. A table that cannot be read is skipped and logged.
     *
     * @return the programs of both tables, unfiltered except for those marked not browsable; never null.
     */
    static List<RowsRules.Program> read(ContentResolver resolver) {
        List<RowsRules.Program> out = new ArrayList<>();
        readTable(resolver, TvContract.WatchNextPrograms.CONTENT_URI, RowsRules.KIND_CONTINUE, ENGAGED, out);
        readTable(resolver, TvContract.PreviewPrograms.CONTENT_URI, RowsRules.KIND_RECOMMENDED, WEIGHT, out);
        Log.i(TAG, "event=rows_read programs=" + out.size());
        return out;
    }

    /** Appends one table's programs to {@code out}; {@code rankColumn} orders its cards. */
    private static void readTable(ContentResolver resolver, Uri table, int kind, String rankColumn,
                                  List<RowsRules.Program> out) {
        String[] full = {PACKAGE, TITLE, EPISODE_TITLE, POSTER, INTENT, BROWSABLE, POSITION, DURATION, rankColumn};
        try (Cursor cursor = query(resolver, table, full)) {
            if (cursor == null) {
                Log.w(TAG, "event=table_unavailable kind=" + kind);
                return;
            }
            while (cursor.moveToNext()) {
                // 0 means a system app hid it, for example when the viewer removed it from the row.
                if (number(cursor, BROWSABLE, 1) != 0) out.add(program(cursor, kind, rankColumn));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "event=table_failed kind=" + kind + " error=" + e.getClass().getSimpleName());
        }
    }

    /**
     * Queries with named columns and no selection (a selection needs ACCESS_ALL_EPG_DATA), falling back to the
     * columns every provider has.
     */
    private static Cursor query(ContentResolver resolver, Uri table, String[] full) {
        try {
            return resolver.query(table, full, null, null, null);
        } catch (IllegalArgumentException | android.database.sqlite.SQLiteException e) {
            Log.w(TAG, "event=columns_missing error=" + e.getClass().getSimpleName());
            return resolver.query(table, MINIMAL, null, null, null);
        }
    }

    /** One cursor row as a program; missing columns give empty text or zero. */
    private static RowsRules.Program program(Cursor cursor, int kind, String rankColumn) {
        String title = text(cursor, TITLE);
        if (title.isEmpty()) title = text(cursor, EPISODE_TITLE);
        // Only the continue-watching table says how far the viewer got.
        long position = kind == RowsRules.KIND_CONTINUE ? number(cursor, POSITION, 0) : 0;
        long duration = number(cursor, DURATION, 0);
        return new RowsRules.Program(text(cursor, PACKAGE), kind, title, text(cursor, POSTER),
                text(cursor, INTENT), number(cursor, rankColumn, 0),
                RowsRules.progressPercent(position, duration), RowsRules.minutesLeft(position, duration));
    }

    private static String text(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        String value = index < 0 || cursor.isNull(index) ? null : cursor.getString(index);
        return value == null ? "" : value.trim();
    }

    private static long number(Cursor cursor, String column, long fallback) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? fallback : cursor.getLong(index);
    }
}
