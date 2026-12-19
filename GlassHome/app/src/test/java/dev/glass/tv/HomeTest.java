package dev.glass.tv;

import static org.junit.Assert.*;

import android.graphics.*;
import android.os.Looper;
import android.view.KeyEvent;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeTest {
  MainActivity a;

  void key(int k) {
    a.dispatchKeyEvent(new KeyEvent(0, k));
    a.dispatchKeyEvent(new KeyEvent(1, k));
  }

  void shot(String name) throws Exception {
    a.view.opened = -250;
    a.scene.measure(1073741824 + 1280, 1073741824 + 720);
    a.scene.layout(0, 0, 1280, 720);
    Bitmap bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
    a.scene.draw(new Canvas(bmp));
    File folder = new File("build/screenshots");
    folder.mkdirs();
    try (FileOutputStream file = new FileOutputStream(new File(folder, name + ".png"))) {
      bmp.compress(Bitmap.CompressFormat.PNG, 90, file);
    }
  }

  @Test
  public void launcher() throws Exception {
    a = Robolectric.buildActivity(MainActivity.class).setup().get();
    a.scene.queue.submit(() -> {}).get();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(125, a.films.size());
    assertEquals(18, Library.WALLS.length);
    a.menus.clear();
    a.apps = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      Apps.App app = new Apps.App();
      app.id = "com.test.app" + i;
      app.label = "App " + i;
      app.image = a.view.icons[i];
      a.apps.add(app);
    }
    a.choosePins();
    shot("choose");
    key(23);
    for (int i = 0; i < 4; i++) {
      key(20);
      key(23);
    }
    key(22);
    key(23);
    assertEquals(5, a.store.list("pins").size());
    assertEquals(7, a.dock.size());
    shot("main");
    a.quickPanel();
    shot("quick");
    key(4);
    a.allApps();
    shot("apps");
    key(4);
    assertTrue(a.menus.isEmpty());
    key(82);
    assertEquals(0, a.menus.peek().tab);
    shot("settings");
    key(20);
    key(20);
    assertEquals("Обои", a.menus.peek().title);
    key(23);
    key(23);
    shot("loading");
    a.scene.queue.submit(() -> {}).get();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    shot("gallery");
    key(22);
    key(23);
    assertEquals("abstract.jpg", a.store.background());
    assertTrue(a.menus.isEmpty());
    a.store.duplicate("Семья");
    a.applyWall("moon.jpg");
    assertEquals("moon.jpg", a.store.background());
    a.changeProfile(0);
    assertEquals("abstract.jpg", a.store.background());
    a.store.backup();
    a.store.delete();
    assertEquals(1, a.store.profiles.length());
    assertTrue(a.store.restore());
    assertEquals(2, a.store.profiles.length());
    a.widgetOptions(0);
    key(23);
    assertEquals(1, a.widgets.size());
    a.widgetOptions(1);
    key(23);
    a.widgetOptions(2);
    key(23);
    a.widgetOptions(3);
    key(23);
    assertEquals(4, a.widgets.size());
    a.scene.queue.submit(() -> {}).get();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    shot("widgets");
    a.film(a.films.get(0));
    shot("film");
    key(20);
    key(20);
    key(20);
    key(23);
    assertEquals(1, a.mark(a.films.get(0)));
    key(23);
    assertEquals(0, a.mark(a.films.get(0)));
    a.home();
    a.beginMove("controls", 1);
    key(22);
    key(23);
    assertEquals(26, a.top.get(2).icon);
    a.beginMove("clock", 0);
    key(20);
    key(22);
    key(23);
    assertEquals(8, a.store.num("clockX", 0));
    a.startAmbient();
    assertTrue(a.ambient);
    key(4);
    assertFalse(a.ambient);
    a.setSleep(1);
    assertTrue(a.sleepAt > System.currentTimeMillis());
    a.setSleep(0);
    for (int i = 0; i < MainActivity.TABS.length; i++) {
      a.switchTab(i, true);
      assertEquals(i, a.menus.peek().tab);
      assertTrue(a.menus.peek().items.size() > 0);
    }
    a.home();
    a.appActions(a.apps.get(0));
    key(20);
    key(23);
    assertEquals(4, a.store.list("pins").size());
    a.autostart();
    key(20);
    key(23);
    assertEquals("com.test.app0", a.store.text("startup", ""));
    a.starting = a.apps.get(0);
    key(4);
    assertNull(a.starting);
    a.family.menu();
    assertEquals("Родительский контроль", a.menus.peek().title);
    key(4);
    for (String path : Library.WALLS) assertNotNull(path, Scene.read(a, path, 300));
  }

  @Test
  public void familyPreferences() throws Exception {
    MainActivity host = Robolectric.buildActivity(MainActivity.class).setup().get();
    assertFalse(host.family.enabled());
    assertFalse(host.family.protectedApp("example.one"));
    host.getSharedPreferences("family", 0)
        .edit()
        .putString("check", "test")
        .putStringSet("limited", Collections.singleton("example.one"))
        .apply();
    assertTrue(host.family.enabled());
    assertTrue(host.family.protectedApp("example.one"));
    assertFalse(host.family.protectedApp("example.two"));
  }

  @Test
  public void chooserAndRemote() throws Exception {
    a = Robolectric.buildActivity(MainActivity.class).setup().get();
    a.menus.clear();
    a.apps = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      Apps.App app = new Apps.App();
      app.id = "test." + i;
      app.label = "App " + i;
      a.apps.add(app);
    }
    a.choosePins();
    for (int i = 0; i < 33; i++) {
      key(23);
      key(20);
    }
    key(22);
    key(23);
    assertEquals(32, a.store.list("pins").size());
    a.beginMove("pins", 0);
    key(22);
    key(4);
    assertEquals("test.0", a.store.list("pins").get(0));
    a.beginMove("pins", 0);
    key(22);
    key(23);
    assertEquals("test.1", a.store.list("pins").get(0));
    key(82);
    key(22);
    assertFalse(a.menus.peek().side);
    key(21);
    assertTrue(a.menus.peek().side);
    key(4);
    assertTrue(a.menus.isEmpty());
  }
}
