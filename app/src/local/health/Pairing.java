package local.health;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Who this phone belongs to and how to reach the server, from the trainingsched://pair link
 * (docs/PHONE-API.md in KJori/trainingsched): {"v":1,"name":…,"urls":[…],"token":…} as base64url.
 */
final class Pairing {
    final String name;
    final List<String> urls;
    final String token;

    Pairing(String name, List<String> urls, String token) {
        this.name = name;
        this.urls = Collections.unmodifiableList(new ArrayList<>(urls));
        this.token = token;
    }

    /** Reads a pasted or scanned link; throws IllegalArgumentException with a message for the person. */
    static Pairing parse(String text) {
        String t = text == null ? "" : text.trim();
        int c = t.indexOf("c=");
        if (t.startsWith("trainingsched:") && c < 0) throw new IllegalArgumentException("That link has no pairing code in it");
        String code = c >= 0 ? t.substring(c + 2) : t;
        int amp = code.indexOf('&');
        if (amp >= 0) code = code.substring(0, amp);
        String json;
        try {
            json = new String(Base64.decode(code, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("That isn't a pairing link from the server");
        }
        try {
            return fromJson(new JSONObject(json));
        } catch (JSONException e) {
            throw new IllegalArgumentException("That isn't a pairing link from the server");
        }
    }

    static Pairing fromJson(JSONObject o) throws JSONException {
        if (o.optInt("v") != 1) throw new IllegalArgumentException("This pairing link is from a newer server: update the app");
        String token = o.optString("token", "");
        if (token.length() < 20) throw new IllegalArgumentException("The pairing link has no token");
        JSONArray a = o.optJSONArray("urls");
        List<String> urls = new ArrayList<>();
        String problem = null;
        for (int i = 0; a != null && i < a.length(); i++) {
            try {
                urls.add(Addr.check(a.getString(i)));
            } catch (IllegalArgumentException e) {
                problem = e.getMessage();
            }
        }
        if (urls.isEmpty()) throw new IllegalArgumentException(problem != null ? problem : "The pairing link has no server address");
        String name = o.optString("name", "").trim();
        return new Pairing(name.isEmpty() ? "you" : name, urls, token);
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("v", 1).put("name", name).put("urls", new JSONArray(urls)).put("token", token);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
