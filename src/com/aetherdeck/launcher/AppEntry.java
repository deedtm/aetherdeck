package com.aetherdeck.launcher;

import android.content.ComponentName;

public final class AppEntry {
    public final String packageName;
    public final String label;
    public final ComponentName launchComponent;
    public final boolean isLeanback;
    public final boolean isSystem;
    public final boolean enabled;
    public final boolean protectedPkg;

    public AppEntry(String packageName,
                    String label,
                    ComponentName launchComponent,
                    boolean isLeanback,
                    boolean isSystem,
                    boolean enabled,
                    boolean protectedPkg) {
        this.packageName = packageName;
        this.label = label;
        this.launchComponent = launchComponent;
        this.isLeanback = isLeanback;
        this.isSystem = isSystem;
        this.enabled = enabled;
        this.protectedPkg = protectedPkg;
    }
}
