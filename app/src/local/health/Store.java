package local.health;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Files in the app's private storage: photos waiting to be sent (queue/<id>.jpg with queue/<id>.json),
 * and the last plan the server sent (plan.json). Everything is written to a temporary file first and
 * then renamed, so a photo is either fully in the queue or not at all.
 */
final class Store {
    final File queueDir;
    final File planFile;

    Store(Context c) {
        File base = c.getApplicationContext().getFilesDir();
        queueDir = new File(base, "queue");
        planFile = new File(base, "plan.json");
    }

    /** A photo waiting to be sent. */
    static final class Waiting {
        final String id;
        final String takenAt;
        final File jpeg;

        Waiting(String id, String takenAt, File jpeg) {
            this.id = id;
            this.takenAt = takenAt;
            this.jpeg = jpeg;
        }
    }

    /** Moves a finished JPEG into the queue; returns its id (also the X-Photo-Id the server sees). */
    String enqueue(File jpeg, String takenAt) throws IOException {
        if (!queueDir.isDirectory() && !queueDir.mkdirs()) throw new IOException("Can't create " + queueDir);
        String id = UUID.randomUUID().toString();
        File meta = new File(queueDir, id + ".json");
        try {
            writeAtomically(meta, new JSONObject().put("takenAt", takenAt).toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        File target = new File(queueDir, id + ".jpg");
        if (!jpeg.renameTo(target)) {
            Files.copy(jpeg.toPath(), target.toPath());
            jpeg.delete();
        }
        return id;
    }

    /** Oldest first. A photo whose JPEG is missing (half-written before a crash) is cleaned up. */
    List<Waiting> waiting() {
        File[] metas = queueDir.listFiles((d, n) -> n.endsWith(".json"));
        List<Waiting> out = new ArrayList<>();
        if (metas == null) return out;
        Arrays.sort(metas, Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for (File m : metas) {
            String id = m.getName().substring(0, m.getName().length() - 5);
            File jpeg = new File(queueDir, id + ".jpg");
            if (!jpeg.isFile()) {
                m.delete();
                continue;
            }
            try {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(m.toPath()), StandardCharsets.UTF_8));
                out.add(new Waiting(id, o.getString("takenAt"), jpeg));
            } catch (IOException | JSONException e) {
                m.delete();
                jpeg.delete();
            }
        }
        return out;
    }

    int waitingCount() { return waiting().size(); }

    void remove(String id) {
        new File(queueDir, id + ".jpg").delete();
        new File(queueDir, id + ".json").delete();
    }

    Plan plan() {
        if (!planFile.isFile()) return null;
        try {
            return Plan.parse(new String(Files.readAllBytes(planFile.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    void savePlan(String json) throws IOException {
        writeAtomically(planFile, json.getBytes(StandardCharsets.UTF_8));
    }

    void forgetPlan() { planFile.delete(); }

    static void writeAtomically(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(data);
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("Can't write " + f);
    }
}
