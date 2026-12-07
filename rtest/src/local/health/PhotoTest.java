package local.health;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.job.JobScheduler;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowToast;

/** Real JPEGs (Robolectric's native graphics): shrinking, turning upright, and the whole camera round trip. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class PhotoTest {
    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        CaptureActivity.work = Runnable::run;
        Net.background = Runnable::run;
    }

    /** A made-up "photo": a wide picture, left half red, right half blue. */
    static void writeJpeg(File f, int w, int h) throws IOException {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.BLUE);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(Color.RED);
        c.drawRect(0, 0, w / 2f, h, p);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, 90, o);
        }
    }

    @Test
    public void shrinksToAtMost1600Pixels() throws IOException {
        File in = new File(app.getCacheDir(), "big.jpg"), out = new File(app.getCacheDir(), "small.jpg");
        writeJpeg(in, 4000, 3000);
        assertTrue(Photos.shrink(in, out));
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(out.getPath(), o);
        assertEquals(1600, o.outWidth);
        assertEquals(1200, o.outHeight);
        assertTrue(out.length() < in.length());
    }

    @Test
    public void turnsAPhotoUpright() throws IOException {
        File in = new File(app.getCacheDir(), "turned.jpg"), out = new File(app.getCacheDir(), "upright.jpg");
        writeJpeg(in, 800, 600);
        ExifInterface e = new ExifInterface(in.getPath());
        e.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_ROTATE_90));
        e.saveAttributes();
        assertEquals(90, Photos.rotation(in));
        assertTrue(Photos.shrink(in, out));
        Bitmap b = BitmapFactory.decodeFile(out.getPath());
        assertEquals(600, b.getWidth());
        assertEquals(800, b.getHeight());
        assertEquals("upright, so no rotation left in the file", 0, Photos.rotation(out));
    }

    @Test
    public void notAnImage() throws IOException {
        File in = new File(app.getCacheDir(), "empty.jpg");
        in.createNewFile();
        assertFalse(Photos.shrink(in, new File(app.getCacheDir(), "x.jpg")));
    }

    @Test
    public void cameraRoundTripQueuesTheMealAndSchedulesSending() throws IOException {
        new Prefs(app).setPairing(Pairing.parse(AppTest.link(AppTest.HOME)));
        ActivityController<CaptureActivity> ac = Robolectric.buildActivity(CaptureActivity.class).create();
        ShadowActivity.IntentForResult camera = shadowOf(ac.get()).getNextStartedActivityForResult();
        Uri out = camera.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
        // the camera app writes its photo into the file it was given
        writeJpeg(new File(PhotoProvider.dir(app), out.getLastPathSegment()), 3000, 4000);
        shadowOf(ac.get()).receiveResult(camera.intent, Activity.RESULT_OK, null);

        assertTrue(ac.get().isFinishing());
        List<Store.Waiting> w = new Store(app).waiting();
        assertEquals(1, w.size());
        assertTrue(w.get(0).takenAt.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}([+-]\\d{2}:\\d{2}|Z)"));
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(w.get(0).jpeg.getPath(), o);
        assertEquals(1600, o.outHeight);
        assertFalse("the camera's full-size file is removed", new File(PhotoProvider.dir(app), out.getLastPathSegment()).exists());
        assertEquals(app.getString(R.string.saved_photo_waiting), ShadowToast.getTextOfLatestToast());
        JobScheduler js = app.getSystemService(JobScheduler.class);
        assertNotNull(js.getPendingJob(SyncJob.SOON));
        assertNotNull(js.getPendingJob(SyncJob.ON_WIFI));
        assertNotNull(js.getPendingJob(SyncJob.PERIODIC));
        assertTrue(js.getPendingJob(SyncJob.SOON).isPersisted());
    }
}
