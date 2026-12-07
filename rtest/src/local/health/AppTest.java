package local.health;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 34})
public class AppTest {
    static final String HOME = "http://192.168.1.10:8095", AWAY = "https://health.example.org";
    static final String TOKEN = "made-up-token-made-up-token-made-up-token00";
    static final LocalDate DAY0 = LocalDate.of(2027, 1, 4);

    private Application app;
    private Prefs prefs;
    private Store store;
    private FakeServer server;

    /** A made-up server speaking docs/PHONE-API.md, recording every request. */
    static final class FakeServer implements Net.Http {
        final Set<String> unreachable = new HashSet<>();
        final List<String> requests = new ArrayList<>();
        final Map<String, byte[]> photos = new HashMap<>();
        final Map<String, String> takenAt = new HashMap<>();
        int photoCode = 0; // 0: normal behaviour
        int planCode = 200;
        String token = TOKEN;

        @Override
        public Net.Response request(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            String base = url.substring(0, url.indexOf("/api/"));
            requests.add(method + " " + url);
            if (unreachable.contains(base)) throw new IOException("connect timed out");
            if (!("Bearer " + token).equals(headers.get("Authorization"))) return new Net.Response(401, "{\"message\":\"not paired\"}");
            if (url.endsWith("/api/phone/v1/photos")) {
                if (photoCode != 0) return new Net.Response(photoCode, "{\"message\":\"Send the photo as a JPEG\"}");
                String id = headers.get("X-Photo-Id");
                boolean fresh = !photos.containsKey(id);
                photos.put(id, body);
                takenAt.put(id, headers.get("X-Taken-At"));
                return new Net.Response(fresh ? 201 : 200, "{\"id\":\"" + id + "\",\"new\":" + fresh + "}");
            }
            if (url.endsWith("/api/phone/v1/plan")) return new Net.Response(planCode, planCode == 200 ? plan(DAY0, 14) : "{}");
            return new Net.Response(404, "{}");
        }
    }

    /** 14 made-up days: runs on Tuesday, Thursday and Sunday, rest on Wednesday. */
    static String plan(LocalDate from, int n) {
        try {
            JSONArray days = new JSONArray();
            for (int i = 0; i < n; i++) {
                LocalDate d = from.plusDays(i);
                int dow = d.getDayOfWeek().getValue();
                JSONArray items = new JSONArray();
                if (dow == 2 || dow == 4) items.put(new JSONObject().put("sport", "run").put("type", "easy").put("min", 30 + i).put("text", "Easy run " + (30 + i) + " min").put("why", ""));
                if (dow == 7) items.put(new JSONObject().put("sport", "run").put("type", "long").put("min", 50).put("text", "Long run 50 min, easy").put("why", ""));
                days.put(new JSONObject().put("date", d.toString()).put("rest", dow == 3).put("items", items));
            }
            return new JSONObject().put("person", "Sam").put("generatedAt", "2027-01-04T07:00:00Z").put("training", true).put("days", days).toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String link(String... urls) {
        try {
            String json = new JSONObject().put("v", 1).put("name", "Sam").put("urls", new JSONArray(Arrays.asList(urls))).put("token", TOKEN).toString();
            return "trainingsched://pair?c=" + Base64.encodeToString(json.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        prefs = new Prefs(app);
        store = new Store(app);
        server = new FakeServer();
        Net.http = server;
        Net.background = Runnable::run;
        CaptureActivity.work = Runnable::run;
        MainActivity.clock = DAY0;
    }

    @After
    public void tearDown() {
        MainActivity.clock = null;
    }

    private void paired() {
        prefs.setPairing(Pairing.parse(link(HOME, AWAY)));
    }

    private File jpeg(String name, int size) throws IOException {
        File f = new File(app.getCacheDir(), name);
        byte[] b = new byte[size];
        b[0] = (byte) 0xFF; b[1] = (byte) 0xD8; b[2] = (byte) 0xFF;
        Files.write(f.toPath(), b);
        return f;
    }

    // ---- addresses and pairing ----

    @Test
    public void addresses() {
        assertEquals(HOME, Addr.check(HOME + "/"));
        assertEquals(AWAY, Addr.check(AWAY));
        for (String ok : new String[] {"http://10.0.0.2:8095", "http://172.20.1.1", "http://homeassistant.local:8095", "http://100.101.102.103", "http://[fd00::1]:8095"})
            Addr.check(ok);
        for (String bad : new String[] {"http://health.example.org", "http://8.8.8.8:8095", "ftp://192.168.1.10", "http://192.168.1.10:8095/api", "not a url", "http://172.32.0.1"}) {
            try {
                Addr.check(bad);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }

    @Test
    public void pairingLink() {
        Pairing p = Pairing.parse(link(HOME, AWAY));
        assertEquals("Sam", p.name);
        assertEquals(Arrays.asList(HOME, AWAY), p.urls);
        assertEquals(TOKEN, p.token);
        // pasted with spaces, or just the code
        assertEquals(TOKEN, Pairing.parse("  " + link(HOME) + "\n").token);
        assertEquals(TOKEN, Pairing.parse(link(HOME).substring(link(HOME).indexOf("c=") + 2)).token);
        // a public http address is dropped; with nothing left it's refused
        assertEquals(Arrays.asList(HOME), Pairing.parse(link("http://health.example.org", HOME)).urls);
        try {
            Pairing.parse(link("http://health.example.org"));
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("https"));
        }
        try {
            Pairing.parse("trainingsched://pair?c=bm90IGpzb24");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("pairing link"));
        }
    }

    @Test
    public void deepLinkPairsAndFetchesThePlan() {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(link(HOME, AWAY)));
        ResolveInfo ri = app.getPackageManager().resolveActivity(i, 0);
        assertNotNull("the pair link opens the app", ri);
        assertEquals(MainActivity.class.getName(), ri.activityInfo.name);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i.setClassName(app, MainActivity.class.getName())).setup();
        ShadowLooper.idleMainLooper();
        assertNotNull(prefs.pairing());
        assertTrue(server.requests.contains("GET " + HOME + "/api/phone/v1/plan"));
        LinearLayout today = ac.get().findViewById(R.id.ll_today);
        // 4 Jan 2027 is a Monday: nothing planned in the made-up plan
        assertEquals("Nothing planned.", ((TextView) today.getChildAt(0)).getText().toString());
        assertEquals("Sam", ((TextView) ac.get().findViewById(R.id.tv_who)).getText().toString());
        ac.pause().stop().destroy();
    }

    // ---- sync ----

    @Test
    public void photosWaitUntilTheServerIsInReach() throws IOException {
        paired();
        store.enqueue(jpeg("a.jpg", 5000), "2027-01-04T12:31:00+01:00");
        server.unreachable.add(HOME);
        server.unreachable.add(AWAY);
        Sync.Result r = Sync.run(app);
        assertTrue(r.unreachable);
        assertTrue(r.retry());
        assertEquals(1, store.waitingCount());
        assertEquals(Sync.UNREACHABLE, prefs.lastError());

        server.unreachable.clear();
        r = Sync.run(app);
        assertEquals(1, r.sent);
        assertEquals(0, r.left);
        assertFalse(r.retry());
        assertTrue(r.planUpdated);
        assertEquals(1, server.photos.size());
        String id = server.photos.keySet().iterator().next();
        assertEquals(5000, server.photos.get(id).length);
        assertEquals("2027-01-04T12:31:00+01:00", server.takenAt.get(id));
        assertNull(prefs.lastError());
        assertNotNull(store.plan());
    }

    @Test
    public void triesTheNextAddressAndRemembersIt() throws IOException {
        paired();
        server.unreachable.add(HOME);
        Sync.run(app);
        assertEquals(1, prefs.preferred());
        server.requests.clear();
        Sync.run(app);
        assertTrue("goes to the address that answered first", server.requests.get(0).startsWith("GET " + AWAY));
    }

    @Test
    public void aRetriedPhotoIsNotSentTwice() throws IOException {
        paired();
        String id = store.enqueue(jpeg("b.jpg", 100), "2027-01-04T08:00:00+01:00");
        server.photos.put(id, new byte[1]); // the server got it before, the answer was lost
        Sync.Result r = Sync.run(app);
        assertEquals(1, r.sent);
        assertEquals(0, store.waitingCount());
    }

    @Test
    public void aRefusedPhotoIsDroppedWithAMessage() throws IOException {
        paired();
        store.enqueue(jpeg("c.jpg", 100), "2027-01-04T08:00:00+01:00");
        server.photoCode = 400;
        Sync.Result r = Sync.run(app);
        assertEquals(0, store.waitingCount());
        assertTrue(r.error.contains("refused"));
    }

    @Test
    public void aServerErrorKeepsThePhoto() throws IOException {
        paired();
        store.enqueue(jpeg("d.jpg", 100), "2027-01-04T08:00:00+01:00");
        server.photoCode = 502;
        Sync.Result r = Sync.run(app);
        assertEquals(1, store.waitingCount());
        assertTrue(r.retry());
    }

    @Test
    public void unpairedOnTheServerKeepsPhotosAndSaysSo() throws IOException {
        paired();
        store.enqueue(jpeg("e.jpg", 100), "2027-01-04T08:00:00+01:00");
        server.token = "something else";
        Sync.Result r = Sync.run(app);
        assertTrue(r.unauthorized);
        assertFalse("no point retrying until paired again", r.retry());
        assertEquals(1, store.waitingCount());
        assertTrue(prefs.unauthorized());
        // pairing again sends them
        server.token = TOKEN;
        prefs.setPairing(Pairing.parse(link(HOME)));
        assertEquals(1, Sync.run(app).sent);
    }

    @Test
    public void justNotZeroMinutes() {
        assertEquals("just now", MainActivity.ago(1_000_000, 1_030_000));
        assertNotEquals("just now", MainActivity.ago(1_000_000, 1_000_000 + 5 * 60_000));
    }

    // ---- the plan, offline ----

    @Test
    public void theRightDayShowsOffline() throws Exception {
        paired();
        store.savePlan(plan(DAY0, 14));
        server.unreachable.add(HOME);
        server.unreachable.add(AWAY);
        MainActivity.clock = DAY0.plusDays(1); // Tuesday 5 Jan
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup();
        ShadowLooper.idleMainLooper();
        LinearLayout today = ac.get().findViewById(R.id.ll_today);
        assertEquals("Easy run 31 min", ((TextView) today.getChildAt(0)).getText().toString());
        TextView status = ac.get().findViewById(R.id.tv_status);
        assertTrue(status.getText().toString().startsWith(Sync.UNREACHABLE));
        ac.pause().stop().destroy();

        MainActivity.clock = DAY0.plusDays(20); // past what the plan covers
        ac = Robolectric.buildActivity(MainActivity.class).setup();
        ShadowLooper.idleMainLooper();
        today = ac.get().findViewById(R.id.ll_today);
        assertTrue(((TextView) today.getChildAt(0)).getText().toString().startsWith("No plan for this day"));
        ac.pause().stop().destroy();
    }

    // ---- taking a photo ----

    @Test
    public void captureWithoutPairingSendsYouToPair() {
        ActivityController<CaptureActivity> ac = Robolectric.buildActivity(CaptureActivity.class).create();
        assertTrue(ac.get().isFinishing());
        assertEquals(app.getString(R.string.pair_first), ShadowToast.getTextOfLatestToast());
        Intent next = shadowOf(app).getNextStartedActivity();
        assertEquals(MainActivity.class.getName(), next.getComponent().getClassName());
    }

    @Test
    public void captureAsksTheCameraForOneWritableFile() {
        paired();
        ActivityController<CaptureActivity> ac = Robolectric.buildActivity(CaptureActivity.class).create();
        ShadowActivity.IntentForResult camera = shadowOf(ac.get()).getNextStartedActivityForResult();
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, camera.intent.getAction());
        Uri out = camera.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
        assertEquals("content", out.getScheme());
        assertEquals(PhotoProvider.AUTHORITY, out.getAuthority());
        assertTrue((camera.intent.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0);
        // cancelled: nothing queued, the file is gone
        shadowOf(ac.get()).receiveResult(camera.intent, android.app.Activity.RESULT_CANCELED, null);
        assertTrue(ac.get().isFinishing());
        assertEquals(0, store.waitingCount());
        assertFalse(new File(PhotoProvider.dir(app), out.getLastPathSegment()).exists());
    }

    @Test
    public void theProviderOnlyServesCaptureFiles() throws Exception {
        PhotoProvider p = Robolectric.setupContentProvider(PhotoProvider.class, PhotoProvider.AUTHORITY);
        for (String bad : new String[] {"content://local.health.photos/capture/../../shared_prefs/health.xml",
                "content://local.health.photos/other/abcdefgh.jpg", "content://local.health.photos/capture/x.jpg"}) {
            try {
                p.openFile(Uri.parse(bad), "r");
                fail("opened " + bad);
            } catch (FileNotFoundException | IllegalArgumentException expected) {
            }
        }
        assertNotNull(p.openFile(PhotoProvider.uriFor("abcdefgh-1234.jpg"), "w"));
    }

    @Test
    public void tileAndShortcutOpenTheCamera() throws Exception {
        assertEquals(CaptureActivity.class.getName(), MealTile.captureIntent(app).getComponent().getClassName());
        ComponentName c = new ComponentName(app, CaptureActivity.class);
        assertTrue("startable from the launcher shortcut", app.getPackageManager().getActivityInfo(c, 0).exported);
    }

    @Test
    public void unpairStopsTheJobsButKeepsWaitingPhotos() throws IOException {
        paired();
        store.enqueue(jpeg("f.jpg", 100), "2027-01-04T08:00:00+01:00");
        server.unreachable.add(HOME);
        server.unreachable.add(AWAY);
        SyncJob.schedule(app);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup();
        ac.get().findViewById(R.id.btn_unpair).performClick();
        assertNotNull("first tap only asks", prefs.pairing());
        ac.get().findViewById(R.id.btn_unpair).performClick();
        assertNull(prefs.pairing());
        assertEquals(1, store.waitingCount());
        assertEquals(0, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
        ac.pause().stop().destroy();
    }
}
