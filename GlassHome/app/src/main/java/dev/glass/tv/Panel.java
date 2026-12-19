package dev.glass.tv;

import java.util.*;

final class Panel {
  interface Builder {
    void fill(Panel panel);
  }

  static final class Item {
    final String label, detail;
    final int icon;
    Runnable action, hold;
    Apps.App app;
    String wall;

    Item(String label, String detail, int icon, Runnable action) {
      this.label = label;
      this.detail = detail;
      this.icon = icon;
      this.action = action;
    }

    Item hold(Runnable h) {
      hold = h;
      return this;
    }
  }

  final ArrayList<Item> items = new ArrayList<>();
  final String title;
  final Builder builder;
  boolean chooser, side, quick;
  int tab = -1;
  int pos, offset, columns = 1;
  String subtitle = "", hint = "OK — выбрать     Назад — вернуться";

  Panel(String title, Builder b) {
    this.title = title;
    builder = b;
    reload();
  }

  void reload() {
    items.clear();
    builder.fill(this);
    if (items.isEmpty()) items.add(new Item("Список пуст", "Нажмите «Назад»", 10, null));
    pos = Math.min(pos, items.size() - 1);
    offset = Math.min(offset, pos / columns);
  }

  Item add(String label, String detail, int icon, Runnable action) {
    Item item = new Item(label, detail, icon, action);
    items.add(item);
    return item;
  }

  Item add(String label, int icon, Runnable action) {
    return add(label, "", icon, action);
  }
}
