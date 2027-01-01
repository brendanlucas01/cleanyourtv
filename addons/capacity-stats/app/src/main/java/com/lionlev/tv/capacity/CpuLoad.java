package com.lionlev.tv.capacity;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/**
 * How busy the processor is, without a permission: /proc/stat where the firmware still lets apps read it, else the
 * per-core idle counters in sysfs. Android 8 and later often hide the first, and some kernels lack the second, so
 * the answer can be "unknown".
 */
final class CpuLoad {
    static final int UNKNOWN = -1;
    private static final int MAX_CORES = 16;
    private static final int MAX_IDLE_STATES = 10;
    private static final int STAT_FIELDS = 8;

    /** Time counted so far and how much of it was idle; two of them give a load. */
    static final class Sample {
        final long total, idle;
        Sample(long total, long idle) { this.total = total; this.idle = idle; }
    }

    private Sample previous;

    /** Busy percent since the last call, or UNKNOWN on the first call and where neither source can be read. */
    int percent(long elapsedMicros) {
        Sample now = fromStat(firstLine("/proc/stat"));
        if (now == null) now = fromIdleCounters(elapsedMicros);
        int percent = busyPercent(previous, now);
        previous = now;
        return percent;
    }

    /** The load between two samples, 0 to 100, or UNKNOWN when either is missing or no time passed. */
    static int busyPercent(Sample before, Sample after) {
        if (before == null || after == null || after.total <= before.total) return UNKNOWN;
        long total = after.total - before.total;
        long busy = total - (after.idle - before.idle);
        return (int) Math.max(0, Math.min(100, Math.round(busy * 100.0 / total)));
    }

    /** The "cpu ..." line of /proc/stat (user nice system idle iowait irq softirq), or null if it is not one. */
    static Sample fromStat(String line) {
        if (line == null || !line.startsWith("cpu ")) return null;
        String[] fields = line.trim().split("\\s+");
        if (fields.length < 5) return null;
        long total = 0, idle = 0;
        for (int i = 1; i < Math.min(fields.length, STAT_FIELDS); i++) {
            long value = number(fields[i]);
            if (value < 0) return null;
            total += value;
            if (i == 4 || i == 5) idle += value;   // idle and iowait
        }
        return new Sample(total, idle);
    }

    /** Idle microseconds summed over every core against the time that passed, or null without sysfs counters. */
    private static Sample fromIdleCounters(long elapsedMicros) {
        long idle = 0;
        int cores = 0;
        while (cores < MAX_CORES) {
            long core = coreIdle(cores);
            if (core < 0) break;
            idle += core;
            cores++;
        }
        return cores == 0 ? null : new Sample(elapsedMicros * cores, idle);
    }

    /** One core's idle microseconds over all its idle states, or -1 when it has none. */
    private static long coreIdle(int core) {
        long sum = -1;
        for (int state = 0; state < MAX_IDLE_STATES; state++) {
            long time = number(firstLine("/sys/devices/system/cpu/cpu" + core + "/cpuidle/state" + state + "/time"));
            if (time < 0) break;
            sum = Math.max(sum, 0) + time;
        }
        return sum;
    }

    /** The text as a non-negative number, or -1. */
    private static long number(String text) {
        if (text == null) return -1;
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException notANumber) {
            return -1;
        }
    }

    /** The file's first line, or null when it is missing or the firmware refuses it. */
    private static String firstLine(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            return reader.readLine();
        } catch (IOException | SecurityException unreadable) {
            return null;
        }
    }
}
