package com.aetherdeck.launcher;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

public final class LocaleHelper {
    public static final String LANG_SYSTEM = "system";
    public static final String LANG_EN = "en";
    public static final String LANG_RU = "ru";

    private LocaleHelper() {}

    public static Context wrap(Context base) {
        String lang = Prefs.readLanguage(base);
        if (LANG_SYSTEM.equals(lang)) {
            return base;
        }
        Locale locale = new Locale(lang);
        Locale.setDefault(locale);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }

    public static Locale getActiveLocale(Context context) {
        String lang = Prefs.readLanguage(context);
        if (LANG_RU.equals(lang)) {
            return new Locale("ru", "RU");
        }
        if (LANG_EN.equals(lang)) {
            return Locale.ENGLISH;
        }
        Locale sys = context.getResources().getConfiguration().getLocales().get(0);
        return sys != null ? sys : Locale.ENGLISH;
    }

    public static String formatAdbError(Context context, LocalAdbClient.Result res) {
        if (res == null) {
            return context.getString(R.string.adb_err_generic_fmt, "unknown");
        }
        if (res.errorCode == LocalAdbClient.ERR_EMPTY_CMD) {
            return context.getString(R.string.adb_err_empty_cmd);
        }
        if (res.errorCode == LocalAdbClient.ERR_BAD_PKG) {
            return context.getString(R.string.adb_err_bad_pkg);
        }
        if (res.errorCode == LocalAdbClient.ERR_REJECTED) {
            return context.getString(R.string.adb_err_rejected);
        }
        if (res.errorCode == LocalAdbClient.ERR_AUTH_FAILED) {
            return context.getString(R.string.adb_err_auth_failed);
        }
        if (res.errorCode == LocalAdbClient.ERR_PROMPT_TIMEOUT) {
            return context.getString(R.string.adb_err_prompt);
        }
        if (res.errorCode == LocalAdbClient.ERR_UNAVAILABLE) {
            return context.getString(R.string.adb_err_unavailable_fmt, LocalAdbClient.DEFAULT_PORT, res.output);
        }
        if (res.errorCode == LocalAdbClient.ERR_UNEXPECTED) {
            return context.getString(R.string.adb_err_unexpected_fmt, res.output);
        }
        return context.getString(R.string.adb_err_generic_fmt, res.output);
    }
}
