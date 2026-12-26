package com.aetherdeck.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.Settings;
import android.util.LruCache;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class AppLoader {
    private static final int BANNER_W = 240;
    private static final int BANNER_H = 135;
    private static final int ICON_PX = 96;

    private static final String[] TV_CENTER_CANDIDATES = {
            "com.mediatek.wwtv.tvcenter",
            "com.google.android.tv",
            "com.android.tv"
    };

    private static final Set<String> PROTECTED_EXACT = new HashSet<>();
    private static final String[] PROTECTED_PREFIXES = {
            "com.android.providers.",
            "com.android.networkstack",
            "com.android.wifi"
    };

    static {
        Collections.addAll(PROTECTED_EXACT,
                "android",
                "com.aetherdeck.launcher",
                "com.android.systemui",
                "com.android.tv.settings",
                "com.android.shell",
                "com.android.vpndialogs",
                "com.android.bluetooth",
                "com.android.packageinstaller",
                "com.google.android.packageinstaller",
                "com.google.android.permissioncontroller",
                "com.google.android.webview",
                "com.mediatek.wwtv.webview",
                "com.google.android.inputmethod.latin",
                "com.dolby.android.audio.service",
                "com.mediatek.tv.service",
                "com.mediatek.tvinput",
                "com.mediatek.network",
                "com.mediatek.autopair",
                "com.homwee.dynamicbacklight",
                "com.homwee.overlay.tvservice",
                "com.homwee.synckey",
                "com.android.se",
                "com.android.keychain",
                "com.android.externalstorage",
                "com.android.inputdevices"
        );
    }

    // Tight bounded caches (~3 MB total max) so the launcher stays featherweight on 1GB RAM.
    private static final LruCache<String, Bitmap> ICON_CACHE = new LruCache<String, Bitmap>(1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private static final LruCache<String, Bitmap> BANNER_CACHE = new LruCache<String, Bitmap>(2 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private AppLoader() {}

    public static void clearCaches() {
        ICON_CACHE.evictAll();
        BANNER_CACHE.evictAll();
    }

    public static String findTvCenterPackage(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : TV_CENTER_CANDIDATES) {
            try {
                pm.getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
                return pkg;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return null;
    }

    public static boolean isProtectedPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (PROTECTED_EXACT.contains(pkg)) return true;
        for (String prefix : PROTECTED_PREFIXES) {
            if (pkg.startsWith(prefix)) return true;
        }
        return false;
    }

    public static List<AppEntry> loadLaunchableApps(Context context) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        Map<String, AppEntry> map = new LinkedHashMap<>();

        // 1. Leanback TV launcher activities first (preferred for TV UI & banners)
        Intent leanbackIntent = new Intent(Intent.ACTION_MAIN);
        leanbackIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : safeQuery(pm, leanbackIntent)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || selfPkg.equals(ai.packageName)) continue;
            if (map.containsKey(ai.packageName)) continue;
            map.put(ai.packageName, buildEntry(pm, ri, true));
        }

        // 2. Standard Android launcher activities (picks up sideloaded mobile APKs like ByeByeDPI, Exclave)
        Intent mobileIntent = new Intent(Intent.ACTION_MAIN);
        mobileIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : safeQuery(pm, mobileIntent)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || selfPkg.equals(ai.packageName)) continue;
            if (map.containsKey(ai.packageName)) continue;
            map.put(ai.packageName, buildEntry(pm, ri, false));
        }

        List<AppEntry> list = new ArrayList<>(map.values());
        sortByLabel(list, LocaleHelper.getActiveLocale(context));
        return list;
    }

    public static List<AppEntry> loadAllInstalledApps(Context context) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        List<ApplicationInfo> apps = pm.getInstalledApplications(
                PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS);
        List<AppEntry> out = new ArrayList<>();
        for (ApplicationInfo ai : apps) {
            if (ai == null || selfPkg.equals(ai.packageName)) continue;
            String label = safeLabel(pm, ai);
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            boolean enabled = ai.enabled;
            ComponentName cn = null;
            Intent launch = pm.getLeanbackLaunchIntentForPackage(ai.packageName);
            boolean isLeanback = launch != null;
            if (launch == null) {
                launch = pm.getLaunchIntentForPackage(ai.packageName);
            }
            if (launch != null) {
                cn = launch.getComponent();
            }
            out.add(new AppEntry(
                    ai.packageName,
                    label,
                    cn,
                    isLeanback,
                    isSystem,
                    enabled,
                    isProtectedPackage(ai.packageName)));
        }
        sortByLabel(out, LocaleHelper.getActiveLocale(context));
        return out;
    }

    private static AppEntry buildEntry(PackageManager pm, ResolveInfo ri, boolean leanback) {
        ActivityInfo ai = ri.activityInfo;
        String pkg = ai.packageName;
        CharSequence raw = ri.loadLabel(pm);
        String label = (raw != null && raw.length() > 0) ? raw.toString().trim() : pkg;
        ApplicationInfo appInfo = ai.applicationInfo;
        boolean isSystem = appInfo != null && ((appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0);
        boolean enabled = appInfo == null || appInfo.enabled;
        ComponentName cn = new ComponentName(pkg, ai.name);
        return new AppEntry(pkg, label, cn, leanback, isSystem, enabled, isProtectedPackage(pkg));
    }

    private static List<ResolveInfo> safeQuery(PackageManager pm, Intent intent) {
        try {
            List<ResolveInfo> res = pm.queryIntentActivities(intent, 0);
            return res != null ? res : Collections.<ResolveInfo>emptyList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private static String safeLabel(PackageManager pm, ApplicationInfo ai) {
        try {
            CharSequence cs = ai.loadLabel(pm);
            if (cs != null && cs.length() > 0) return cs.toString().trim();
        } catch (Exception ignored) {
        }
        return ai.packageName;
    }

    private static void sortByLabel(List<AppEntry> list, Locale locale) {
        final Collator collator = Collator.getInstance(locale);
        collator.setStrength(Collator.PRIMARY);
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                int c = collator.compare(a.label, b.label);
                return c != 0 ? c : a.packageName.compareTo(b.packageName);
            }
        });
    }

    public static Bitmap loadBanner(Context context, AppEntry entry) {
        if (!entry.isLeanback) return null;
        Bitmap cached = BANNER_CACHE.get(entry.packageName);
        if (cached != null && !cached.isRecycled()) return cached;
        PackageManager pm = context.getPackageManager();
        Drawable d = null;
        try {
            if (entry.launchComponent != null) {
                d = pm.getActivityBanner(entry.launchComponent);
            }
        } catch (Exception ignored) {
        }
        if (d == null) {
            try {
                d = pm.getApplicationBanner(entry.packageName);
            } catch (Exception ignored) {
            }
        }
        if (d == null) return null;
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        boolean isWide = (iw > 0 && ih > 0) && ((float) iw / ih >= 1.35f);
        Bitmap bmp = renderToBitmap(d, BANNER_W, BANNER_H, isWide);
        if (bmp != null) BANNER_CACHE.put(entry.packageName, bmp);
        return bmp;
    }

    public static Bitmap loadIcon(Context context, String packageName) {
        Bitmap cached = ICON_CACHE.get(packageName);
        if (cached != null && !cached.isRecycled()) return cached;
        PackageManager pm = context.getPackageManager();
        Drawable d;
        try {
            d = pm.getApplicationIcon(packageName);
        } catch (Exception e) {
            return null;
        }
        if (d == null) return null;
        Bitmap bmp = renderToBitmap(d, ICON_PX, ICON_PX, false);
        if (bmp != null) ICON_CACHE.put(packageName, bmp);
        return bmp;
    }

    private static Bitmap renderToBitmap(Drawable d, int targetW, int targetH, boolean cropFill) {
        try {
            Bitmap.Config cfg = cropFill ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
            if (d instanceof BitmapDrawable) {
                Bitmap src = ((BitmapDrawable) d).getBitmap();
                if (src != null && src.getWidth() > 0 && src.getHeight() > 0) {
                    if (src.getWidth() == targetW && src.getHeight() == targetH && src.getConfig() == cfg) {
                        return src;
                    }
                    float scale = cropFill
                            ? Math.max((float) targetW / src.getWidth(), (float) targetH / src.getHeight())
                            : Math.min((float) targetW / src.getWidth(), (float) targetH / src.getHeight());
                    int sw = Math.max(1, Math.round(src.getWidth() * scale));
                    int sh = Math.max(1, Math.round(src.getHeight() * scale));
                    if (!cropFill && sw <= targetW && sh <= targetH) {
                        return Bitmap.createScaledBitmap(src, sw, sh, true);
                    }
                    Bitmap out = Bitmap.createBitmap(targetW, targetH, cfg);
                    Canvas c = new Canvas(out);
                    if (cropFill) {
                        c.drawColor(0xFF141922);
                    }
                    int dx = (targetW - sw) / 2;
                    int dy = (targetH - sh) / 2;
                    Bitmap scaled = Bitmap.createScaledBitmap(src, sw, sh, true);
                    c.drawBitmap(scaled, dx, dy, null);
                    if (scaled != src) scaled.recycle();
                    return out;
                }
            }
            Bitmap out = Bitmap.createBitmap(targetW, targetH, cfg);
            Canvas c = new Canvas(out);
            if (cropFill) {
                c.drawColor(0xFF141922);
            }
            d.setBounds(0, 0, targetW, targetH);
            d.draw(c);
            return out;
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    public static boolean launchApp(Context context, AppEntry entry) {
        PackageManager pm = context.getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(entry.packageName);
        if (intent == null) {
            intent = pm.getLaunchIntentForPackage(entry.packageName);
        }
        if (intent == null && entry.launchComponent != null) {
            intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(entry.launchComponent);
        }
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void openAppDetails(Context context, String packageName) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + packageName));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    public static void requestUninstall(Context context, String packageName) {
        try {
            Intent i = new Intent(Intent.ACTION_DELETE);
            i.setData(Uri.parse("package:" + packageName));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
        } catch (Exception ignored) {
        }
    }
}
