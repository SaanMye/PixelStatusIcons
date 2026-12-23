package dev.saanmyetf.pixelstatusrev;

import android.content.Context;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class SystemUiSession {
    private static final String PIDOF = "/system/bin/pidof " + StatusIconModule.SYSTEM_UI;
    private static final String DUMP = "/system/bin/dumpsys -t 3 activity service "
            + StatusIconModule.SYSTEM_UI + "/.SystemUIService " + StatusIconModule.DUMP_ARGUMENT;
    private final Context context;
    private volatile String root = "UNCHECKED";
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    SystemUiSession(Context context) {
        this.context = context;
    }

    String root() { return root; }
    Snapshot snapshot() { return snapshot; }

    void checkRoot() {
        try {
            Result result = command("/system/bin/id -u", 7);
            root = result.timeout ? "TIMEOUT" : result.ok && result.output.trim().equals("0") ? "GRANTED" : "DENIED";
        } catch (IOException e) {
            root = "MISSING";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            root = "ERROR";
        }
    }

    void refresh() {
        if (!"GRANTED".equals(root)) return;
        try {
            int pid = pid();
            snapshot = pid > 0 ? Snapshot.parse(pid, command(DUMP, 4).output) : Snapshot.EMPTY;
        } catch (IOException e) {
            snapshot = Snapshot.EMPTY;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    Restart restart(long revision) {
        if (!"GRANTED".equals(root)) return Restart.NOT_SENT;
        boolean newProcess = false;
        try {
            int previous = pid();
            if (previous <= 0 || !command("test \"$(" + PIDOF + ")\" = " + previous
                    + " && /system/bin/kill -TERM " + previous, 4).ok) return Restart.NOT_SENT;
            snapshot = Snapshot.EMPTY;
            long deadline = SystemClock.elapsedRealtime() + 14_000;
            while (SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(380);
                int current = pid();
                if (current <= 0 || current == previous) continue;
                newProcess = true;
                snapshot = Snapshot.parse(current, command(DUMP, 4).output);
                if (snapshot.active && snapshot.applied && snapshot.revision == revision) return Restart.APPLIED;
            }
        } catch (IOException ignored) {
            return Restart.NOT_SENT;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return newProcess ? Restart.UNCONFIRMED : Restart.NO_NEW_PID;
    }

    enum Restart { APPLIED, UNCONFIRMED, NO_NEW_PID, NOT_SENT }

    private int pid() throws IOException, InterruptedException {
        Result result = command(PIDOF, 3);
        String value = result.output.trim();
        return result.ok && value.matches("[1-9][0-9]{0,8}") ? Integer.parseInt(value) : -1;
    }

    private Result command(String command, int limit) throws IOException, InterruptedException {
        File output = File.createTempFile("sysui-", ".txt", context.getCacheDir());
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true)
                    .redirectOutput(output).start();
            if (!process.waitFor(limit, TimeUnit.SECONDS)) return new Result(false, true, "");
            try (FileInputStream stream = new FileInputStream(output);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024];
                while (bytes.size() < 16_384) {
                    int count = stream.read(buffer);
                    if (count == -1) break;
                    bytes.write(buffer, 0, count);
                }
                return new Result(process.exitValue() == 0, false, bytes.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            output.delete();
        }
    }

    private record Result(boolean ok, boolean timeout, String output) {}

    record Snapshot(int pid, long revision, boolean active, boolean applied, boolean single,
            int sims, int signals, boolean stackHook, boolean liveOrder, boolean liveSim, boolean liveBattery,
            int runtime, String issue, String coverage, String diagnostic) {
        static final Snapshot EMPTY = empty(-1);
        private static Snapshot empty(int pid) {
            return new Snapshot(pid, -1, false, false, false, -1, -1, false,
                    false, false, false, 0, "none", "----/----/----", "");
        }

        static Snapshot parse(int pid, String result) {
            for (String line : result.split("\\R")) {
                String trace = line.strip();
                if (!trace.startsWith(StatusIconModule.DUMP_PREFIX)) continue;
                Map<String, String> values = new HashMap<>();
                for (String item : trace.substring(StatusIconModule.DUMP_PREFIX.length()).split(" ")) {
                    String[] pair = item.split("=", 2);
                    if (pair.length == 2) values.put(pair[0], pair[1]);
                }
                try {
                    if (Integer.parseInt(values.get("pid")) != pid) continue;
                    return new Snapshot(pid, Long.parseLong(values.get("revision")), true,
                            Boolean.parseBoolean(values.get("applied")), Boolean.parseBoolean(values.get("single")),
                            Integer.parseInt(values.get("sims")), Integer.parseInt(values.get("signals")),
                            Boolean.parseBoolean(values.get("stack")), Boolean.parseBoolean(values.get("liveOrder")),
                            Boolean.parseBoolean(values.get("liveSim")), Boolean.parseBoolean(values.get("liveBattery")),
                            Integer.parseInt(values.getOrDefault("runtime", "2")),
                            values.getOrDefault("issue", "none"), values.getOrDefault("coverage", "----/----/----"), trace);
                } catch (NumberFormatException ignored) { }
            }
            return empty(pid);
        }
    }
}
