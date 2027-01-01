package com.lionlev.tv.capacity;

import java.util.Set;

/** Conservative allow-list: only ordinary, explicitly selected TV apps. */
final class CleanupPolicy {
    /** The platform and the TV makers' own apps: inputs, the tuner, the remote and factory tools live here. */
    private static final String[] PROTECTED_PREFIXES = {
            "com.gathin.", "com.android.", "com.tcl.", "com.hisense.", "com.jamdeo.", "com.mediatek.", "com.mstar.",
    };
    static boolean protectedApp(String name, String self, Set<String> homes) {
        return name == null || name.equals(self) || homes.contains(name)
                || hasProtectedPrefix(name)
                || name.equals("com.google.android.gms")
                || name.equals("com.google.android.apps.mediashell")
                || name.equals("com.google.android.tvlauncher")
                || name.equals("com.google.android.apps.tv.launcherx")
                || name.equals("com.google.android.tvrecommendations")
                || name.equals("com.google.android.katniss")
                || name.equals("com.google.android.tv.remote.service")
                || name.equals("io.github.pbanddev.tatami")
                || name.toLowerCase(java.util.Locale.ROOT).contains("chromecast");
    }
    private static boolean hasProtectedPrefix(String name) {
        for (String prefix : PROTECTED_PREFIXES) if (name.startsWith(prefix)) return true;
        return false;
    }
    static boolean eligible(String name, boolean system, String self, Set<String> homes) {
        return !system && !protectedApp(name, self, homes);
    }
}
