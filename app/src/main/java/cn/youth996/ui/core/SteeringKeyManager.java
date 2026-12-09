package cn.youth996.ui.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.youth996.ui.service.GlobalBarService;

/**
 * Назначение действий на кнопки руля. Кнопки приходят как обычные нажатия клавиш в службу
 * спецвозможностей (YouthAccessibilityService.onKeyEvent). Одно физическое нажатие может дать
 * несколько кодов клавиш сразу, поэтому при обучении запоминается группа кодов (всё, что пришло
 * в пределах 300 мс), а срабатывание группы ограничивается одним разом за 400 мс.
 * Назначенные кнопки поглощаются (в систему не уходят), остальные проходят как обычно.
 */
public final class SteeringKeyManager {

    private static final String TAG = "SteeringKeys";
    private static final String PREFS = "steering_keys";
    private static final String KEY_ENTRIES = "entries";
    private static final long GROUP_WINDOW_MS = 300L;
    private static final long DEBOUNCE_MS = 400L;

    /** Доступные действия: {идентификатор, название}. Идентификатор — команда GlobalBarService. */
    public static final String[][] ACTIONS = {
            {"climate", "Окно климата"},
            {"seats", "Окно подогрева сидений"},
            {"map", "Карта (окно поверх приложений)"},
            {"tech", "Техпанель BYD"},
            {"music", "Музыка"},
            {"apps", "Все приложения"},
            {"cast", "Проекция экрана"},
            {"desktop", "Рабочий стол"},
            {"home", "Домой"},
            {"back", "Назад"},
            {"recents", "Недавние приложения"},
            // Работают только пока открыто окно климата или подогрева сидений, иначе кнопка
            // ведёт себя как обычно (трек / громкость)
            {"popup_next", "В окне: «вперёд» (обдув + / сиденье водителя)"},
            {"popup_prev", "В окне: «назад» (обдув − / сиденье пассажира)"},
            {"popup_up", "В окне климата: колесо вверх (температура +)"},
            {"popup_down", "В окне климата: колесо вниз (температура −)"},
    };

    /** Одна запись: набор кодов клавиш одной физической кнопки и её действие. */
    public static final class Entry {
        public String action;
        public int[] codes;
        long lastFired;
    }

    public interface LearnListener {
        void onLearned(int[] codes);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable DELIVER = SteeringKeyManager::deliverLearn;
    private static final List<Integer> learnCodes = new ArrayList<>();
    private static LearnListener learnListener;
    private static long learnFirstAt;
    private static Map<Integer, Entry> cache;

    private SteeringKeyManager() {
    }

    // ==================== хранение ====================

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<Entry> entries(Context ctx) {
        List<Entry> result = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY_ENTRIES, "");
        for (String line : raw.split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) {
                continue;
            }
            Entry e = new Entry();
            e.action = line.substring(0, bar);
            String[] parts = line.substring(bar + 1).split(",");
            List<Integer> codes = new ArrayList<>();
            for (String p : parts) {
                try {
                    codes.add(Integer.parseInt(p.trim()));
                } catch (NumberFormatException ignored) {
                    // пропускаем испорченное значение
                }
            }
            if (codes.isEmpty()) {
                continue;
            }
            e.codes = new int[codes.size()];
            for (int i = 0; i < e.codes.length; i++) {
                e.codes[i] = codes.get(i);
            }
            result.add(e);
        }
        return result;
    }

    private static void save(Context ctx, List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(e.action).append('|');
            for (int i = 0; i < e.codes.length; i++) {
                sb.append(i > 0 ? "," : "").append(e.codes[i]);
            }
        }
        prefs(ctx).edit().putString(KEY_ENTRIES, sb.toString()).apply();
        cache = null;
    }

    /** Назначить действие на группу кодов; пересекающиеся старые записи заменяются. */
    public static synchronized void assign(Context ctx, int[] codes, String action) {
        List<Entry> list = entries(ctx);
        List<Entry> kept = new ArrayList<>();
        for (Entry old : list) {
            boolean overlap = false;
            for (int a : old.codes) {
                for (int b : codes) {
                    if (a == b) {
                        overlap = true;
                    }
                }
            }
            if (!overlap) {
                kept.add(old);
            }
        }
        Entry e = new Entry();
        e.action = action;
        e.codes = codes;
        kept.add(e);
        save(ctx, kept);
    }

    public static synchronized void remove(Context ctx, Entry target) {
        List<Entry> list = entries(ctx);
        List<Entry> kept = new ArrayList<>();
        for (Entry e : list) {
            boolean same = e.codes.length == target.codes.length && e.action.equals(target.action);
            if (same) {
                for (int i = 0; i < e.codes.length; i++) {
                    if (e.codes[i] != target.codes[i]) {
                        same = false;
                    }
                }
            }
            if (!same) {
                kept.add(e);
            }
        }
        save(ctx, kept);
    }

    private static synchronized Entry find(Context ctx, int code) {
        if (cache == null) {
            Map<Integer, Entry> map = new HashMap<>();
            for (Entry e : entries(ctx)) {
                for (int c : e.codes) {
                    map.put(c, e);
                }
            }
            cache = map;
        }
        return cache.get(code);
    }

    // ==================== подписи ====================

    public static String actionLabel(String action) {
        for (String[] a : ACTIONS) {
            if (a[0].equals(action)) {
                return a[1];
            }
        }
        return action;
    }

    public static String codesLabel(int[] codes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < codes.length; i++) {
            String name = KeyEvent.keyCodeToString(codes[i]);
            if (name.startsWith("KEYCODE_")) {
                name = name.substring("KEYCODE_".length());
            }
            sb.append(i > 0 ? " + " : "").append(name).append(" (").append(codes[i]).append(')');
        }
        return sb.toString();
    }

    // ==================== обучение ====================

    public static synchronized void startLearn(LearnListener listener) {
        learnCodes.clear();
        learnListener = listener;
    }

    public static synchronized void stopLearn() {
        learnListener = null;
        learnCodes.clear();
        MAIN.removeCallbacks(DELIVER);
    }

    private static synchronized void collectLearn(int code) {
        long now = SystemClock.uptimeMillis();
        if (learnCodes.isEmpty()) {
            learnCodes.add(code);
            learnFirstAt = now;
            MAIN.postDelayed(DELIVER, GROUP_WINDOW_MS);
        } else if (now - learnFirstAt <= GROUP_WINDOW_MS && !learnCodes.contains(code)) {
            learnCodes.add(code);
        }
    }

    private static void deliverLearn() {
        LearnListener listener;
        int[] codes;
        synchronized (SteeringKeyManager.class) {
            listener = learnListener;
            codes = new int[learnCodes.size()];
            for (int i = 0; i < codes.length; i++) {
                codes[i] = learnCodes.get(i);
            }
            learnCodes.clear();
            learnListener = null;
        }
        if (listener != null && codes.length > 0) {
            listener.onLearned(codes);
        }
    }

    // ==================== обработка нажатий ====================

    /** Вызывается из службы спецвозможностей. Возвращает true, если нажатие надо поглотить. */
    public static boolean onKey(Context ctx, KeyEvent event) {
        final int code = event.getKeyCode();
        final boolean firstDown = event.getAction() == KeyEvent.ACTION_DOWN
                && event.getRepeatCount() == 0;
        boolean learning;
        synchronized (SteeringKeyManager.class) {
            learning = learnListener != null;
        }
        if (learning) {
            if (firstDown) {
                collectLearn(code);
            }
            return true; // пока идёт обучение, нажатия в систему не отдаём
        }
        final Entry entry = find(ctx, code);
        // Пока открыто окно климата или сидений, кнопки трека и колесо громкости управляют им.
        // Коды по умолчанию — стандартные клавиши; свои можно назначить в разделе «Кнопки руля».
        final String role = entry != null
                ? (entry.action.startsWith("popup_") ? entry.action : null)
                : defaultPopupRole(code);
        if (role != null) {
            if (!GlobalBarService.popupConsumesKey(role)) {
                return false; // окна нет — кнопка работает как обычно
            }
            if (firstDown) {
                Log.i(TAG, "Кнопка руля в окне: " + role + " (code=" + code + ")");
                MAIN.post(() -> GlobalBarService.popupKey(role));
            }
            return true;
        }
        if (entry == null) {
            return false;
        }
        if (firstDown) {
            long now = SystemClock.uptimeMillis();
            boolean fire;
            synchronized (SteeringKeyManager.class) {
                fire = now - entry.lastFired > DEBOUNCE_MS;
                if (fire) {
                    entry.lastFired = now;
                }
            }
            if (fire) {
                final String action = entry.action;
                final Context app = ctx.getApplicationContext();
                MAIN.post(() -> execute(app, action));
            }
        }
        return true;
    }

    private static String defaultPopupRole(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return "popup_next";
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                return "popup_prev";
            case KeyEvent.KEYCODE_VOLUME_UP:
                return "popup_up";
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return "popup_down";
            default:
                return null;
        }
    }

    private static void execute(Context ctx, String action) {
        Log.i(TAG, "Кнопка руля → " + action);
        if (GlobalBarService.runCommand(action)) {
            return;
        }
        if ("back".equals(action) && YouthAccessibilityService.performBack()) {
            return;
        }
        Toast.makeText(ctx, "Панель не запущена: действие недоступно", Toast.LENGTH_SHORT).show();
    }
}
