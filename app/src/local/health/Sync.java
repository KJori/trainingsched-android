package local.health;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One round with the server: send the waiting photos (oldest first), then fetch the plan.
 * Each request tries the paired addresses, starting with the one that answered last time.
 * Nothing is lost when the server is out of reach: photos stay in the queue until the server has them.
 */
final class Sync {
    private Sync() {}

    static final class Result {
        int sent;
        int left;
        boolean planUpdated;
        /** No address answered: try again later. */
        boolean unreachable;
        /** The server no longer knows this phone: only pairing again helps. */
        boolean unauthorized;
        /** Something went wrong that a retry may fix (server error). */
        String error;

        /** Whether the job should be tried again later. */
        boolean retry() { return !unauthorized && left > 0; }
    }

    /** Thrown when none of the addresses answered. */
    static final class Unreachable extends IOException {
        Unreachable(String m) { super(m); }
    }

    static synchronized Result run(Context c) {
        Prefs prefs = new Prefs(c);
        Store store = new Store(c);
        Result r = new Result();
        Pairing p = prefs.pairing();
        if (p == null) {
            r.left = store.waitingCount();
            r.unauthorized = true;
            return r;
        }
        try {
            List<Store.Waiting> waiting = store.waiting();
            for (Store.Waiting w : waiting) {
                Map<String, String> h = new HashMap<>();
                h.put("Content-Type", "image/jpeg");
                h.put("X-Photo-Id", w.id);
                h.put("X-Taken-At", w.takenAt);
                Net.Response res = call(prefs, p, "POST", "/api/phone/v1/photos", h, Files.readAllBytes(w.jpeg.toPath()));
                if (res.code == 200 || res.code == 201) {
                    store.remove(w.id);
                    r.sent++;
                } else if (res.code == 400 || res.code == 413) {
                    // The server will never take this one (not a photo, too big): don't send it forever.
                    store.remove(w.id);
                    r.error = "A photo was refused: " + message(res);
                } else if (res.code == 401) {
                    r.unauthorized = true;
                    break;
                } else {
                    r.error = "The server answered " + res.code + ": " + message(res);
                    break;
                }
            }
            if (!r.unauthorized) {
                Net.Response res = call(prefs, p, "GET", "/api/phone/v1/plan", new HashMap<>(), null);
                if (res.code == 200) {
                    Plan.parse(res.body); // only keep it if it reads
                    store.savePlan(res.body);
                    r.planUpdated = true;
                } else if (res.code == 401) {
                    r.unauthorized = true;
                } else if (r.error == null) {
                    r.error = "The server answered " + res.code + " for the plan";
                }
            }
        } catch (Unreachable e) {
            r.unreachable = true;
            r.error = e.getMessage();
        } catch (IOException | JSONException e) {
            r.error = "Couldn't read what the server sent: " + e.getMessage();
        }
        r.left = store.waitingCount();
        if (r.unauthorized) prefs.contactFailed("This phone isn't paired with the server any more. Pair it again.", true);
        else if (r.unreachable) prefs.contactFailed(r.error, false);
        else {
            prefs.contactOk(System.currentTimeMillis());
            if (r.error != null) prefs.contactFailed(r.error, false);
        }
        return r;
    }

    /** One request, to the first address that answers (any HTTP answer counts). */
    static Net.Response call(Prefs prefs, Pairing p, String method, String path, Map<String, String> headers, byte[] body) throws IOException {
        headers.put("Authorization", "Bearer " + p.token);
        int n = p.urls.size(), first = Math.max(0, Math.min(prefs.preferred(), n - 1));
        StringBuilder tried = new StringBuilder();
        for (int k = 0; k < n; k++) {
            int i = (first + k) % n;
            String base = p.urls.get(i);
            try {
                Net.Response res = Net.http.request(method, base + path, headers, body);
                if (i != prefs.preferred()) prefs.setPreferred(i);
                return res;
            } catch (IOException e) {
                if (tried.length() > 0) tried.append(", ");
                tried.append(base);
            }
        }
        throw new Unreachable("The server isn't in reach (tried " + tried + ")");
    }

    private static String message(Net.Response res) {
        try {
            return new JSONObject(res.body).optString("message", "no reason given");
        } catch (JSONException e) {
            return "no reason given";
        }
    }
}
