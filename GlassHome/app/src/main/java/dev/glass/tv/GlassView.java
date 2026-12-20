package dev.glass.tv;

import static dev.glass.tv.Library.*;

import android.graphics.*;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Coordinates are in a 1280 × 720 TV viewport, independently of the TV DPI. */
final class GlassView extends View {
  final MainActivity a;
  final Store s;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  final TextPaint type = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  final Typeface normal = Typeface.create("sans-serif", 0),
      medium = Typeface.create("sans-serif-medium", 0);
  final Typeface[] fonts = {
    Typeface.create("sans-serif-light", 0),
    normal,
    Typeface.DEFAULT_BOLD,
    Typeface.MONOSPACE,
    Typeface.SERIF
  };
  final int[] inks = {0xffffffff, 0xffbdffdb, 0xffdfd1ff, 0xffffdcad, 0xff25303e};
  final int[] tints = {0x6a172330, 0x755381bf, 0x75358577, 0x757567ac};
  final Bitmap[] icons = new Bitmap[26];
  final ArrayList<Hit> hits = new ArrayList<>();
  static final int LIGHT = 0xffffffff, SUB = 0xffd4dee8, DARK = 0xff142334, MUTED = 0xff476073;
  float scale = 1, ox, oy, startX, startY;
  int dockCols = 9, dockStart;
  boolean held, pressed, dragging;
  long opened;
  Panel.Item pending;
  Canvas c;

  static final class Hit {
    RectF r;
    int row, n;
    Panel.Item item;

    Hit(RectF r, int row, int n, Panel.Item item) {
      this.r = r;
      this.row = row;
      this.n = n;
      this.item = item;
    }
  }

  GlassView(MainActivity host) {
    super(host);
    a = host;
    s = a.store;
    setFocusable(true);
    setFocusableInTouchMode(true);
    setClickable(true);
    for (int i = 0; i < icons.length; i++)
      icons[i] = Scene.read(host, "icons/phosphor/" + i + ".png", 192);
  }

  void enter() {
    opened = SystemClock.uptimeMillis();
    invalidate();
  }

  RectF rect(float x, float y, float w, float h) {
    return new RectF(x, y, x + w, y + h);
  }

  void fill(RectF r, float radius, int color) {
    paint.setColor(color);
    c.drawRoundRect(r, radius, radius, paint);
  }

  void border(RectF r, float radius, float width, int color) {
    paint.setColor(color);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(width);
    c.drawRoundRect(r, radius, radius, paint);
    paint.setStyle(Paint.Style.FILL);
  }

  void glass(RectF r, float radius, int tint, int opacity) {
    if (opacity == 0) return;
    if (a.scene.frost != null && !movie(a.wall)) {
      c.save();
      Path p = new Path();
      p.addRoundRect(r, radius, radius, Path.Direction.CW);
      c.clipPath(p);
      paint.setAlpha(Math.min(245, opacity * 2));
      c.drawBitmap(
          a.scene.frost, null, rect(-ox, -oy, getWidth() / scale, getHeight() / scale), paint);
      paint.setAlpha(255);
      c.restore();
    }
    fill(
        r,
        radius,
        Color.argb(Math.min(218, opacity), Color.red(tint), Color.green(tint), Color.blue(tint)));
    paint.setShader(
        new LinearGradient(
            r.left, r.top, r.right, r.bottom, 0x36ffffff, 0x09ffffff, Shader.TileMode.CLAMP));
    paint.setAlpha(Math.min(255, opacity * 2));
    c.drawRoundRect(r, radius, radius, paint);
    paint.setShader(null);
    paint.setAlpha(255);
    border(r, radius, 1.25f, 0x56ffffff);
  }

  void text(
      String label,
      float x,
      float y,
      float size,
      float max,
      int color,
      boolean center,
      Typeface font) {
    if (label == null || label.isEmpty() || max <= 1) return;
    type.setTextSize(size);
    type.setTypeface(font);
    type.setTextAlign(center ? Paint.Align.CENTER : Paint.Align.LEFT);
    type.setColor(color);
    String t = TextUtils.ellipsize(label, type, max, TextUtils.TruncateAt.END).toString();
    c.drawText(t, x, y - (type.ascent() + type.descent()) * .5f, type);
  }

  void label(String t, float x, float y, float z, float max, int color) {
    text(t, x, y, z, max, color, false, normal);
  }

  void center(String t, float x, float y, float z, float max, int color) {
    text(t, x, y, z, max, color, true, medium);
  }

  void icon(int n, float x, float y, float side, int color) {
    if (n == 30) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.7f);
      paint.setColor(color);
      Path sound = new Path();
      sound.moveTo(x - 9, y - 3);
      sound.lineTo(x - 5, y - 3);
      sound.lineTo(x, y - 8);
      sound.lineTo(x, y + 8);
      sound.lineTo(x - 5, y + 3);
      sound.lineTo(x - 9, y + 3);
      sound.close();
      c.drawPath(sound, paint);
      for (int r : new int[] {5, 9})
        c.drawArc(rect(x - r, y - r, 2 * r, 2 * r), -42, 84, false, paint);
      paint.setStyle(Paint.Style.FILL);
      return;
    }
    if (n == 29) {
      paint.setColor(color);
      for (int i = -1; i <= 1; i++) c.drawCircle(x + side * i * .39f, y, side * .074f, paint);
      return;
    }
    if (n == 26 || n == 27 || n == 28) {
      c.save();
      c.translate(x - side / 2, y - side / 2);
      c.scale(side / 24, side / 24);
      paint.setColor(color);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.7f);
      paint.setStrokeCap(Paint.Cap.ROUND);
      if (n == 27) {
        for (int k = 0; k < 4; k++)
          c.drawRoundRect(rect(3 + 11 * (k % 2), 3 + 11 * (k / 2), 7, 7), 1, 1, paint);
      } else if (n == 28) {
        for (int k = 0; k < 3; k++) {
          int px = k == 1 ? 9 : 15, py = 5 + 7 * k;
          c.drawLine(3, py, px - 3, py, paint);
          c.drawLine(px + 3, py, 21, py, paint);
          c.drawLine(px, py - 2, px, py + 2, paint);
        }
      } else {
        c.drawLines(
            new float[] {
              5, 19, 20, 4, 10, 7, 5, 12, 5, 12, 7, 17, 10, 14, 15, 16, 15, 16, 19, 12, 17, 5, 21,
              3, 21, 3, 19, 7
            },
            paint);
        for (float[] pair : new float[][] {{4, 20}, {10, 7}, {19, 12}})
          c.drawCircle(pair[0], pair[1], 1.3f, paint);
      }
      paint.setStyle(Paint.Style.FILL);
      c.restore();
      return;
    }
    if (n < 0 || n >= icons.length || icons[n] == null) return;
    paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
    paint.setAlpha(255);
    c.drawBitmap(icons[n], null, rect(x - side / 2, y - side / 2, side, side), paint);
    paint.setColorFilter(null);
  }

  void image(Panel.Item i, float x, float y, float side, int fg) {
    if (i.app != null && i.app.image != null) {
      paint.setAlpha(255);
      c.drawBitmap(i.app.image, null, rect(x - side / 2, y - side / 2, side, side), paint);
    } else icon(i.icon, x, y, side * .73f, fg);
  }

  void homeBackground() {
    int strength = s.num("dim", 0);
    if (strength > 0) {
      paint.setShader(
          new LinearGradient(
              0,
              0,
              0,
              720,
              new int[] {0xa5101c2d, 0x00122233, 0x00122233, 0xb907111c},
              new float[] {0f, .37f, .55f, 1f},
              Shader.TileMode.CLAMP));
      paint.setAlpha(220);
      c.drawPaint(paint);
      paint.setShader(null);
      paint.setAlpha(255);
      if (strength > 1) c.drawColor(strength == 2 ? 0x38000c19 : 0x77000c19);
    }
    if (s.yes("snow", false)) {
      float t = (SystemClock.uptimeMillis() % 240000) / 1000f;
      for (int i = 0; i < 99; i++) {
        float r = .8f + (i % 5) * .49f;
        paint.setColor(i % 3 == 0 ? 0xc0ffffff : 0x84ffffff);
        float y = (i * 173 + t * (13 + i % 15)) % 760 - 20;
        float x = (i * 227) % 1300 + 18 * (float) Math.sin(t * .6 + i);
        c.drawCircle(x, y, r, paint);
      }
      if (a.active && a.menus.isEmpty()) postInvalidateDelayed(40);
    }
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    c = canvas;
    hits.clear();
    if (a.dark) {
      canvas.drawColor(Color.BLACK);
      return;
    }
    scale = Math.min(getWidth() / 1280f, getHeight() / 720f);
    if (scale <= 0) return;
    ox = (getWidth() / scale - 1280) / 2;
    oy = (getHeight() / scale - 720) / 2;
    c.save();
    c.scale(scale, scale);
    c.translate(ox, oy);
    homeBackground();
    if (a.ambient) {
      if (s.yes("dreamClock", true)) clock(true);
      c.restore();
      return;
    }
    if (a.menus.isEmpty() || a.menus.peek().tab < 0) {
      clock(false);
      controls();
      widgets();
      dock();
    }
    if (a.starting != null) {
      fill(rect(345, 342, 590, 86), 25, 0xed192a3e);
      long sec = Math.max(1, (a.launchAt - SystemClock.elapsedRealtime() + 999) / 1000);
      center(a.starting.label + "   ·   " + sec + " с", 640, 368, 22, 540, LIGHT);
      center("Нажмите любую кнопку для отмены", 640, 401, 17, 540, SUB);
    }
    if (!a.moving.isEmpty()) {
      RectF r = rect(305, 326, 670, 58);
      fill(r, 29, 0xe7192a3e);
      border(r, 29, 1, 0x60ffffff);
      center(
          "Стрелки — переместить     OK — сохранить     Назад — отменить",
          640,
          355,
          19,
          635,
          LIGHT);
    }
    if (!a.menus.isEmpty()) {
      hits.clear();
      menu(a.menus.peek());
    }
    c.restore();
  }

  void clock(boolean ambient) {
    if (!ambient && !s.yes("clockShow", true)) return;
    boolean moving = a.moving.equals("clock");
    float x = 640 + (moving ? a.shiftX : s.num("clockX", 0)),
        y = 196 + (moving ? a.shiftY : s.num("clockY", 0));
    if (ambient) {
      x = 320 + (int) (SystemClock.elapsedRealtime() / 60000 % 4) * 202;
      y = 150 + (int) (SystemClock.elapsedRealtime() / 60000 % 3) * 129;
    }
    float size = new int[] {88, 132, 158, 181}[s.num("clockSize", 1)];
    int ink = inks[s.num("ink", 0)];
    Typeface font = fonts[s.num("font", 0)];
    LocalDateTime date = LocalDateTime.now();
    String time =
        date.format(
            DateTimeFormatter.ofPattern(
                (s.yes("h24", true) ? "HH:mm" : "h:mm")
                    + (s.yes("seconds", false) ? ":ss" : "")
                    + (s.yes("h24", true) ? "" : " a"),
                RU));
    type.setTypeface(font);
    type.setTextSize(size);
    float width = type.measureText(time);
    float baseSize = size;
    size = Math.min(size, 1060 * size / width);
    int hour = date.getHour();
    String hello =
        hour < 5 || hour >= 23
            ? "Доброй ночи"
            : hour < 12 ? "Доброе утро" : hour < 18 ? "Добрый день" : "Добрый вечер";
    String day = date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", RU));
    day = day.substring(0, 1).toUpperCase(RU) + day.substring(1);
    String line = s.yes("date", true) ? day : "";
    if (s.yes("weather", true)) {
      if (!line.isEmpty()) line += "  ·  ";
      line +=
          s.current.has("city")
              ? s.text("city", "") + "  " + s.text("forecast", "…")
              : "Погода · выберите город";
    }
    type.setTypeface(Typeface.DEFAULT_BOLD);
    type.setTextSize(24);
    float half =
        Math.min(
            562,
            Math.max(172, Math.max(type.measureText(line) / 2, width * size / (2 * baseSize))));
    x = Math.max(half + 32, Math.min(1248 - half, x));
    float shift = size * .49f + 10;
    if (s.yes("greet", true) && x + 120 > 780) y = Math.max(y, shift + 115);
    type.setShadowLayer(4, 0, 1, 0x16000000);
    if (s.yes("greet", true))
      text(hello, x, y - shift - 1, 25.5f, 440, ink, true, Typeface.DEFAULT_BOLD);
    text(time, x, y + 2, size, 1150, ink, true, font);
    text(
        line,
        x,
        y + shift - 1,
        23.7f,
        Math.min(1140, 2 * Math.min(x, 1280 - x) - 32),
        ink,
        true,
        Typeface.DEFAULT_BOLD);
    type.clearShadowLayer();
    RectF hit = rect(x - half - 12, y - shift - 24, half * 2 + 24, shift * 2 + 48);
    if (moving) border(hit, 20, 2, LIGHT);
    hits.add(
        new Hit(
            hit,
            -1,
            0,
            new Panel.Item("Часы", "", 5, a::clockSettings).hold(() -> a.beginMove("clock", 0))));
    if (s.yes("weather", true))
      hits.add(
          new Hit(
              rect(x - 60, y + shift - 18, half + 70, 38),
              -1,
              0,
              new Panel.Item("Погода", "", 24, a::weatherMenu)));
  }

  void controls() {
    int n = a.top.size();
    boolean hasRam = n > 0 && "Очистить ОЗУ".equals(a.top.get(0).label);
    int rightCount = hasRam ? n - 1 : n;
    float x0 = 1228 - rightCount * 63;
    for (int i = 0; i < n; i++) {
      Panel.Item t = a.top.get(i);
      boolean sel = a.currentRow == 0 && a.focus == i && a.menus.isEmpty();
      if (hasRam && i == 0) {
        RectF chip = rect(54, 50.5f, 250, 51);
        fill(chip, 26, sel ? LIGHT : 0x28a1b7cf);
        border(chip, 26, 1, 0x44ffffff);
        int fg = sel ? DARK : LIGHT;
        icon(t.icon, 80, 76, 20, fg);
        text(a.ramLabel(), 100, 76, 16, 190, fg, false, medium);
        hits.add(new Hit(chip, 0, i, t));
        continue;
      }
      int ri = hasRam ? i - 1 : i;
      boolean compact = !s.yes("expanded", false);
      float x = compact ? 1098.5f + (ri - 2) * 66.5f : x0 + ri * 63 + 32,
          y = 76,
          r = sel ? 28 : 25.5f;
      if (compact) {
        float cursor = 786;
        for (int j = hasRam ? 1 : 0; j < i; j++) cursor += a.top.get(j).icon == 14 ? 220 : 67;
        x = cursor + (t.icon == 14 ? 92 : 25.5f);
      }
      if (compact && t.icon == 14) {
        RectF chip = rect(x - 92, y - 25.5f, 184, 51);
        fill(chip, 26, sel ? LIGHT : 0x28a1b7cf);
        border(chip, 26, 1, 0x44ffffff);
        text("КИНО НА ВЕЧЕР", x, y, 17, 165, sel ? DARK : LIGHT, true, Typeface.DEFAULT_BOLD);
        hits.add(new Hit(chip, 0, i, t));
        continue;
      }
      RectF box = rect(x - r, y - r, 2 * r, 2 * r);
      if (sel) fill(box, r, LIGHT);
      else {
        fill(box, r, 0x28a1b7cf);
        border(box, r, 1, 0x44ffffff);
      }
      icon(t.icon, x, y, sel ? 25 : 21, sel ? DARK : LIGHT);
      if ((t.icon == 0 && a.net.equals("Нет сети")) || (t.icon == 5 && a.sleepAt > 0)) {
        paint.setColor(t.icon == 0 ? 0xffffa583 : 0xff85efbf);
        c.drawCircle(x + 13, y + 11, 4, paint);
      }
      if (sel) {
        String v = t.label + (t.detail.isEmpty() ? "" : " · " + t.detail);
        type.setTextSize(17);
        type.setTypeface(medium);
        float w = Math.min(315, type.measureText(v) + 32), cx = Math.min(1230 - w / 2, x);
        fill(rect(cx - w / 2, 112, w, 37), 18.5f, 0xb5122030);
        center(v, cx, 130, 17, w - 16, LIGHT);
      }
      hits.add(new Hit(box, 0, i, t));
    }
  }

  void widgets() {
    if (a.widgets.isEmpty()) {
      if (!a.showHint()) return;
      boolean sel = a.currentRow == 1 && a.menus.isEmpty();
      RectF box = rect(920, 325, 287, 89);
      glass(box, 24, 0x00896244, 103);
      if (sel) border(box, 24, 3, LIGHT);
      text("Настройка кнопки Home", 1063, 343, 15, 275, LIGHT, true, normal);
      text("и главного экрана", 1063, 364, 15, 275, LIGHT, true, normal);
      text("Настроить Glass Home", 1063, 391, 15, 275, 0xeaffffff, true, normal);
      hits.add(new Hit(box, 1, 0, a.hint));
      return;
    }
    int n = a.widgets.size();
    float w = 270, gap = 15, y = s.num("rows", 0) == 1 && a.dock.size() > 7 ? 316 : 393;
    for (int i = 0; i < n; i++) {
      float x = 54 + i * (w + gap);
      boolean sel = a.currentRow == 1 && a.focus == i && a.menus.isEmpty();
      Panel.Item t = a.widgets.get(i);
      int k = Arrays.asList(MainActivity.WIDGETS).indexOf(t.label);
      RectF box = rect(x, y, w, 97);
      if (sel) fill(box, 23, 0xfaffffff);
      else if (s.yes("glass", true)) glass(box, 23, tints[s.num("widgetTint", 0)], 155);
      int fg = sel ? DARK : LIGHT;
      icon(t.icon, x + 30, y + 29, 22, fg);
      text(
          k == 3 ? s.text("event", "Новый год") : k == 2 ? s.text("city", "Погода") : t.label,
          x + 52,
          y + 29,
          17,
          w - 65,
          fg,
          false,
          medium);
      label(a.widgetLabel(k), x + 21, y + 65, 20, w - 37, fg);
      hits.add(new Hit(box, 1, i, t));
    }
  }

  void gear(float x, float y, float side, int fg) {
    c.save();
    c.translate(x, y);
    c.scale(side / 32, side / 32);
    paint.setColor(fg);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(2.4f);
    c.drawCircle(0, 0, 9.5f, paint);
    c.drawCircle(0, 0, 3.8f, paint);
    for (int i = 0; i < 8; i++) {
      c.drawLine(0, 10, 0, 14.3f, paint);
      c.rotate(45);
    }
    paint.setStyle(Paint.Style.FILL);
    c.restore();
  }

  void dock() {
    int count = a.dock.size();
    if (count == 0) return;
    boolean move = a.moving.equals("dock");
    float offset = move ? a.shiftX : s.num("dockX", 0), dy = move ? a.shiftY : s.num("dockY", 0);
    float w = new int[] {700, 854, 1120}[s.num("width", 1)],
        side = new int[] {57, 72, 88}[s.num("size", 1)];
    int capacity = (int) ((w - 48) / (side + 25));
    int rows = count > capacity && s.num("rows", 0) == 1 ? 2 : 1;
    dockCols = Math.min(capacity, (int) Math.ceil(count / (double) rows));
    int perPage = dockCols * rows;
    if (a.currentRow == 2) dockStart = (a.focus / perPage) * perPage;
    if (dockStart >= count) dockStart = 0;
    boolean labels = s.yes("labels", false);
    float rh = side + (labels ? 51 : 30), h = rh * rows + 10, step = (w - 48) / dockCols;
    float x0 = Math.min(1254 - w, Math.max(26, (1280 - w) / 2 + offset)), y0 = 664 - h + dy;
    RectF bg = rect(x0, y0, w, h);
    glass(bg, 29, 0x00283130, s.num("opacity", 2) * 75);
    if (move) border(bg, 29, 3, LIGHT);
    for (int j = 0; j < perPage && j + dockStart < count; j++) {
      int i = j + dockStart;
      Panel.Item t = a.dock.get(i);
      float x = x0 + 24 + step * (.5f + j % dockCols), y = y0 + 5 + (j / dockCols) * rh;
      boolean sel = a.currentRow == 2 && a.focus == i && a.menus.isEmpty();
      float cy = y + (labels ? (rh - 24) / 2 : rh / 2);
      if (sel) {
        float extent = side + 18;
        RectF outline = rect(x - extent / 2, cy - extent / 2, extent, extent);
        fill(outline, 22, 0x19ffffff);
        border(outline, 22, 3, LIGHT);
      }
      if (!labels && sel) {
        type.setTypeface(normal);
        type.setTextSize(17);
        float tw = Math.min(320, type.measureText(t.label) + 23),
            mid = Math.max(tw / 2 + 20, Math.min(1260 - tw / 2, x));
        RectF caption = rect(mid - tw / 2, y0 - 39, tw, 30);
        glass(caption, 10, 0x00263033, 162);
        text(t.label, mid, y0 - 24, 17, tw - 12, LIGHT, true, normal);
      }
      float size = side + (sel && t.app != null ? 4 : 0);
      RectF tile = rect(x - size / 2, cy - size / 2, size, size);
      if (t.app == null) {
        fill(tile, 18, sel ? 0x55ffffff : 0x2dffffff);
        border(tile, 18, 1, 0x36ffffff);
        if (t.icon == 11) gear(x, cy, side * .44f, LIGHT);
        else icon(t.icon, x, cy, side * .52f, LIGHT);
      } else {
        Path p = new Path();
        p.addRoundRect(tile, side * .24f, side * .24f, Path.Direction.CW);
        c.save();
        c.clipPath(p);
        image(t, x, cy, size, LIGHT);
        c.restore();
      }
      if (labels) {
        type.setTextSize(16);
        type.setTypeface(medium);
        float ts = Math.max(12, Math.min(16, (step - 6) * 16 / type.measureText(t.label)));
        center(t.label, x, y + rh - 11, ts, step - 1, LIGHT);
      }
      hits.add(new Hit(rect(x - step / 2, y, step, rh), 2, i, t));
    }
    if (count > perPage) {
      int pages = (count + perPage - 1) / perPage;
      for (int i = 0; i < pages; i++) {
        paint.setColor(i == dockStart / perPage ? LIGHT : 0x75ffffff);
        c.drawCircle(x0 + w / 2 + (i - (pages - 1) * .5f) * 13, y0 + h + 14, 3.8f, paint);
      }
    }
  }

  int paragraph(String value, float x, float y, float width, int lines) {
    if (value.isEmpty()) return 0;
    type.setTextSize(18);
    type.setTypeface(normal);
    int row = 0;
    for (String part : value.split("\n")) {
      while (!part.isEmpty() && row < lines) {
        int end = type.breakText(part, true, width, null);
        if (end < part.length()) {
          int gap = part.lastIndexOf(' ', end);
          if (gap > 0) end = gap;
        }
        if (end == 0) break;
        label(row == lines - 1 ? part : part.substring(0, end), x, y + row * 24, 18, width, SUB);
        part = part.substring(end).trim();
        row++;
      }
    }
    return row * 24;
  }

  void rowButton(RectF box, boolean selected) {
    if (selected) {
      paint.setShader(
          new LinearGradient(
              box.left,
              box.top,
              box.right,
              box.bottom,
              0xfff8fbff,
              0xffe6eef5,
              Shader.TileMode.CLAMP));
    } else
      paint.setShader(
          new LinearGradient(
              box.left,
              box.top,
              box.right,
              box.bottom,
              0x405e7188,
              0x1b96abbd,
              Shader.TileMode.CLAMP));
    paint.setAlpha(255);
    c.drawRoundRect(box, 13, 13, paint);
    paint.setShader(null);
    border(box, 13, 1, selected ? 0xffffffff : 0x50c4d6eb);
  }

  void chooser(Panel p) {
    c.drawColor(0x5807101b);
    float x = 838, y = 74, w = 372;
    RectF frame = rect(x, y, w, 405);
    fill(frame, 21, 0xf323303f);
    border(frame, 21, 1, 0x98d6e5f4);
    text(p.title, 855, 103, 20, 344, LIGHT, false, Typeface.DEFAULT_BOLD);
    label("Выберите до 32 приложений. Установленные", 855, 129, 15, 344, SUB);
    label("приложения остаются на устройстве.", 855, 147, 15, 344, SUB);
    int n = p.items.size() - 2;
    if (p.pos < n) {
      if (p.pos < p.offset) p.offset = p.pos;
      if (p.pos >= p.offset + 5) p.offset = p.pos - 4;
    }
    p.offset = Math.max(0, Math.min(p.offset, n - 5));
    c.save();
    c.clipRect(848, 164, 1199, 408);
    for (int i = p.offset; i < Math.min(n, p.offset + 6); i++) {
      int top = 168 + (i - p.offset) * 45;
      Panel.Item item = p.items.get(i);
      boolean sel = p.pos == i;
      RectF box = rect(855, top, 339, 41);
      rowButton(box, sel);
      label(item.label, 867, top + 20.5f, 17, 284, sel ? DARK : LIGHT);
      if (!item.detail.isEmpty()) icon(13, 1168, top + 20, 29, sel ? 0xff167960 : 0xff9fecd5);
      RectF hit = new RectF(box);
      hit.bottom = Math.min(408, box.bottom);
      hits.add(new Hit(hit, 3, i, item));
    }
    c.restore();
    for (int i = 0; i < 2; i++) {
      Panel.Item t = p.items.get(n + i);
      boolean sel = p.pos == n + i;
      RectF box = rect(855 + i * 173, 421, 166, 41);
      rowButton(box, sel);
      text(t.label, box.centerX(), box.centerY(), 17, 159, sel ? DARK : LIGHT, true, normal);
      hits.add(new Hit(box, 3, n + i, t));
    }
  }

  void quick(Panel p) {
    RectF frame = rect(820, 48, 397, 490);
    glass(frame, 23, 0x00232d40, 151);
    label(p.title, 840, 76, 18, 350, LIGHT);
    for (int i = 0; i < 10; i++) {
      Panel.Item t = p.items.get(i);
      boolean sel = p.pos == i;
      RectF box = rect(834 + (i % 2) * 190, 101 + (i / 2) * 92, 180, i < 8 ? 83 : 54);
      float x = box.centerX(), y = box.top;
      int color = sel ? DARK : LIGHT;
      fill(box, 17, sel ? 0xf8f2f6fa : 0x26ffffff);
      border(box, 17, 1, sel ? 0xffffffff : 0x38ffffff);
      if (i < 8) {
        if (i == 0 || i == 1 || i == 3) {
          paint.setColor(i == 0 ? 0xff677c90 : i == 1 ? 0xff3386ed : 0xffa28aef);
          c.drawCircle(x, y + 25.5f, 16, paint);
        }
        if (i == 7) gear(x, y + 25, 20, color);
        else icon(t.icon, x, y + 25, 20, i == 0 || i == 1 || i == 3 ? LIGHT : color);
        text(t.label, x, y + 52, 15, 168, color, true, normal);
        text(t.detail, x, y + 69, 13.2f, 167, sel ? MUTED : SUB, true, normal);
      } else {
        icon(t.icon, x - 45, y + 27, 21, color);
        label(t.label, x - 32, y + 27, 15, 102, color);
      }
      hits.add(new Hit(box, 3, i, t));
    }
    label("OK — открыть   ·   Назад — закрыть", 840, 531, 12, 365, SUB);
  }

  void tabs(Panel p) {
    c.drawColor(0x53091320);
    RectF frame = rect(66, 46, 1132, 620);
    glass(frame, 20, 0x001d222c, 177);
    fill(rect(333, 58, 851, 594), 13, 0x18ffffff);
    label("Glass Home Local", 92, 82, 20, 215, LIGHT);
    label("Настройки", 92, 109, 15, 202, SUB);
    paint.setColor(0x33ffffff);
    paint.setStrokeWidth(1);
    c.drawLine(320, 64, 320, 650, paint);
    int[] symbols = {10, 5, 6, 28, 27, 24, 14, 15, 23, 11, 17, 3};
    int[] colors = {
      0xff965be3,
      0xff535668,
      0xff479ee8,
      0xff428ddb,
      0xff3d888f,
      0xff488fbb,
      0xffc28a22,
      0xff508f78,
      0xff9274cd,
      0xff576e8f,
      0xff4c9198,
      0xffb67852
    };
    int start = Math.max(0, Math.min(p.tab - 7, MainActivity.TABS.length - 9));
    for (int i = start; i < Math.min(start + 9, MainActivity.TABS.length); i++) {
      int y = 146 + (i - start) * 50;
      RectF box = rect(80, y, 227, 41);
      if (p.tab == i) fill(box, 9, p.side ? 0xff287adb : 0x665b97c7);
      fill(rect(89, y + 8.5f, 24, 24), 5.4f, colors[i]);
      icon(symbols[i], 101, y + 20.5f, 16, LIGHT);
      label(MainActivity.TABS[i], 121, y + 20.5f, 17, 182, LIGHT);
      int n = i;
      hits.add(new Hit(box, -1, 0, new Panel.Item("", "", 0, () -> a.switchTab(n, false))));
    }
    label("←  Назад", 93, 627, 15, 200, SUB);
    hits.add(
        new Hit(
            rect(73, 604, 230, 46),
            -1,
            0,
            new Panel.Item(
                "",
                "",
                0,
                () -> {
                  p.side = true;
                  a.back();
                })));
    label(MainActivity.TABS[p.tab], 365, 91, 23, 770, LIGHT);
    label(p.subtitle.isEmpty() ? MainActivity.HELP[p.tab] : p.subtitle, 365, 123, 15, 782, SUB);
    int count = p.items.size(), visible = 8;
    if (p.pos >= p.offset + visible) p.offset = p.pos - visible + 1;
    if (p.pos < p.offset) p.offset = p.pos;
    p.offset = Math.max(0, Math.min(p.offset, count - visible));
    RectF sheet = rect(356, 150, 807, 57.5f * Math.min(count, visible));
    fill(sheet, 12, 0x331d222c);
    border(sheet, 12, 1, 0x1dffffff);
    for (int i = p.offset; i < Math.min(count, p.offset + visible); i++) {
      Panel.Item t = p.items.get(i);
      boolean sel = !p.side && p.pos == i;
      float y = 150 + (i - p.offset) * 57.5f;
      RectF box = rect(356, y, 807, 57.5f);
      if (i != p.offset) {
        paint.setColor(0x17ffffff);
        paint.setStrokeWidth(1);
        c.drawLine(370, y, 1148, y, paint);
      }
      if (sel) fill(box, 12, 0xfff2f7fc);
      float tw = t.detail.isEmpty() ? 0 : Math.min(343, measure(t.detail, 17) + 2);
      label(t.label, 373, y + 28, 18, 737 - tw, sel ? DARK : LIGHT);
      if (tw > 0) label(t.detail, 1113 - tw, y + 28, 17, tw, sel ? MUTED : SUB);
      label("›", 1131, y + 28, 21, 24, sel ? DARK : SUB);
      hits.add(new Hit(box, 3, i, t));
    }
    if (count > visible) {
      fill(rect(1170, 150, 3, 460), 1.5f, 0x22ffffff);
      fill(rect(1170, 150 + 460f * p.offset / count, 3, 460f * visible / count), 1.5f, 0x98ffffff);
    }
    label("← разделы    → параметры    OK выбрать", 365, 626, 15, 675, SUB);
  }

  float measure(String str, float size) {
    type.setTypeface(normal);
    type.setTextSize(size);
    return type.measureText(str);
  }

  void applications(Panel p) {
    c.drawColor(0x78060b12);
    RectF frame = rect(213, 117, 854, 513);
    fill(frame, 24, 0xcc141a24);
    border(frame, 24, 1.5f, 0x38ffffff);
    label(p.title, 247, 146, 21, 597, LIGHT);
    int count = p.items.size(), rows = (count + 5) / 6, selected = p.pos / 6;
    text(
        (p.items.get(0).app == null ? 0 : count) + " прилож.",
        994,
        147,
        15,
        118,
        SUB,
        true,
        normal);
    p.offset = Math.max(0, Math.min(p.offset, rows - 3));
    if (selected < p.offset) p.offset = selected;
    if (selected >= p.offset + 3) p.offset = selected - 2;
    for (int i = p.offset * 6; i < Math.min(count, (p.offset + 3) * 6); i++) {
      int row = i / 6 - p.offset;
      float x = 247.5f + (i % 6) * 133.3f, y = 186.5f + row * 133.3f;
      Panel.Item t = p.items.get(i);
      boolean sel = p.pos == i;
      RectF box = rect(x, y, 118, 125.5f);
      fill(box, 17, sel ? 0x42ffffff : 0x1effffff);
      border(box, 17, sel ? 2 : 1, sel ? LIGHT : 0x24ffffff);
      c.save();
      Path mask = new Path();
      mask.addRoundRect(rect(x + 27, y + 13, 64, 64), 15, 15, Path.Direction.CW);
      c.clipPath(mask);
      image(t, x + 59, y + 45, 64, LIGHT);
      c.restore();
      text(t.label, x + 59, y + 99, 16, 104, LIGHT, true, normal);
      hits.add(new Hit(box, 3, i, t));
    }
    label(p.items.get(p.pos).label, 247, 607, 15, 342, LIGHT);
    label("← ↑ ↓ → выбрать · OK открыть · Удержать OK — действия", 680, 607, 12, 370, SUB);
    if (rows > 3) fill(rect(1051, 187 + 392f * p.offset / rows, 3, 1176f / rows), 2, 0xa0ffffff);
  }

  void menu(Panel p) {
    if (p.columns == 6) {
      applications(p);
      return;
    }
    if (p.tab >= 0) {
      tabs(p);
      return;
    }
    if (p.quick) {
      quick(p);
      return;
    }
    if (p.chooser) {
      chooser(p);
      return;
    }
    boolean grid = p.columns > 1, pics = p.columns == 3;
    c.drawColor(grid ? 0x8d060d18 : 0x6106101d);
    float x = grid ? 65 : 578, y = 33, w = grid ? 1150 : 665, h = 654;
    long age = SystemClock.uptimeMillis() - opened;
    c.save();
    if (age < 150) {
      float t = 1 - age / 150f;
      c.translate(grid ? 0 : t * t * 42, grid ? t * t * 24 : 0);
      postInvalidateOnAnimation();
    }
    RectF frame = rect(x, y, w, h);
    fill(frame, 33, 0xef101e2d);
    paint.setShader(
        new LinearGradient(x, y, x + w, y + h, 0x443b566a, 0x190b1220, Shader.TileMode.CLAMP));
    c.drawRoundRect(frame, 33, 33, paint);
    paint.setShader(null);
    border(frame, 33, 1.3f, 0x59ffffff);
    RectF back = rect(x + 22, y + 21, 45, 45);
    fill(back, 23, 0x22ffffff);
    paint.setColor(LIGHT);
    paint.setStrokeWidth(2.5f);
    paint.setStrokeCap(Paint.Cap.ROUND);
    c.drawLine(x + 48, y + 35, x + 40, y + 43, paint);
    c.drawLine(x + 40, y + 43, x + 48, y + 51, paint);
    hits.add(new Hit(back, -1, 0, new Panel.Item("Назад", "", 8, a::back)));
    text(p.title, x + 83, y + 43, 30, w - 220, LIGHT, false, medium);
    center((p.pos + 1) + " / " + p.items.size(), x + w - 73, y + 44, 17, 118, SUB);
    float top = y + 84;
    if (!p.subtitle.isEmpty()) top += paragraph(p.subtitle, x + 36, top, w - 70, 4) + 10;
    float bottom = y + h - 65;
    int visible = grid ? (pics ? 2 : 3) : (int) ((bottom - top) / 58);
    int count = p.items.size(),
        col = p.columns,
        rows = (count + col - 1) / col,
        selectedRow = p.pos / col;
    p.offset = Math.max(0, Math.min(p.offset, rows - visible));
    if (selectedRow < p.offset) p.offset = selectedRow;
    if (selectedRow >= p.offset + visible) p.offset = selectedRow - visible + 1;
    float cellH =
        grid
            ? (bottom - top) / visible
            : Math.min(68, (bottom - top) / Math.max(1, Math.min(rows, visible)));
    float cellW = (w - 50) / col;
    for (int i = p.offset * col; i < Math.min(count, (p.offset + visible) * col); i++) {
      int row = i / col - p.offset;
      float left = x + 25 + i % col * cellW, up = top + cellH * row;
      Panel.Item t = p.items.get(i);
      boolean sel = p.pos == i;
      RectF box = rect(left + 4, up + 3, cellW - 8, cellH - 6);
      int fg = sel ? DARK : LIGHT;
      fill(box, 18, sel ? 0xfff7fbff : grid ? 0x15ffffff : 0x07ffffff);
      if (grid) {
        if (pics) {
          Bitmap b = a.scene.thumbnail(t.wall);
          RectF art = rect(box.left + 5, box.top + 5, box.width() - 10, box.height() - 52);
          if (b != null) {
            c.save();
            Path path = new Path();
            path.addRoundRect(art, 14, 14, Path.Direction.CW);
            c.clipPath(path);
            float k = Math.max(art.width() / b.getWidth(), art.height() / b.getHeight());
            float bw = b.getWidth() * k, bh = b.getHeight() * k;
            paint.setAlpha(255);
            c.drawBitmap(
                b, null, rect(art.centerX() - bw / 2, art.centerY() - bh / 2, bw, bh), paint);
            c.restore();
          }
          if (movie(t.wall)) {
            fill(rect(art.left + 10, art.top + 10, 38, 38), 19, 0xa9122437);
            icon(14, art.left + 29, art.top + 29, 23, LIGHT);
          }
          center(t.label, box.centerX(), box.bottom - 24, 18, box.width() - 32, fg);
        } else {
          image(t, box.centerX(), box.centerY() - 17, sel ? 96 : 86, fg);
          center(t.label, box.centerX(), box.bottom - 29, 17, box.width() - 12, fg);
        }
        if (!t.detail.isEmpty()) {
          float cx = box.right - 22, cy = box.top + 22;
          paint.setColor(0xff70d4bf);
          c.drawCircle(cx, cy, 12, paint);
          paint.setColor(DARK);
          paint.setStrokeWidth(2.5f);
          c.drawLine(cx - 5, cy, cx - 1, cy + 4, paint);
          c.drawLine(cx - 1, cy + 4, cx + 5, cy - 4, paint);
        }
      } else {
        float cy = box.centerY();
        icon(t.icon, box.left + 32, cy, 26, fg);
        type.setTextSize(17);
        type.setTypeface(normal);
        float tail = t.detail.isEmpty() ? 0 : Math.min(225, type.measureText(t.detail) + 2);
        text(
            t.label,
            box.left + 62,
            cy,
            20,
            box.width() - 96 - tail,
            fg,
            false,
            sel ? medium : normal);
        if (tail > 0) label(t.detail, box.right - 22 - tail, cy, 17, tail, sel ? MUTED : SUB);
      }
      hits.add(new Hit(box, 3, i, t));
    }
    if (rows > visible) {
      float len = bottom - top;
      fill(rect(x + w - 16, top, 3, len), 2, 0x20ffffff);
      fill(rect(x + w - 16, top + len * p.offset / rows, 3, len * visible / rows), 2, 0x98ffffff);
    }
    paint.setColor(0x24ffffff);
    paint.setStrokeWidth(1);
    c.drawLine(x + 34, bottom + 9, x + w - 34, bottom + 9, paint);
    label(p.hint, x + 36, y + h - 29, 16, w - 70, SUB);
    c.restore();
  }

  Panel.Item selected() {
    if (!a.menus.isEmpty()) {
      Panel p = a.menus.peek();
      return p.items.get(p.pos);
    }
    a.refreshFocus();
    return a.row(a.currentRow).get(a.focus);
  }

  void navigate(int dx, int dy) {
    if (!a.moving.isEmpty()) {
      a.move(dx, dy);
      return;
    }
    if (!a.menus.isEmpty()) {
      Panel p = a.menus.peek();
      if (p.tab >= 0) {
        if (p.side) {
          if (dy != 0)
            a.switchTab(Math.max(0, Math.min(MainActivity.TABS.length - 1, p.tab + dy)), true);
          else if (dx > 0) p.side = false;
          else a.back();
          invalidate();
          return;
        }
        if (dx < 0) {
          p.side = true;
          invalidate();
          return;
        }
      }
      if (p.chooser) {
        int n = p.items.size() - 2;
        if (p.pos < n) {
          if (dx > 0) {
            p.offset = Math.max(p.pos - 4, 0);
            p.pos = n + 1;
          } else if (dx < 0) p.pos = n;
          else if (dy > 0 && p.pos == n - 1) p.pos = n + 1;
          else p.pos = Math.max(0, p.pos + dy);
        } else if (dy < 0) p.pos = Math.max(0, Math.min(p.offset + 4, n - 1));
        else p.pos = Math.max(n, Math.min(n + 1, p.pos + dx));
        invalidate();
        return;
      }
      if (dx < 0 && p.columns == 1) {
        a.back();
        return;
      }
      if (dx > 0 && p.columns == 1) {
        activate(selected(), false);
        return;
      }
      int next = p.pos + dx + dy * p.columns;
      if (dy > 0 && next >= p.items.size() && p.pos / p.columns < (p.items.size() - 1) / p.columns)
        next = p.items.size() - 1;
      p.pos = Math.max(0, Math.min(p.items.size() - 1, next));
    } else {
      int r = a.currentRow, index = a.focus;
      if (dx != 0) {
        int n = a.row(r).size();
        a.focus = (index + dx + n) % n;
      } else {
        if (r == 2 && s.num("rows", 0) == 1 && a.dock.size() > dockCols) {
          if (dy < 0 && index - dockStart >= dockCols) {
            a.focus -= dockCols;
            invalidate();
            return;
          }
          if (dy > 0 && index + dockCols < a.dock.size()) {
            a.focus += dockCols;
            invalidate();
            return;
          }
        }
        int nr = r + dy;
        while (nr >= 0 && nr <= 2 && a.row(nr).isEmpty()) nr += dy;
        if (nr >= 0 && nr <= 2) {
          a.currentRow = nr;
          a.focus = Math.min(a.row(nr).size() - 1, index);
        }
      }
    }
    invalidate();
  }

  void activate(Panel.Item i, boolean longPress) {
    if (i == null) return;
    if (!a.menus.isEmpty() && a.menus.peek().side && a.menus.peek().items.contains(i)) {
      a.menus.peek().side = false;
      invalidate();
      return;
    }
    if (!a.moving.isEmpty()) {
      a.endMove(true);
      return;
    }
    Runnable task = longPress ? i.hold : i.action;
    if (task != null) task.run();
    else if (!longPress) a.back();
    invalidate();
  }

  final Runnable hold =
      () -> {
        if (pressed && pending != null && pending.hold != null) {
          held = true;
          performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
          activate(pending, true);
        }
      };

  void press(Panel.Item item) {
    cancelHold();
    pressed = true;
    pending = item;
    held = false;
    postDelayed(hold, 600);
  }

  void cancelHold() {
    removeCallbacks(hold);
    pressed = false;
    pending = null;
  }

  void lift() {
    Panel.Item item = pending;
    boolean click = pressed && !held;
    cancelHold();
    if (click) activate(item, false);
  }

  boolean remote(KeyEvent e) {
    if (a.starting != null) {
      a.cancelStartup();
      return true;
    }
    int key = e.getKeyCode();
    boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
    boolean ok = key == 23 || key == 66 || key == 160 || key == 62;
    boolean back = key == 4 || key == 111;
    boolean arrows = key >= 19 && key <= 22;
    if (!ok && !back && !arrows && key != 82 && key != 165 && key != 183 && key != 184 && key != 185
        && key != 186) return false;
    a.lastTouch = SystemClock.elapsedRealtime();
    if (a.ambient) {
      if (down) {
        cancelHold();
        a.wake();
      }
      return true;
    }
    if (!down) {
      if (ok) lift();
      return true;
    }
    if (!arrows && e.getRepeatCount() != 0) return true;
    if (back) {
      cancelHold();
      a.back();
      return true;
    }
    if (ok) {
      press(selected());
      return true;
    }
    cancelHold();
    if (arrows) navigate(key == 21 ? -1 : key == 22 ? 1 : 0, key == 19 ? -1 : key == 20 ? 1 : 0);
    else if (key == 183) a.allApps();
    else if (key == 184) a.cinema();
    else if (key == 185) a.wallpapers();
    else if (key == 186) a.profiles();
    else if (key == 165) a.inputs();
    else a.settings();
    return true;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    a.lastTouch = SystemClock.elapsedRealtime();
    float x = e.getX() / scale - ox, y = e.getY() / scale - oy;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        cancelHold();
        dragging = false;
        startX = x;
        startY = y;
        if (a.starting != null) {
          a.cancelStartup();
          return true;
        }
        if (a.ambient) {
          a.wake();
          return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
          Hit h = hits.get(i);
          if (!h.r.contains(x, y)) continue;
          if (h.row == 3 && !a.menus.isEmpty()) {
            a.menus.peek().pos = h.n;
            a.menus.peek().side = false;
          } else if (h.row >= 0 && h.row < 3) {
            a.currentRow = h.row;
            a.focus = h.n;
          }
          press(h.item);
          invalidate();
          return true;
        }
        if (!a.menus.isEmpty() && x < (a.menus.peek().columns > 1 ? 65 : 578)) a.back();
        break;
      case MotionEvent.ACTION_MOVE:
        if (held) break;
        if (Math.abs(x - startX) > 20 || Math.abs(y - startY) > 20) {
          cancelHold();
          dragging = true;
        }
        if (dragging && Math.abs(y - startY) > 48) {
          navigate(0, y < startY ? 1 : -1);
          startY = y;
        } else if (dragging && Math.abs(x - startX) > 70 && a.menus.isEmpty()) {
          navigate(x < startX ? 1 : -1, 0);
          startX = x;
        }
        break;
      case MotionEvent.ACTION_UP:
        lift();
        break;
      case MotionEvent.ACTION_CANCEL:
        cancelHold();
        break;
    }
    return true;
  }

  @Override
  public boolean onGenericMotionEvent(MotionEvent e) {
    if (e.getAction() == MotionEvent.ACTION_SCROLL) {
      navigate(0, e.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0 ? -1 : 1);
      return true;
    }
    return super.onGenericMotionEvent(e);
  }
}
