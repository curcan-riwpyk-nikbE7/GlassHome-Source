package dev.glass.tv;

import android.graphics.*;
import android.os.*;
import android.service.dreams.DreamService;
import android.widget.*;
import java.util.*;

public final class GlassDream extends DreamService {
  Scene scene;
  TextClock clock;
  Library.Store store;
  Handler handler = new Handler(Looper.getMainLooper());
  int index;
  final Runnable next =
      new Runnable() {
        public void run() {
          if (scene == null) return;
          if (store.yes("dreamSlides", true)) {
            List<String> images = store.list("photos");
            if (!store.yes("mySlides", false) || images.size() < 2)
              images = Arrays.asList(Library.WALLS).subList(0, 15);
            scene.show(images.get(index++ % images.size()));
          }
          if (clock != null) {
            float x = (float) Math.random() * Math.max(0, scene.getWidth() - clock.getWidth());
            float y = (float) Math.random() * Math.max(0, scene.getHeight() - clock.getHeight());
            clock.animate().x(x).y(y).setDuration(1200).start();
          }
          handler.postDelayed(this, 30000);
        }
      };

  @Override
  public void onAttachedToWindow() {
    super.onAttachedToWindow();
    setInteractive(false);
    setFullscreen(true);
    store = new Library.Store(this);
    scene = new Scene(this, () -> {});
    scene.show(store.background());
    scene.active(true);
    if (store.yes("dreamClock", true)) {
      clock = new TextClock(this);
      clock.setTextSize(58);
      clock.setTextColor(Color.WHITE);
      clock.setTypeface(Typeface.create("sans-serif-light", 0));
      clock.setShadowLayer(14, 0, 3, 0x90000000);
      clock.setPadding(45, 34, 45, 34);
      scene.addView(clock, -2, -2);
    }
    setContentView(scene);
    handler.postDelayed(next, 30000);
  }

  @Override
  public void onDetachedFromWindow() {
    handler.removeCallbacks(next);
    if (scene != null) scene.close();
    scene = null;
    super.onDetachedFromWindow();
  }
}
