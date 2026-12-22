package app.twinfiles;

import android.content.Intent;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class MainActivity extends AppCompatActivity {
    private final Pane[] panes = new Pane[2];
    private MaterialToolbar bar;
    private boolean busy, rootMode, showHidden;
    private final Set<File> rootDirs = new HashSet<>();

    private class Pane {
        File root = Environment.getExternalStorageDirectory();
        File dir = root;
        final List<File> files = new ArrayList<>();
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(MainActivity.this, android.R.layout.simple_list_item_1) {
            @Override public View getView(int pos, View old, ViewGroup parent) {
                TextView row = (TextView) super.getView(pos, old, parent);
                boolean folder = pos == 0 || isDir(files.get(pos - 1));
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(folder ? R.drawable.ic_folder : R.drawable.ic_file, 0, 0, 0);
                row.setCompoundDrawablePadding(16);
                return row;
            }
        };
        final TextView path = new TextView(MainActivity.this);

        View build(int index) {
            LinearLayout box = new LinearLayout(MainActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            path.setPadding(16, 16, 16, 16);
            path.setSingleLine();
            path.setEllipsize(android.text.TextUtils.TruncateAt.START);
            ListView list = new ListView(MainActivity.this);
            list.setAdapter(adapter);
            list.setOnItemClickListener((p, v, pos, id) -> {
                if (pos == 0) { if (!dir.equals(root)) dir = dir.getParentFile(); }
                else if (isDir(files.get(pos - 1))) dir = files.get(pos - 1);
                else open(files.get(pos - 1), panes[1 - index].dir);
                load();
            });
            list.setOnItemLongClickListener((p, v, pos, id) -> {
                if (pos > 0) actions(files.get(pos - 1), panes[1 - index].dir);
                return true;
            });
            box.addView(path);
            box.addView(list);
            return box;
        }

        void load() {
            files.clear();
            if (rootMode) {
                try {
                    String out = su("cd " + q(dir) + " && for f in * .[!.]* ..?*; do [ -e \"$f\" ] || continue; "
                            + "if [ -d \"$f\" ]; then echo \"d$f\"; else echo \"f$f\"; fi; done");
                    for (String line : out.split("\n")) {
                        if (line.length() < 2) continue;
                        File f = new File(dir, line.substring(1));
                        if (line.charAt(0) == 'd') rootDirs.add(f); else rootDirs.remove(f);
                        files.add(f);
                    }
                } catch (IOException e) { toast(e.getMessage()); }
            } else {
                File[] found = dir.listFiles();
                if (found != null) Collections.addAll(files, found);
            }
            if (!showHidden) files.removeIf(f -> f.getName().startsWith("."));
            files.sort(Comparator.comparing((File f) -> !isDir(f))
                    .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            path.setText(dir.getPath());
            adapter.clear();
            adapter.add("..");
            for (File f : files) adapter.add(f.getName());
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        showHidden = getPreferences(MODE_PRIVATE).getBoolean("hidden", false);
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setFitsSystemWindows(true);
        bar = new MaterialToolbar(this);
        bar.setTitle("TwinFiles");
        bar.getMenu().add("New folder (left)").setOnMenuItemClickListener(i -> newFolder(panes[0].dir));
        bar.getMenu().add("New folder (right)").setOnMenuItemClickListener(i -> newFolder(panes[1].dir));
        bar.getMenu().add("Root on/off").setOnMenuItemClickListener(i -> toggleRoot());
        bar.getMenu().add("Terminal").setOnMenuItemClickListener(i -> terminal());
        bar.getMenu().add("Settings").setOnMenuItemClickListener(i -> settings());
        screen.addView(bar);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            panes[i] = new Pane();
            row.addView(panes[i].build(i), new LinearLayout.LayoutParams(0, -1, 1));
        }
        screen.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(screen);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Environment.isExternalStorageManager()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        }
        reload();
    }

    private void reload() { for (Pane p : panes) p.load(); }

    private void actions(File src, File otherDir) {
        String[] items = {"Copy →", "Move →", "Rename", "Delete", "Compress to ZIP →"};
        new MaterialAlertDialogBuilder(this).setTitle(src.getName()).setItems(items, (d, which) -> {
            File target = new File(otherDir, src.getName());
            if (rootMode && which != 2 && which != 3) {
                if (which == 4) toast("ZIP is not supported in root mode");
                else run(() -> transfer(src, target, which == 1));
                return;
            }
            if (which == 0) run(() -> copy(src, target));
            if (which == 1) run(() -> { copy(src, target); delete(src); });
            if (which == 2) ask("New name", src.getName(), name ->
                    run(() -> {
                        File to = new File(src.getParentFile(), name);
                        if (rootMode) transfer(src, to, true); else Files.move(src.toPath(), to.toPath());
                    }));
            if (which == 3) new MaterialAlertDialogBuilder(this)
                    .setMessage("Delete " + src.getName() + " permanently?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (x, y) -> run(() -> {
                        if (!rootMode) { delete(src); return; }
                        if (src.getParent().equals("/")) throw new IOException("Cannot delete a system folder");
                        su("rm -rf -- " + q(src));
                    })).show();
            if (which == 4) run(() -> zip(src, new File(otherDir, src.getName() + ".zip")));
        }).show();
    }

    private void open(File f, File otherDir) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (rootMode) {
            try {
                File tmp = new File(getCacheDir(), f.getName());
                tmp.createNewFile();
                su("cat " + q(f) + " > " + q(tmp));
                if (n.matches(".*\\.(apk|zip|jar)")) { toast("Copy it to phone storage first"); return; }
                if (!view(tmp, n)) edit(tmp, f);
            } catch (IOException e) { toast(e.getMessage()); }
            return;
        }
        if (view(f, n)) return;
        if (n.endsWith(".apk")) {
            new MaterialAlertDialogBuilder(this).setTitle(f.getName())
                    .setItems(new String[]{"Install", "Extract →"}, (d, w) -> {
                        if (w == 0) install(f); else run(() -> unzip(f, new File(otherDir, f.getName() + "_files")));
                    }).show();
        } else if (n.endsWith(".zip") || n.endsWith(".jar")) {
            new MaterialAlertDialogBuilder(this).setTitle("Extract to the other pane?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Extract", (d, w) ->
                            run(() -> unzip(f, new File(otherDir, f.getName() + "_files")))).show();
        } else if (f.length() > 256 * 1024) {
            hex(f);
        } else edit(f, f);
    }

    private void edit(File f, File target) {
        try {
            EditText text = new EditText(this);
            text.setText(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(f.toPath()))).toString());
            text.setTypeface(android.graphics.Typeface.MONOSPACE);
            text.setGravity(Gravity.TOP);
            new MaterialAlertDialogBuilder(this).setTitle(f.getName()).setView(text)
                    .setNegativeButton("Close", null)
                    .setPositiveButton("Save", (d, w) -> {
                        String body = text.getText().toString();
                        run(() -> {
                            Files.write(f.toPath(), body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            if (!f.equals(target)) su("cat " + q(f) + " > " + q(target));
                        });
                    }).show();
        } catch (IOException e) {
            hex(f);
        }
    }

    private boolean view(File f, String n) {
        if (n.matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)")) { music(f); return true; }
        try {
            View content;
            if (n.matches(".*\\.(png|jpe?g|webp|gif|bmp|heic)")) {
                ImageView image = new ImageView(this);
                image.setAdjustViewBounds(true);
                android.graphics.drawable.Drawable d = android.graphics.ImageDecoder.decodeDrawable(
                        android.graphics.ImageDecoder.createSource(f), (dec, info, src) -> {
                            int max = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            dec.setTargetSampleSize(Math.max(1, max / 2048));
                        });
                image.setImageDrawable(d);
                if (d instanceof android.graphics.drawable.Animatable) ((android.graphics.drawable.Animatable) d).start();
                content = image;
            } else if (n.matches(".*\\.(mp4|mkv|webm|3gp|mov)")) {
                VideoView video = new VideoView(this);
                video.setMinimumHeight(600);
                video.setVideoPath(f.getPath());
                MediaController controls = new MediaController(this);
                controls.setAnchorView(video);
                video.setMediaController(controls);
                video.setOnPreparedListener(m -> { video.start(); controls.show(0); });
                content = video;
            } else if (n.matches(".*\\.(ttf|otf)")) {
                TextView sample = new TextView(this);
                sample.setTypeface(android.graphics.Typeface.createFromFile(f));
                sample.setTextSize(28);
                sample.setPadding(32, 32, 32, 32);
                sample.setText("The quick brown fox jumps over the lazy dog\nABCDEFG abcdefg\n0123456789 !?&@");
                content = sample;
            } else return false;
            new MaterialAlertDialogBuilder(this).setTitle(f.getName()).setView(content)
                    .setPositiveButton("Close", null).show();
        } catch (Exception e) { toast("Could not open: " + e.getMessage()); }
        return true;
    }

    private boolean settings() {
        boolean[] checked = { showHidden };
        new MaterialAlertDialogBuilder(this).setTitle("Settings")
                .setMultiChoiceItems(new String[]{"Show hidden files"}, checked, (d, i, on) -> {
                    showHidden = on;
                    getPreferences(MODE_PRIVATE).edit().putBoolean("hidden", on).apply();
                    reload();
                })
                .setPositiveButton("Close", null).show();
        return true;
    }

    private void music(File f) {
        android.media.MediaPlayer player = new android.media.MediaPlayer();
        try {
            player.setDataSource(f.getPath());
            player.prepare();
        } catch (IOException e) {
            player.release();
            toast("Could not open: " + e.getMessage());
            return;
        }
        SeekBar seek = new SeekBar(this);
        seek.setPadding(48, 32, 48, 32);
        seek.setMax(player.getDuration());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) player.seekTo(value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        Handler timer = new Handler(Looper.getMainLooper());
        Runnable tick = new Runnable() {
            @Override public void run() {
                seek.setProgress(player.getCurrentPosition());
                timer.postDelayed(this, 500);
            }
        };
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(f.getName()).setView(seek)
                .setNeutralButton("Pause / Play", null)
                .setPositiveButton("Close", null)
                .setOnDismissListener(d -> { timer.removeCallbacks(tick); player.release(); })
                .show();
        dialog.getButton(-3).setOnClickListener(v -> {
            if (player.isPlaying()) player.pause(); else player.start();
        });
        player.start();
        tick.run();
    }

    private void hex(File f) {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            byte[] buf = new byte[4096];
            int size = Math.max(0, in.read(buf));
            byte[] data = Arrays.copyOf(buf, size);
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < data.length; i++) {
                if (i % 8 == 0) out.append(String.format("\n%08X  ", i));
                out.append(String.format("%02X ", data[i] & 0xFF));
            }
            TextView text = new TextView(this);
            text.setTypeface(android.graphics.Typeface.MONOSPACE);
            text.setText(out);
            ScrollView scroll = new ScrollView(this);
            scroll.addView(text);
            new MaterialAlertDialogBuilder(this).setTitle("HEX, first 4 KB").setView(scroll)
                    .setPositiveButton("Close", null).show();
        } catch (IOException e) { toast(e.getMessage()); }
    }

    private boolean terminal() {
        final File[] cwd = { panes[0].dir };
        final boolean asRoot = rootMode;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 16, 32, 0);
        TextView out = new TextView(this);
        out.setTypeface(android.graphics.Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(out);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint(asRoot ? "# command" : "$ command");
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().heightPixels / 3));
        box.addView(input);
        input.setOnEditorActionListener((v, action, event) -> {
            String command = input.getText().toString().trim();
            if (command.isEmpty() || !input.isEnabled()) return true;
            input.setText("");
            input.setEnabled(false);
            out.append("\n" + cwd[0] + (asRoot ? " # " : " $ ") + command + "\n");
            new Thread(() -> {
                String result = exec(command, cwd, asRoot);
                runOnUiThread(() -> {
                    out.append(result);
                    input.setEnabled(true);
                    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                });
            }).start();
            return true;
        });
        new MaterialAlertDialogBuilder(this).setTitle("Terminal").setView(box)
                .setPositiveButton("Close", null).setOnDismissListener(d -> reload()).show();
        return true;
    }

    private static String exec(String command, File[] cwd, boolean asRoot) {
        try {
            String script = "cd " + q(cwd[0]) + " || exit 1\n" + command + "\necho; echo __CWD__$PWD";
            ProcessBuilder builder = asRoot ? new ProcessBuilder("su", "-c", script)
                    : new ProcessBuilder("sh", "-c", script);
            java.lang.Process p = builder.redirectErrorStream(true).start();
            p.getOutputStream().close();
            Handler timer = new Handler(Looper.getMainLooper());
            timer.postDelayed(p::destroyForcibly, 30000);
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.startsWith("__CWD__")) cwd[0] = new File(line.substring(7));
                    else if (text.length() < 20000) text.append(line).append('\n');
                }
            }
            timer.removeCallbacksAndMessages(null);
            return text.toString();
        } catch (IOException e) { return e.getMessage() + "\n"; }
    }

    private boolean toggleRoot() {
        if (busy) return true;
        if (!rootMode) {
            try {
                if (!su("id -u").trim().equals("0")) throw new IOException("no uid 0");
            } catch (IOException e) { toast("Root is not available"); return true; }
        }
        rootMode = !rootMode;
        for (Pane p : panes) {
            p.root = rootMode ? new File("/") : Environment.getExternalStorageDirectory();
            p.dir = Environment.getExternalStorageDirectory();
        }
        bar.setTitle(rootMode ? "TwinFiles [root]" : "TwinFiles");
        reload();
        return true;
    }

    private boolean isDir(File f) { return rootMode ? rootDirs.contains(f) : f.isDirectory(); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String q(File f) { return "'" + f.getPath().replace("'", "'\\''") + "'"; }

    private static String su(String command) throws IOException {
        java.lang.Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        for (int n; (n = p.getInputStream().read(chunk)) != -1; ) bytes.write(chunk, 0, n);
        String out = new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        try {
            if (p.waitFor() != 0) throw new IOException(out.isEmpty() ? "su error" : out);
        } catch (InterruptedException e) { throw new IOException(e); }
        return out;
    }

    private static void transfer(File from, File to, boolean move) throws IOException {
        if ((to.getPath() + "/").startsWith(from.getPath() + "/"))
            throw new IOException("Cannot copy into itself");
        su("[ ! -e " + q(to) + " ] && " + (move ? "mv -- " : "cp -a -- ") + q(from) + " " + q(to));
    }

    private void install(File f) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private static void unzip(File archive, File out) throws IOException {
        Files.createDirectory(out.toPath());
        String base = out.getCanonicalPath() + "/";
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(archive)) {
            for (java.util.zip.ZipEntry e : Collections.list(z.entries())) {
                File target = new File(out, e.getName());
                if (!target.getCanonicalPath().startsWith(base)) continue;
                if (e.isDirectory()) { Files.createDirectories(target.toPath()); continue; }
                Files.createDirectories(target.getParentFile().toPath());
                try (InputStream in = z.getInputStream(e)) { Files.copy(in, target.toPath()); }
            }
        }
    }

    private static void zip(File src, File out) throws IOException {
        if (out.exists()) throw new IOException("Already exists: " + out.getName());
        if (out.getCanonicalPath().startsWith(src.getCanonicalPath() + "/"))
            throw new IOException("Cannot compress a folder into itself");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(out.toPath()))) {
            add(z, src, src.getName());
        }
    }

    private static void add(java.util.zip.ZipOutputStream z, File f, String name) throws IOException {
        if (f.isDirectory()) {
            z.putNextEntry(new java.util.zip.ZipEntry(name + "/"));
            File[] children = f.listFiles();
            if (children == null) throw new IOException("No access: " + f.getName());
            for (File c : children) add(z, c, name + "/" + c.getName());
        } else {
            z.putNextEntry(new java.util.zip.ZipEntry(name));
            Files.copy(f.toPath(), z);
        }
    }

    private boolean newFolder(File parent) {
        ask("Folder name", "", name -> run(() -> {
            File f = new File(parent, name);
            if (rootMode) su("mkdir " + q(f)); else Files.createDirectory(f.toPath());
        }));
        return true;
    }

    private interface Name { void accept(String s); }

    private void ask(String title, String initial, Name done) {
        EditText input = new EditText(this);
        input.setText(initial);
        new MaterialAlertDialogBuilder(this).setTitle(title).setView(input)
                .setPositiveButton("OK", (d, w) -> {
                    String s = input.getText().toString().trim();
                    if (!s.isEmpty() && !s.contains("/") && !s.equals(".") && !s.equals("..")) done.accept(s);
                }).show();
    }

    private interface Job { void run() throws IOException; }

    private void run(Job job) {
        if (busy) { Toast.makeText(this, "Please wait", Toast.LENGTH_SHORT).show(); return; }
        busy = true;
        bar.setSubtitle("Working…");
        new Thread(() -> {
            String error = null;
            try { job.run(); } catch (Exception e) { error = e.toString(); }
            String result = error;
            runOnUiThread(() -> {
                busy = false;
                bar.setSubtitle(null);
                if (result != null) Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                reload();
            });
        }).start();
    }

    private static void copy(File from, File to) throws IOException {
        if (to.exists()) throw new IOException("Already exists: " + to.getName());
        if ((to.getCanonicalPath() + "/").startsWith(from.getCanonicalPath() + "/"))
            throw new IOException("Cannot copy a folder into itself");
        if (from.isDirectory()) {
            Files.createDirectory(to.toPath());
            File[] children = from.listFiles();
            if (children == null) throw new IOException("No access: " + from.getName());
            for (File c : children) copy(c, new File(to, c.getName()));
        } else Files.copy(from.toPath(), to.toPath());
    }

    private static void delete(File f) throws IOException {
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) delete(c);
        }
        Files.delete(f.toPath());
    }
}
