package com.aetherdeck.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends Activity {
    private Prefs prefs;
    private LocalAdbClient adbClient;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private LinearLayout root;
    private TextView titleView;
    private TextView backBtn;
    private LinearLayout listContainer;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        adbClient = new LocalAdbClient(getFilesDir());
        setContentView(buildShell());
        renderItems();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private View buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackground(prefs.getThemeBgDrawable());
        root.setPadding(dp(36), dp(24), dp(36), dp(8));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int colWidth = Math.min(dp(740), getResources().getDisplayMetrics().widthPixels - dp(72));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(this);
        titleView.setText(getString(R.string.title_settings));
        titleView.setTextColor(Color.parseColor("#F4F6FA"));
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        backBtn = new TextView(this);
        backBtn.setText(getString(R.string.btn_back));
        backBtn.setTextColor(Color.parseColor("#A6B0BF"));
        backBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        backBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        backBtn.setBackgroundResource(R.drawable.btn_bg);
        backBtn.setFocusable(true);
        backBtn.setClickable(true);
        backBtn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                ((TextView) v).setTextColor(hasFocus
                        ? Color.parseColor("#0E1217")
                        : Color.parseColor("#A6B0BF"));
            }
        });
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(backBtn);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = dp(10);
        column.addView(header, headerLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(0, 0, 0, dp(42));
        scroll.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(column, new LinearLayout.LayoutParams(
                colWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private void renderItems() {
        float fs = prefs.getFontScale();
        root.setBackground(prefs.getThemeBgDrawable());
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * fs);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fs);

        View focused = getCurrentFocus();
        String focusTag = focused != null && focused.getTag() instanceof String ? (String) focused.getTag() : null;

        listContainer.removeAllViews();

        // Section 1: Appearance
        addSection(getString(R.string.settings_section_appearance), fs, false);

        addRow("language",
                getString(R.string.setting_language),
                getString(R.string.setting_language_desc),
                prefs.getLanguageLabel(this), fs, new Runnable() {
                    @Override
                    public void run() {
                        cycleLanguage();
                    }
                });

        addRow("font_scale",
                getString(R.string.setting_font_scale),
                getString(R.string.setting_font_scale_desc),
                prefs.getFontScaleLabel(this), fs, new Runnable() {
                    @Override
                    public void run() {
                        int next = (prefs.getFontScaleIndex() + 1) % Prefs.FONT_SCALE_NAME_RES.length;
                        prefs.setFontScaleIndex(next);
                        renderItems();
                    }
                });

        addRow("grid_cols",
                getString(R.string.setting_grid_cols),
                getString(R.string.setting_grid_cols_desc),
                String.valueOf(prefs.getGridColumns()), fs, new Runnable() {
                    @Override
                    public void run() {
                        int c = prefs.getGridColumns();
                        prefs.setGridColumns(c >= 6 ? 4 : c + 1);
                        renderItems();
                    }
                });

        addRow("tile_size",
                getString(R.string.setting_tile_size),
                getString(R.string.setting_tile_size_desc),
                prefs.getTileSizeLabel(this), fs, new Runnable() {
                    @Override
                    public void run() {
                        int s = (prefs.getTileSize() + 1) % Prefs.TILE_SIZE_NAME_RES.length;
                        prefs.setTileSize(s);
                        renderItems();
                    }
                });

        addRow("theme_bg",
                getString(R.string.setting_theme),
                getString(R.string.setting_theme_desc),
                prefs.getThemeLabel(this), fs, new Runnable() {
                    @Override
                    public void run() {
                        int t = (prefs.getThemeBgIndex() + 1) % Prefs.THEME_NAME_RES.length;
                        prefs.setThemeBgIndex(t);
                        renderItems();
                    }
                });

        addRow("show_clock",
                getString(R.string.setting_clock),
                getString(R.string.setting_clock_desc),
                onOff(prefs.isShowClock()), fs, new Runnable() {
                    @Override
                    public void run() {
                        prefs.setShowClock(!prefs.isShowClock());
                        renderItems();
                    }
                });

        addRow("show_ram",
                getString(R.string.setting_ram),
                getString(R.string.setting_ram_desc),
                onOff(prefs.isShowRam()), fs, new Runnable() {
                    @Override
                    public void run() {
                        prefs.setShowRam(!prefs.isShowRam());
                        renderItems();
                    }
                });

        addRow("show_labels",
                getString(R.string.setting_labels),
                getString(R.string.setting_labels_desc),
                onOff(prefs.isShowLabels()), fs, new Runnable() {
                    @Override
                    public void run() {
                        prefs.setShowLabels(!prefs.isShowLabels());
                        renderItems();
                    }
                });

        addRow("show_all",
                getString(R.string.setting_show_all),
                getString(R.string.setting_show_all_desc),
                onOff(prefs.isShowAllOnHome()), fs, new Runnable() {
                    @Override
                    public void run() {
                        prefs.setShowAllOnHome(!prefs.isShowAllOnHome());
                        renderItems();
                    }
                });

        Set<String> hidden = prefs.getHidden();
        addRow("hidden_apps",
                getString(R.string.setting_hidden),
                getString(R.string.setting_hidden_desc),
                String.valueOf(hidden.size()), fs, new Runnable() {
                    @Override
                    public void run() {
                        showHiddenAppsDialog();
                    }
                });

        // Section 2: TV & Performance
        addSection(getString(R.string.settings_section_tv), fs, true);

        addRow("tv_channels",
                getString(R.string.setting_tv_channels),
                getString(R.string.setting_tv_channels_desc),
                getString(R.string.tv_open_label), fs, new Runnable() {
                    @Override
                    public void run() {
                        launchTvChannelsOnDemand();
                    }
                });

        addRow("anim_scale",
                getString(R.string.setting_anim),
                getString(R.string.setting_anim_desc),
                prefs.getAnimScaleLabel(this), fs, new Runnable() {
                    @Override
                    public void run() {
                        cycleAnimScale();
                    }
                });

        addRow("check_adb",
                getString(R.string.setting_check_adb),
                getString(R.string.setting_check_adb_desc),
                getString(R.string.check_label), fs, new Runnable() {
                    @Override
                    public void run() {
                        checkLocalAdb();
                    }
                });

        addRow("clean_ram",
                getString(R.string.setting_clean_ram),
                getString(R.string.setting_clean_ram_desc),
                getString(R.string.run_label), fs, new Runnable() {
                    @Override
                    public void run() {
                        cleanMemory();
                    }
                });

        addRow("restore_stock",
                getString(R.string.setting_restore_stock),
                getString(R.string.setting_restore_stock_desc),
                getString(R.string.enable_label), fs, new Runnable() {
                    @Override
                    public void run() {
                        confirmRestoreStock();
                    }
                });

        // Section 3: Android System
        addSection(getString(R.string.settings_section_system), fs, true);

        addSettingsLink("sys_all", getString(R.string.sys_all), Settings.ACTION_SETTINGS, fs);
        addSettingsLink("sys_wifi", getString(R.string.sys_wifi), Settings.ACTION_WIFI_SETTINGS, fs);
        addSettingsLink("sys_bt", getString(R.string.sys_bt), Settings.ACTION_BLUETOOTH_SETTINGS, fs);
        addSettingsLink("sys_display", getString(R.string.sys_display), Settings.ACTION_DISPLAY_SETTINGS, fs);
        addSettingsLink("sys_apps", getString(R.string.sys_apps), Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS, fs);
        addSettingsLink("sys_dev", getString(R.string.sys_dev), Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, fs);

        if (focusTag != null) {
            View v = listContainer.findViewWithTag(focusTag);
            if (v != null) v.requestFocus();
        } else {
            View first = listContainer.findViewWithTag("language");
            if (first != null) first.requestFocus();
        }
    }

    private void cycleLanguage() {
        String cur = prefs.getLanguage();
        int idx = 0;
        for (int i = 0; i < Prefs.LANG_VALUES.length; i++) {
            if (Prefs.LANG_VALUES[i].equals(cur)) {
                idx = i;
                break;
            }
        }
        String next = Prefs.LANG_VALUES[(idx + 1) % Prefs.LANG_VALUES.length];
        prefs.setLanguage(next);
        recreate();
    }

    private void addSection(String title, float fs, boolean topGap) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs);
        tv.setTextColor(Color.parseColor("#858F9E"));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topGap ? dp(20) : dp(6);
        lp.bottomMargin = dp(6);
        lp.leftMargin = dp(12);
        listContainer.addView(tv, lp);
    }

    private void addRow(String tag, String title, String subtitle, String value, float fs, final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setTag(tag);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.row_bg);
        row.setPadding(dp(12), dp(9), dp(14), dp(9));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * fs);
        t.setTextColor(Color.parseColor("#ECEFF4"));
        texts.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs);
            s.setTextColor(Color.parseColor("#8892A2"));
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText(value);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs);
        val.setTextColor(Color.parseColor("#8DD3FC"));
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        val.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        valLp.leftMargin = dp(16);
        row.addView(val, valLp);

        listContainer.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View sep = new View(this);
        sep.setBackgroundColor(0x0EFFFFFF);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        sepLp.leftMargin = dp(12);
        sepLp.rightMargin = dp(12);
        listContainer.addView(sep, sepLp);
    }

    private void addSettingsLink(String tag, String title, final String action, float fs) {
        addRow(tag, title, null, "›", fs, new Runnable() {
            @Override
            public void run() {
                openSystemSettings(action);
            }
        });
    }

    private void launchTvChannelsOnDemand() {
        final String tvPkg = AppLoader.findTvCenterPackage(this);
        if (tvPkg == null) {
            MainActivity.showQuietToast(this, getString(R.string.tv_not_found));
            return;
        }
        MainActivity.showQuietToast(this, getString(R.string.tv_enabling));
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final LocalAdbClient.Result res = adbClient.setPackageEnabled(tvPkg, true);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!res.ok) {
                            MainActivity.showQuietToast(SettingsActivity.this,
                                    LocaleHelper.formatAdbError(SettingsActivity.this, res));
                            return;
                        }
                        prefs.setTvChannelsPendingFreeze(true);
                        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(tvPkg);
                        if (i == null) {
                            i = getPackageManager().getLaunchIntentForPackage(tvPkg);
                        }
                        if (i != null) {
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            try {
                                startActivity(i);
                                return;
                            } catch (Exception ignored) {
                            }
                        }
                        prefs.setTvChannelsPendingFreeze(false);
                        MainActivity.showQuietToast(SettingsActivity.this, getString(R.string.tv_not_found));
                    }
                });
            }
        });
    }

    private void openSystemSettings(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Exception ignored) {
        }
        try {
            Intent fallback = new Intent(Settings.ACTION_SETTINGS);
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(fallback);
        } catch (Exception e) {
            MainActivity.showQuietToast(this, getString(R.string.sys_open_failed));
        }
    }

    private void showHiddenAppsDialog() {
        final List<String> hidden = new ArrayList<>(prefs.getHidden());
        if (hidden.isEmpty()) {
            MainActivity.showQuietToast(this, getString(R.string.hidden_empty));
            return;
        }
        new AlertDialog.Builder(this, R.style.AetherDeckDialog)
                .setTitle(getString(R.string.hidden_dialog_title))
                .setItems(hidden.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < hidden.size()) {
                            String pkg = hidden.get(which);
                            prefs.unhide(pkg);
                            MainActivity.showQuietToast(SettingsActivity.this,
                                    getString(R.string.hidden_restored_fmt, pkg));
                            renderItems();
                        }
                    }
                })
                .show();
    }

    private void cycleAnimScale() {
        String cur = prefs.getAnimScale();
        int idx = 0;
        for (int i = 0; i < Prefs.ANIM_SCALE_VALUES.length; i++) {
            if (Prefs.ANIM_SCALE_VALUES[i].equals(cur)) {
                idx = i;
                break;
            }
        }
        final String nextVal = Prefs.ANIM_SCALE_VALUES[(idx + 1) % Prefs.ANIM_SCALE_VALUES.length];
        final String cmd = "settings put global window_animation_scale " + nextVal
                + " && settings put global transition_animation_scale " + nextVal
                + " && settings put global animator_duration_scale " + nextVal;
        MainActivity.showQuietToast(this, getString(R.string.anim_applying));
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final LocalAdbClient.Result res = adbClient.runShell(cmd);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (res.ok) {
                            prefs.setAnimScale(nextVal);
                            renderItems();
                            MainActivity.showQuietToast(SettingsActivity.this,
                                    getString(R.string.anim_applied_fmt, prefs.getAnimScaleLabel(SettingsActivity.this)));
                        } else {
                            MainActivity.showQuietToast(SettingsActivity.this,
                                    LocaleHelper.formatAdbError(SettingsActivity.this, res));
                        }
                    }
                });
            }
        });
    }

    private void checkLocalAdb() {
        MainActivity.showQuietToast(this, getString(R.string.adb_connecting));
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final LocalAdbClient.Result res = adbClient.runShell("echo ok");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String msg = res.ok
                                ? getString(R.string.adb_ok)
                                : LocaleHelper.formatAdbError(SettingsActivity.this, res);
                        MainActivity.showQuietToast(SettingsActivity.this, msg);
                    }
                });
            }
        });
    }

    private void cleanMemory() {
        final ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        final ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(before);

        executor.execute(new Runnable() {
            @Override
            public void run() {
                adbClient.runShell("am kill-all");
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo();
                        am.getMemoryInfo(after);
                        long afterMb = after.availMem / (1024L * 1024L);
                        long freedMb = (after.availMem - before.availMem) / (1024L * 1024L);
                        String msg = freedMb > 2
                                ? getString(R.string.ram_cleaned_fmt, afterMb, freedMb)
                                : getString(R.string.ram_already_clean_fmt, afterMb);
                        MainActivity.showQuietToast(SettingsActivity.this, msg);
                    }
                });
            }
        });
    }

    private void confirmRestoreStock() {
        new AlertDialog.Builder(this, R.style.AetherDeckDialog)
                .setTitle(getString(R.string.restore_dialog_title))
                .setMessage(getString(R.string.restore_dialog_msg))
                .setPositiveButton(getString(R.string.enable_label), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        executor.execute(new Runnable() {
                            @Override
                            public void run() {
                                final LocalAdbClient.Result res = adbClient.runShell(
                                        "pm enable com.google.android.tvlauncher && pm enable com.google.android.tvrecommendations");
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (res.ok) {
                                            MainActivity.showQuietToast(SettingsActivity.this,
                                                    getString(R.string.restore_done));
                                            openSystemSettings(Settings.ACTION_HOME_SETTINGS);
                                        } else {
                                            MainActivity.showQuietToast(SettingsActivity.this,
                                                    LocaleHelper.formatAdbError(SettingsActivity.this, res));
                                        }
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton(getString(R.string.restore_cancel), null)
                .show();
    }

    private String onOff(boolean v) {
        return getString(v ? R.string.state_on : R.string.state_off);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
