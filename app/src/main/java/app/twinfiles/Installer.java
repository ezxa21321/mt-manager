package app.twinfiles;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Own installer for APK files and split APK sets (APKS, XAPK). */
final class Installer {
    private static final String ACTION = "app.twinfiles.INSTALL_STATUS";
    private static boolean listening;
    private static final Set<Integer> sessions = new HashSet<>();

    static void open(MainActivity a, File file) {
        File work = new File(a.getCacheDir(), "install");
        List<File> parts = new ArrayList<>();
        a.run(() -> {
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) parts.add(file);
            else unpack(file, work, parts);
        }, () -> confirm(a, file, parts));
    }

    private static void unpack(File set, File work, List<File> parts) throws IOException {
        Files.createDirectories(work.toPath());
        File[] old = work.listFiles();
        if (old != null) for (File f : old) f.delete();
        try (ZipFile zip = new ZipFile(set)) {
            ZipEntry universal = zip.getEntry("universal.apk");
            String abi = Build.SUPPORTED_ABIS[0].replace('-', '_');
            for (ZipEntry e : Collections.list(zip.entries())) {
                String name = e.getName();
                if (!name.endsWith(".apk") || (universal != null && !name.equals("universal.apk"))) continue;
                // bundletool sets: skip standalone and instant builds and other SDK variants
                if (name.startsWith("standalones/") || name.startsWith("instant/") || name.matches(".*_\\d+\\.apk")) continue;
                boolean cpu = name.matches(".*(arm64_v8a|armeabi_v7a|armeabi|x86_64|x86)\\.apk");
                if (cpu && !name.endsWith(abi + ".apk")) continue;
                File out = new File(work, parts.size() + ".apk");
                try (InputStream in = zip.getInputStream(e)) { Files.copy(in, out.toPath()); }
                parts.add(out);
            }
        }
        if (parts.isEmpty()) throw new IOException("No APK files inside");
    }

    private static void confirm(MainActivity a, File file, List<File> parts) {
        PackageManager pm = a.getPackageManager();
        PackageInfo info = null;
        File main = null;
        for (File part : parts) {
            info = pm.getPackageArchiveInfo(part.getPath(), 0);
            if (info != null && info.applicationInfo != null) { main = part; break; }
        }
        if (main == null) { a.toast("This is not a valid APK"); return; }
        info.applicationInfo.sourceDir = info.applicationInfo.publicSourceDir = main.getPath();
        String installed = null;
        try { installed = pm.getPackageInfo(info.packageName, 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        long size = 0;
        for (File part : parts) size += part.length();
        String text = info.packageName + "\nVersion: " + info.versionName
                + (installed == null ? "" : "\nInstalled: " + installed)
                + "\nSize: " + android.text.format.Formatter.formatShortFileSize(a, size)
                + "\nParts: " + parts.size();
        new MaterialAlertDialogBuilder(a).setIcon(info.applicationInfo.loadIcon(pm))
                .setTitle(info.applicationInfo.loadLabel(pm)).setMessage(text)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(installed == null ? "Install" : "Update", (d, w) -> install(a, parts)).show();
    }

    private static void install(MainActivity a, List<File> parts) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            a.toast("Allow installs, then tap Install again");
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName())));
            return;
        }
        listen(a.getApplicationContext());
        a.run(() -> {
            PackageInstaller installer = a.getPackageManager().getPackageInstaller();
            int id = installer.createSession(new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL));
            sessions.add(id);
            try (PackageInstaller.Session session = installer.openSession(id)) {
                for (int i = 0; i < parts.size(); i++) {
                    try (OutputStream out = session.openWrite("part" + i, 0, parts.get(i).length())) {
                        Files.copy(parts.get(i).toPath(), out);
                        session.fsync(out);
                    }
                }
                PendingIntent status = PendingIntent.getBroadcast(a, id,
                        new Intent(ACTION).setPackage(a.getPackageName()),
                        PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
                session.commit(status.getIntentSender());
            }
        });
    }

    private static void listen(Context app) {
        if (listening) return;
        listening = true;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                // ignore broadcasts that do not belong to a session started here
                if (!sessions.contains(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))) return;
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent ask = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (ask != null) context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
                String message = status == PackageInstaller.STATUS_SUCCESS ? "Installed"
                        : "Install failed: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show();
            }
        };
        if (Build.VERSION.SDK_INT >= 33)
            app.registerReceiver(receiver, new IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(receiver, new IntentFilter(ACTION));
    }
}
