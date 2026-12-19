package dev.glass.tv;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

// The user explicitly selects a city. No location or device ID is read.
final class Weather {
  static JSONObject fetch(String url) throws Exception {
    HttpsURLConnection http = (HttpsURLConnection) new URL(url).openConnection();
    http.setConnectTimeout(6000);
    http.setReadTimeout(7000);
    http.setRequestProperty("Accept", "application/json");
    try (Reader in = new InputStreamReader(http.getInputStream(), StandardCharsets.UTF_8)) {
      StringBuilder buf = new StringBuilder();
      char[] block = new char[4096];
      int r;
      while ((r = in.read(block)) != -1) {
        buf.append(block, 0, r);
        if (buf.length() > 200000) throw new IOException();
      }
      return new JSONObject(buf.toString());
    } finally {
      http.disconnect();
    }
  }

  static List<JSONObject> search(String name) throws Exception {
    String encoded = URLEncoder.encode(name, "UTF-8");
    JSONArray a =
        fetch("https://geocoding-api.open-meteo.com/v1/search?count=9&language=ru&name=" + encoded)
            .optJSONArray("results");
    List<JSONObject> cities = new ArrayList<>();
    if (a != null) for (int i = 0; i < a.length(); i++) cities.add(a.getJSONObject(i));
    return cities;
  }

  static String current(double lat, double lon) throws Exception {
    JSONObject w =
        fetch(
                "https://api.open-meteo.com/v1/forecast?latitude="
                    + lat
                    + "&longitude="
                    + lon
                    + "&current=temperature_2m,weather_code&timezone=auto")
            .getJSONObject("current");
    int degree = (int) Math.round(w.getDouble("temperature_2m")), code = w.getInt("weather_code");
    String desc =
        code == 0
            ? "Ясно"
            : code <= 2
                ? "Облачно"
                : code == 3
                    ? "Пасмурно"
                    : code <= 48
                        ? "Туман"
                        : code <= 57
                            ? "Морось"
                            : code <= 67
                                ? "Дождь"
                                : code <= 77
                                    ? "Снег"
                                    : code <= 82 ? "Ливень" : code <= 86 ? "Снегопад" : "Гроза";
    return (degree > 0 ? "+" : "") + degree + "°  " + desc;
  }
}
