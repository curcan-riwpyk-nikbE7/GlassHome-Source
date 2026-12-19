package dev.glass.tv;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.*;
import android.util.Base64;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** A local gate only for launches initiated by Glass Home. Other launchers are unaffected. */
final class FamilyLock {
  private final MainActivity host;
  private final SharedPreferences prefs;
  private int attempts;
  private long blockedUntil;
  private boolean busy;

  FamilyLock(MainActivity a) {
    host = a;
    prefs = a.getSharedPreferences("family", 0);
  }

  Panel screen;

  void pause() {
    if (screen != null && host.menus.contains(screen)) {
      host.menus.clear();
      host.refresh();
    }
    screen = null;
  }

  boolean enabled() {
    return prefs.contains("check");
  }

  boolean protectedApp(String pkg) {
    return enabled() && prefs.getStringSet("limited", Collections.emptySet()).contains(pkg);
  }

  static byte[] derive(char[] pin, byte[] salt) throws GeneralSecurityException {
    PBEKeySpec spec = new PBEKeySpec(pin, salt, 120000, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } finally {
      spec.clearPassword();
      Arrays.fill(pin, '\0');
    }
  }

  void input(String title, Consumer<char[]> action) {
    EditText box = new EditText(host);
    box.setPadding(42, 22, 42, 22);
    box.setHint("От 4 до 8 цифр");
    box.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
    box.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    box.setSingleLine();
    box.setSaveEnabled(false);
    box.setImeOptions(EditorInfo.IME_ACTION_DONE);
    box.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
    AlertDialog d =
        new AlertDialog.Builder(host)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(
                "OK",
                (dialog, which) -> {
                  Editable text = box.getText();
                  char[] pin = new char[text.length()];
                  text.getChars(0, pin.length, pin, 0);
                  text.clear();
                  if (pin.length < 4) {
                    host.toast("Нужно от 4 до 8 цифр");
                    return;
                  }
                  action.accept(pin);
                })
            .setNegativeButton("Отмена", null)
            .create();
    d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    d.setOnDismissListener(
        q -> {
          box.getText().clear();
          host.immersive();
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

  private void run(char[] pin, boolean set, Runnable accepted) {
    if (busy) return;
    busy = true;
    host.worker.execute(
        () -> {
          boolean match = false, error = false;
          try {
            byte[] salt;
            if (set) {
              salt = new byte[16];
              new SecureRandom().nextBytes(salt);
            } else salt = Base64.decode(prefs.getString("salt", ""), Base64.NO_WRAP);
            byte[] test = derive(pin, salt);
            if (set) {
              match =
                  prefs
                      .edit()
                      .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                      .putString("check", Base64.encodeToString(test, Base64.NO_WRAP))
                      .commit();
              error = !match;
            } else
              match =
                  MessageDigest.isEqual(
                      test, Base64.decode(prefs.getString("check", ""), Base64.NO_WRAP));
          } catch (Exception e) {
            error = true;
          }
          final boolean ok = match, failed = error;
          host.runOnUiThread(
              () -> {
                busy = false;
                if (!host.active || host.isDestroyed()) return;
                if (failed) {
                  host.toast("Не удалось проверить PIN");
                  return;
                }
                if (ok) {
                  attempts = 0;
                  accepted.run();
                } else if (++attempts >= 5) {
                  attempts = 0;
                  blockedUntil = SystemClock.elapsedRealtime() + 30000;
                  host.toast("Повторите через 30 секунд");
                } else host.toast("Неверный PIN");
              });
        });
  }

  void verify(Runnable allow) {
    if (!enabled()) {
      allow.run();
      return;
    }
    if (blockedUntil > SystemClock.elapsedRealtime()) {
      host.toast("Подождите 30 секунд");
      return;
    }
    if (!busy) input("PIN родительского контроля Glass Home Local", pin -> run(pin, false, allow));
  }

  void create(Runnable after) {
    input(
        "Задайте отдельный PIN для Glass Home Local",
        first ->
            input(
                "Повторите новый PIN",
                second -> {
                  boolean same = Arrays.equals(first, second);
                  Arrays.fill(first, '\0');
                  if (same) run(second, true, after);
                  else {
                    Arrays.fill(second, '\0');
                    host.toast("PIN не совпал");
                  }
                }));
  }

  void menu() {
    if (enabled()) verify(this::configure);
    else
      host.push(
          "Родительский контроль",
          p -> {
            p.subtitle =
                "PIN действует для всех профилей, только при запуске из этого лаунчера. Другие"
                    + " оболочки телевизора могут открывать приложения отдельно.";
            p.add(
                "Задать PIN",
                3,
                () ->
                    create(
                        () -> {
                          host.back();
                          configure();
                        }));
          });
  }

  void configure() {
    host.push(
        "Родительский контроль",
        p -> {
          p.subtitle =
              "Отметьте приложения, для которых нужно запрашивать PIN. Ограничения действуют только"
                  + " внутри Glass Home Local.";
          p.add("Изменить PIN", 3, () -> create(() -> host.toast("PIN изменён")));
          p.add(
              "Выключить защиту",
              12,
              () ->
                  host.confirm(
                      "Выключить защиту?",
                      "PIN и список защищённых приложений будут удалены.",
                      () -> {
                        prefs.edit().clear().apply();
                        host.back();
                      }));
          for (Apps.App app : host.apps) {
            boolean lock = protectedApp(app.id);
            p.add(
                app.label,
                lock ? "Защищено" : "",
                lock ? 13 : 12,
                () -> {
                  Set<String> selected =
                      new HashSet<>(prefs.getStringSet("limited", Collections.emptySet()));
                  if (lock) selected.remove(app.id);
                  else selected.add(app.id);
                  prefs.edit().putStringSet("limited", selected).apply();
                  host.refresh();
                });
          }
        });
    screen = host.menus.peek();
  }
}
