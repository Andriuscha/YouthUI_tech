package cn.youth996.ui.service;

import android.content.Context;
import android.graphics.Bitmap;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Всплывающее окно климата поверх любых приложений: крупные кнопки температуры, обдува,
 * направления и обогрева стёкол. Состояние и команды берёт у GlobalBarService (Host), так что
 * работает через ту же службу AcCore, что и климат в нижней панели.
 * Закрывается кнопкой ✕, нажатием вне окна или само через несколько секунд без действий.
 */
final class ClimatePopup {

    /** Всё, что окну нужно от GlobalBarService. */
    interface Host {
        int overlayType();
        boolean isAcOn();
        int temp();
        int minTemp();
        int maxTemp();
        int wind();
        int direction();
        boolean frontDefrost();
        boolean rearDefrost();
        void send(String key, int value);
        void toast(String message);
        Bitmap asset(String path);
        /** Запросить свежее состояние климата у службы. */
        void requestRefresh();
        /** Перейти к окну подогрева сидений. */
        void openSeats();
    }

    private static final String TAG = "ClimatePopup";
    private static final long AUTO_HIDE_MS = 12_000L;
    private static final long REFRESH_MS = 2_000L;
    private static final int COLOR_PANEL = 0xF2121A22;
    private static final int COLOR_BTN = 0x33FFFFFF;
    private static final int COLOR_BTN_ON = 0xFF00A0C4;
    private static final int NONE = Integer.MIN_VALUE;
    /** Пауза после последнего нажатия перед отправкой команды (склейка быстрых нажатий) */
    private static final long SEND_DELAY_MS = 300L;
    /** Сколько показывать выбранное значение, пока машина не подтвердила его */
    private static final long HOLD_MS = 3_500L;

    private final Context context;
    private final Host host;
    private final WindowManager windowManager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout root;
    private TextView tempText;
    private TextView windText;
    private TextView powerBtn;
    private TextView frontBtn;
    private TextView rearBtn;
    private ImageView dirIcon;
    private int shownDirection = -1;
    private boolean shown;
    private int optTemp = NONE;
    private long optTempUntil;
    private int optWind = NONE;
    private long optWindUntil;

    private final Runnable flushTemp = this::sendTemp;
    private final Runnable flushWind = this::sendWind;

    private void sendTemp() {
        if (optTemp != NONE) {
            host.send("temp", optTemp);
        }
    }

    private void sendWind() {
        if (optWind != NONE) {
            host.send("wind", optWind);
        }
    }

    private final Runnable hideRunnable = this::hide;
    private final Runnable refreshTicker = new Runnable() {
        @Override
        public void run() {
            if (!shown) {
                return;
            }
            host.requestRefresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    ClimatePopup(Context context, Host host) {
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
            Log.e(TAG, "Не удалось показать окно климата: " + e.getMessage());
            return;
        }
        refresh();
        host.requestRefresh();
        touch();
        handler.removeCallbacks(refreshTicker);
        handler.postDelayed(refreshTicker, REFRESH_MS);
    }

    void hide() {
        handler.removeCallbacks(hideRunnable);
        handler.removeCallbacks(refreshTicker);
        handler.removeCallbacks(flushTemp);
        handler.removeCallbacks(flushWind);
        optTemp = NONE;
        optWind = NONE;
        if (!shown) {
            return;
        }
        shown = false;
        try {
            windowManager.removeView(root);
        } catch (Exception e) {
            Log.w(TAG, "Ошибка скрытия окна климата: " + e.getMessage());
        }
    }

    /** Перерисовать значения по текущему состоянию климата. */
    void refresh() {
        if (!shown || root == null) {
            return;
        }
        boolean on = host.isAcOn();
        tempText.setText(on ? shownTemp() + "°" : "--");
        tempText.setTextColor(on ? Color.WHITE : 0x88FFFFFF);
        powerBtn.setText(on ? "Вкл" : "Выкл");
        setOn(powerBtn, on);
        setOn(frontBtn, host.frontDefrost());
        setOn(rearBtn, host.rearDefrost());
        windText.setText("Обдув: " + shownWind());
        int dir = host.direction();
        if (dir != shownDirection) {
            Bitmap bmp = host.asset(String.format(Locale.US,
                    "webui/img/navbar/ac_bar_wind_mode_%d.png", dir));
            if (bmp != null) {
                dirIcon.setImageBitmap(bmp);
                shownDirection = dir;
            }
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

        // заголовок
        LinearLayout header = row();
        TextView title = new TextView(context);
        title.setText("Климат");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(40), 1f));
        TextView close = button("✕", 18, this::hide, false);
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(40)));
        root.addView(header);

        // температура
        LinearLayout tempRow = row();
        tempRow.addView(button("−", 30, () -> changeTemp(-1), true), cell(dp(88), dp(60), 0f));
        tempText = new TextView(context);
        tempText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        tempText.setGravity(Gravity.CENTER);
        tempRow.addView(tempText, cell(0, dp(60), 1f));
        tempRow.addView(button("+", 30, () -> changeTemp(1), true), cell(dp(88), dp(60), 0f));
        root.addView(tempRow);

        // питание и обогрев стёкол
        LinearLayout toggles = row();
        powerBtn = button("Выкл", 16, () -> host.send("power", host.isAcOn() ? 0 : 1), true);
        frontBtn = button("Лобовое", 16, () -> host.send("frontDefrost", host.frontDefrost() ? 0 : 1), true);
        rearBtn = button("Заднее", 16, () -> host.send("rearDefrost", host.rearDefrost() ? 0 : 1), true);
        toggles.addView(powerBtn, cell(0, dp(52), 1f));
        toggles.addView(frontBtn, cell(0, dp(52), 1f));
        toggles.addView(rearBtn, cell(0, dp(52), 1f));
        root.addView(toggles);

        // обдув
        LinearLayout windRow = row();
        windRow.addView(button("−", 26, () -> changeWind(-1), true), cell(dp(88), dp(52), 0f));
        windText = new TextView(context);
        windText.setTextColor(Color.WHITE);
        windText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        windText.setGravity(Gravity.CENTER);
        windRow.addView(windText, cell(0, dp(52), 1f));
        windRow.addView(button("+", 26, () -> changeWind(1), true), cell(dp(88), dp(52), 0f));
        root.addView(windRow);

        // направление обдува (переключает по кругу)
        LinearLayout dirRow = new LinearLayout(context);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirRow.setGravity(Gravity.CENTER);
        dirRow.setBackground(rounded(COLOR_BTN, dp(14)));
        dirRow.setClickable(true);
        dirRow.setOnClickListener(v -> {
            touch();
            int d = host.direction();
            host.send("mode", d >= 1 && d < 7 ? d + 1 : 1);
        });
        dirIcon = new ImageView(context);
        dirRow.addView(dirIcon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView dirLabel = new TextView(context);
        dirLabel.setText("  Направление обдува");
        dirLabel.setTextColor(Color.WHITE);
        dirLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        dirRow.addView(dirLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams dirLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        dirLp.topMargin = dp(8);
        root.addView(dirRow, dirLp);

        // переход к подогреву сидений
        TextView seats = button("Подогрев сидений  ›", 16, host::openSeats, true);
        LinearLayout.LayoutParams seatsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        seatsLp.topMargin = dp(8);
        root.addView(seats, seatsLp);
    }

    // ==================== кнопки руля ====================

    /** Кнопки трека меняют скорость обдува, колесо громкости — температуру. */
    boolean consumesRole(String role) {
        return "popup_next".equals(role) || "popup_prev".equals(role)
                || "popup_up".equals(role) || "popup_down".equals(role);
    }

    void onKeyRole(String role) {
        touch();
        if ("popup_next".equals(role)) {
            changeWind(1);
        } else if ("popup_prev".equals(role)) {
            changeWind(-1);
        } else if ("popup_up".equals(role)) {
            changeTemp(1);
        } else if ("popup_down".equals(role)) {
            changeTemp(-1);
        }
    }

    /** Температура с учётом только что выбранного, но ещё не подтверждённого значения. */
    private int shownTemp() {
        if (optTemp != NONE && SystemClock.uptimeMillis() < optTempUntil) {
            return optTemp;
        }
        optTemp = NONE;
        return host.temp();
    }

    private int shownWind() {
        if (optWind != NONE && SystemClock.uptimeMillis() < optWindUntil) {
            return optWind;
        }
        optWind = NONE;
        return host.wind();
    }

    private void changeTemp(int delta) {
        if (!host.isAcOn()) {
            host.toast("Сначала включите климат");
            return;
        }
        int next = shownTemp() + delta;
        if (next < host.minTemp()) {
            host.toast("Достигнута минимальная температура");
        } else if (next > host.maxTemp()) {
            host.toast("Достигнута максимальная температура");
        } else {
            // показываем сразу, а команду шлём после короткой паузы: быстрые нажатия склеиваются
            optTemp = next;
            optTempUntil = SystemClock.uptimeMillis() + HOLD_MS;
            refresh();
            handler.removeCallbacks(flushTemp);
            handler.postDelayed(flushTemp, SEND_DELAY_MS);
        }
    }

    private void changeWind(int delta) {
        int next = shownWind() + delta;
        if (next < 0) {
            host.toast("Обдув уже выключен");
        } else if (next > 7) {
            host.toast("Достигнута максимальная скорость обдува");
        } else {
            optWind = next;
            optWindUntil = SystemClock.uptimeMillis() + HOLD_MS;
            refresh();
            handler.removeCallbacks(flushWind);
            handler.postDelayed(flushWind, SEND_DELAY_MS);
        }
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
