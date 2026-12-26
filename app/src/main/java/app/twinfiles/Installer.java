package app.twinfiles;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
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

    static void open(MainActivity a, File file, Runnable browse) {
        File work = new File(a.getCacheDir(), "install");
        List<File> parts = new ArrayList<>();
        a.run(() -> {
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) parts.add(file);
            else unpack(file, work, parts);
        }, () -> sheet(a, file, parts, browse));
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

    private static void sheet(MainActivity a, File file, List<File> parts, Runnable browse) {
        PackageManager pm = a.getPackageManager();
        PackageInfo info = null;
        File main = null;
        for (File part : parts) {
            info = pm.getPackageArchiveInfo(part.getPath(), PackageManager.GET_PERMISSIONS);
            if (info != null && info.applicationInfo != null) { main = part; break; }
        }
        if (main == null) { a.toast("Not a valid APK, showing contents"); browse.run(); return; }
        ApplicationInfo app = info.applicationInfo;
        app.sourceDir = app.publicSourceDir = main.getPath();
        String name = info.packageName;
        String[] permissions = info.requestedPermissions;
        String installed = null;
        try { installed = pm.getPackageInfo(name, 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        long size = 0;
        for (File part : parts) size += part.length();

        BottomSheetDialog sheet = new BottomSheetDialog(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 24), dp(a, 24), dp(a, 24), dp(a, 16));

        ImageView icon = new ImageView(a);
        icon.setImageDrawable(app.loadIcon(pm));
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(dp(a, 72), dp(a, 72));
        middle.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(icon, middle);
        box.addView(label(a, app.loadLabel(pm), 22, 1f));
        box.addView(label(a, name, 13, 0.7f));
        box.addView(label(a, (installed == null ? "" : installed + "  \u2192  ") + info.versionName
                + "  \u2022  " + android.text.format.Formatter.formatShortFileSize(a, size)
                + (parts.size() > 1 ? "  \u2022  " + parts.size() + " parts" : ""), 14, 1f));
        box.addView(label(a, "Android API: min " + app.minSdkVersion + ", target " + app.targetSdkVersion, 13, 0.7f));

        int filled = com.google.android.material.R.attr.materialButtonStyle;
        int tonal = com.google.android.material.R.attr.materialIconButtonFilledTonalStyle;
        int outlined = com.google.android.material.R.attr.materialButtonOutlinedStyle;
        button(a, box, filled, installed == null ? "Install" : "Update", () -> { sheet.dismiss(); install(a, parts); });
        button(a, box, tonal, "Open", () -> { sheet.dismiss(); browse.run(); });

        LinearLayout row = new LinearLayout(a);
        if (permissions != null)
            button(a, row, outlined, "Permissions", () -> new MaterialAlertDialogBuilder(a)
                    .setTitle("Permissions: " + permissions.length)
                    .setItems(permissions, null).setPositiveButton("Close", null).show());
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".apk"))
            button(a, row, outlined, "Sign", () -> { sheet.dismiss(); Tools.sign(a, file); });
        box.addView(row);
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
            String[] current = {app.loadLabel(pm).toString(), name, String.valueOf(info.versionName),
                    String.valueOf(info.getLongVersionCode()), String.valueOf(app.minSdkVersion), String.valueOf(app.targetSdkVersion)};
            button(a, box, outlined, "Edit info", () -> { sheet.dismiss(); ManifestEditor.open(a, file, current); });
        }

        Intent launch = pm.getLaunchIntentForPackage(name);
        if (installed != null) {
            LinearLayout existing = new LinearLayout(a);
            if (launch != null) button(a, existing, outlined, "Launch", () -> a.startActivity(launch));
            button(a, existing, outlined, "App info", () -> a.startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + name))));
            box.addView(existing);
        }

        ScrollView scroll = new ScrollView(a);
        scroll.addView(box);
        sheet.setContentView(scroll);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        sheet.show();
        icon.setScaleX(0.4f);
        icon.setScaleY(0.4f);
        icon.animate().scaleX(1f).scaleY(1f).setDuration(450)
                .setInterpolator(new android.view.animation.OvershootInterpolator());
    }

    private static int dp(Context c, int value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }

    private static TextView label(Context c, CharSequence text, int sp, float alpha) {
        TextView view = new TextView(c);
        view.setText(text);
        view.setTextSize(sp);
        view.setAlpha(alpha);
        view.setGravity(Gravity.CENTER);
        view.setPadding(0, dp(c, 4), 0, dp(c, 4));
        return view;
    }

    /** Full width in a column, equal shares in a row. */
    private static void button(MainActivity a, LinearLayout into, int style, String text, Runnable action) {
        MaterialButton button = new MaterialButton(a, null, style);
        button.setText(text);
        button.setMinHeight(dp(a, 52));
        button.setCornerRadius(dp(a, 26));
        button.setOnClickListener(v -> action.run());
        boolean row = into.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(row ? 0 : -1, -2, row ? 1 : 0);
        size.setMargins(row ? dp(a, 4) : 0, dp(a, 4), row ? dp(a, 4) : 0, 0);
        into.addView(button, size);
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
