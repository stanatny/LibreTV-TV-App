package org.stanatny.libretvtv;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** The installer receives a temporary grant for one read-only file, never a directory. */
public final class UpdateFileProvider extends FileProvider {
    static final String MIME = "application/vnd.android.package-archive";

    private static File target(Context context) {
        return new File(context.getCacheDir(), "updates/verified.apk");
    }

    static Uri uri(Context context, File file) throws IOException {
        File expected = target(context);
        File canonicalTarget = new File(context.getCacheDir().getCanonicalFile(), "updates/verified.apk");
        if (!expected.equals(file) || !file.isFile() || !canonicalTarget.equals(file.getCanonicalFile())) {
            throw new IOException("Invalid update path");
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".updates", expected);
    }

    private void check(Uri requested) {
        Context context = getContext();
        try {
            if (context != null && uri(context, target(context)).equals(requested)) return;
        } catch (IOException ignored) {
            // The cache may have been cleared since the system UI was opened.
        }
        throw new SecurityException("Update unavailable");
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("Read only");
        check(uri);
        return super.openFile(uri, "r");
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        check(uri);
        return super.query(uri, projection, selection, selectionArgs, sortOrder);
    }

    @Override public String getType(Uri uri) {
        check(uri);
        return MIME;
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new SecurityException("Read only");
    }
}
