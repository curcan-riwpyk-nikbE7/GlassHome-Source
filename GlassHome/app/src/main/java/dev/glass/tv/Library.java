package dev.glass.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class Library {
  static final Locale RU = new Locale("ru", "RU");
  static final String[] WALLS = {
    "wallpaper.jpg",
    "abstract.jpg",
    "car.jpg",
    "aurora.jpg",
    "dunes.jpg",
    "coast.jpg",
    "moon.jpg",
    "winter-cabin.png",
    "premium-wallpapers/new-year-aurora-village.jpg",
    "premium-wallpapers/new-year-candle-table.jpg",
    "premium-wallpapers/new-year-cozy-living-room.jpg",
    "premium-wallpapers/new-year-frost-throne.jpg",
    "premium-wallpapers/new-year-ice-ball.jpg",
    "premium-wallpapers/new-year-nutcracker-waltz.jpg",
    "premium-wallpapers/new-year-snow-gazebo.jpg",
    "video-scenes/new-year-festive-interior.mp4",
    "video-scenes/new-year-frost-maiden.mp4",
    "video-scenes/new-year-nutcracker-dance.mp4"
  };
  static final String[] TITLES = {
    "Тропический рассвет",
    "Абстракция",
    "Автомобиль",
    "Северное сияние",
    "Дюны",
    "Золотой берег",
    "Лунное озеро",
    "Снег у тёплого дома",
    "Новогодний двор",
    "Праздничный стол",
    "Рождественская гостиная",
    "Зимняя сказка",
    "Ледяной дворец",
    "Вальс Щелкунчика",
    "Заснеженная беседка",
    "Тёплый камин",
    "Дед Мороз и Снегурочка",
    "Рождественский вальс"
  };
  static final int[] INTERVALS = {0, 15, 30, 60, 300, 3600};

  static String title(String path) {
    for (int i = 0; i < WALLS.length; i++) if (WALLS[i].equals(path)) return TITLES[i];
    return path.startsWith("video:") ? "Своё видео" : "Своё фото";
  }

  static boolean movie(String path) {
    return path.endsWith(".mp4") || path.startsWith("video:");
  }

  static String still(String path) {
    return path.endsWith(".mp4") ? path.replace(".mp4", ".jpg") : path;
  }

  static final class Film {
    String title, year, description, group, genres, id, link;

    Film(String[] record) {
      group = record[0].equals("Захватывающий триллер") ? "Триллер" : record[0];
      title = record[1];
      year = record[2];
      description = record[3];
      id = title + "\t" + year;
    }
  }

  static Map<String, String> index(AssetManager assets, String file) throws IOException {
    Map<String, String> result = new HashMap<>();
    try (BufferedReader r = reader(assets, file)) {
      String s;
      while ((s = r.readLine()) != null) {
        String[] x = s.split("\t");
        if (x.length >= 3) result.put(x[0] + "\t" + x[1], x[2]);
      }
    }
    return result;
  }

  static BufferedReader reader(AssetManager m, String file) throws IOException {
    return new BufferedReader(new InputStreamReader(m.open(file), StandardCharsets.UTF_8));
  }

  static List<Film> films(AssetManager assets) throws IOException {
    Map<String, String> genres = index(assets, "movie-genres.tsv"),
        links = index(assets, "film-links.tsv");
    List<Film> result = new ArrayList<>();
    try (BufferedReader r = reader(assets, "evening.tsv")) {
      String line;
      while ((line = r.readLine()) != null) {
        String[] fields = line.split("\t");
        if (fields.length < 4) continue;
        Film f = new Film(fields);
        f.genres = genres.getOrDefault(f.id, "").replace(",", ", ");
        f.link = links.getOrDefault(f.id, "");
        result.add(f);
      }
    }
    return result;
  }

  // One atomic preferences entry holds all profiles. Media is referenced by SAF URI.
  static final class Store {
    final SharedPreferences prefs;
    JSONArray profiles;
    JSONObject current;
    int idx;

    Store(Context c) {
      prefs = c.getSharedPreferences("glass", Context.MODE_PRIVATE);
      try {
        profiles = new JSONArray(prefs.getString("profiles", "[]"));
      } catch (Exception e) {
        profiles = new JSONArray();
      }
      if (profiles.length() == 0) profiles.put(new JSONObject());
      select(Math.min(profiles.length() - 1, prefs.getInt("active", 0)));
    }

    void select(int i) {
      idx = Math.max(0, i);
      current = profiles.optJSONObject(idx);
      save();
    }

    void save() {
      prefs.edit().putString("profiles", profiles.toString()).putInt("active", idx).apply();
    }

    void set(String key, Object value) {
      try {
        current.put(key, value);
        save();
      } catch (JSONException e) {
        throw new IllegalArgumentException(e);
      }
    }

    String text(String key, String def) {
      return current.optString(key, def);
    }

    int num(String key, int def) {
      return current.optInt(key, def);
    }

    boolean yes(String key, boolean def) {
      return current.optBoolean(key, def);
    }

    String name(int i) {
      return profiles.optJSONObject(i).optString("name", "Основной");
    }

    List<String> list(String key) {
      ArrayList<String> r = new ArrayList<>();
      JSONArray arr = current.optJSONArray(key);
      if (arr != null) for (int i = 0; i < arr.length(); i++) r.add(arr.optString(i));
      return r;
    }

    void setList(String key, Collection<String> items) {
      set(key, new JSONArray(items));
    }

    void remember(String key, String value, int limit) {
      List<String> items = list(key);
      items.remove(value);
      items.add(0, value);
      setList(key, items.subList(0, Math.min(items.size(), limit)));
    }

    void duplicate(String name) {
      try {
        JSONObject clone = new JSONObject(current.toString());
        clone.put("name", name);
        clone.remove("recent");
        clone.remove("schedule");
        for (Iterator<String> it = clone.keys(); it.hasNext(); )
          if (it.next().startsWith("rating.")) it.remove();
        profiles.put(clone);
        select(profiles.length() - 1);
      } catch (JSONException ignored) {
      }
    }

    void delete() {
      if (profiles.length() > 1) {
        profiles.remove(idx);
        select(0);
      }
    }

    boolean backup() {
      return prefs
          .edit()
          .putString("backup", profiles.toString())
          .putInt("backupActive", idx)
          .putLong("backupDate", System.currentTimeMillis())
          .commit();
    }

    boolean restore() {
      try {
        JSONArray a = new JSONArray(prefs.getString("backup", "[]"));
        if (a.length() < 1 || a.length() > 8) return false;
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) == null) return false;
        profiles = a;
        select(Math.min(a.length() - 1, prefs.getInt("backupActive", 0)));
        return true;
      } catch (Exception e) {
        return false;
      }
    }

    String background() {
      return text("wall", WALLS[0]);
    }
  }
}
