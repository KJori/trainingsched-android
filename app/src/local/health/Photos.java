package local.health;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Makes the camera's photo small enough to send over a weak connection: at most 1600 px on the long
 * side, upright (the camera's EXIF rotation applied), JPEG quality 85, no other metadata (no location).
 */
final class Photos {
    private Photos() {}

    static final int MAX_SIDE = 1600;
    static final int QUALITY = 85;

    /** Writes the small version to out; false when the input isn't a readable image (camera gave up). */
    static boolean shrink(File in, File out) throws IOException {
        if (!in.isFile() || in.length() == 0) return false;
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(in.getPath(), b);
        if (b.outWidth <= 0 || b.outHeight <= 0) return false;
        int sample = 1;
        while (Math.max(b.outWidth, b.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(in.getPath(), o);
        if (bmp == null) return false;

        Matrix m = new Matrix();
        float scale = Math.min(1f, (float) MAX_SIDE / Math.max(bmp.getWidth(), bmp.getHeight()));
        if (scale < 1f) m.postScale(scale, scale);
        int rotation = rotation(in);
        if (rotation != 0) m.postRotate(rotation);
        Bitmap done = m.isIdentity() ? bmp : Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);

        File tmp = new File(out.getPath() + ".tmp");
        try (FileOutputStream f = new FileOutputStream(tmp)) {
            if (!done.compress(Bitmap.CompressFormat.JPEG, QUALITY, f)) return false;
            f.getFD().sync();
        } finally {
            if (done != bmp) done.recycle();
            bmp.recycle();
        }
        return tmp.renameTo(out);
    }

    static int rotation(File f) {
        try {
            int o = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (o) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (IOException e) {
            return 0;
        }
    }
}
