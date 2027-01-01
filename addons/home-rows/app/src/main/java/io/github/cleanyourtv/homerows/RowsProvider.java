/*
 * The one door into this app. The launcher asks it for the rows (content://AUTHORITY/rows) and for a card's
 * picture (content://AUTHORITY/poster?u=ADDRESS). What someone watches is in those answers, so only an app
 * signed with the same key is answered.
 */
package io.github.cleanyourtv.homerows;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import java.io.FileNotFoundException;
import java.io.IOException;

/** Read-only provider of the rows and their posters. */
public final class RowsProvider extends ContentProvider {

    static final String AUTHORITY = "io.github.cleanyourtv.homerows";
    private static final String PATH_ROWS = "/rows";
    private static final String PATH_POSTER = "/poster";
    private static final String PARAM_ADDRESS = "u";
    /** The launcher reads these by name (HomeRowsClient). */
    private static final String[] COLUMNS = {"package", "kind", "title", "poster", "intent", "progress", "left"};
    private static final String TAG = "HomeRows";

    @Override
    public boolean onCreate() {
        return true;
    }

    /**
     * The rows of every app, best cards first. Projection, selection and order are ignored.
     *
     * @return the rows, or null for any other path.
     * @throws SecurityException for a caller signed with another key.
     */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        requireSameSigner();
        Context context = getContext();
        if (context == null || !PATH_ROWS.equals(uri.getPath())) return null;
        MatrixCursor rows = new MatrixCursor(COLUMNS);
        for (RowsRules.Program p : RowsRules.select(ProgramReader.read(context.getContentResolver()))) {
            rows.addRow(new Object[] {p.pkg, p.kind, p.title, p.poster, p.intent, p.progress, p.minutesLeft});
        }
        return rows;
    }

    /**
     * A card's picture, read-only. Runs on a binder thread, so the fetch blocks only the caller's loader.
     *
     * @throws FileNotFoundException when there is no picture to give; the launcher then shows the title.
     * @throws SecurityException     for a caller signed with another key.
     */
    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        requireSameSigner();
        Context context = getContext();
        String address = uri.getQueryParameter(PARAM_ADDRESS);
        if (context == null || address == null || !"r".equals(mode) || !PATH_POSTER.equals(uri.getPath())) {
            throw new FileNotFoundException("no such picture");
        }
        try {
            return ParcelFileDescriptor.open(PosterStore.fetch(context, address, AUTHORITY),
                    ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException | RuntimeException e) {
            // The address is not logged: it can name what is being watched.
            Log.w(TAG, "event=poster_failed error=" + e.getClass().getSimpleName());
            throw new FileNotFoundException("no picture");
        }
    }

    /** Fails closed unless the caller is this app or signed with the same key. */
    private void requireSameSigner() {
        Context context = getContext();
        int caller = Binder.getCallingUid();
        if (caller == Process.myUid()) return;
        if (context == null || context.getPackageManager().checkSignatures(caller, Process.myUid())
                != PackageManager.SIGNATURE_MATCH) {
            Log.w(TAG, "event=caller_refused");
            throw new SecurityException("caller not allowed");
        }
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }
}
