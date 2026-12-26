package com.aetherdeck.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Prefs {
    private static final String NAME = "aetherdeck_prefs";

    private static final String KEY_INIT_PINNED = "init_pinned_v1";
    private static final String KEY_PINNED = "pinned";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_GRID_COLUMNS = "grid_columns";
    private static final String KEY_TILE_SIZE = "tile_size";
    private static final String KEY_THEME_BG = "theme_bg";
    private static final String KEY_SHOW_CLOCK = "show_clock";
    private static final String KEY_SHOW_RAM = "show_ram";
    private static final String KEY_SHOW_LABELS = "show_labels";
    private static final String KEY_SHOW_ALL_HOME = "show_all_home";
    private static final String KEY_ANIM_SCALE = "anim_scale";
    private static final String KEY_FONT_SCALE = "font_scale";
    private static final String KEY_LANGUAGE = "language";
    private static final String KEY_TV_PENDING_FREEZE = "tv_pending_freeze";

    private static final int INITIAL_PIN_COUNT = 5;

    public static final String[] LANG_VALUES = {
            LocaleHelper.LANG_SYSTEM,
            LocaleHelper.LANG_EN,
            LocaleHelper.LANG_RU
    };

    public static final int[] LANG_NAME_RES = {
            R.string.lang_system,
            R.string.lang_en,
            R.string.lang_ru
    };

    public static final int[] THEME_NAME_RES = {
            R.string.theme_graphite,
            R.string.theme_night,
            R.string.theme_oled,
            R.string.theme_warm
    };

    private static final int[] THEME_TOP_COLORS = {
            Color.parseColor("#11151D"),
            Color.parseColor("#0D1526"),
            Color.parseColor("#000000"),
            Color.parseColor("#191614")
    };

    private static final int[] THEME_BOTTOM_COLORS = {
            Color.parseColor("#07090D"),
            Color.parseColor("#05080F"),
            Color.parseColor("#000000"),
            Color.parseColor("#0B0A09")
    };

    public static final int[] FONT_SCALE_NAME_RES = {
            R.string.font_small,
            R.string.font_normal,
            R.string.font_large,
            R.string.font_xlarge
    };

    private static final float[] FONT_SCALE_VALUES = {
            0.85f,
            1.0f,
            1.15f,
            1.30f
    };

    public static final int[] TILE_SIZE_NAME_RES = {
            R.string.tile_compact,
            R.string.tile_medium,
            R.string.tile_large
    };

    public static final String[] ANIM_SCALE_VALUES = {"0", "0.5", "1"};
    public static final int[] ANIM_SCALE_NAME_RES = {
            R.string.anim_off,
            R.string.anim_05,
            R.string.anim_10
    };

    private final SharedPreferences sp;

    public Prefs(Context context) {
        this.sp = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_INIT_PINNED, false)) {
            seedDefaultPinned(context);
        }
    }

    public static String readLanguage(Context context) {
        SharedPreferences sp = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        return sp.getString(KEY_LANGUAGE, LocaleHelper.LANG_SYSTEM);
    }

    private void seedDefaultPinned(Context context) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        List<String> defaults = new ArrayList<>();
        try {
            Intent leanback = new Intent(Intent.ACTION_MAIN);
            leanback.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(leanback, 0);
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (selfPkg.equals(pkg) || defaults.contains(pkg)) continue;
                    defaults.add(pkg);
                    if (defaults.size() >= INITIAL_PIN_COUNT) break;
                }
            }
        } catch (Exception ignored) {
        }
        sp.edit()
                .putString(KEY_PINNED, join(defaults))
                .putBoolean(KEY_INIT_PINNED, true)
                .apply();
    }

    public String getLanguage() {
        return sp.getString(KEY_LANGUAGE, LocaleHelper.LANG_SYSTEM);
    }

    public void setLanguage(String lang) {
        sp.edit().putString(KEY_LANGUAGE, lang).apply();
    }

    public String getLanguageLabel(Context context) {
        String cur = getLanguage();
        for (int i = 0; i < LANG_VALUES.length; i++) {
            if (LANG_VALUES[i].equals(cur)) {
                return context.getString(LANG_NAME_RES[i]);
            }
        }
        return context.getString(R.string.lang_system);
    }

    public List<String> getPinned() {
        return splitList(sp.getString(KEY_PINNED, ""));
    }

    public void setPinned(List<String> list) {
        sp.edit().putString(KEY_PINNED, join(list)).apply();
    }

    public boolean isPinned(String pkg) {
        return getPinned().contains(pkg);
    }

    public void togglePinned(String pkg) {
        List<String> list = getPinned();
        if (list.contains(pkg)) {
            list.remove(pkg);
        } else {
            list.add(pkg);
        }
        setPinned(list);
    }

    public void movePinned(String pkg, int delta) {
        List<String> list = getPinned();
        int idx = list.indexOf(pkg);
        if (idx < 0) return;
        int target = idx + delta;
        if (target < 0 || target >= list.size()) return;
        list.remove(idx);
        list.add(target, pkg);
        setPinned(list);
    }

    public Set<String> getHidden() {
        return new LinkedHashSet<>(splitList(sp.getString(KEY_HIDDEN, "")));
    }

    public void setHidden(Set<String> set) {
        sp.edit().putString(KEY_HIDDEN, join(new ArrayList<>(set))).apply();
    }

    public void hide(String pkg) {
        Set<String> set = getHidden();
        set.add(pkg);
        setHidden(set);
        List<String> pinned = getPinned();
        if (pinned.remove(pkg)) {
            setPinned(pinned);
        }
    }

    public void unhide(String pkg) {
        Set<String> set = getHidden();
        if (set.remove(pkg)) {
            setHidden(set);
        }
    }

    public int getGridColumns() {
        int cols = sp.getInt(KEY_GRID_COLUMNS, 5);
        return (cols < 4 || cols > 6) ? 5 : cols;
    }

    public void setGridColumns(int cols) {
        sp.edit().putInt(KEY_GRID_COLUMNS, cols).apply();
    }

    public int getTileSize() {
        int s = sp.getInt(KEY_TILE_SIZE, 1);
        return (s < 0 || s >= TILE_SIZE_NAME_RES.length) ? 1 : s;
    }

    public void setTileSize(int size) {
        sp.edit().putInt(KEY_TILE_SIZE, size).apply();
    }

    public String getTileSizeLabel(Context context) {
        return context.getString(TILE_SIZE_NAME_RES[getTileSize()]);
    }

    public int getThemeBgIndex() {
        int t = sp.getInt(KEY_THEME_BG, 0);
        return (t < 0 || t >= THEME_TOP_COLORS.length) ? 0 : t;
    }

    public String getThemeLabel(Context context) {
        return context.getString(THEME_NAME_RES[getThemeBgIndex()]);
    }

    public GradientDrawable getThemeBgDrawable() {
        int idx = getThemeBgIndex();
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{THEME_TOP_COLORS[idx], THEME_BOTTOM_COLORS[idx]});
    }

    public void setThemeBgIndex(int idx) {
        sp.edit().putInt(KEY_THEME_BG, idx).apply();
    }

    public int getFontScaleIndex() {
        int idx = sp.getInt(KEY_FONT_SCALE, 1);
        return (idx < 0 || idx >= FONT_SCALE_VALUES.length) ? 1 : idx;
    }

    public float getFontScale() {
        return FONT_SCALE_VALUES[getFontScaleIndex()];
    }

    public String getFontScaleLabel(Context context) {
        return context.getString(FONT_SCALE_NAME_RES[getFontScaleIndex()]);
    }

    public void setFontScaleIndex(int idx) {
        sp.edit().putInt(KEY_FONT_SCALE, idx).apply();
    }

    public boolean isTvChannelsPendingFreeze() {
        return sp.getBoolean(KEY_TV_PENDING_FREEZE, false);
    }

    public void setTvChannelsPendingFreeze(boolean pending) {
        sp.edit().putBoolean(KEY_TV_PENDING_FREEZE, pending).apply();
    }

    public boolean isShowClock() {
        return sp.getBoolean(KEY_SHOW_CLOCK, true);
    }

    public void setShowClock(boolean v) {
        sp.edit().putBoolean(KEY_SHOW_CLOCK, v).apply();
    }

    public boolean isShowRam() {
        return sp.getBoolean(KEY_SHOW_RAM, true);
    }

    public void setShowRam(boolean v) {
        sp.edit().putBoolean(KEY_SHOW_RAM, v).apply();
    }

    public boolean isShowLabels() {
        return sp.getBoolean(KEY_SHOW_LABELS, true);
    }

    public void setShowLabels(boolean v) {
        sp.edit().putBoolean(KEY_SHOW_LABELS, v).apply();
    }

    public boolean isShowAllOnHome() {
        return sp.getBoolean(KEY_SHOW_ALL_HOME, true);
    }

    public void setShowAllOnHome(boolean v) {
        sp.edit().putBoolean(KEY_SHOW_ALL_HOME, v).apply();
    }

    public String getAnimScale() {
        return sp.getString(KEY_ANIM_SCALE, "0");
    }

    public void setAnimScale(String val) {
        sp.edit().putString(KEY_ANIM_SCALE, val).apply();
    }

    public String getAnimScaleLabel(Context context) {
        String cur = getAnimScale();
        for (int i = 0; i < ANIM_SCALE_VALUES.length; i++) {
            if (ANIM_SCALE_VALUES[i].equals(cur)) {
                return context.getString(ANIM_SCALE_NAME_RES[i]);
            }
        }
        return cur + "x";
    }

    private static List<String> splitList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : Arrays.asList(raw.split(","))) {
            String t = s.trim();
            if (!t.isEmpty() && !out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
