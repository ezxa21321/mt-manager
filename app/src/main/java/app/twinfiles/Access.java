package app.twinfiles;

import android.content.pm.PackageManager;
import java.io.*;
import java.util.*;
import rikka.shizuku.Shizuku;

/** How privileged commands are started: a su binary, or the adb shell user through Shizuku. */
final class Access {
    private static final int REQUEST = 42;
    static String custom = "";
    static boolean shell;

    /** Command words for "su", from the setting or found automatically. */
    private static List<String> su() {
        if (!custom.trim().isEmpty()) return new ArrayList<>(Arrays.asList(custom.trim().split("\\s+")));
        for (String path : new String[]{"/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su"})
            if (new File(path).exists()) return new ArrayList<>(Collections.singletonList(path));
        return new ArrayList<>(Collections.singletonList("su"));
    }

    /** Runs a script with privileges; with a null script, starts an interactive shell. */
    static java.lang.Process start(String script, File dir) throws IOException {
        if (shell) {
            String[] words = script == null ? new String[]{"sh"} : new String[]{"sh", "-c", script + " 2>&1"};
            try {
                // newProcess is not public in Shizuku 13, so it is reached by reflection
                java.lang.reflect.Method method = Shizuku.class.getDeclaredMethod(
                        "newProcess", String[].class, String[].class, String.class);
                method.setAccessible(true);
                return (java.lang.Process) method.invoke(null, words, null, dir == null ? null : dir.getPath());
            } catch (Exception e) { throw new IOException("Shizuku is not available", e); }
        }
        List<String> words = su();
        if (script != null) Collections.addAll(words, "-c", script);
        ProcessBuilder builder = new ProcessBuilder(words).redirectErrorStream(true);
        if (dir != null) builder.directory(dir);
        return builder.start();
    }

    /** Asks Shizuku for permission and calls granted once shell access works. */
    static void requestShell(MainActivity a, Runnable granted) {
        Shizuku.addRequestPermissionResultListener((code, result) -> {
            if (code == REQUEST && result == PackageManager.PERMISSION_GRANTED && !shell) {
                shell = true;
                a.runOnUiThread(granted);
            }
        });
        Shizuku.addBinderReceivedListenerSticky(() -> {
            if (Shizuku.isPreV11()) return;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(REQUEST);
            else if (!shell) {
                shell = true;
                a.runOnUiThread(granted);
            }
        });
    }
}
