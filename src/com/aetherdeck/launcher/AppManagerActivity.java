package com.aetherdeck.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppManagerActivity extends Activity {
    private static final int TAB_DISABLED = 0;
    private static final int TAB_USER = 1;
    private static final int TAB_SYSTEM = 2;

    private Prefs prefs;
    private LocalAdbClient adbClient;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private final List<AppEntry> disabledApps = new ArrayList<>();
    private final List<AppEntry> userApps = new ArrayList<>();
    private final List<AppEntry> systemApps = new ArrayList<>();
    private final List<AppEntry> visibleApps = new ArrayList<>();

    private int currentTab = TAB_DISABLED;
    private boolean busy = false;
    private float fontScale = 1.0f;

    private TextView tabDisabledBtn;
    private TextView tabUserBtn;
    private TextView tabSystemBtn;
    private TextView statusText;
    private AppListAdapter adapter;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        fontScale = prefs.getFontScale();
        adbClient = new LocalAdbClient(getFilesDir());
        setContentView(buildUi());
        loadApps(true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(prefs.getThemeBgDrawable());
        root.setPadding(dp(36), dp(22), dp(36), dp(14));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText(getString(R.string.title_freeze));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * fontScale);
        title.setTextColor(Color.parseColor("#F4F6FA"));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        header.addView(makeGhostButton(getString(R.string.btn_refresh), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadApps(false);
            }
        }));
        header.addView(makeGhostButton(getString(R.string.btn_back), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = dp(14);
        root.addView(header, headerLp);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabDisabledBtn = makeGhostButton(getString(R.string.tab_disabled_fmt, 0), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(TAB_DISABLED);
            }
        });
        ((LinearLayout.LayoutParams) tabDisabledBtn.getLayoutParams()).leftMargin = 0;
        tabDisabledBtn.setFontFeatureSettings("tnum");
        tabs.addView(tabDisabledBtn);

        tabUserBtn = makeGhostButton(getString(R.string.tab_user_fmt, 0), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(TAB_USER);
            }
        });
        tabUserBtn.setFontFeatureSettings("tnum");
        tabs.addView(tabUserBtn);

        tabSystemBtn = makeGhostButton(getString(R.string.tab_system_fmt, 0), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(TAB_SYSTEM);
            }
        });
        tabSystemBtn.setFontFeatureSettings("tnum");
        tabs.addView(tabSystemBtn);

        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsLp.bottomMargin = dp(10);
        root.addView(tabs, tabsLp);

        statusText = new TextView(this);
        statusText.setText(getString(R.string.freeze_hint));
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * fontScale);
        statusText.setTextColor(Color.parseColor("#6D7889"));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.leftMargin = dp(6);
        stLp.bottomMargin = dp(10);
        root.addView(statusText, stLp);

        ListView listView = new ListView(this);
        listView.setDivider(new ColorDrawable(0x10FFFFFF));
        listView.setDividerHeight(1);
        listView.setSelector(android.R.color.transparent);
        listView.setItemsCanFocus(false);
        listView.setVerticalScrollBarEnabled(false);
        adapter = new AppListAdapter();
        listView.setAdapter(adapter);

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < visibleApps.size()) {
                    toggleApp(visibleApps.get(position));
                }
            }
        });

        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < visibleApps.size()) {
                    showRowMenu(visibleApps.get(position));
                    return true;
                }
                return false;
            }
        });

        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private TextView makeGhostButton(String text, View.OnClickListener listener) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fontScale);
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
                TextView tv = (TextView) v;
                if (hasFocus) {
                    tv.setTextColor(Color.parseColor("#0E1217"));
                } else {
                    tv.setTextColor(tv.isSelected() ? Color.WHITE : Color.parseColor("#A6B0BF"));
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private void loadApps(final boolean initial) {
        statusText.setText(getString(R.string.freeze_loading));
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> all = AppLoader.loadAllInstalledApps(AppManagerActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        disabledApps.clear();
                        userApps.clear();
                        systemApps.clear();
                        for (AppEntry e : all) {
                            if (!e.enabled) disabledApps.add(e);
                            if (e.isSystem) systemApps.add(e);
                            else userApps.add(e);
                        }
                        if (initial && disabledApps.isEmpty()) {
                            currentTab = TAB_USER;
                        }
                        updateTabLabels();
                        applyTabFilter();
                        statusText.setText(getString(R.string.freeze_hint));
                    }
                });
            }
        });
    }

    private void updateTabLabels() {
        tabDisabledBtn.setText(getString(R.string.tab_disabled_fmt, disabledApps.size()));
        tabUserBtn.setText(getString(R.string.tab_user_fmt, userApps.size()));
        tabSystemBtn.setText(getString(R.string.tab_system_fmt, systemApps.size()));
        styleTab(tabDisabledBtn, currentTab == TAB_DISABLED);
        styleTab(tabUserBtn, currentTab == TAB_USER);
        styleTab(tabSystemBtn, currentTab == TAB_SYSTEM);
    }

    private void styleTab(TextView tv, boolean active) {
        tv.setSelected(active);
        if (tv.hasFocus()) {
            tv.setTextColor(Color.parseColor("#0E1217"));
        } else {
            tv.setTextColor(active ? Color.WHITE : Color.parseColor("#A6B0BF"));
        }
    }

    private void selectTab(int tab) {
        currentTab = tab;
        updateTabLabels();
        applyTabFilter();
    }

    private void applyTabFilter() {
        visibleApps.clear();
        if (currentTab == TAB_DISABLED) {
            visibleApps.addAll(disabledApps);
        } else if (currentTab == TAB_USER) {
            visibleApps.addAll(userApps);
        } else {
            visibleApps.addAll(systemApps);
        }
        adapter.notifyDataSetChanged();
    }

    private void toggleApp(final AppEntry entry) {
        if (busy) return;
        if (entry.protectedPkg) {
            MainActivity.showQuietToast(this, getString(R.string.freeze_protected));
            return;
        }
        busy = true;
        final boolean targetEnable = !entry.enabled;
        statusText.setText(getString(
                targetEnable ? R.string.freeze_enabling_fmt : R.string.freeze_disabling_fmt,
                entry.label));

        executor.execute(new Runnable() {
            @Override
            public void run() {
                final LocalAdbClient.Result res = adbClient.setPackageEnabled(entry.packageName, targetEnable);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (res.ok) {
                            MainActivity.showQuietToast(
                                    AppManagerActivity.this,
                                    getString(targetEnable ? R.string.freeze_enabled_fmt : R.string.freeze_disabled_fmt, entry.label));
                            loadApps(false);
                        } else {
                            String err = LocaleHelper.formatAdbError(AppManagerActivity.this, res);
                            statusText.setText(err);
                            MainActivity.showQuietToast(AppManagerActivity.this, err);
                        }
                    }
                });
            }
        });
    }

    private void showRowMenu(final AppEntry entry) {
        final List<String> items = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (entry.enabled && entry.launchComponent != null) {
            items.add(getString(R.string.action_launch));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    AppLoader.launchApp(AppManagerActivity.this, entry);
                }
            });
        }
        if (!entry.protectedPkg) {
            items.add(getString(entry.enabled ? R.string.action_freeze : R.string.action_enable_back));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    toggleApp(entry);
                }
            });
            items.add(getString(R.string.action_force_stop));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    executor.execute(new Runnable() {
                        @Override
                        public void run() {
                            final LocalAdbClient.Result res = adbClient.forceStop(entry.packageName);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    String msg = res.ok
                                            ? getString(R.string.toast_stopped_fmt, entry.label)
                                            : LocaleHelper.formatAdbError(AppManagerActivity.this, res);
                                    MainActivity.showQuietToast(AppManagerActivity.this, msg);
                                }
                            });
                        }
                    });
                }
            });
        }
        items.add(getString(R.string.action_app_info));
        actions.add(new Runnable() {
            @Override
            public void run() {
                AppLoader.openAppDetails(AppManagerActivity.this, entry.packageName);
            }
        });

        new AlertDialog.Builder(this, R.style.AetherDeckDialog)
                .setTitle(entry.label)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < actions.size()) {
                            actions.get(which).run();
                        }
                    }
                })
                .show();
    }

    private final class AppListAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visibleApps.size();
        }

        @Override
        public AppEntry getItem(int position) {
            return visibleApps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder vh;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(AppManagerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.row_bg);
                row.setPadding(dp(12), dp(11), dp(14), dp(11));

                ImageView icon = new ImageView(AppManagerActivity.this);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                final float r = dp(8);
                icon.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                    }
                });
                icon.setClipToOutline(true);
                LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(32), dp(32));
                iconLp.rightMargin = dp(14);
                row.addView(icon, iconLp);

                LinearLayout info = new LinearLayout(AppManagerActivity.this);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView name = new TextView(AppManagerActivity.this);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * fontScale);
                name.setTextColor(Color.parseColor("#E6ECF4"));
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(name);

                TextView pkg = new TextView(AppManagerActivity.this);
                pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fontScale);
                pkg.setTextColor(Color.parseColor("#5F6B7C"));
                pkg.setSingleLine(true);
                pkg.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(pkg);
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView badge = new TextView(AppManagerActivity.this);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fontScale);
                badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                badge.setPadding(dp(10), dp(4), dp(10), dp(4));
                badge.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = dp(12);
                row.addView(badge, badgeLp);

                vh = new ViewHolder(icon, name, pkg, badge);
                row.setTag(vh);
                convertView = row;
            } else {
                vh = (ViewHolder) convertView.getTag();
            }

            AppEntry e = getItem(position);
            Bitmap bmp = AppLoader.loadIcon(AppManagerActivity.this, e.packageName);
            if (bmp != null) {
                vh.icon.setImageBitmap(bmp);
            } else {
                vh.icon.setImageResource(R.drawable.ic_launcher);
            }
            vh.name.setText(e.label);
            vh.pkg.setText(e.packageName);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(999));
            if (e.protectedPkg) {
                vh.badge.setText(getString(R.string.badge_system));
                vh.badge.setTextColor(Color.parseColor("#8C96A6"));
                bg.setColor(0x14FFFFFF);
            } else if (!e.enabled) {
                vh.badge.setText(getString(R.string.badge_off));
                vh.badge.setTextColor(Color.parseColor("#FCA5A5"));
                bg.setColor(Color.parseColor("#381A22"));
            } else {
                vh.badge.setText(getString(R.string.badge_on));
                vh.badge.setTextColor(Color.parseColor("#86EFAC"));
                bg.setColor(Color.parseColor("#112C24"));
            }
            vh.badge.setBackground(bg);
            return convertView;
        }
    }

    private static final class ViewHolder {
        final ImageView icon;
        final TextView name;
        final TextView pkg;
        final TextView badge;

        ViewHolder(ImageView icon, TextView name, TextView pkg, TextView badge) {
            this.icon = icon;
            this.name = name;
            this.pkg = pkg;
            this.badge = badge;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
