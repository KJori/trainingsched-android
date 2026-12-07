package local.health;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.regex.Pattern;

/**
 * Gives the camera app one file to write the photo into (content://local.health.photos/capture/<id>.jpg),
 * with a temporary permission for that file only. Nothing else in the app is reachable through it.
 */
public class PhotoProvider extends ContentProvider {
    static final String AUTHORITY = "local.health.photos";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9-]{8,64}\\.jpg");

    static File dir(android.content.Context c) {
        return new File(c.getCacheDir(), "capture");
    }

    static Uri uriFor(String name) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("capture").appendPath(name).build();
    }

    private File fileFor(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size() != 2 || !"capture".equals(uri.getPathSegments().get(0))
                || !NAME.matcher(uri.getLastPathSegment()).matches())
            throw new FileNotFoundException("Not a capture file: " + uri);
        File d = dir(getContext());
        d.mkdirs();
        return new File(d, uri.getLastPathSegment());
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String getType(Uri uri) { return "image/jpeg"; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try {
            f = fileFor(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        MatrixCursor c = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[] {f.getName(), f.length()});
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] args) { return 0; }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
