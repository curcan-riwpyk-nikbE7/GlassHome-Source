package dev.glass.tv;

import static dev.glass.tv.Library.*;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.tv.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;

public final class MainActivity extends Activity {
  final Handler handler = new Handler(Looper.getMainLooper());
  final ExecutorService worker = Executors.newFixedThreadPool(2);
  final Deque<Panel> menus = new ArrayDeque<>();
  final List<Panel.Item> top = new ArrayList<>(),
      dock = new ArrayList<>(),
      widgets = new ArrayList<>();
  List<Apps.App> apps = new ArrayList<>();
  List<Film> films = Collections.emptyList();
  Store store;
  FamilyLock family;
  boolean firstLaunch = true;
  Apps.App starting;
  long launchAt;

  void cancelStartup() {
    starting = null;
    view.invalidate();
  }

  void autostart() {
    push(
        "Автозапуск приложения",
        p -> {
          p.subtitle =
              "При первом открытии лаунчера в новом процессе. Любая кнопка в течение 5 секунд"
                  + " отменит запуск.";
          p.add(
              "Не включать автоматически",
              12,
              () -> {
                store.set("startup", null);
                back();
              });
          for (Apps.App item : apps)
            if (!store.list("hidden").contains(item.id)) {
              p.add(
                  item.label,
                  store.text("startup", "").equals(item.id) ? "Выбрано" : "",
                  14,
                  () -> {
                    store.set("startup", item.id);
                    back();
                  });
            }
        });
  }

  Scene scene;
  GlassView view;
  String net = "", space = "", wall = "", moving = "", orderKey = "";
  int currentRow = 2, focus = 0, from, to, shiftX, shiftY, ticks, weatherRequest, wallIndex;
  boolean active, ambient, dark, asking, waiting, playing;
  long lastTouch, nextChange, sleepAt, lastCheck;
  List<String> arrangement;
  boolean scanning;
  static final int PHOTOS = 101, VIDEO = 102, FILE = 103;
  static final String[] TIMER_LABELS = {
    "Выключено", "15 секунд", "30 секунд", "1 минута", "5 минут", "1 час"
  };
  static final String[] WIDGETS = {
    "Кино на вечер", "Календарь", "Погода", "Обратный отсчёт", "Музыка", "Память устройства"
  };
  static final int[] WIDGET_ICONS = {14, 16, 24, 5, 6, 2};
  static final String[] RATES = {"Без отметки", "Понравился", "Уже смотрел", "Не понравился"};

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    store = new Store(this);
    family = new FamilyLock(this);
    scene =
        new Scene(
            this,
            () -> {
              if (view != null) view.invalidate();
            });
    view = new GlassView(this);
    scene.addView(view, -1, -1);
    setContentView(scene);
    immersive();
    view.requestFocus();
    try {
      films = films(getAssets());
    } catch (Exception e) {
      toast("Каталог кино недоступен");
    }
    status();
    refresh();
    setBackground(store.background());
    sleepAt = store.prefs.getLong("sleep", 0);
    if (Intent.ACTION_ALL_APPS.equals(getIntent().getAction())) allApps();
  }

  @SuppressWarnings("deprecation")
  void immersive() {
    getWindow().getDecorView().setSystemUiVisibility(5894);
  }

  @Override
  public void onWindowFocusChanged(boolean has) {
    super.onWindowFocusChanged(has);
    if (has) immersive();
  }

  @Override
  public void onNewIntent(Intent i) {
    super.onNewIntent(i);
    setIntent(i);
    home();
    if (Intent.ACTION_ALL_APPS.equals(i.getAction())) allApps();
  }

  @Override
  public void onResume() {
    super.onResume();
    active = true;
    lastTouch = SystemClock.elapsedRealtime();
    scene.active(true);
    scan();
    status();
    refresh();
    scheduleWall();
    reloadWeather(false);
    handler.post(timer);
  }

  @Override
  public void onPause() {
    active = false;
    cancelStartup();
    family.pause();
    handler.removeCallbacks(timer);
    view.cancelHold();
    scene.active(false);
    super.onPause();
  }

  @Override
  public void onDestroy() {
    worker.shutdownNow();
    handler.removeCallbacksAndMessages(null);
    scene.close();
    super.onDestroy();
  }

  @Override
  public void onBackPressed() {
    back();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    if (view != null && view.remote(e)) return true;
    return super.dispatchKeyEvent(e);
  }

  void scan() {
    if (scanning) return;
    scanning = true;
    worker.execute(
        () -> {
          List<Apps.App> found = Apps.scan(this);
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                scanning = false;
                apps = found;
                if (!store.current.has("pins") && !apps.isEmpty() && menus.isEmpty() && !ambient)
                  choosePins();
                if (firstLaunch
                    && active
                    && menus.isEmpty()
                    && SystemClock.elapsedRealtime() - lastTouch < 15000) {
                  Apps.App target = app(store.text("startup", ""));
                  if (target != null && !store.list("hidden").contains(target.id)) {
                    starting = target;
                    launchAt = SystemClock.elapsedRealtime() + 5000;
                  }
                }
                firstLaunch = false;
                refresh();
              });
        });
  }

  void status() {
    net = Apps.network(this);
    space = Apps.space(this);
    AudioManager audio = getSystemService(AudioManager.class);
    playing = audio != null && audio.isMusicActive();
  }

  final Runnable timer =
      new Runnable() {
        public void run() {
          if (!active) return;
          long now = SystemClock.elapsedRealtime();
          if (ticks++ % 15 == 0) {
            status();
            scheduledProfile();
            if (ticks % 3600 == 1) reloadWeather(false);
          }
          if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
            setSleep(0);
            home();
            ambient = true;
            dark = true;
          }
          if (starting != null && now >= launchAt) {
            Apps.App item = starting;
            cancelStartup();
            if (!ambient && menus.isEmpty() && item.id.equals(store.text("startup", "")))
              launch(item);
          }
          int idle = store.num("idle", 0);
          if (!ambient
              && idle > 0
              && menus.isEmpty()
              && !asking
              && moving.isEmpty()
              && now - lastTouch >= idle * 60000L) startAmbient();
          if (!dark && menus.isEmpty() && now >= nextChange) nextBackground();
          view.invalidate();
          handler.postDelayed(this, 1000);
        }
      };

  void setBackground(String name) {
    wall = name;
    scene.show(name);
    scheduleWall();
  }

  void scheduleWall() {
    int secs = INTERVALS[store.num("interval", 0)];
    if (ambient && store.yes("dreamSlides", true)) secs = 30;
    nextChange = secs == 0 ? Long.MAX_VALUE : SystemClock.elapsedRealtime() + secs * 1000L;
  }

  void nextBackground() {
    List<String> list = store.list("photos");
    if (list.size() < 2 || !store.yes("mySlides", false))
      list = Arrays.asList(WALLS).subList(0, 15);
    wallIndex = (list.indexOf(wall) + 1) % list.size();
    setBackground(list.get(wallIndex));
  }

  void startAmbient() {
    menus.clear();
    ambient = true;
    dark = false;
    scheduleWall();
    view.invalidate();
  }

  void wake() {
    ambient = false;
    dark = false;
    lastTouch = SystemClock.elapsedRealtime();
    setBackground(store.background());
    view.invalidate();
  }

  void setSleep(int minutes) {
    sleepAt = minutes == 0 ? 0 : System.currentTimeMillis() + minutes * 60000L;
    store.prefs.edit().putLong("sleep", sleepAt).apply();
  }

  void toast(String msg) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
  }

  boolean open(Intent i) {
    try {
      startActivity(i);
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  void androidPage(String action) {
    if (!open(new Intent(action)) && !open(new Intent(Settings.ACTION_SETTINGS)))
      toast("Системное меню недоступно");
  }

  void push(String title, Panel.Builder b) {
    menus.push(new Panel(title, b));
    view.enter();
  }

  void refresh() {
    rebuild();
    if (!menus.isEmpty()) menus.peek().reload();
    view.invalidate();
  }

  void home() {
    cancelStartup();
    menus.clear();
    moving = "";
    ambient = dark = false;
    currentRow = 2;
    focus = 0;
    lastTouch = SystemClock.elapsedRealtime();
    setBackground(store.background());
    refresh();
  }

  void back() {
    if (ambient) {
      wake();
      return;
    }
    if (!moving.isEmpty()) {
      endMove(false);
      return;
    }
    if (!menus.isEmpty() && menus.peek().tab >= 0 && !menus.peek().side) {
      menus.peek().side = true;
      view.invalidate();
      return;
    }
    if (!menus.isEmpty()) {
      if (family.screen == menus.peek()) family.screen = null;
      if (menus.peek().chooser && !store.current.has("pins"))
        store.setList("pins", Collections.emptyList());
      menus.pop();
      refresh();
      return;
    }
    if (currentRow != 2 || focus != 0) {
      currentRow = 2;
      focus = 0;
      refresh();
      return;
    }
    if (!getIntent().hasCategory(Intent.CATEGORY_HOME)) moveTaskToBack(true);
  }

  void confirm(String title, String detail, Runnable action) {
    push(
        title,
        p -> {
          p.subtitle = detail;
          p.add("Отмена", 8, this::back);
          p.add(
              "Подтвердить",
              6,
              () -> {
                back();
                action.run();
              });
        });
  }

  void input(String title, String initial, int max, Consumer<String> save) {
    EditText box = new EditText(this);
    box.setText(initial);
    box.setSingleLine(true);
    box.setSelectAllOnFocus(true);
    box.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
    box.setImeOptions(EditorInfo.IME_ACTION_DONE);
    box.setPadding(42, 22, 42, 22);
    AlertDialog d =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(
                "Готово",
                (q, i) -> {
                  String s = box.getText().toString().trim();
                  if (!s.isEmpty()) save.accept(s);
                  else toast("Поле пустое");
                })
            .setNegativeButton("Отмена", null)
            .create();
    asking = true;
    d.setOnDismissListener(
        q -> {
          asking = false;
          lastTouch = SystemClock.elapsedRealtime();
          immersive();
        });
    box.setOnEditorActionListener(
        (v, a, e) -> {
          if (a == EditorInfo.IME_ACTION_DONE) {
            d.getButton(-1).performClick();
            return true;
          }
          return false;
        });
    d.show();
    box.requestFocus();
    d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
  }

  Apps.App app(String id) {
    for (Apps.App a : apps) if (a.id.equals(id)) return a;
    return null;
  }

  void launch(Apps.App a) {
    if (family.protectedApp(a.id)) {
      family.verify(() -> launchApproved(a));
      return;
    }
    launchApproved(a);
  }

  void launchApproved(Apps.App a) {
    if (open(a.launch)) store.remember("recent", a.id, 24);
    else {
      toast("Не удалось открыть приложение");
      scan();
    }
  }

  final Panel.Item hint = new Panel.Item("Настроить Glass Home", "", 11, this::homeSettings);

  boolean showHint() {
    return widgets.isEmpty() && store.yes("hint", true);
  }

  List<Panel.Item> row(int i) {
    return i == 0 ? top : i == 1 ? (showHint() ? Collections.singletonList(hint) : widgets) : dock;
  }

  void homeSettings() {
    push(
        "Настройка кнопки Home",
        p -> {
          p.subtitle =
              "Выберите Glass Home Local в системном меню. На некоторых телевизорах смена домашнего"
                  + " экрана недоступна.";
          p.add("Настроить кнопку Home", 8, () -> androidPage(Settings.ACTION_HOME_SETTINGS));
          p.add(
              "Проверить настройку Home",
              10,
              () -> {
                android.content.pm.ResolveInfo active =
                    getPackageManager()
                        .resolveActivity(
                            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
                boolean mine =
                    active != null
                        && active.activityInfo != null
                        && active.activityInfo.packageName.equals(getPackageName());
                if (mine) {
                  store.set("hint", false);
                  home();
                }
                toast(
                    mine
                        ? "Glass Home Local выбран главным"
                        : "Android не подтвердил выбор главного экрана");
              });
          p.add(
              "Скрыть подсказку",
              12,
              () -> {
                store.set("hint", false);
                home();
              });
          p.add("Позже", 5, this::back);
        });
  }

  void refreshFocus() {
    if (row(currentRow).isEmpty()) currentRow = dock.isEmpty() ? 0 : 2;
    focus = Math.max(0, Math.min(focus, row(currentRow).size() - 1));
  }

  void rebuild() {
    top.clear();
    dock.clear();
    widgets.clear();
    Map<String, Panel.Item> options = new LinkedHashMap<>();
    options.put(
        "network",
        new Panel.Item(
            "Сеть",
            net,
            net.contains("VPN") ? 3 : 0,
            () -> androidPage(Settings.ACTION_WIFI_SETTINGS)));
    options.put(
        "bt",
        new Panel.Item("Bluetooth", "", 1, () -> androidPage(Settings.ACTION_BLUETOOTH_SETTINGS)));
    options.put(
        "memory",
        new Panel.Item(
            "Память", space, 2, () -> androidPage(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
    options.put(
        "vpn", new Panel.Item("VPN", "", 3, () -> androidPage(Settings.ACTION_VPN_SETTINGS)));
    options.put("time", new Panel.Item("Таймер сна", "", 5, this::sleepMenu));
    options.put("walls", new Panel.Item("Обои", "", 6, this::wallpapers));
    options.put("people", new Panel.Item("Профили", store.name(store.idx), 15, this::profiles));
    options.put("update", new Panel.Item("Обновления", "GitHub", 4, this::checkGithubUpdate));
    options.put("gear", new Panel.Item("Настройки", "", 11, this::settings));
    if (!store.yes("expanded", false)) {
      options.clear();
      options.put("cinema", new Panel.Item("Кино на вечер", "", 14, this::cinema));
      options.put("usb", new Panel.Item("Файлы и USB", "", 26, () -> picker(FILE)));
      options.put("apps", new Panel.Item("Все приложения", "", 27, this::allApps));
      options.put("control", new Panel.Item("Пункт управления", "", 28, this::quickPanel));
    }
    List<String> order = store.list(store.yes("expanded", false) ? "expandedOrder" : "controls");
    if (order.isEmpty()) order = new ArrayList<>(options.keySet());
    for (String key : order)
      if (options.containsKey(key)) {
        Panel.Item t = options.get(key);
        int slot = top.size();
        top.add(t.hold(() -> beginMove("controls", slot)));
      }
    top.add(0, new Panel.Item("Очистить ОЗУ", "", 2, this::cleanMemory));
    for (String id : store.list("widgets")) {
      int n = Integer.parseInt(id);
      if (n >= 0 && n < WIDGETS.length)
        widgets.add(
            new Panel.Item(WIDGETS[n], "", WIDGET_ICONS[n], () -> widget(n))
                .hold(() -> widgetOptions(n)));
    }
    if (store.yes("panel", true)) {

      for (String id : store.list("pins")) {
        Apps.App a = app(id);
        if (a == null) continue;
        Panel.Item item =
            new Panel.Item(a.label, "", -1, () -> launch(a)).hold(() -> appActions(a));
        item.app = a;
        dock.add(item);
      }
      if (store.yes("inputBtn", false))
        dock.add(new Panel.Item("Входы", "", 8, this::inputs).hold(this::panelSettings));
      if (store.yes("gearBtn", true))
        dock.add(new Panel.Item("Настройки", "", 11, this::settings).hold(this::panelSettings));
      if (store.yes("allBtn", true))
        dock.add(new Panel.Item("Все приложения", "", 29, this::allApps).hold(this::panelSettings));
      if (dock.isEmpty()) dock.add(new Panel.Item("Добавить приложение", "", 10, this::allApps));
    }
    refreshFocus();
  }

  void beginMove(String kind, int pos) {
    menus.clear();
    moving = kind;
    from = to = pos;
    shiftX = store.num(kind + "X", 0);
    shiftY = store.num(kind + "Y", 0);
    if (kind.equals("controls")) {
      arrangement =
          new ArrayList<>(
              Arrays.asList("network", "bt", "memory", "vpn", "time", "walls", "people", "gear"));
      if (!store.yes("expanded", false))
        arrangement = new ArrayList<>(Arrays.asList("cinema", "usb", "apps", "control"));
      orderKey = store.yes("expanded", false) ? "expandedOrder" : "controls";
      if (!store.list(orderKey).isEmpty()) arrangement = store.list(orderKey);
      currentRow = 0;
      focus = to;
    } else if (kind.equals("pins")) {
      arrangement = store.list(kind);
      currentRow = 2;
      focus = pos;
    }
    view.invalidate();
  }

  void move(int dx, int dy) {
    if (moving.equals("clock") || moving.equals("dock")) {
      boolean clock = moving.equals("clock");
      shiftX = Math.min(clock ? 415 : 80, Math.max(clock ? -415 : -80, shiftX + dx * 8));
      shiftY = Math.min(clock ? 200 : 30, Math.max(clock ? -86 : -240, shiftY + dy * 8));
    } else {
      int target = Math.max(0, Math.min(arrangement.size() - 1, to + (dy == 0 ? dx : dy)));
      if (target != to) {
        Collections.swap(arrangement, to, target);
        List<Panel.Item> line = row(currentRow);
        int dest = focus + target - to;
        if (dest >= 0 && dest < line.size()) {
          Collections.swap(line, focus, dest);
          focus = dest;
        }
        to = target;
      }
    }
    view.invalidate();
  }

  void endMove(boolean save) {
    if (save) {
      if (moving.equals("clock") || moving.equals("dock")) {
        store.set(moving + "X", shiftX);
        store.set(moving + "Y", shiftY);
      } else store.setList(moving.equals("controls") ? orderKey : moving, arrangement);
    }
    moving = "";
    refresh();
  }

  void choosePins() {
    List<String> old = store.list("pins");
    List<String> chosen = new ArrayList<>(old);
    chosen.removeIf(id -> app(id) == null);
    push(
        "Приложения на главном экране",
        p -> {
          p.chooser = true;
          for (Apps.App a : apps)
            if (!store.list("hidden").contains(a.id)) {
              p.add(
                  a.label,
                  chosen.contains(a.id) ? "✓" : "",
                  -1,
                  () -> {
                    if (!chosen.remove(a.id)) {
                      if (chosen.size() >= 32) {
                        toast("Можно выбрать до 32 приложений");
                        return;
                      }
                      chosen.add(a.id);
                    }
                    refresh();
                  });
            }
          p.add(store.current.has("pins") ? "Отмена" : "Пропустить", 8, this::back);
          p.add(
              "Готово",
              10,
              () -> {
                store.setList("pins", chosen);
                store.set("panel", true);
                home();
                focus = 0;
              });
        });
  }

  void allApps() {
    appGrid("Все приложения", "");
  }

  void appGrid(String title, String kind) {
    push(
        title,
        p -> {
          p.columns = 6;
          p.hint = "OK — открыть     Удержать OK — действия     Назад — вернуться";
          List<String> hidden = store.list("hidden"), pins = store.list("pins");
          List<Apps.App> list = new ArrayList<>();
          if (kind.isEmpty()) {
            for (Apps.App a : apps) if (!hidden.contains(a.id)) list.add(a);
          } else
            for (String id : store.list(kind)) {
              Apps.App a = app(id);
              if (a != null) list.add(a);
            }
          for (Apps.App a : list) {
            Panel.Item i =
                p.add(
                    a.label,
                    pins.contains(a.id) ? "На панели" : "",
                    -1,
                    () -> {
                      if (kind.equals("hidden")) appActions(a);
                      else launch(a);
                    });
            i.app = a;
            i.hold(() -> appActions(a));
          }
        });
  }

  void appActions(Apps.App a) {
    push(
        a.label,
        p -> {
          List<String> pinned = store.list("pins"), hidden = store.list("hidden");
          boolean pin = pinned.contains(a.id), hide = hidden.contains(a.id);
          p.add("Открыть", 8, () -> launch(a));
          if (!hide)
            p.add(
                pin ? "Убрать с панели" : "Добавить на панель",
                10,
                () -> {
                  if (pin) pinned.remove(a.id);
                  else if (pinned.size() < 32) {
                    pinned.add(a.id);
                    store.set("panel", true);
                  } else {
                    toast("На панели уже 32 приложения");
                    return;
                  }
                  store.setList("pins", pinned);
                  back();
                });
          if (pin)
            p.add(
                "Переместить",
                12,
                () -> {
                  pinned.removeIf(pkg -> app(pkg) == null);
                  store.setList("pins", pinned);
                  beginMove("pins", pinned.indexOf(a.id));
                });
          p.add(
              hide ? "Вернуть в список" : "Скрыть из списка",
              17,
              () -> {
                if (hide) hidden.remove(a.id);
                else {
                  hidden.add(a.id);
                  pinned.remove(a.id);
                  store.setList("pins", pinned);
                }
                store.setList("hidden", hidden);
                back();
              });
          p.add(
              "Настройки приложения",
              11,
              () ->
                  family.verify(
                      () -> {
                        if (!open(
                            new Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + a.id)))) toast("Недоступно");
                      }));
        });
  }

  void toggle(Panel p, String label, String key, boolean def) {
    boolean yes = store.yes(key, def);
    p.add(
        label,
        yes ? "Включено" : "Выключено",
        yes ? 13 : 12,
        () -> {
          store.set(key, !yes);
          refresh();
        });
  }

  void cycle(Panel p, String label, String key, int def, int icon, String... values) {
    int n = store.num(key, def);
    p.add(
        label,
        values[n],
        icon,
        () -> {
          store.set(key, (n + 1) % values.length);
          refresh();
        });
  }

  static final String[] TABS = {
    "Приложения",
    "Часы",
    "Обои",
    "Главный экран",
    "Виджеты",
    "Погода",
    "Кино на вечер",
    "Профили семьи",
    "Заставка и таймер",
    "Устройство",
    "Резервная копия",
    "О приложении"
  };
  static final String[] HELP = {
    "Приложения и оформление нижней панели",
    "Расположение, размер и цвет на экране",
    "Встроенные сцены и свои медиа",
    "Кнопка Home и панель управления",
    "Выберите до четырёх виджетов",
    "Город и прогноз от Open-Meteo",
    "Каталог из 125 фильмов и ваши оценки",
    "Отдельные настройки для каждого зрителя",
    "Параметры заставки на этом устройстве",
    "Сеть, звук и системные настройки",
    "Сохранение профилей на этом устройстве",
    "Glass Home Local для Android TV"
  };

  void settings() {
    if (!menus.isEmpty() && menus.peek().tab >= 0) {
      back();
      return;
    }
    switchTab(0, true);
  }

  void switchTab(int n, boolean side) {
    if (!menus.isEmpty() && menus.peek().tab >= 0) menus.pop();
    switch (n) {
      case 0:
        panelSettings();
        break;
      case 1:
        clockSettings();
        break;
      case 2:
        wallpapers();
        break;
      case 3:
        push(
            "Главный экран",
            p -> {
              p.add("Настройка кнопки Home", 8, this::homeSettings);
              p.add(
                  "Родительский контроль",
                  family.enabled() ? "Включён" : "Выключен",
                  3,
                  family::menu);
              Apps.App startup = app(store.text("startup", ""));
              p.add(
                  "Автозапуск приложения",
                  startup == null ? "Выключен" : startup.label,
                  14,
                  this::autostart);
              p.add("Пункт управления", 28, this::quickPanel);
              toggle(p, "Расширенная панель управления", "expanded", false);
              toggle(p, "Подсказка о кнопке Home", "hint", true);
              p.add("Расположение кнопок управления", 12, () -> beginMove("controls", 0));
              p.add(
                  "Вернуть исходный порядок",
                  8,
                  () -> {
                    store.set("controls", null);
                    store.set("expandedOrder", null);
                    refresh();
                  });
              p.add(
                  "Выбор главного экрана Android",
                  11,
                  () -> androidPage(Settings.ACTION_HOME_SETTINGS));
            });
        break;
      case 4:
        widgetMenu();
        break;
      case 5:
        weatherMenu();
        break;
      case 6:
        cinema();
        break;
      case 7:
        profiles();
        break;
      case 8:
        dreamMenu();
        break;
      case 9:
        system();
        break;
      case 10:
        backups();
        break;
      default:
        about();
    }
    Panel p = menus.peek();
    p.tab = n;
    p.side = side;
    view.invalidate();
  }

  void quickPanel() {
    push(
        "Пункт управления",
        p -> {
          p.quick = true;
          p.columns = 2;
          AudioManager audio = getSystemService(AudioManager.class);
          int volume =
              audio == null
                  ? 0
                  : 100
                      * audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                      / Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
          StatFs fs = new StatFs(getFilesDir().getPath());
          long total = fs.getTotalBytes();
          String used =
              total > 0
                  ? "Занято " + (100 - 100 * fs.getAvailableBytes() / total) + "%"
                  : "Нет данных";
          p.add("Wi-Fi", net, 0, () -> androidPage(Settings.ACTION_WIFI_SETTINGS));
          p.add("Bluetooth", "Настроить", 1, () -> androidPage(Settings.ACTION_BLUETOOTH_SETTINGS));
          p.add("Память", used, 2, () -> androidPage(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
          p.add("Очистить ОЗУ", "Освободить память", 2, this::cleanMemory);
          p.add(
              "Затемнение",
              store.num("dim", 0) > 0 ? "Включено" : "Выключено",
              23,
              () -> {
                store.set("dim", store.num("dim", 0) > 0 ? 0 : 2);
                refresh();
              });
          p.add(
              "Звук",
              volume + "% · громкость",
              30,
              () -> androidPage(Settings.ACTION_SOUND_SETTINGS));
          p.add("Обновления", "GitHub", 4, this::checkGithubUpdate);
          p.add("Таймер сна", sleepAt == 0 ? "Выключен" : remaining(), 5, this::sleepMenu);
          p.add("Главный экран", "Настройки лаунчера", 28, this::settings);
          p.add(
              "Настройки ТВ",
              "Системные параметры",
              11,
              () -> androidPage(Settings.ACTION_SETTINGS));
          p.add("Входы ТВ", 8, this::inputs);
          p.add(
              "ТВ-каналы",
              14,
              () -> {
                if (!open(new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)))
                  toast("Используйте кнопку TV на пульте");
              });
        });
  }

  void panelSettings() {
    push(
        "Панель приложений",
        p -> {
          p.add("Выбрать приложения", store.list("pins").size() + " / 32", 10, this::choosePins);
          p.add("Все приложения", "Удерживайте OK", 10, this::allApps);
          p.add("Недавние приложения", 5, () -> appGrid("Недавние приложения", "recent"));
          p.add("Скрытые приложения", 17, () -> appGrid("Скрытые приложения", "hidden"));
          toggle(p, "Показывать панель", "panel", true);
          toggle(p, "Подсказка о кнопке Home", "hint", true);
          cycle(p, "Размер иконок", "size", 1, 10, "Маленький", "Средний", "Крупный");
          cycle(p, "Ширина панели", "width", 1, 12, "Компактная", "Обычная", "Широкая");
          cycle(p, "Ряды панели", "rows", 0, 10, "Один", "Два");
          cycle(p, "Непрозрачность", "opacity", 2, 4, "0 %", "20 %", "40 %", "60 %", "80 %");
          toggle(p, "Подписи приложений", "labels", false);
          toggle(p, "Кнопка «Все приложения»", "allBtn", true);
          toggle(p, "Кнопка «Входы»", "inputBtn", false);
          toggle(p, "Кнопка «Настройки»", "gearBtn", true);
          p.add(
              "Переместить панель",
              8,
              () -> {
                store.set("panel", true);
                rebuild();
                beginMove("dock", 0);
              });
          p.add(
              "Вернуть панель на исходное место",
              10,
              () -> {
                store.set("dockX", 0);
                store.set("dockY", 0);
                refresh();
              });
        });
  }

  void clockSettings() {
    push(
        "Часы и дата",
        p -> {
          toggle(p, "Показывать часы", "clockShow", true);
          toggle(p, "Приветствие", "greet", true);
          toggle(p, "Дата", "date", true);
          cycle(
              p, "Размер", "clockSize", 1, 5, "Компактный", "Обычный", "Крупный", "Очень крупный");
          cycle(p, "Шрифт", "font", 0, 16, "Тонкий", "Обычный", "Жирный", "Моно", "С засечками");
          cycle(p, "Цвет", "ink", 0, 4, "Белый", "Мятный", "Лавандовый", "Тёплый", "Графит");
          toggle(p, "24-часовой формат", "h24", true);
          toggle(p, "Секунды", "seconds", false);
          p.add(
              "Переместить часы",
              8,
              () -> {
                store.set("clockShow", true);
                beginMove("clock", 0);
              });
          p.add(
              "Вернуть исходное положение",
              5,
              () -> {
                store.set("clockX", 0);
                store.set("clockY", 0);
                refresh();
              });
        });
  }

  void wallpapers() {
    push(
        "Обои",
        p -> {
          p.add("Встроенные пейзажи", "7 фото", 4, () -> gallery("Пейзажи", 0, 7));
          p.add("Новогодние обои", "8 фото", 19, () -> gallery("Новогодние обои", 7, 15));
          p.add("Видеообои", "3 сцены без звука", 14, () -> gallery("Видеообои", 15, 18));
          p.add("Свои фото и слайдшоу", "До 40 фото", 9, () -> picker(PHOTOS));
          p.add("Своё видео", "Без звука", 9, () -> picker(VIDEO));
          if (!store.list("photos").isEmpty())
            p.add(
                "Сохранённые фото",
                17,
                () ->
                    push(
                        "Свои фото",
                        g -> {
                          g.columns = 3;
                          int n = 0;
                          for (String path : store.list("photos"))
                            wallItem(g, path, "Фото " + (++n));
                        }));
          p.add(
              "Интервал смены обоев",
              TIMER_LABELS[store.num("interval", 0)],
              5,
              () -> {
                store.set("interval", (store.num("interval", 0) + 1) % INTERVALS.length);
                scheduleWall();
                refresh();
              });
          toggle(p, "Снегопад", "snow", false);
          cycle(p, "Затемнение", "dim", 0, 23, "Нет", "Мягкое", "Среднее", "Сильное");
          p.add("Вернуть исходный фон", 8, () -> applyWall(WALLS[0]));
        });
  }

  void gallery(String label, int start, int end) {
    push(
        label,
        p -> {
          p.columns = 3;
          p.hint = "OK — применить     Назад — вернуться";
          for (int i = start; i < end; i++) wallItem(p, WALLS[i], TITLES[i]);
        });
  }

  void wallItem(Panel p, String path, String title) {
    p.add(title, path.equals(store.background()) ? "Выбрано" : "", -1, () -> applyWall(path)).wall =
        path;
  }

  void applyWall(String path) {
    store.set("wall", path);
    store.set("mySlides", path.startsWith("content://"));
    if (movie(path)) store.set("interval", 0);
    home();
  }

  void picker(int request) {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType(request == PHOTOS ? "image/*" : request == VIDEO ? "video/*" : "*/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    if (request == PHOTOS) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    try {
      startActivityForResult(i, request);
    } catch (Exception e) {
      toast("Системный файловый менеджер недоступен");
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null) return;
    List<String> chosen = new ArrayList<>();
    ClipData clip = data.getClipData();
    for (int i = 0; i < Math.min(40, clip == null ? 1 : clip.getItemCount()); i++) {
      Uri u = clip == null ? data.getData() : clip.getItemAt(i).getUri();
      if (u == null || !"content".equals(u.getScheme())) continue;
      if (request == FILE) {
        if (!open(
            new Intent(Intent.ACTION_VIEW)
                .setDataAndType(u, getContentResolver().getType(u))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)))
          toast("Нет приложения для этого файла");
        return;
      }
      try {
        getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
      } catch (SecurityException e) {
        toast("Повторный доступ к файлу может потребовать выбора заново");
      }
      chosen.add(u.toString());
    }
    if (chosen.isEmpty()) {
      toast("Файл недоступен");
      return;
    }
    if (request == PHOTOS) {
      store.setList("photos", chosen);
      store.set("interval", chosen.size() > 1 ? 2 : 0);
      applyWall(chosen.get(0));
    } else if (request == VIDEO) applyWall("video:" + chosen.get(0));
  }

  void system() {
    push(
        "Панель управления",
        p -> {
          toggle(p, "Расширенная панель", "expanded", false);
          p.add("Пункт управления", 28, this::quickPanel);
          p.add("Профили семьи", store.name(store.idx), 15, this::profiles);
          p.add("Таймер сна", 5, this::sleepMenu);
          p.add("Настройки устройства", 11, () -> androidPage(Settings.ACTION_SETTINGS));
          p.add("Обновления", "Скачать с GitHub", 4, this::checkGithubUpdate);
          p.add("Настройки сети", net, 0, () -> androidPage(Settings.ACTION_WIFI_SETTINGS));
          p.add("Bluetooth", 1, () -> androidPage(Settings.ACTION_BLUETOOTH_SETTINGS));
          p.add("VPN", 3, () -> androidPage(Settings.ACTION_VPN_SETTINGS));
          p.add("Память", space, 2, () -> androidPage(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
          p.add("Очистить ОЗУ", "Освободить память", 2, this::cleanMemory);
          p.add("Настройки экрана", 4, () -> androidPage(Settings.ACTION_DISPLAY_SETTINGS));
          p.add("Звук", 6, () -> androidPage(Settings.ACTION_SOUND_SETTINGS));
          p.add("Входы ТВ", 8, this::inputs);
          p.add("Обновления", "GitHub", 4, this::checkGithubUpdate);
          p.add("Файлы и USB", 9, () -> picker(FILE));
          p.add(
              "Приложения Android",
              10,
              () -> androidPage(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
          p.add("Порядок кнопок", "Стрелки для перемещения", 12, () -> beginMove("controls", 0));
          p.add(
              "Вернуть исходный порядок",
              8,
              () -> {
                store.set("controls", null);
                store.set("expandedOrder", null);
                refresh();
              });
        });
  }

  void checkGithubUpdate() {
    toast("Проверка обновлений…");
    new Thread(
            () -> {
              try {
                java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection)
                        new java.net.URL(
                                "https://api.github.com/repos/curcan-riwpyk-nikbE7/GlassHome-Source/releases/latest")
                            .openConnection();
                conn.setRequestProperty("User-Agent", "GlassHome-Updater");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                if (conn.getResponseCode() != 200) {
                  handler.post(() -> toast("Новых APK-релизов не найдено"));
                  return;
                }
                java.io.BufferedReader reader =
                    new java.io.BufferedReader(
                        new java.io.InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();
                JSONObject json = new JSONObject(sb.toString());
                JSONArray assets = json.optJSONArray("assets");
                String apkUrl = null;
                if (assets != null) {
                  for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset != null && asset.optString("name", "").endsWith(".apk")) {
                      apkUrl = asset.optString("browser_download_url", "");
                      break;
                    }
                  }
                }
                if (apkUrl == null || apkUrl.isEmpty()) {
                  handler.post(() -> toast("Новых APK-релизов не найдено"));
                  return;
                }
                handler.post(() -> toast("Скачивание обновления…"));
                java.net.HttpURLConnection dlConn =
                    (java.net.HttpURLConnection) new java.net.URL(apkUrl).openConnection();
                dlConn.setRequestProperty("User-Agent", "GlassHome-Updater");
                dlConn.setInstanceFollowRedirects(true);
                dlConn.setConnectTimeout(15000);
                dlConn.setReadTimeout(30000);
                java.io.File outFile = new java.io.File(getExternalFilesDir(null), "update.apk");
                try (java.io.InputStream in = dlConn.getInputStream();
                    java.io.FileOutputStream out = new java.io.FileOutputStream(outFile)) {
                  byte[] buf = new byte[8192];
                  int len;
                  while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                }
                handler.post(
                    () -> {
                      try {
                        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setDataAndType(
                            Uri.fromFile(outFile), "application/vnd.android.package-archive");
                        intent.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(intent);
                      } catch (Exception e) {
                        toast("Ошибка установки: " + e.getMessage());
                      }
                    });
              } catch (Exception e) {
                handler.post(() -> toast("Ошибка проверки обновлений"));
              }
            })
        .start();
  }

  void inputs() {
    push(
        "Входы ТВ",
        p -> {
          p.add(
              "Открыть ТВ-каналы",
              14,
              () -> {
                if (!open(new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)))
                  toast("Для выбора входа нажмите Source на пульте");
              });
          try {
            TvInputManager manager = getSystemService(TvInputManager.class);
            if (manager != null)
              for (TvInputInfo i : manager.getTvInputList())
                if (i.isPassthroughInput()) {
                  CharSequence label = i.loadCustomLabel(this);
                  if (label == null) label = i.loadLabel(this);
                  p.add(
                      String.valueOf(label),
                      8,
                      () -> {
                        if (!open(
                            new Intent(
                                Intent.ACTION_VIEW,
                                TvContract.buildChannelUriForPassthroughInput(i.getId()))))
                          toast("Используйте кнопку Source на пульте");
                      });
                }
          } catch (RuntimeException ignored) {
          }
          if (p.items.size() == 1)
            p.subtitle = "Для выбора HDMI используйте кнопку Source на пульте.";
          p.add("Настройки ТВ", 11, () -> androidPage(Settings.ACTION_SETTINGS));
          p.add("Открыть файлы и USB", 9, () -> picker(FILE));
        });
  }

  void dreamMenu() {
    push(
        "Заставка и таймер",
        p -> {
          p.add("Запустить заставку", 23, this::startAmbient);
          p.add(
              "Таймер заставки",
              store.num("idle", 0) == 0 ? "Выключен" : store.num("idle", 0) + " мин",
              5,
              () -> {
                List<Integer> times = Arrays.asList(0, 1, 5, 10, 15, 30, 60);
                store.set(
                    "idle", times.get((times.indexOf(store.num("idle", 0)) + 1) % times.size()));
                refresh();
              });
          toggle(p, "Смена фона каждые 30 секунд", "dreamSlides", true);
          toggle(p, "Часы на заставке", "dreamClock", true);
          p.add(
              "Системная заставка Android", 14, () -> androidPage(Settings.ACTION_DREAM_SETTINGS));
          p.add("Таймер сна", sleepAt == 0 ? "Выключен" : remaining(), 5, this::sleepMenu);
        });
  }

  String remaining() {
    return Math.max(1, (sleepAt - System.currentTimeMillis() + 59999) / 60000) + " мин";
  }

  void sleepMenu() {
    push(
        "Таймер сна",
        p -> {
          p.subtitle = "Затемняет экран лаунчера. Питание телевизора не меняется.";
          if (sleepAt > 0)
            p.add(
                "Выключить таймер",
                remaining(),
                5,
                () -> {
                  setSleep(0);
                  back();
                });
          for (int t : new int[] {5, 10, 15, 30, 45, 60, 90, 120})
            p.add(
                "Через " + t + " мин",
                23,
                () -> {
                  setSleep(t);
                  home();
                  toast("Таймер установлен на " + t + " мин");
                });
        });
  }

  void backups() {
    push(
        "Резервная копия",
        p -> {
          p.subtitle = "На этом устройстве сохраняются настройки всех профилей и ссылки на медиа.";
          long t = store.prefs.getLong("backupDate", 0);
          p.add(
              "Сохранить копию",
              17,
              () -> {
                Runnable action =
                    () -> {
                      toast(store.backup() ? "Копия сохранена" : "Не удалось сохранить копию");
                      refresh();
                    };
                if (t > 0) confirm("Обновить копию?", "Предыдущая копия будет заменена.", action);
                else action.run();
              });
          if (t > 0)
            p.add(
                "Восстановить",
                new java.text.SimpleDateFormat("dd.MM.yyyy  HH:mm", RU).format(new Date(t)),
                8,
                () ->
                    confirm(
                        "Восстановить настройки?",
                        "Текущие профили будут заменены сохранёнными.",
                        () -> {
                          if (store.restore()) changeProfile(store.idx);
                          else toast("Копия повреждена");
                        }));
        });
  }

  void about() {
    push(
        "Glass Home Local",
        p -> {
          p.subtitle =
              "Независимая версия 1.0 для Android TV. Системные функции зависят от прошивки.";
          p.add(
              "Настройки Android",
              Build.MODEL + " · Android " + Build.VERSION.RELEASE,
              11,
              () -> androidPage(Settings.ACTION_SETTINGS));
          p.add(
              "Управление пультом",
              8,
              () ->
                  push(
                      "Управление",
                      q -> {
                        q.subtitle = "Стрелки — перемещение. OK — открыть. Назад — вернуться.";
                        q.add("Долгое OK на приложении", "Действия", 10, this::allApps);
                        q.add(
                            "Долгое OK на кнопке",
                            "Перестановка",
                            12,
                            () -> beginMove("controls", 0));
                        q.add("Долгое OK на часах", "Перемещение", 5, () -> beginMove("clock", 0));
                        q.add("Кнопка Menu", "Настройки", 11, this::settings);
                      }));
          p.add(
              "Материалы",
              "Glass Home · Gathin · MIT",
              17,
              () -> toast("Материалы из предоставленного APK"));
          p.add(
              "Значки",
              "Phosphor Icons · MIT",
              6,
              () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://phosphoricons.com/"))));
          p.add(
              "Источник погоды",
              "Open-Meteo · CC BY 4.0",
              24,
              () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))));
        });
  }

  void profiles() {
    push(
        "Профили семьи",
        p -> {
          p.subtitle = "Профили хранят свои обои, приложения, виджеты и отметки о фильмах.";
          for (int i = 0; i < store.profiles.length(); i++) {
            final int n = i;
            p.add(
                store.name(n),
                i == store.idx ? "Текущий профиль" : "",
                15,
                () -> {
                  changeProfile(n);
                });
          }
          if (store.profiles.length() < 8) p.add("Создать профиль", 6, () -> profileName(true));
          p.add("Переименовать профиль", store.name(store.idx), 11, () -> profileName(false));
          p.add("Расписание профиля", store.text("schedule", "Выключено"), 5, this::profileTime);
          if (store.profiles.length() > 1)
            p.add(
                "Удалить текущий профиль",
                17,
                () ->
                    confirm(
                        "Удалить профиль?",
                        store.name(store.idx) + " · Настройки этого профиля будут удалены.",
                        () -> {
                          store.delete();
                          changeProfile(0);
                        }));
        });
  }

  void changeProfile(int i) {
    store.select(i);
    weatherRequest++;
    waiting = false;
    home();
    reloadWeather(false);
  }

  void profileName(boolean create) {
    input(
        create ? "Новый профиль" : "Имя профиля",
        create ? "" : store.name(store.idx),
        24,
        name -> {
          for (int i = 0; i < store.profiles.length(); i++)
            if ((create || i != store.idx) && store.name(i).equalsIgnoreCase(name)) {
              toast("Такое имя уже есть");
              return;
            }
          if (create) {
            store.duplicate(name);
            home();
          } else {
            store.set("name", name);
            refresh();
          }
        });
  }

  void profileTime() {
    push(
        "Расписание профиля",
        p -> {
          p.subtitle = "Автоматическое переключение каждый день на открытом главном экране.";
          p.add(
              "Выбрать время",
              5,
              () -> {
                LocalTime time = LocalTime.now();
                TimePickerDialog dlg =
                    new TimePickerDialog(
                        this,
                        (v, h, m) -> {
                          String at = String.format(RU, "%02d:%02d", h, m);
                          for (int i = 0; i < store.profiles.length(); i++)
                            if (i != store.idx
                                && store
                                    .profiles
                                    .optJSONObject(i)
                                    .optString("schedule")
                                    .equals(at)) {
                              toast("Время занято другим профилем");
                              return;
                            }
                          store.set("schedule", at);
                          back();
                        },
                        time.getHour(),
                        time.getMinute(),
                        true);
                dlg.show();
              });
          p.add(
              "Выключить расписание",
              12,
              () -> {
                store.set("schedule", null);
                back();
              });
        });
  }

  void scheduledProfile() {
    long minute = System.currentTimeMillis() / 60000;
    if (lastCheck == minute || !menus.isEmpty() || ambient || !moving.isEmpty()) return;
    lastCheck = minute;
    String now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
    for (int i = 0; i < store.profiles.length(); i++)
      if (i != store.idx && now.equals(store.profiles.optJSONObject(i).optString("schedule"))) {
        changeProfile(i);
        toast("Профиль · " + store.name(i));
        return;
      }
  }

  void weatherMenu() {
    push(
        "Погода",
        p -> {
          p.subtitle = "Open-Meteo   ·   " + store.text("forecast", "Выберите город вручную");
          p.add(
              "Выбрать город",
              store.text("city", ""),
              24,
              () -> input("Город", "", 60, this::findCities));
          if (store.current.has("city")) {
            p.add("Обновить сейчас", waiting ? "Загрузка…" : "", 6, () -> reloadWeather(true));
            toggle(p, "Показывать у часов", "weather", true);
            p.add(
                "Удалить город",
                17,
                () -> {
                  weatherRequest++;
                  waiting = false;
                  for (String k : new String[] {"city", "lat", "lon", "forecast", "weatherTime"})
                    store.set(k, null);
                  refresh();
                });
          }
        });
  }

  void findCities(String name) {
    if (name.length() < 2) {
      toast("Введите хотя бы две буквы");
      return;
    }
    int ticket = ++weatherRequest;
    waiting = false;
    Panel source = menus.peek();
    toast("Ищу город…");
    worker.execute(
        () -> {
          try {
            List<JSONObject> places = Weather.search(name);
            runOnUiThread(
                () -> {
                  if (ticket != weatherRequest || menus.peek() != source || isDestroyed()) return;
                  if (places.isEmpty()) {
                    toast("Город не найден");
                    return;
                  }
                  push(
                      "Выберите город",
                      p -> {
                        for (JSONObject city : places)
                          p.add(
                              city.optString("name"),
                              city.optString("admin1") + " · " + city.optString("country"),
                              24,
                              () -> {
                                store.set("city", city.optString("name"));
                                store.set("lat", city.optDouble("latitude"));
                                store.set("lon", city.optDouble("longitude"));
                                store.set("weather", true);
                                store.set("forecast", null);
                                store.set("weatherTime", 0);
                                back();
                                reloadWeather(true);
                              });
                      });
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (ticket == weatherRequest) toast("Сервис поиска городов недоступен");
                });
          }
        });
  }

  void reloadWeather(boolean force) {
    if (waiting || !store.current.has("city")) return;
    if (!force
        && ((!store.yes("weather", true) && !store.list("widgets").contains("2"))
            || System.currentTimeMillis() - store.current.optLong("weatherTime") < 1800000)) return;
    waiting = true;
    int ticket = ++weatherRequest;
    double lat = store.current.optDouble("lat"), lon = store.current.optDouble("lon");
    worker.execute(
        () -> {
          String forecast = null;
          try {
            forecast = Weather.current(lat, lon);
          } catch (Exception ignored) {
          }
          final String result = forecast;
          runOnUiThread(
              () -> {
                if (ticket != weatherRequest || isDestroyed()) return;
                waiting = false;
                if (result != null) {
                  store.set("forecast", result);
                  store.set("weatherTime", System.currentTimeMillis());
                } else if (force) toast("Не удалось обновить погоду");
                refresh();
              });
        });
  }

  int mark(Film f) {
    return store.num("rating." + f.id, 0);
  }

  Film tonight() {
    if (films.isEmpty()) return null;
    int n = (int) (LocalDate.now().toEpochDay() % films.size());
    for (int i = 0; i < films.size(); i++) {
      Film f = films.get((n + i) % films.size());
      if (mark(f) < 2) return f;
    }
    return null;
  }

  void cinema() {
    push(
        "Кино на вечер",
        p -> {
          Film f = tonight();
          if (f != null) p.add("Фильм дня", f.title, 6, () -> film(f));
          p.add(
              "Случайный фильм",
              14,
              () -> {
                ArrayList<Film> a = new ArrayList<>(films);
                Collections.shuffle(a);
                for (Film next : a)
                  if (mark(next) < 2) {
                    film(next);
                    return;
                  }
                toast("Все фильмы уже отмечены");
              });
          p.add(
              "Поиск по названию",
              10,
              () ->
                  input(
                      "Название фильма",
                      "",
                      60,
                      s -> filmList(s, x -> x.title.toLowerCase(RU).contains(s.toLowerCase(RU)))));
          p.add(
              "Каталог фильмов",
              films.size() + " фильмов",
              14,
              () -> filmList("Каталог фильмов", x -> true));
          p.add(
              "Жанры",
              10,
              () ->
                  push(
                      "Жанры",
                      q -> {
                        TreeSet<String> genres = new TreeSet<>();
                        for (Film x : films) genres.addAll(Arrays.asList(x.genres.split(", ")));
                        for (String g : genres)
                          if (!g.isEmpty()) {
                            String name = g.substring(0, 1).toUpperCase(RU) + g.substring(1);
                            q.add(
                                name,
                                14,
                                () ->
                                    filmList(
                                        name,
                                        x -> Arrays.asList(x.genres.split(", ")).contains(g)));
                          }
                      }));
          Set<String> groups = new LinkedHashSet<>();
          for (Film x : films) groups.add(x.group);
          for (String group : groups)
            p.add(group, 14, () -> filmList(group, x -> x.group.equals(group) && mark(x) < 2));
          p.add("Оценки и просмотренное", 17, () -> filmList("Мои отметки", x -> mark(x) != 0));
          p.add(
              "Сбросить отметки",
              12,
              () ->
                  confirm(
                      "Сбросить отметки?",
                      "Оценки и история просмотра текущего профиля будут удалены.",
                      () -> {
                        for (Iterator<String> it = store.current.keys(); it.hasNext(); )
                          if (it.next().startsWith("rating.")) it.remove();
                        store.save();
                        refresh();
                      }));
        });
  }

  void filmList(String title, Predicate<Film> filter) {
    push(
        title,
        p -> {
          for (Film f : films)
            if (filter.test(f))
              p.add(
                  f.title,
                  (mark(f) == 0 ? "" : RATES[mark(f)] + " · ") + f.year,
                  14,
                  () -> film(f));
        });
  }

  void film(Film f) {
    push(
        f.title,
        p -> {
          p.subtitle = f.year + "  ·  " + f.genres + "\n" + f.description;
          String query = Uri.encode(f.title + " " + f.year);
          p.add(
              "Кинопоиск",
              14,
              () -> {
                if (!launchTvApp("ru.kinopoisk.yandex.tv"))
                  browse(
                      "https://www.kinopoisk.ru/"
                          + (f.link.matches("[0-9]+")
                              ? "film/" + f.link + "/"
                              : "index.php?kp_query=" + query));
              });
          p.add(
              "Lampa",
              14,
              () -> {
                if (!launchTvApp("top.rootu.lampa")) toast("Lampa не установлена");
              });
          p.add("Поиск в RUTUBE", 8, () -> browse("https://rutube.ru/search/?query=" + query));
          p.add(
              "Трейлер на YouTube",
              8,
              () -> browse("https://www.youtube.com/results?search_query=" + query + "%20трейлер"));
          for (int i = 1; i <= 3; i++) {
            final int v = i;
            p.add(
                RATES[v],
                mark(f) == v ? "Выбрано" : "",
                mark(f) == v ? 13 : 12,
                () -> {
                  store.set("rating." + f.id, mark(f) == v ? null : Integer.valueOf(v));
                  refresh();
                });
          }
        });
  }

  boolean launchTvApp(String pkg) {
    Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
    if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
    return i != null && open(i);
  }

  void browse(String s) {
    if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse(s))))
      toast("Нужен браузер или приложение сервиса");
  }

  void widgetMenu() {
    push(
        "Виджеты",
        p -> {
          p.subtitle = "Выберите до четырёх виджетов. Удерживайте OK на виджете для настройки.";
          List<String> shown = store.list("widgets");
          for (int i = 0; i < WIDGETS.length; i++) {
            final int n = i;
            String id = "" + i;
            p.add(
                WIDGETS[i],
                shown.contains(id) ? "На экране" : "",
                WIDGET_ICONS[i],
                () -> widgetOptions(n));
          }
          cycle(
              p,
              "Цвет виджетов",
              "widgetTint",
              0,
              6,
              "Нейтральный",
              "Голубой",
              "Мятный",
              "Лавандовый");
          toggle(p, "Стеклянный фон", "glass", true);
        });
  }

  void widgetOptions(int n) {
    String id = "" + n;
    push(
        WIDGETS[n],
        p -> {
          List<String> shown = store.list("widgets");
          boolean visible = shown.contains(id);
          p.add(
              visible ? "Убрать с экрана" : "Добавить на экран",
              visible ? 12 : 13,
              () -> {
                if (visible) shown.remove(id);
                else if (shown.size() < 4) shown.add(id);
                else {
                  toast("Уберите один из четырёх виджетов");
                  return;
                }
                store.setList("widgets", shown);
                back();
              });
          if (visible && shown.size() > 1)
            p.add(
                "Переместить в начало",
                8,
                () -> {
                  shown.remove(id);
                  shown.add(0, id);
                  store.setList("widgets", shown);
                  back();
                });
          p.add(n == 3 ? "Настроить событие" : "Открыть", WIDGET_ICONS[n], () -> widget(n));
        });
  }

  String widgetLabel(int n) {
    switch (n) {
      case 0:
        Film f = tonight();
        return f == null ? "Каталог фильмов" : f.title;
      case 1:
        return LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM, EEEE", RU));
      case 2:
        return store.text("forecast", "Выбрать город");
      case 3:
        long days =
            store.current.optLong(
                    "day", LocalDate.of(LocalDate.now().getYear() + 1, 1, 1).toEpochDay())
                - LocalDate.now().toEpochDay();
        return days == 0 ? "Сегодня" : days < 0 ? "Уже прошло" : "Осталось " + days + " дн.";
      case 4:
        return playing ? "Идёт воспроизведение" : "Управление плеером";
      default:
        return space;
    }
  }

  void widget(int n) {
    switch (n) {
      case 0:
        cinema();
        break;
      case 1:
        push(
            "Календарь",
            p -> {
              LocalDate now = LocalDate.now();
              p.subtitle = now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", RU));
              for (int d = 0; d < 7; d++) {
                LocalDate day = now.plusDays(d);
                p.add(
                    day.format(DateTimeFormatter.ofPattern("d MMMM", RU)),
                    day.format(DateTimeFormatter.ofPattern("EEEE", RU)),
                    16,
                    () -> event(day));
              }
            });
        break;
      case 2:
        weatherMenu();
        break;
      case 3:
        event(LocalDate.ofEpochDay(store.current.optLong("day", LocalDate.now().toEpochDay())));
        break;
      case 4:
        push(
            "Музыка",
            p -> {
              p.add("Воспроизвести / пауза", 6, () -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
              p.add("Следующий трек", 8, () -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT));
              p.add("Предыдущий трек", 8, () -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
              p.add(
                  "Открыть плеер",
                  14,
                  () -> {
                    if (!open(
                        Intent.makeMainSelectorActivity(
                            Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))) allApps();
                  });
            });
        break;
      default:
        androidPage(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
    }
  }

  void mediaKey(int code) {
    AudioManager m = getSystemService(AudioManager.class);
    if (m != null) {
      m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
      m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }
  }

  void event(LocalDate date) {
    input(
        "Название события",
        store.text("event", "Моё событие"),
        24,
        name -> {
          DatePickerDialog d =
              new DatePickerDialog(
                  this,
                  (v, y, m, day) -> {
                    store.set("event", name);
                    store.set("day", LocalDate.of(y, m + 1, day).toEpochDay());
                    List<String> list = store.list("widgets");
                    if (!list.contains("3") && list.size() < 4) {
                      list.add("3");
                      store.setList("widgets", list);
                    }
                    refresh();
                    toast("Событие сохранено");
                  },
                  date.getYear(),
                  date.getMonthValue() - 1,
                  date.getDayOfMonth());
          d.show();
        });
  }

  void cleanMemory() {
    ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
    if (am != null) {
      String self = getPackageName();
      for (android.content.pm.ApplicationInfo app : getPackageManager().getInstalledApplications(0)) {
        if (!self.equals(app.packageName)) {
          try {
            am.killBackgroundProcesses(app.packageName);
          } catch (SecurityException ignored) {
          }
        }
      }
      System.gc();
      ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
      am.getMemoryInfo(mi);
      long availMb = mi.availMem / (1024L * 1024L);
      toast("ОЗУ очищено · свободно " + availMb + " МБ");
    } else {
      System.gc();
      toast("ОЗУ очищено");
    }
    if (view != null) view.invalidate();
  }

  String ramLabel() {
    ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
    if (am != null) {
      ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
      am.getMemoryInfo(mi);
      long availMb = mi.availMem / (1024L * 1024L);
      return "Очистить ОЗУ · " + availMb + " МБ";
    }
    return "Очистить ОЗУ";
  }
}
