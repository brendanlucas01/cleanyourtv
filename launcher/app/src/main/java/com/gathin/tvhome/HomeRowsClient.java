package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The launcher's side of the separate Home rows app, which reads what other apps share with the home screen and
 * fetches their posters (this launcher has no network permission). Without that app there are no rows.
 */
final class HomeRowsClient {

    static final String AUTHORITY = "io.github.cleanyourtv.homerows";
    private static final Uri ROWS = Uri.parse("content://" + AUTHORITY + "/rows");
    private static final String TAG = "TvHome.Rows";

    private HomeRowsClient() {
    }

    /**
     * Every app's rows. Blocking; call it off the main thread.
     *
     * @return package name to its rows; empty when the app is missing, signed with another key or unreadable.
     */
    static Map<String, List<List<ScenicRules.Card>>> load(Context context) {
        if (!trusted(context)) return Collections.emptyMap();
        List<ScenicRules.Card> cards = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(ROWS, null, null, null, null)) {
            if (c == null) return Collections.emptyMap();
            while (c.moveToNext()) {
                cards.add(new ScenicRules.Card(text(c, "package"), c.getInt(c.getColumnIndexOrThrow("kind")),
                        text(c, "title"), text(c, "poster"), text(c, "intent"),
                        c.getInt(c.getColumnIndexOrThrow("progress")), c.getInt(c.getColumnIndexOrThrow("left"))));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "event=rows_failed error=" + e.getClass().getSimpleName());
            return Collections.emptyMap();
        }
        Log.i(TAG, "event=rows_loaded cards=" + cards.size());
        return ScenicRules.byApp(cards);
    }

    /**
     * A card's picture, or null when there is none. Blocking; call it off the main thread.
     */
    static Bitmap poster(ContentResolver resolver, String address) {
        Uri uri = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("poster")
                .appendQueryParameter("u", address).build();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        try (InputStream in = resolver.openInputStream(uri)) {
            return in == null ? null : BitmapFactory.decodeStream(in, null, options);
        } catch (IOException | RuntimeException e) {
            Log.d(TAG, "event=poster_missing error=" + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Opens a card in the app that shared it, and nowhere else: the link may name only an exported activity of
     * that package, and carries no flags of its own (so it can grant no access to anything).
     *
     * @return false when the link is missing or refused; the caller then opens the app itself.
     */
    static boolean open(Context context, ScenicRules.Card card) {
        if (card.intent.isEmpty()) return false;
        try {
            Intent intent = Intent.parseUri(card.intent, Intent.URI_INTENT_SCHEME);
            intent.setSelector(null);
            intent.setClipData(null);
            if (intent.getComponent() != null && !card.pkg.equals(intent.getComponent().getPackageName())) {
                Log.w(TAG, "event=card_refused reason=other_package");
                return false;
            }
            intent.setPackage(card.pkg);
            ResolveInfo target = context.getPackageManager().resolveActivity(intent, 0);
            if (target == null || !card.pkg.equals(target.activityInfo.packageName) || !target.activityInfo.exported) {
                Log.w(TAG, "event=card_refused reason=no_activity");
                return false;
            }
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {   // parseUri's checked exception, or anything startActivity throws
            Log.w(TAG, "event=card_failed error=" + e.getClass().getSimpleName());
            return false;
        }
    }

    /** Whether the app answering for the rows is signed with the same key as this launcher. */
    private static boolean trusted(Context context) {
        PackageManager pm = context.getPackageManager();
        ProviderInfo provider = pm.resolveContentProvider(AUTHORITY, 0);
        return provider != null && pm.checkSignatures(provider.packageName, context.getPackageName())
                == PackageManager.SIGNATURE_MATCH;
    }

    private static String text(Cursor c, String column) {
        String value = c.getString(c.getColumnIndexOrThrow(column));
        return value == null ? "" : value;
    }
}
