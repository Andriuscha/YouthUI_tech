package cn.youth996.ui.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Настройки нижних карточек рабочего стола:
 *   - общая видимость полосы карточек
 *   - высота карточек (64..160 dp), общий масштаб ширины (75..150 %),
 *     индивидуальная ширина каждой карточки (0 = авто по масштабу)
 *   - скругление, прозрачность, тень
 *   - включённость каждой карточки и выбор выводимой информации
 */
public final class CardPreferences {

    public static final String PREFS_NAME = "cards_settings";
    public static final String BASIC_PREFS_NAME = "basic_settings";
    public static final String KEY_TIRE_VISIBLE_BASIC = "tire_card_visible";

    // Идентификаторы карточек
    public static final String CARD_NAV = "navigation";
    public static final String CARD_MUSIC = "music";
    public static final String CARD_VEHICLE = "vehicle_control";
    public static final String CARD_TIRE = "tire_pressure";
    public static final String CARD_TECH = "tech_info";
    public static final String CARD_APPS = "frequent_apps";

    public static final List<String> ALL_CARD_IDS = Collections.unmodifiableList(Arrays.asList(
            CARD_NAV, CARD_MUSIC, CARD_VEHICLE, CARD_TIRE, CARD_TECH, CARD_APPS
    ));

    // Общие ключи стиля и размеров
    public static final String KEY_SHOW_CARDS = "show_cards";
    public static final String KEY_CARD_HEIGHT_DP = "card_height_dp";
    public static final String KEY_CARD_WIDTH_SCALE = "card_width_scale";
    public static final String KEY_CARD_CORNER_RADIUS = "card_corner_radius";
    public static final String KEY_CARD_ALPHA = "card_alpha";
    /** Абсолютная непрозрачность карточек, % (100 = полностью непрозрачные) */
    public static final String KEY_CARD_OPACITY = "card_opacity";
    /** Абсолютная непрозрачность нижней панели, %; пока не задана — прежний вид */
    public static final String KEY_TASKBAR_OPACITY = "taskbar_opacity";
    public static final int MIN_OPACITY_PCT = 5;
    public static final String KEY_CARD_SHADOW = "card_shadow";

    // Ключи содержимого карточек
    private static final String KEY_NAV_SHORTCUTS = "nav_show_shortcuts";
    private static final String KEY_MUSIC_COVER = "music_show_cover";
    private static final String KEY_MUSIC_CONTROLS = "music_show_controls";
    private static final String KEY_VC_LOCK = "vc_show_lock";
    private static final String KEY_VC_TRUNK = "vc_show_trunk";
    private static final String KEY_VC_METRIC_1 = "vc_extra_metric_1";
    private static final String KEY_VC_METRIC_2 = "vc_extra_metric_2";
    private static final String KEY_TIRE_SHOW_TEMP = "tire_show_temp";
    private static final String KEY_TIRE_UNIT_KPA = "tire_unit_kpa";
    private static final String KEY_TECH_CARD_METRICS = "tech_card_metrics";
    private static final String KEY_APPS_LABELS = "apps_show_labels";

    public static final int DEFAULT_HEIGHT_DP = 100;
    public static final int MIN_HEIGHT_DP = 64;
    public static final int MAX_HEIGHT_DP = 160;

    public static final int DEFAULT_WIDTH_SCALE = 100;
    public static final int MIN_WIDTH_SCALE = 75;
    public static final int MAX_WIDTH_SCALE = 150;

    public static final List<String> DEFAULT_TECH_CARD_METRICS = Collections.unmodifiableList(Arrays.asList(
            "soc_remain_kwh",
            "battery_power_kw",
            "instant_elec_con",
            "temp_in_out"
    ));

    private CardPreferences() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getCardTitle(String cardId) {
        if (CARD_NAV.equals(cardId)) return "Навигация";
        if (CARD_MUSIC.equals(cardId)) return "Музыка";
        if (CARD_VEHICLE.equals(cardId)) return "Управление авто";
        if (CARD_TIRE.equals(cardId)) return "Давление в шинах";
        if (CARD_TECH.equals(cardId)) return "Авто-телеметрия";
        if (CARD_APPS.equals(cardId)) return "Избранные приложения";
        return cardId;
    }

    public static int getDefaultCardWidthDp(String cardId) {
        if (CARD_NAV.equals(cardId)) return 220;
        if (CARD_MUSIC.equals(cardId)) return 280;
        if (CARD_VEHICLE.equals(cardId)) return 240;
        if (CARD_TIRE.equals(cardId)) return 248;
        if (CARD_TECH.equals(cardId)) return 260;
        if (CARD_APPS.equals(cardId)) return 320;
        return 240;
    }

    public static boolean isShowCards(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHOW_CARDS, true);
    }

    public static void setShowCards(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_CARDS, show).apply();
    }

    /** Высота карточек в dp (64..160). 0 означает авто-расчёт от экрана, по умолчанию 100dp. */
    public static int getCardHeightDp(Context ctx) {
        int val = prefs(ctx).getInt(KEY_CARD_HEIGHT_DP, 0);
        if (val <= 0) {
            float density = ctx.getResources().getDisplayMetrics().density;
            float screenHeightDp = ctx.getResources().getDisplayMetrics().heightPixels / density;
            int autoDp = Math.round(screenHeightDp * 0.13f);
            return Math.max(76, Math.min(DEFAULT_HEIGHT_DP, autoDp));
        }
        return clamp(val, MIN_HEIGHT_DP, MAX_HEIGHT_DP);
    }

    public static boolean isCustomHeightSet(Context ctx) {
        return prefs(ctx).getInt(KEY_CARD_HEIGHT_DP, 0) > 0;
    }

    public static void setCardHeightDp(Context ctx, int heightDp) {
        prefs(ctx).edit().putInt(KEY_CARD_HEIGHT_DP, clamp(heightDp, MIN_HEIGHT_DP, MAX_HEIGHT_DP)).apply();
    }

    public static int getCardWidthScalePct(Context ctx) {
        return clamp(prefs(ctx).getInt(KEY_CARD_WIDTH_SCALE, DEFAULT_WIDTH_SCALE),
                MIN_WIDTH_SCALE, MAX_WIDTH_SCALE);
    }

    public static void setCardWidthScalePct(Context ctx, int scalePct) {
        prefs(ctx).edit().putInt(KEY_CARD_WIDTH_SCALE, clamp(scalePct, MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)).apply();
    }

    public static int getCardCornerRadiusDp(Context ctx) {
        return clamp(prefs(ctx).getInt(KEY_CARD_CORNER_RADIUS, 16), 0, 30);
    }

    public static void setCardCornerRadiusDp(Context ctx, int radiusDp) {
        prefs(ctx).edit().putInt(KEY_CARD_CORNER_RADIUS, clamp(radiusDp, 0, 30)).apply();
    }

    /**
     * Непрозрачность карточек в процентах. Раньше значение умножалось на прозрачность цвета
     * темы (в тёмной теме она 40%), поэтому даже «100%» оставалось полупрозрачным. Теперь число
     * означает реальную непрозрачность; старое значение один раз пересчитывается так, чтобы вид
     * карточек не изменился.
     */
    public static int getCardAlphaPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p.contains(KEY_CARD_OPACITY)) {
            return clamp(p.getInt(KEY_CARD_OPACITY, 100), MIN_OPACITY_PCT, 100);
        }
        int legacy = p.getInt(KEY_CARD_ALPHA, 85);
        return clamp(Math.round(legacy * themeCardBasePct(ctx) / 100f), MIN_OPACITY_PCT, 100);
    }

    public static void setCardAlphaPct(Context ctx, int alphaPct) {
        prefs(ctx).edit().putInt(KEY_CARD_OPACITY, clamp(alphaPct, MIN_OPACITY_PCT, 100)).apply();
    }

    /** Значение «по умолчанию» (прежний вид карточек) */
    public static int defaultCardAlphaPct(Context ctx) {
        return clamp(Math.round(85 * themeCardBasePct(ctx) / 100f), MIN_OPACITY_PCT, 100);
    }

    /** Непрозрачность цвета карточки в текущей теме, % */
    private static int themeCardBasePct(Context ctx) {
        int a = Color.alpha(ContextCompat.getColor(ctx, cn.youth996.ui.R.color.card_gradient_center_night));
        return Math.max(1, Math.round(a * 100f / 255f));
    }

    /** Непрозрачность нижней панели, %; -1 — пользователь ничего не задавал (прежний вид) */
    public static int getTaskbarOpacityPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains(KEY_TASKBAR_OPACITY)
                ? clamp(p.getInt(KEY_TASKBAR_OPACITY, 100), MIN_OPACITY_PCT, 100) : -1;
    }

    public static void setTaskbarOpacityPct(Context ctx, int pct) {
        prefs(ctx).edit().putInt(KEY_TASKBAR_OPACITY, clamp(pct, MIN_OPACITY_PCT, 100)).apply();
    }

    public static void clearTaskbarOpacity(Context ctx) {
        prefs(ctx).edit().remove(KEY_TASKBAR_OPACITY).apply();
    }

    /** Значение для ползунка: заданное или прежнее (прозрачность цвета панели рабочего стола) */
    public static int taskbarOpacityPctForSlider(Context ctx) {
        int v = getTaskbarOpacityPct(ctx);
        if (v >= 0) {
            return v;
        }
        int a = Color.alpha(ContextCompat.getColor(ctx,
                cn.youth996.ui.R.color.taskbar_gradient_center_night));
        return clamp(Math.round(a * 100f / 255f), MIN_OPACITY_PCT, 100);
    }

    public static boolean isCardShadow(Context ctx) {
        return prefs(ctx).getBoolean(KEY_CARD_SHADOW, true);
    }

    public static void setCardShadow(Context ctx, boolean shadow) {
        prefs(ctx).edit().putBoolean(KEY_CARD_SHADOW, shadow).apply();
    }

    public static boolean isCardEnabled(Context ctx, String cardId) {
        if (CARD_TIRE.equals(cardId)) {
            SharedPreferences sp = prefs(ctx);
            if (sp.contains("enabled_" + cardId)) {
                return sp.getBoolean("enabled_" + cardId, true);
            }
            return ctx.getSharedPreferences(BASIC_PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_TIRE_VISIBLE_BASIC, true);
        }
        return prefs(ctx).getBoolean("enabled_" + cardId, true);
    }

    public static void setCardEnabled(Context ctx, String cardId, boolean enabled) {
        prefs(ctx).edit().putBoolean("enabled_" + cardId, enabled).apply();
        if (CARD_TIRE.equals(cardId)) {
            ctx.getSharedPreferences(BASIC_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_TIRE_VISIBLE_BASIC, enabled).apply();
        }
    }

    /** Индивидуальная ширина в dp; 0 = авто (базовая * общий масштаб). */
    public static int getCustomCardWidthDp(Context ctx, String cardId) {
        return prefs(ctx).getInt("width_dp_" + cardId, 0);
    }

    public static void setCustomCardWidthDp(Context ctx, String cardId, int widthDp) {
        prefs(ctx).edit().putInt("width_dp_" + cardId, widthDp <= 0 ? 0 : clamp(widthDp, 130, 520)).apply();
    }

    public static int getEffectiveCardWidthDp(Context ctx, String cardId) {
        int custom = getCustomCardWidthDp(ctx, cardId);
        if (custom > 0) {
            return custom;
        }
        int base = getDefaultCardWidthDp(cardId);
        return Math.round(base * (getCardWidthScalePct(ctx) / 100f));
    }

    // ---- Настройки контента карточек ----

    public static boolean isNavShowShortcuts(Context ctx) {
        return prefs(ctx).getBoolean(KEY_NAV_SHORTCUTS, true);
    }

    public static void setNavShowShortcuts(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_NAV_SHORTCUTS, show).apply();
    }

    public static boolean isMusicShowCover(Context ctx) {
        return prefs(ctx).getBoolean(KEY_MUSIC_COVER, true);
    }

    public static void setMusicShowCover(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_MUSIC_COVER, show).apply();
    }

    public static boolean isMusicShowControls(Context ctx) {
        return prefs(ctx).getBoolean(KEY_MUSIC_CONTROLS, true);
    }

    public static void setMusicShowControls(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_MUSIC_CONTROLS, show).apply();
    }

    public static boolean isVehicleShowLock(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VC_LOCK, true);
    }

    public static void setVehicleShowLock(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_VC_LOCK, show).apply();
    }

    public static boolean isVehicleShowTrunk(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VC_TRUNK, true);
    }

    public static void setVehicleShowTrunk(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_VC_TRUNK, show).apply();
    }

    public static String getVehicleExtraMetric1(Context ctx) {
        return prefs(ctx).getString(KEY_VC_METRIC_1, "voltage_12v");
    }

    public static void setVehicleExtraMetric1(Context ctx, String metricId) {
        prefs(ctx).edit().putString(KEY_VC_METRIC_1, metricId == null ? "" : metricId).apply();
    }

    public static String getVehicleExtraMetric2(Context ctx) {
        return prefs(ctx).getString(KEY_VC_METRIC_2, "temp_in_out");
    }

    public static void setVehicleExtraMetric2(Context ctx, String metricId) {
        prefs(ctx).edit().putString(KEY_VC_METRIC_2, metricId == null ? "" : metricId).apply();
    }

    public static boolean isTireShowTemp(Context ctx) {
        return prefs(ctx).getBoolean(KEY_TIRE_SHOW_TEMP, true);
    }

    public static void setTireShowTemp(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_TIRE_SHOW_TEMP, show).apply();
    }

    public static boolean isTireUnitKpa(Context ctx) {
        return prefs(ctx).getBoolean(KEY_TIRE_UNIT_KPA, false);
    }

    public static void setTireUnitKpa(Context ctx, boolean kpa) {
        prefs(ctx).edit().putBoolean(KEY_TIRE_UNIT_KPA, kpa).apply();
    }

    public static boolean isAppsShowLabels(Context ctx) {
        return prefs(ctx).getBoolean(KEY_APPS_LABELS, true);
    }

    public static void setAppsShowLabels(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_APPS_LABELS, show).apply();
    }

    public static List<String> getTechCardMetrics(Context ctx) {
        String raw = prefs(ctx).getString(KEY_TECH_CARD_METRICS, null);
        if (raw == null) {
            return new ArrayList<>(DEFAULT_TECH_CARD_METRICS);
        }
        if (raw.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String[] parts = raw.split(",");
        List<String> list = new ArrayList<>();
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                list.add(trimmed);
            }
        }
        return list;
    }

    public static void setTechCardMetrics(Context ctx, List<String> metricIds) {
        String joined = (metricIds == null || metricIds.isEmpty()) ? "" : TextUtils.join(",", metricIds);
        prefs(ctx).edit().putString(KEY_TECH_CARD_METRICS, joined).apply();
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        return Math.min(v, max);
    }
}
