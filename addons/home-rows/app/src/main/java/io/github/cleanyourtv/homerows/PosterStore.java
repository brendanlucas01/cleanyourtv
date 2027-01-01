/*
 * Fetches one poster, shrinks it to card size and keeps it in the app's cache. This is the only code that
 * uses the network, and it only asks for the address the publishing app put in its row.
 */
package io.github.cleanyourtv.homerows;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** A small on-disk cache of card pictures. */
final class PosterStore {

    private static final String FOLDER = "posters";
    private static final long CACHE_LIMIT_BYTES = 20L * 1024 * 1024;
    private static final int DOWNLOAD_LIMIT_BYTES = 4 * 1024 * 1024;
    private static final int TIMEOUT_MS = 5_000;
    /** A card's picture at 1080p. */
    private static final int WIDTH_PX = 360, HEIGHT_PX = 202;
    private static final int JPEG_QUALITY = 85;
    /** Sent instead of Android's default, which names the TV model and build. */
    private static final String USER_AGENT = "home-rows";

    private PosterStore() {
    }

    /**
     * The cached picture for an address, fetched and shrunk first when it is not cached.
     *
     * @param ownAuthority this app's provider authority, which a poster address may not point back at.
     * @throws IOException when the address is refused, unreachable, too large or not a picture.
     */
    static File fetch(Context context, String address, String ownAuthority) throws IOException {
        if (!RowsRules.isPosterAllowed(address, ownAuthority)) throw new FileNotFoundException("poster refused");
        File folder = new File(context.getCacheDir(), FOLDER);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no cache folder");
        File target = new File(folder, RowsRules.cacheName(address));
        if (target.isFile()) {
            // Marks it as used for the trim below; a failure only makes it go sooner.
            target.setLastModified(System.currentTimeMillis());
            return target;
        }
        save(decode(read(context, address.trim())), folder, target);
        trim(folder);
        return target;
    }

    /** The picture's bytes, from https or from a provider or resource on this TV. */
    private static byte[] read(Context context, String address) throws IOException {
        if (!address.regionMatches(true, 0, "https://", 0, 8)) {
            try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(address))) {
                return drain(in);
            } catch (SecurityException e) {
                throw new FileNotFoundException("poster not readable");
            }
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("poster unavailable");
            try (InputStream in = connection.getInputStream()) {
                return drain(in);
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Reads to the end, refusing anything over the download limit. */
    private static byte[] drain(InputStream in) throws IOException {
        if (in == null) throw new FileNotFoundException("poster empty");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            if (out.size() + n > DOWNLOAD_LIMIT_BYTES) throw new IOException("poster too large");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** Decodes at about card size. */
    private static Bitmap decode(byte[] bytes) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        options.inSampleSize = RowsRules.sampleSize(options.outWidth, options.outHeight, WIDTH_PX, HEIGHT_PX);
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("not a picture");
        return bitmap;
    }

    /** Writes through a temporary file, so a half-written picture is never served. */
    private static void save(Bitmap bitmap, File folder, File target) throws IOException {
        File partial = File.createTempFile("part", null, folder);
        try {
            try (OutputStream out = new FileOutputStream(partial)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw new IOException("poster not written");
                }
            }
            if (!partial.renameTo(target)) throw new IOException("poster not stored");
        } finally {
            bitmap.recycle();
            partial.delete();   // already gone after a successful rename
        }
    }

    /** Deletes the longest-unused pictures until the folder fits its limit. */
    private static void trim(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return;
        List<RowsRules.CacheEntry> entries = new ArrayList<>(files.length);
        for (File f : files) entries.add(new RowsRules.CacheEntry(f.getName(), f.length(), f.lastModified()));
        for (String name : RowsRules.toEvict(entries, CACHE_LIMIT_BYTES)) new File(folder, name).delete();
    }
}
