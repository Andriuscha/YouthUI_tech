package cn.youth996.ui.service;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Всплывающее окно подогрева сидений водителя и пассажира, по виду такое же, как окно климата.
 * Пока окно открыто, кнопка «следующий трек» по кругу переключает обогрев водителя
 * (1 → 2 → выкл), а «предыдущий трек» — обогрев пассажира.
 */
final class SeatHeatPopup {

    /** Всё, что окну нужно от GlobalBarService. */
    interface Host {
        int overlayType();
        /** Текущий уровень обогрева: 0 — выкл, 1 — слабый, 2 — сильный. */
        int level(boolean driver);
        void setLevel(boolean driver, int level);
        /** Вернуться к окну климата. */
        void openClimate();
    }

    private static final String TAG = "SeatHeatPopup";
    private static final long AUTO_HIDE_MS = 12_000L;
    private static final long REFRESH_MS = 1_000L;
    private static final long SEND_DELAY_MS = 350L;
    private static final long HOLD_MS = 4_000L;
    private static final int NONE = Integer.MIN_VALUE;
    private static final int COLOR_PANEL = 0xF2121A22;
    private static final int COLOR_BTN = 0x33FFFFFF;
    private static final int COLOR_BTN_ON = 0xFFE8731A;
    private static final String[] LEVEL_LABELS = {"Выкл", "1", "2"};

    private final Context context;
    private final Host host;
    private final WindowManager windowManager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout root;
    /** Индекс 0 — водитель, 1 — пассажир. */
    private final TextView[] stateText = new TextView[2];
    private final TextView[][] levelBtn = new TextView[2][3];
    private final int[] opt = {NONE, NONE};
    private final long[] optUntil = new long[2];
    private boolean shown;

    private final Runnable hideRunnable = this::hide;
    private final Runnable flushDriver = () -> flush(0);
    private final Runnable flushPassenger = () -> flush(1);
    private final Runnable refreshTicker = new Runnable() {
        @Override
        public void run() {
            if (!shown) {
                return;
            }
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    SeatHeatPopup(Context context, Host host) {
        this.context = context;
        this.host = host;
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean isShown() {
        return shown;
    }

    void toggle() {
        if (shown) {
            hide();
        } else {
            show();
        }
    }

    void show() {
        if (shown) {
            return;
        }
        if (root == null) {
            buildView();
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(380),
                WindowManager.LayoutParams.WRAP_CONTENT,
                host.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.x = dp(12);
        lp.y = dp(56); // над нижней панелью (она 48dp)
        try {
            windowManager.addView(root, lp);
            shown = true;
        } catch (Exception e) {
            Log.e(TAG, "Не удалось показать окно подогрева сидений: " + e.getMessage());
            return;
        }
        refresh();
        touch();
        handler.removeCallbacks(refreshTicker);
        handler.postDelayed(refreshTicker, REFRESH_MS);
    }

    void hide() {
        handler.removeCallbacks(hideRunnable);
        handler.removeCallbacks(refreshTicker);
        handler.removeCallbacks(flushDriver);
        handler.removeCallbacks(flushPassenger);
        opt[0] = NONE;
        opt[1] = NONE;
        if (!shown) {
            return;
        }
        shown = false;
        try {
            windowManager.removeView(root);
        } catch (Exception e) {
            Log.w(TAG, "Ошибка скрытия окна подогрева сидений: " + e.getMessage());
        }
    }

    void refresh() {
        if (!shown || root == null) {
            return;
        }
        for (int i = 0; i < 2; i++) {
            int level = shownLevel(i);
            stateText[i].setText(level == 0 ? "Выкл" : "Уровень " + level);
            stateText[i].setTextColor(level == 0 ? 0x88FFFFFF : Color.WHITE);
            for (int k = 0; k < 3; k++) {
                setOn(levelBtn[i][k], k == level);
            }
        }
    }

    // ==================== кнопки руля ====================

    /** Кнопки трека переключают обогрев; колесо громкости окно не трогает. */
    boolean consumesRole(String role) {
        return "popup_next".equals(role) || "popup_prev".equals(role);
    }

    void onKeyRole(String role) {
        touch();
        if ("popup_next".equals(role)) {
            cycle(0);
        } else if ("popup_prev".equals(role)) {
            cycle(1);
        }
    }

    /** Выкл → 1 → 2 → выкл. */
    private void cycle(int seat) {
        setLevel(seat, (shownLevel(seat) + 1) % 3, false);
    }

    // ==================== состояние ====================

    private int shownLevel(int seat) {
        if (opt[seat] != NONE && SystemClock.uptimeMillis() < optUntil[seat]) {
            return opt[seat];
        }
        opt[seat] = NONE;
        return host.level(seat == 0);
    }

    private void setLevel(int seat, int level, boolean immediate) {
        opt[seat] = level;
        optUntil[seat] = SystemClock.uptimeMillis() + HOLD_MS;
        refresh();
        Runnable flush = seat == 0 ? flushDriver : flushPassenger;
        handler.removeCallbacks(flush);
        if (immediate) {
            flush.run();
        } else {
            handler.postDelayed(flush, SEND_DELAY_MS);
        }
    }

    private void flush(int seat) {
        int level = opt[seat];
        if (level != NONE) {
            host.setLevel(seat == 0, level);
        }
    }

    // ==================== интерфейс ====================

    private void buildView() {
        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(16));
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(COLOR_PANEL);
        panel.setCornerRadius(dp(20));
        panel.setStroke(dp(1), 0x33FFFFFF);
        root.setBackground(panel);
        root.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
                hide();
                return true;
            }
            return false;
        });

        LinearLayout header = row();
        TextView title = new TextView(context);
        title.setText("Подогрев сидений");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(40), 1f));
        TextView close = button("✕", 18, this::hide, false);
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(40)));
        root.addView(header);

        addSeatBlock(0, "Водитель");
        addSeatBlock(1, "Пассажир");

        TextView hint = new TextView(context);
        hint.setText("Кнопки руля: следующий трек — водитель, предыдущий — пассажир "
                + "(выкл → 1 → 2 → выкл)");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(10);
        root.addView(hint, hintLp);

        TextView climate = button("‹  Климат", 16, host::openClimate, true);
        LinearLayout.LayoutParams climateLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        climateLp.topMargin = dp(8);
        root.addView(climate, climateLp);
    }

    private void addSeatBlock(final int seat, String name) {
        LinearLayout head = row();
        TextView label = new TextView(context);
        label.setText(name);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        head.addView(label, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        stateText[seat] = new TextView(context);
        stateText[seat].setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        head.addView(stateText[seat]);
        root.addView(head);

        LinearLayout buttons = row();
        for (int k = 0; k < 3; k++) {
            final int level = k;
            levelBtn[seat][k] = button(LEVEL_LABELS[k], 20, () -> setLevel(seat, level, true), true);
            buttons.addView(levelBtn[seat][k], cell(0, dp(56), 1f));
        }
        root.addView(buttons);
    }

    // ==================== помощники ====================

    private void touch() {
        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, AUTO_HIDE_MS);
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(context);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        r.setLayoutParams(lp);
        return r;
    }

    private LinearLayout.LayoutParams cell(int width, int height, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height, weight);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        return lp;
    }

    private TextView button(String text, float sp, Runnable action, boolean filled) {
        TextView b = new TextView(context);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setGravity(Gravity.CENTER);
        if (filled) {
            b.setBackground(rounded(COLOR_BTN, dp(14)));
        }
        b.setClickable(true);
        b.setOnClickListener(v -> {
            touch();
            action.run();
        });
        b.setOnTouchListener((v, e) -> {
            int a = e.getAction();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setAlpha(0.6f);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(1f);
            }
            return false;
        });
        return b;
    }

    private void setOn(View view, boolean on) {
        view.setBackground(rounded(on ? COLOR_BTN_ON : COLOR_BTN, dp(14)));
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
