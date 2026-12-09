package cn.youth996.ui.adb;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import cn.youth996.ui.core.YouthAccessibilityService;
import cn.youth996.ui.telemetry.BydTelemetryManager;
import cn.youth996.ui.telemetry.BydVehicleSnapshot;

/**
 * Сторож службы спецвозможностей после холодного старта и quickboot ГУ.
 *
 * Проблема: после включения машины система может записать нашу службу в список включённых, но не
 * привязать её (на загрузке служба игнорируется как «non-encryption-aware», а после quickboot
 * Android 10 «паркует» привязку). Пока служба не подключена, кнопки руля не перехватываются.
 * Перезапись списка и переключение accessibility_enabled такое состояние не лечат.
 *
 * Лечение (проверено в проекте BYDLauncher2 на этой же машине): через ADB запустить отдельную
 * оболочку, которая переживёт смерть нашего процесса: force-stop пакета, затем заново записать
 * список служб (остальные службы сохраняются) и снова открыть приложение. После force-stop
 * система привязывает службу как новую.
 *
 * Ограничитель: две быстрые попытки, дальше не чаще раза в 10 минут; сбрасывается при подключении
 * службы. Если после отправки команды наш процесс жив через 4 с, команда не выполнилась
 * (ADB отвечает пустотой и при успехе, и при неудаче): попытка не засчитывается.
 */
public final class AccessibilityRecovery {

    private static final String TAG = "A11yRecovery";
    private static final String PREFS = "a11y_recovery";
    private static final String KEY_STREAK = "streak";
    private static final String KEY_LAST = "last_at";
    private static final String SERVICE_CLASS = "cn.youth996.ui.core.YouthAccessibilityService";
    private static final String HOME_ACTIVITY = "cn.youth996.ui.core.MainActivity";
    private static final String SCRIPT_LOG = "/data/local/tmp/a11y_recover.log";

    private static final long START_DELAY_MS = 3_000L;
    private static final long CONNECTED_CHECK_MS = 60_000L;
    private static final long ALIVE_CHECK_MS = 4_000L;
    private static final int FAST_ATTEMPTS = 2;
    private static final long SLOW_INTERVAL_MS = 10L * 60_000L;

    private static final AtomicBoolean started = new AtomicBoolean(false);

    private AccessibilityRecovery() {
    }

    /** Запустить сторож (один раз на процесс). Ничего не делает, пока ADB-авторизация не включена. */
    public static void start(Context context) {
        if (context == null || !started.compareAndSet(false, true)) {
            return;
        }
        final Context app = context.getApplicationContext();
        Thread thread = new Thread(() -> loop(app), "A11yRecovery");
        thread.setDaemon(true);
        thread.start();
    }

    /** Служба подключилась: счётчик попыток обнуляется. */
    public static void markBound(Context context) {
        if (context == null) {
            return;
        }
        prefs(context).edit().putInt(KEY_STREAK, 0).putLong(KEY_LAST, 0L).commit();
    }

    private static void loop(Context app) {
        try {
            Thread.sleep(START_DELAY_MS); // ждём, пока поднимется локальный ADB
            int attempt = 0;
            while (true) {
                if (!AdbAuthorizationKeeper.isEnabled(app)) {
                    Thread.sleep(CONNECTED_CHECK_MS);
                    continue;
                }
                if (YouthAccessibilityService.isServiceEnabled()) {
                    attempt = 0;
                    Thread.sleep(CONNECTED_CHECK_MS);
                    continue;
                }
                try {
                    step(app, attempt);
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    Log.w(TAG, "Ошибка восстановления службы спецвозможностей: " + e.getMessage());
                }
                attempt++;
                Thread.sleep(attempt < 3 ? 5_000L : attempt < 10 ? 15_000L : 300_000L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void step(Context app, int attempt) throws Exception {
        boolean listed = isListed(app);
        Log.i(TAG, "Служба спецвозможностей не подключена (попытка " + attempt + "), запись в списке: "
                + (listed ? "есть" : "нет"));
        if (!listed) {
            // записи нет совсем: добавляем её, остальные службы не трогаем
            String current = currentList(app);
            String all = current.isEmpty() ? serviceId(app) : current + ":" + serviceId(app);
            String out = runShell(app, "settings put secure enabled_accessibility_services "
                    + shq(all) + "; settings put secure accessibility_enabled 1; echo A11Y_LIST_OK");
            Log.i(TAG, "Запись службы добавлена в список, ответ ADB: " + (out == null ? "нет" : out.trim()));
            Thread.sleep(3_000L);
            if (YouthAccessibilityService.isServiceEnabled()) {
                return;
            }
            listed = isListed(app);
        }
        if (listed && !YouthAccessibilityService.isServiceEnabled()) {
            recoverByForceStop(app);
        }
    }

    private static void recoverByForceStop(Context app) throws Exception {
        if (isMoving()) {
            Log.i(TAG, "Автомобиль в движении: перезапуск приложения отложен");
            return;
        }
        SharedPreferences p = prefs(app);
        int streak = p.getInt(KEY_STREAK, 0);
        long last = p.getLong(KEY_LAST, 0L);
        long now = System.currentTimeMillis();
        if (streak >= FAST_ATTEMPTS && now - last < SLOW_INTERVAL_MS) {
            Log.i(TAG, "Пропуск: ограничитель (попыток подряд: " + streak + ")");
            return;
        }
        // счётчик сохраняем ДО отправки: после force-stop наш процесс уже не успеет
        p.edit().putInt(KEY_STREAK, streak + 1).putLong(KEY_LAST, now).commit();

        String pkg = app.getPackageName();
        String others = listWithoutOurs(app);
        String withOurs = others.isEmpty() ? serviceId(app) : others + ":" + serviceId(app);
        String script = "am force-stop " + pkg + "; sleep 1; "
                + "settings put secure enabled_accessibility_services " + shq(others) + "; sleep 1; "
                + "settings put secure enabled_accessibility_services " + shq(withOurs) + "; "
                + "settings put secure accessibility_enabled 1; sleep 2; "
                + "am start -n " + pkg + "/" + HOME_ACTIVITY;
        // sh -x пишет ход выполнения в файл: так видно, что именно не сработало
        String command = "setsid nohup sh -x -c " + shq(script) + " >" + SCRIPT_LOG
                + " 2>&1 </dev/null & echo A11Y_RECOVERY_SENT";
        Log.i(TAG, "Перезапуск приложения для привязки службы спецвозможностей (попытка подряд "
                + (streak + 1) + ")");
        String out = runShell(app, command);
        if (out == null) {
            rollback(p, streak, last, "ADB недоступен");
            return;
        }
        Thread.sleep(ALIVE_CHECK_MS);
        // если команда выполнилась, мы уже были бы убиты; раз жив, она не сработала
        rollback(p, streak, last, "процесс жив через " + (ALIVE_CHECK_MS / 1000L)
                + " с, команда не выполнилась (ход выполнения: " + SCRIPT_LOG + ")");
    }

    private static void rollback(SharedPreferences p, int streak, long last, String reason) {
        p.edit().putInt(KEY_STREAK, streak).putLong(KEY_LAST, last).commit();
        Log.w(TAG, "Попытка не засчитана: " + reason);
    }

    private static boolean isMoving() {
        try {
            BydVehicleSnapshot s = BydTelemetryManager.get().getSnapshot();
            return s != null && s.speed != null && s.speed > 3;
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== список служб ====================

    private static String serviceId(Context app) {
        return app.getPackageName() + "/" + SERVICE_CLASS;
    }

    private static String currentList(Context app) {
        String raw = Settings.Secure.getString(app.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return raw == null ? "" : raw.trim();
    }

    private static boolean isOurs(Context app, String entry) {
        ComponentName component = ComponentName.unflattenFromString(entry.trim());
        return component != null
                && component.getPackageName().equals(app.getPackageName())
                && component.getClassName().equals(SERVICE_CLASS);
    }

    private static boolean isListed(Context app) {
        for (String entry : currentList(app).split(":")) {
            if (!entry.trim().isEmpty() && isOurs(app, entry)) {
                return true;
            }
        }
        return false;
    }

    /** Все остальные службы из списка (в том числе чужие, например кнопки руля BYDMate). */
    private static String listWithoutOurs(Context app) {
        List<String> kept = new ArrayList<>();
        for (String entry : currentList(app).split(":")) {
            String e = entry.trim();
            if (!e.isEmpty() && !isOurs(app, e)) {
                kept.add(e);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String e : kept) {
            if (sb.length() > 0) {
                sb.append(':');
            }
            sb.append(e);
        }
        return sb.toString();
    }

    // ==================== ADB ====================

    /** Экранирование строки для оболочки: одинарные кавычки. */
    private static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Выполнить команду через локальный ADB. null — ADB недоступен или команда не прошла. */
    private static String runShell(Context app, String command) throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] result = new String[1];
        try {
            AdbEnhancedClient client = new AdbEnhancedClient(app, "127.0.0.1", 5555);
            client.runShellCommand(command, new AdbEnhancedClient.AdbEnhancedCallback() {
                @Override
                public void onConnectionSuccess() {
                }

                @Override
                public void onConnectionFailed(String error) {
                    latch.countDown();
                }

                @Override
                public void onCommandExecuted(boolean success, String output) {
                    result[0] = success ? (output == null ? "" : output) : null;
                    latch.countDown();
                }

                @Override
                public void onPermissionGranted(String permission) {
                }

                @Override
                public void onPermissionDenied(String permission, String reason) {
                }
            });
        } catch (Exception e) {
            latch.countDown();
        }
        latch.await(15, TimeUnit.SECONDS);
        return result[0];
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
