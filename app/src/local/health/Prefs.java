package local.health;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** The pairing and the last sync's outcome. The plan and the waiting photos are files (Store). */
final class Prefs {
    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("health", Context.MODE_PRIVATE);
    }

    Pairing pairing() {
        String s = sp.getString("pairing", null);
        if (s == null) return null;
        try {
            return Pairing.fromJson(new JSONObject(s));
        } catch (JSONException | IllegalArgumentException e) {
            return null;
        }
    }

    void setPairing(Pairing p) {
        SharedPreferences.Editor e = sp.edit().remove("lastError").remove("unauthorized").putInt("preferred", 0);
        if (p == null) e.remove("pairing"); else e.putString("pairing", p.toJson().toString());
        e.apply();
    }

    /** Which of the addresses answered last time; tried first next time. */
    int preferred() { return sp.getInt("preferred", 0); }
    void setPreferred(int i) { sp.edit().putInt("preferred", i).apply(); }

    long lastContact() { return sp.getLong("lastContact", 0); }
    String lastError() { return sp.getString("lastError", null); }
    /** The server no longer knows this phone (unpaired there): pair again. */
    boolean unauthorized() { return sp.getBoolean("unauthorized", false); }

    void contactOk(long when) {
        sp.edit().putLong("lastContact", when).remove("lastError").remove("unauthorized").apply();
    }

    void contactFailed(String error, boolean unauthorized) {
        sp.edit().putString("lastError", error).putBoolean("unauthorized", unauthorized).apply();
    }
}
