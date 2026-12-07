package local.health;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Opens the camera app, puts the photo in the queue and is gone: started by the launcher shortcut,
 * the Quick Settings tile and the app's own button. Works without a network; SyncJob sends it later.
 */
public class CaptureActivity extends Activity {
    static final int TAKE = 1;
    /** Tests swap this for a direct executor. */
    static Executor work = Executors.newSingleThreadExecutor();

    private String pending;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (new Prefs(this).pairing() == null) {
            Toast.makeText(this, R.string.pair_first, Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        if (saved != null) { // back from the camera after Android had closed this activity
            pending = saved.getString("pending");
            return;
        }
        pending = UUID.randomUUID().toString() + ".jpg";
        PhotoProvider.dir(this).mkdirs();
        Uri uri = PhotoProvider.uriFor(pending);
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", uri));
        try {
            startActivityForResult(i, TAKE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_camera, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pending", pending);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != TAKE || pending == null) {
            finish();
            return;
        }
        File raw = new File(PhotoProvider.dir(this), pending);
        if (result != RESULT_OK) {
            raw.delete();
            finish();
            return;
        }
        String takenAt = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
        android.content.Context app = getApplicationContext();
        work.execute(() -> {
            boolean ok = false;
            try {
                File small = new File(PhotoProvider.dir(app), "small-" + pending);
                if (Photos.shrink(raw, small)) {
                    new Store(app).enqueue(small, takenAt);
                    ok = true;
                }
            } catch (Exception e) {
                ok = false;
            } finally {
                raw.delete();
            }
            final boolean saved = ok;
            runOnUiThread(() -> {
                if (saved) {
                    SyncJob.schedule(app);
                    Toast.makeText(app, R.string.saved_photo_waiting, Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        });
    }
}
