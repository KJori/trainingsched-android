package local.health;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The plan as the server last sent it: 14 days, so the right day shows even after days offline. */
final class Plan {
    final String person;
    final String generatedAt;
    final boolean training;
    final List<Day> days;

    static final class Item {
        final String sport, type, text, why;
        final int min;

        Item(String sport, String type, int min, String text, String why) {
            this.sport = sport;
            this.type = type;
            this.min = min;
            this.text = text;
            this.why = why;
        }
    }

    static final class Day {
        final String date;
        final boolean rest;
        final List<Item> items;

        Day(String date, boolean rest, List<Item> items) {
            this.date = date;
            this.rest = rest;
            this.items = Collections.unmodifiableList(items);
        }
    }

    private Plan(String person, String generatedAt, boolean training, List<Day> days) {
        this.person = person;
        this.generatedAt = generatedAt;
        this.training = training;
        this.days = Collections.unmodifiableList(days);
    }

    static Plan parse(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        List<Day> days = new ArrayList<>();
        JSONArray a = o.optJSONArray("days");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject d = a.getJSONObject(i);
            List<Item> items = new ArrayList<>();
            JSONArray ia = d.optJSONArray("items");
            for (int j = 0; ia != null && j < ia.length(); j++) {
                JSONObject it = ia.getJSONObject(j);
                items.add(new Item(it.optString("sport"), it.optString("type"), it.optInt("min"), it.optString("text"), it.optString("why")));
            }
            days.add(new Day(d.getString("date"), d.optBoolean("rest"), items));
        }
        return new Plan(o.optString("person"), o.optString("generatedAt"), o.optBoolean("training", true), days);
    }

    /** The day with this date (YYYY-MM-DD), or null when the plan doesn't reach that far. */
    Day day(String date) {
        for (Day d : days) if (d.date.equals(date)) return d;
        return null;
    }

    /** Up to n days after the given date that the plan covers. */
    List<Day> after(String date, int n) {
        List<Day> out = new ArrayList<>();
        for (Day d : days) if (d.date.compareTo(date) > 0 && out.size() < n) out.add(d);
        return out;
    }
}
