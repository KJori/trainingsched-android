package local.health;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/** The plan (as last received), what's waiting to be sent, and pairing. */
public class MainActivity extends Activity {
    /** Tests set a fixed date. */
    static LocalDate today() { return clock != null ? clock : LocalDate.now(); }
    static LocalDate clock;

    private Prefs prefs;
    private Store store;
    private boolean syncing;
    private long unpairArmed;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.main);
        prefs = new Prefs(this);
        store = new Store(this);
        findViewById(R.id.btn_photo).setOnClickListener(v -> startActivity(new Intent(this, CaptureActivity.class)));
        findViewById(R.id.btn_pair).setOnClickListener(v -> pair(((EditText) findViewById(R.id.et_link)).getText().toString()));
        findViewById(R.id.btn_sync).setOnClickListener(v -> syncNow());
        findViewById(R.id.btn_unpair).setOnClickListener(v -> unpair());
        handle(getIntent());
        if (prefs.pairing() != null) SyncJob.schedulePeriodic(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        if (prefs.pairing() != null) syncNow();
    }

    /** A trainingsched://pair link opened from the QR code. */
    private void handle(Intent intent) {
        Uri d = intent == null ? null : intent.getData();
        if (d != null && "trainingsched".equals(d.getScheme())) {
            pair(d.toString());
            intent.setData(null);
        }
    }

    void pair(String link) {
        try {
            Pairing p = Pairing.parse(link);
            prefs.setPairing(p);
            store.forgetPlan();
            Toast.makeText(this, getString(R.string.paired_with, p.name), Toast.LENGTH_SHORT).show();
            ((EditText) findViewById(R.id.et_link)).setText("");
            SyncJob.schedulePeriodic(this);
            render();
            syncNow();
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void unpair() {
        long now = System.currentTimeMillis();
        Button b = findViewById(R.id.btn_unpair);
        if (now - unpairArmed > 4000) {
            unpairArmed = now;
            b.setText(R.string.unpair_confirm);
            return;
        }
        prefs.setPairing(null);
        store.forgetPlan();
        SyncJob.cancelAll(this);
        b.setText(R.string.unpair);
        render();
    }

    void syncNow() {
        if (syncing || prefs.pairing() == null) return;
        syncing = true;
        render();
        Net.background.execute(() -> {
            Sync.Result r = Sync.run(getApplicationContext());
            if (r.retry()) SyncJob.schedule(getApplicationContext());
            runOnUiThread(() -> {
                syncing = false;
                if (!isDestroyed()) render();
            });
        });
    }

    void render() {
        Pairing p = prefs.pairing();
        boolean paired = p != null;
        findViewById(R.id.card_pair).setVisibility(paired ? View.GONE : View.VISIBLE);
        findViewById(R.id.card_phone).setVisibility(paired ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_photo).setVisibility(paired ? View.VISIBLE : View.GONE);
        findViewById(R.id.tv_status).setVisibility(paired ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.tv_who)).setText(paired ? p.name : getString(R.string.pair_title));
        ((TextView) findViewById(R.id.tv_status)).setText(status(p));
        if (paired) ((TextView) findViewById(R.id.tv_addresses)).setText(String.join("\n", p.urls));
        renderPlan(paired ? store.plan() : null, paired);
    }

    private String status(Pairing p) {
        int waiting = store.waitingCount();
        StringBuilder s = new StringBuilder();
        if (syncing) s.append("Talking to the server…");
        else if (p == null) s.append("Not paired yet.");
        else if (prefs.unauthorized()) s.append(prefs.lastError());
        else {
            long last = prefs.lastContact(), now = System.currentTimeMillis();
            String error = prefs.lastError();
            if (error != null && error.equals(Sync.UNREACHABLE)) {
                s.append(error);
                if (last > 0) s.append(" Last in touch ").append(ago(last, now)).append(".");
            } else {
                s.append(last == 0 ? "Not in touch with the server yet." : "In touch with the server " + ago(last, now) + ".");
                if (error != null) s.append("\n").append(error);
            }
        }
        if (waiting > 0) s.append("\n").append(waiting == 1 ? "1 photo waiting" : waiting + " photos waiting")
                .append(": they go as soon as the server is in reach.");
        return s.toString();
    }

    static String ago(long then, long now) {
        if (now - then < 60_000) return "just now";
        return DateUtils.getRelativeTimeSpanString(then, now, DateUtils.MINUTE_IN_MILLIS).toString();
    }

    private void renderPlan(Plan plan, boolean paired) {
        LinearLayout todayBox = findViewById(R.id.ll_today), coming = findViewById(R.id.ll_coming);
        todayBox.removeAllViews();
        coming.removeAllViews();
        findViewById(R.id.card_today).setVisibility(paired ? View.VISIBLE : View.GONE);
        findViewById(R.id.card_coming).setVisibility(View.GONE);
        if (!paired) return;
        String date = today().toString();
        ((TextView) findViewById(R.id.tv_today_title)).setText(getString(R.string.today) + ", " + label(today()));
        if (plan == null) {
            todayBox.addView(line(getString(R.string.no_plan), false));
            return;
        }
        if (!plan.training) {
            todayBox.addView(line(getString(R.string.no_training), false));
            return;
        }
        Plan.Day d = plan.day(date);
        addDay(todayBox, d, true);
        List<Plan.Day> next = plan.after(date, 6);
        if (!next.isEmpty()) {
            findViewById(R.id.card_coming).setVisibility(View.VISIBLE);
            for (Plan.Day n : next) {
                TextView l = line(label(LocalDate.parse(n.date)), false);
                l.setTextAppearance(R.style.DayLabel);
                l.setPadding(0, dp(10), 0, 0);
                coming.addView(l);
                addDay(coming, n, false);
            }
        }
    }

    private void addDay(LinearLayout box, Plan.Day d, boolean big) {
        if (d == null) { box.addView(line(getString(R.string.no_plan), false)); return; }
        if (d.rest) { box.addView(line(getString(R.string.rest_day), big)); return; }
        if (d.items.isEmpty()) { box.addView(line(getString(R.string.free_day), big)); return; }
        for (Plan.Item it : d.items) {
            box.addView(line(it.text, big));
            if (big && !it.why.isEmpty()) {
                TextView w = line(it.why, false);
                w.setTextAppearance(R.style.RowSummary);
                box.addView(w);
            }
        }
    }

    private TextView line(String text, boolean big) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextAppearance(big ? R.style.RowTitle : R.style.RowSummary);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 17 : 15);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private static String label(LocalDate d) {
        return d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.getDayOfMonth() + " "
                + d.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
