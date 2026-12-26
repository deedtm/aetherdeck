package com.aetherdeck.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final long TICK_INTERVAL_MS = 10_000L;
    private static final float FOCUS_SCALE = 1.06f;
    private static final long FOCUS_ANIM_MS = 120L;
    private static final DecelerateInterpolator FOCUS_INTERP = new DecelerateInterpolator();

    private Prefs prefs;
    private LocalAdbClient adbClient;
    private String appliedLang;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private LinearLayout rootLayout;
    private TextView clockView;
    private TextView metaView;
    private final List<TextView> topButtons = new ArrayList<>();
    private LinearLayout gridContainer;
    private View firstTileView;
    private String lastFocusedPkg;
    private AppEntry focusedEntry;
    private boolean initialFocusPending = true;

    private SimpleDateFormat timeFmt;
    private SimpleDateFormat dateFmt;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            updateClockAndRam();
            handler.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            AppLoader.clearCaches();
            reloadApps();
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        appliedLang = prefs.getLanguage();
        adbClient = new LocalAdbClient(getFilesDir());

        Locale active = LocaleHelper.getActiveLocale(this);
        timeFmt = new SimpleDateFormat("HH:mm", active);
        dateFmt = new SimpleDateFormat(getString(R.string.date_format), active);

        buildShellUi();
        setContentView(rootLayout);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        registerReceiver(pkgReceiver, filter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!prefs.getLanguage().equals(appliedLang)) {
            recreate();
            return;
        }
        if (prefs.isTvChannelsPendingFreeze()) {
            prefs.setTvChannelsPendingFreeze(false);
            final String tvPkg = AppLoader.findTvCenterPackage(this);
            if (tvPkg != null) {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        adbClient.setPackageEnabled(tvPkg, false);
                    }
                });
            }
        }
        applyThemeAndHeaderPrefs();
        updateClockAndRam();
        reloadApps();
        handler.removeCallbacks(tickRunnable);
        handler.postDelayed(tickRunnable, TICK_INTERVAL_MS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tickRunnable);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            AppLoader.clearCaches();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(pkgReceiver);
        } catch (Exception ignored) {
        }
        executor.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (firstTileView != null) {
            firstTileView.requestFocus();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU && focusedEntry != null) {
            showAppActionsDialog(focusedEntry);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void buildShellUi() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackground(prefs.getThemeBgDrawable());
        rootLayout.setPadding(dp(36), dp(22), dp(36), dp(14));
        rootLayout.setClipChildren(false);
        rootLayout.setClipToPadding(false);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(28);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

        clockView = new TextView(this);
        clockView.setTextColor(Color.parseColor("#F4F6FA"));
        clockView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        clockView.setFontFeatureSettings("tnum");
        left.addView(clockView);

        metaView = new TextView(this);
        metaView.setTextColor(Color.parseColor("#9AA4B2"));
        metaView.setFontFeatureSettings("tnum");
        metaView.setSingleLine(true);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.leftMargin = dp(16);
        metaLp.topMargin = dp(2);
        left.addView(metaView, metaLp);

        topBar.addView(left, leftLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        topButtons.clear();
        actions.addView(makeTopButton(getString(R.string.btn_freeze), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AppManagerActivity.class));
            }
        }));
        actions.addView(makeTopButton(getString(R.string.btn_clean_ram), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cleanMemoryNow();
            }
        }));
        actions.addView(makeTopButton(getString(R.string.btn_settings), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        }));

        topBar.addView(actions);
        rootLayout.addView(topBar, topLp);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setClipChildren(false);
        scrollView.setClipToPadding(false);

        gridContainer = new LinearLayout(this);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        gridContainer.setPadding(dp(4), dp(4), dp(4), dp(28));
        gridContainer.setClipChildren(false);
        gridContainer.setClipToPadding(false);
        scrollView.addView(gridContainer);

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        rootLayout.addView(scrollView, scrollLp);
    }

    private TextView makeTopButton(String text, View.OnClickListener listener) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#A6B0BF"));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setPadding(dp(16), dp(9), dp(16), dp(9));
        b.setBackgroundResource(R.drawable.btn_bg);
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(listener);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                ((TextView) v).setTextColor(hasFocus
                        ? Color.parseColor("#0E1217")
                        : Color.parseColor("#A6B0BF"));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        topButtons.add(b);
        return b;
    }

    private void applyThemeAndHeaderPrefs() {
        float fs = prefs.getFontScale();
        rootLayout.setBackground(prefs.getThemeBgDrawable());

        clockView.setVisibility(prefs.isShowClock() ? View.VISIBLE : View.GONE);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f * fs);
        metaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * fs);

        for (TextView btn : topButtons) {
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fs);
        }
    }

    private void updateClockAndRam() {
        Date now = new Date();
        clockView.setText(timeFmt.format(now));

        StringBuilder meta = new StringBuilder();
        if (prefs.isShowClock()) {
            meta.append(dateFmt.format(now));
        }
        if (prefs.isShowRam()) {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                long availMb = mi.availMem / (1024L * 1024L);
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append(getString(R.string.ram_free_fmt, availMb));
            }
        }
        metaView.setText(meta.toString());
        metaView.setVisibility(meta.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private void reloadApps() {
        final String targetFocusPkg = lastFocusedPkg;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> all = AppLoader.loadLaunchableApps(MainActivity.this);
                Set<String> hidden = prefs.getHidden();
                for (AppEntry e : all) {
                    if (hidden.contains(e.packageName)) continue;
                    Bitmap banner = AppLoader.loadBanner(MainActivity.this, e);
                    if (banner == null) {
                        AppLoader.loadIcon(MainActivity.this, e.packageName);
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing() && !isDestroyed()) {
                            renderGrid(all, targetFocusPkg);
                        }
                    }
                });
            }
        });
    }

    private void renderGrid(List<AppEntry> allApps, String focusPkg) {
        gridContainer.removeAllViews();
        firstTileView = null;
        View restoreFocusView = null;

        Set<String> hidden = prefs.getHidden();
        List<String> pinnedOrder = prefs.getPinned();
        int cols = prefs.getGridColumns();
        int tileSize = prefs.getTileSize();
        boolean showLabels = prefs.isShowLabels();
        boolean showAll = prefs.isShowAllOnHome();
        float fs = prefs.getFontScale();

        Map<String, AppEntry> byPkg = new HashMap<>();
        for (AppEntry e : allApps) {
            if (!hidden.contains(e.packageName)) {
                byPkg.put(e.packageName, e);
            }
        }

        List<AppEntry> pinned = new ArrayList<>();
        for (String pkg : pinnedOrder) {
            AppEntry e = byPkg.remove(pkg);
            if (e != null) pinned.add(e);
        }

        List<AppEntry> others = new ArrayList<>();
        for (AppEntry e : allApps) {
            if (byPkg.containsKey(e.packageName)) {
                others.add(e);
            }
        }

        int imageHeightDp = tileSize == 0 ? 74 : (tileSize == 2 ? 106 : 90);
        int iconSizeDp = tileSize == 0 ? 44 : (tileSize == 2 ? 60 : 52);

        if (!pinned.isEmpty()) {
            addSectionHeader(getString(R.string.section_favorites), fs);
            restoreFocusView = addAppRows(pinned, cols, imageHeightDp, iconSizeDp, showLabels, fs, focusPkg, restoreFocusView);
        }

        if ((showAll || pinned.isEmpty()) && !others.isEmpty()) {
            if (!pinned.isEmpty()) {
                View gap = new View(this);
                gridContainer.addView(gap, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(16)));
            }
            addSectionHeader(getString(R.string.section_other_apps), fs);
            restoreFocusView = addAppRows(others, cols, imageHeightDp, iconSizeDp, showLabels, fs, focusPkg, restoreFocusView);
        }

        if (pinned.isEmpty() && others.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(getString(R.string.empty_apps));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * fs);
            empty.setTextColor(Color.parseColor("#7C8798"));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(56), 0, 0);
            gridContainer.addView(empty);
        }

        View currentFocus = getCurrentFocus();
        if (initialFocusPending && firstTileView != null) {
            initialFocusPending = false;
            firstTileView.requestFocus();
        } else if (currentFocus == null || currentFocus.getParent() == null) {
            if (restoreFocusView != null) {
                restoreFocusView.requestFocus();
            } else if (firstTileView != null) {
                firstTileView.requestFocus();
            }
        }
    }

    private void addSectionHeader(String title, float fs) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * fs);
        tv.setTextColor(Color.parseColor("#7D8899"));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(9);
        lp.leftMargin = dp(4);
        gridContainer.addView(tv, lp);
    }

    private View addAppRows(List<AppEntry> apps,
                            int cols,
                            int imageHeightDp,
                            int iconSizeDp,
                            boolean showLabels,
                            float fs,
                            String focusPkg,
                            View restoreFocusView) {
        int total = apps.size();
        for (int i = 0; i < total; i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(16);

            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c < cols - 1) cellLp.rightMargin = dp(10);

                if (idx < total) {
                    AppEntry entry = apps.get(idx);
                    View tile = createTile(entry, imageHeightDp, iconSizeDp, showLabels, fs);
                    if (firstTileView == null) firstTileView = tile;
                    if (focusPkg != null && focusPkg.equals(entry.packageName)) {
                        restoreFocusView = tile;
                    }
                    row.addView(tile, cellLp);
                } else {
                    View spacer = new View(this);
                    spacer.setVisibility(View.INVISIBLE);
                    row.addView(spacer, cellLp);
                }
            }
            gridContainer.addView(row, rowLp);
        }
        return restoreFocusView;
    }

    private View createTile(final AppEntry entry,
                            int imageHeightDp,
                            int iconSizeDp,
                            boolean showLabels,
                            float fs) {
        final LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackgroundColor(Color.TRANSPARENT);
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setLongClickable(true);
        tile.setClipChildren(false);
        tile.setClipToPadding(false);

        final FrameLayout focusFrame = new FrameLayout(this);
        focusFrame.setBackgroundResource(R.drawable.tile_bg);
        focusFrame.setPadding(dp(4), dp(4), dp(4), dp(4));
        focusFrame.setDuplicateParentStateEnabled(true);
        LinearLayout.LayoutParams frameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(imageHeightDp + 6));

        final FrameLayout mediaBox = new FrameLayout(this);
        final float innerRadius = dp(12);
        mediaBox.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), innerRadius);
            }
        });
        mediaBox.setClipToOutline(true);

        GradientDrawable insetOutline = new GradientDrawable();
        insetOutline.setColor(Color.TRANSPARENT);
        insetOutline.setCornerRadius(innerRadius);
        insetOutline.setStroke(dp(1), 0x16FFFFFF);
        mediaBox.setForeground(insetOutline);

        Bitmap banner = AppLoader.loadBanner(this, entry);
        if (banner != null) {
            mediaBox.setBackgroundColor(Color.parseColor("#141922"));
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            mediaBox.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            mediaBox.setBackgroundColor(Color.parseColor("#161B24"));
            ImageView iv = new ImageView(this);
            Bitmap icon = AppLoader.loadIcon(this, entry.packageName);
            if (icon != null) {
                iv.setImageBitmap(icon);
            } else {
                iv.setImageResource(R.drawable.ic_launcher);
            }
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                    dp(iconSizeDp), dp(iconSizeDp), Gravity.CENTER);
            mediaBox.addView(iv, iconLp);
        }

        focusFrame.addView(mediaBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tile.addView(focusFrame, frameLp);

        final TextView labelView;
        if (showLabels || banner == null) {
            labelView = new TextView(this);
            labelView.setText(entry.label);
            labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fs);
            labelView.setTextColor(Color.parseColor("#A6B0BF"));
            labelView.setSingleLine(true);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            labelView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lblLp.topMargin = dp(6);
            tile.addView(labelView, lblLp);
        } else {
            labelView = null;
        }

        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                float targetScale = hasFocus ? FOCUS_SCALE : 1.0f;
                float targetZ = hasFocus ? dp(10) : 0f;
                v.setTranslationZ(targetZ);
                if (v.getParent() instanceof View) {
                    ((View) v.getParent()).setTranslationZ(targetZ);
                }
                focusFrame.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .setDuration(FOCUS_ANIM_MS)
                        .setInterpolator(FOCUS_INTERP)
                        .start();
                if (labelView != null) {
                    labelView.setTextColor(hasFocus
                            ? Color.parseColor("#F8FAFC")
                            : Color.parseColor("#A6B0BF"));
                    labelView.setTypeface(Typeface.create(
                            hasFocus ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
                }
                if (hasFocus) {
                    lastFocusedPkg = entry.packageName;
                    focusedEntry = entry;
                }
            }
        });

        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!AppLoader.launchApp(MainActivity.this, entry)) {
                    showQuietToast(MainActivity.this, getString(R.string.launch_failed_fmt, entry.label));
                }
            }
        });

        tile.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showAppActionsDialog(entry);
                return true;
            }
        });

        return tile;
    }

    private void showAppActionsDialog(final AppEntry entry) {
        final boolean isPinned = prefs.isPinned(entry.packageName);
        final List<String> actions = new ArrayList<>();
        final List<Runnable> runners = new ArrayList<>();

        actions.add(getString(isPinned ? R.string.action_unpin : R.string.action_pin));
        runners.add(new Runnable() {
            @Override
            public void run() {
                prefs.togglePinned(entry.packageName);
                reloadApps();
            }
        });

        if (isPinned) {
            List<String> pinned = prefs.getPinned();
            int idx = pinned.indexOf(entry.packageName);
            if (idx > 0) {
                actions.add(getString(R.string.action_move_left));
                runners.add(new Runnable() {
                    @Override
                    public void run() {
                        prefs.movePinned(entry.packageName, -1);
                        reloadApps();
                    }
                });
            }
            if (idx >= 0 && idx < pinned.size() - 1) {
                actions.add(getString(R.string.action_move_right));
                runners.add(new Runnable() {
                    @Override
                    public void run() {
                        prefs.movePinned(entry.packageName, 1);
                        reloadApps();
                    }
                });
            }
        }

        actions.add(getString(R.string.action_hide));
        runners.add(new Runnable() {
            @Override
            public void run() {
                prefs.hide(entry.packageName);
                reloadApps();
                showQuietToast(MainActivity.this, getString(R.string.toast_hidden));
            }
        });

        if (!entry.protectedPkg) {
            actions.add(getString(R.string.action_force_stop));
            runners.add(new Runnable() {
                @Override
                public void run() {
                    runAdbAction(
                            getString(R.string.toast_stopping_fmt, entry.label),
                            new AdbTask() {
                                @Override
                                public LocalAdbClient.Result execute() {
                                    return adbClient.forceStop(entry.packageName);
                                }
                            },
                            getString(R.string.toast_stopped_fmt, entry.label));
                }
            });

            actions.add(getString(R.string.action_freeze));
            runners.add(new Runnable() {
                @Override
                public void run() {
                    runAdbAction(
                            getString(R.string.toast_freezing_fmt, entry.label),
                            new AdbTask() {
                                @Override
                                public LocalAdbClient.Result execute() {
                                    return adbClient.setPackageEnabled(entry.packageName, false);
                                }
                            },
                            getString(R.string.toast_frozen_fmt, entry.label));
                }
            });
        }

        actions.add(getString(R.string.action_app_info));
        runners.add(new Runnable() {
            @Override
            public void run() {
                AppLoader.openAppDetails(MainActivity.this, entry.packageName);
            }
        });

        if (!entry.isSystem) {
            actions.add(getString(R.string.action_uninstall));
            runners.add(new Runnable() {
                @Override
                public void run() {
                    AppLoader.requestUninstall(MainActivity.this, entry.packageName);
                }
            });
        }

        new AlertDialog.Builder(this, R.style.AetherDeckDialog)
                .setTitle(entry.label)
                .setItems(actions.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < runners.size()) {
                            runners.get(which).run();
                        }
                    }
                })
                .show();
    }

    private interface AdbTask {
        LocalAdbClient.Result execute();
    }

    private void runAdbAction(String pendingMsg, final AdbTask task, final String successMsg) {
        showQuietToast(this, pendingMsg);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final LocalAdbClient.Result res = task.execute();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (res.ok) {
                            showQuietToast(MainActivity.this, successMsg);
                            updateClockAndRam();
                            reloadApps();
                        } else {
                            showQuietToast(MainActivity.this, LocaleHelper.formatAdbError(MainActivity.this, res));
                        }
                    }
                });
            }
        });
    }

    private void cleanMemoryNow() {
        final ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        final ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(before);

        executor.execute(new Runnable() {
            @Override
            public void run() {
                adbClient.runShell("am kill-all");
                try {
                    Thread.sleep(350);
                } catch (InterruptedException ignored) {
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo();
                        am.getMemoryInfo(after);
                        long afterMb = after.availMem / (1024L * 1024L);
                        long freedMb = (after.availMem - before.availMem) / (1024L * 1024L);
                        updateClockAndRam();
                        String msg = freedMb > 2
                                ? getString(R.string.ram_cleaned_fmt, afterMb, freedMb)
                                : getString(R.string.ram_already_clean_fmt, afterMb);
                        showQuietToast(MainActivity.this, msg);
                    }
                });
            }
        });
    }

    static void showQuietToast(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#EEF2F6"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float d = context.getResources().getDisplayMetrics().density;
        tv.setPadding(Math.round(18 * d), Math.round(10 * d), Math.round(18 * d), Math.round(10 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF01C222D);
        bg.setCornerRadius(999f);
        bg.setStroke(Math.max(1, Math.round(d)), 0x1FFFFFFF);
        tv.setBackground(bg);

        Toast toast = new Toast(context);
        toast.setDuration(Toast.LENGTH_SHORT);
        toast.setView(tv);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, Math.round(32 * d));
        toast.show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
