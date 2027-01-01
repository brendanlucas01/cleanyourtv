package com.lionlev.tv.capacity;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The apps the panel shows as bubbles: ones with a process and an icon of their own that are safe to ask Android
 * to close. Preinstalled streaming apps count; the platform's and the TV maker's apps never do (CleanupPolicy).
 */
final class RunningApps {
    static final String TAG = "CapacityPanel";
    private static final String DUMP_HEADER = "ACTIVITY MANAGER RUNNING PROCESSES";

    /** Why a scan has no list, or OK. */
    enum Status { OK, NO_PERMISSION, UNAVAILABLE }

    /** One open app; pssBytes is 0 while Android has not measured it yet. */
    static final class App {
        final String pkg, label;
        final long pssBytes;
        App(String pkg, String label, long pssBytes) { this.pkg = pkg; this.label = label; this.pssBytes = pssBytes; }
    }

    /** The bubbles, largest first, and every package with a process, excepted and protected ones included. */
    static final class Result {
        final Status status;
        final List<App> apps;
        final Set<String> running;
        private Result(Status status, List<App> apps, Set<String> running) {
            this.status = status;
            this.apps = apps;
            this.running = running;
        }
        static Result failed(Status status) { return new Result(status, Collections.emptyList(), Collections.emptySet()); }
    }

    private RunningApps() { }

    /** Reads Android's process list. Blocks for up to a few seconds: call it off the main thread. */
    static Result scan(Context context, DiagnosticSource source) {
        if (context.checkSelfPermission(android.Manifest.permission.DUMP) != PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "event=scan_refused reason=no_permission");
            return Result.failed(Status.NO_PERMISSION);
        }
        try {
            String dump = source.dump("activity", "processes");
            if (!dump.contains(DUMP_HEADER) || dump.contains("Permission Denial")) {
                Log.w(TAG, "event=scan_failed reason=unexpected_output length=" + dump.length());
                return Result.failed(Status.UNAVAILABLE);
            }
            Set<String> running = ProcessMemory.runningPackages(new StringReader(dump));
            Map<String, Long> pss = pssByPackage(ProcessMemory.readAll(new StringReader(dump)));
            List<App> apps = bubbles(context, running, pss);
            Log.i(TAG, "event=scan_done running=" + running.size() + " bubbles=" + apps.size());
            return new Result(Status.OK, apps, running);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Result.failed(Status.UNAVAILABLE);
        } catch (Exception failed) {   // the diagnostic read throws IOException, timeouts and execution failures
            Log.w(TAG, "event=scan_failed reason=" + failed.getClass().getSimpleName());
            return Result.failed(Status.UNAVAILABLE);
        }
    }

    /** Memory per package: its main process and its "package:name" ones added up. */
    static Map<String, Long> pssByPackage(List<ProcessMemory.Entry> processes) {
        Map<String, Long> bytes = new HashMap<>();
        for (ProcessMemory.Entry process : processes) {
            if (process.pssBytes <= 0) continue;
            int colon = process.name.indexOf(':');
            String pkg = colon < 0 ? process.name : process.name.substring(0, colon);
            bytes.merge(pkg, process.pssBytes, Long::sum);
        }
        return bytes;
    }

    /** The running apps with an icon that may be closed, largest first. */
    private static List<App> bubbles(Context context, Set<String> running, Map<String, Long> pss) {
        PackageManager pm = context.getPackageManager();
        Set<String> homes = new HashSet<>();
        for (ResolveInfo home : pm.queryIntentActivities(main(Intent.CATEGORY_HOME), 0)) {
            homes.add(home.activityInfo.packageName);
        }
        Set<String> excepted = context.getSharedPreferences("cleanup", Context.MODE_PRIVATE)
                .getStringSet("exceptions", Collections.emptySet());
        List<ResolveInfo> icons = new ArrayList<>(pm.queryIntentActivities(main(Intent.CATEGORY_LEANBACK_LAUNCHER), 0));
        icons.addAll(pm.queryIntentActivities(main(Intent.CATEGORY_LAUNCHER), 0));
        Set<String> seen = new HashSet<>();
        List<App> apps = new ArrayList<>();
        for (ResolveInfo icon : icons) {
            ApplicationInfo info = icon.activityInfo.applicationInfo;
            String pkg = info.packageName;
            if (!isOpen(info, running) || excepted.contains(pkg) || !seen.add(pkg)) continue;
            if (CleanupPolicy.protectedApp(pkg, context.getPackageName(), homes)) continue;
            apps.add(new App(pkg, info.loadLabel(pm).toString(), pss.containsKey(pkg) ? pss.get(pkg) : 0));
        }
        apps.sort((a, b) -> Long.compare(b.pssBytes, a.pssBytes));
        return apps;
    }

    /** True when the app is switched on, not force-stopped, and has a process. */
    private static boolean isOpen(ApplicationInfo info, Set<String> running) {
        return info.enabled && (info.flags & ApplicationInfo.FLAG_STOPPED) == 0 && running.contains(info.packageName);
    }

    private static Intent main(String category) {
        return new Intent(Intent.ACTION_MAIN).addCategory(category);
    }

    /**
     * Asks Android to kill the app's background processes. Not a force stop: what is in front or kept alive by a
     * service stays, and Android may start the app again. False when Android refuses the request.
     */
    static boolean close(Context context, String pkg) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        if (manager == null) return false;
        try {
            manager.killBackgroundProcesses(pkg);
            Log.i(TAG, "event=close_requested package=" + pkg);
            return true;
        } catch (SecurityException refused) {
            Log.w(TAG, "event=close_refused package=" + pkg);
            return false;
        }
    }
}
