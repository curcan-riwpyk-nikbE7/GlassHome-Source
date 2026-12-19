package dev.glass.tv;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.*;
import android.os.StatFs;
import java.text.Collator;
import java.util.*;

final class Apps {
  static final class App {
    String id, label;
    Intent launch;
    Bitmap image;
  }

  static List<App> scan(Context context) {
    PackageManager pm = context.getPackageManager();
    Map<String, App> all = new LinkedHashMap<>();
    for (String category :
        new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
      Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
      for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
        String pkg = info.activityInfo.packageName;
        if (pkg.equals(context.getPackageName())
            || all.containsKey(pkg)
            || !info.activityInfo.exported) continue;
        try {
          App a = new App();
          a.id = pkg;
          a.label = info.loadLabel(pm).toString();
          a.launch =
              new Intent(query)
                  .setClassName(pkg, info.activityInfo.name)
                  .addFlags(
                      Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
          Drawable d = info.loadIcon(pm);
          if (d != null && all.size() < 256) {
            a.image = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 112, 112);
            d.draw(new Canvas(a.image));
          }
          all.put(pkg, a);
        } catch (RuntimeException ignored) {
        }
      }
    }
    List<App> result = new ArrayList<>(all.values());
    Collator col = Collator.getInstance(Library.RU);
    result.sort((a, b) -> col.compare(a.label, b.label));
    return result;
  }

  static String network(Context c) {
    try {
      ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
      NetworkCapabilities n = m.getNetworkCapabilities(m.getActiveNetwork());
      if (n == null) return "Нет сети";
      if (n.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "VPN активен";
      if (n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
      if (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
      return "Сеть подключена";
    } catch (Exception e) {
      return "Нет данных";
    }
  }

  static String space(Context c) {
    StatFs fs = new StatFs(c.getFilesDir().getPath());
    return String.format(
        Library.RU,
        "%.1f из %.1f ГБ свободно",
        fs.getAvailableBytes() / 1073741824d,
        fs.getTotalBytes() / 1073741824d);
  }
}
