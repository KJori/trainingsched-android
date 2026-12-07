package local.health;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

/**
 * Renders the screen in a few states to PNG files (README, F-Droid listing, review), plus the launcher
 * icon at 512 px. The plan and the person are made up.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-xxhdpi")
public class ScreenshotTest {
    private Application app;
    private AppTest.FakeServer server;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        server = new AppTest.FakeServer();
        Net.http = server;
        Net.background = Runnable::run;
        MainActivity.clock = AppTest.DAY0.plusDays(1);
    }

    @After
    public void tearDown() {
        MainActivity.clock = null;
    }

    private void paired() {
        new Prefs(app).setPairing(Pairing.parse(AppTest.link(AppTest.HOME, AppTest.AWAY)));
    }

    private static File out(String name) {
        File dir = new File(System.getProperty("screenshots.dir", "screenshots"));
        dir.mkdirs();
        return new File(dir, name + ".png");
    }

    private static void save(Bitmap b, String name) throws Exception {
        try (FileOutputStream o = new FileOutputStream(out(name))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    private void shoot(String name) throws Exception {
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup();
        ShadowLooper.idleMainLooper();
        MainActivity a = ac.get();
        View v = a.findViewById(R.id.content);
        int w = a.getResources().getDisplayMetrics().widthPixels;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, w, v.getMeasuredHeight());
        Bitmap b = Bitmap.createBitmap(w, v.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(a.getColor(R.color.bg));
        v.draw(c);
        save(b, name);
        ac.pause().stop().destroy();
    }

    @Test
    public void planLight() throws Exception {
        paired();
        shoot("1-plan-light");
    }

    @Test
    @Config(qualifiers = "+night")
    public void planDark() throws Exception {
        paired();
        shoot("2-plan-dark");
    }

    @Test
    public void awayWithPhotosWaiting() throws Exception {
        paired();
        new Store(app).savePlan(AppTest.plan(AppTest.DAY0, 14));
        server.unreachable.add(AppTest.HOME);
        server.unreachable.add(AppTest.AWAY);
        Store s = new Store(app);
        for (int i = 0; i < 2; i++) {
            File f = new File(app.getCacheDir(), "w" + i + ".jpg");
            Files.write(f.toPath(), new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            s.enqueue(f, "2027-01-05T12:3" + i + ":00+01:00");
        }
        shoot("3-away-waiting");
    }

    @Test
    public void notPaired() throws Exception {
        shoot("4-not-paired");
    }

    @Test
    public void icon() throws Exception {
        Drawable d = RuntimeEnvironment.getApplication().getDrawable(R.drawable.ic_launcher);
        Bitmap b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 512, 512);
        d.draw(new Canvas(b));
        save(b, "icon");
    }
}
