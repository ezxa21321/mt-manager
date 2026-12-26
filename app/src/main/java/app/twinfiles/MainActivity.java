package app.twinfiles;

import android.content.Intent;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class MainActivity extends AppCompatActivity {
    private final Pane[] panes = new Pane[2];
    private MaterialToolbar bar;
    private boolean busy, rootMode, showHidden;
    private int active;
    private Snow snow;
    private static final String[] ACCENT_NAMES = {"Wallpaper (Monet)", "Ocean blue", "Forest green", "Sakura pink", "Sunset orange"};
    private static final int[] ACCENTS = {0, 0xFF1565C0, 0xFF2E7D32, 0xFFD81B60, 0xFFEF6C00};
    private final Map<File, Arc.Item> virtual = new HashMap<>();
    private final Set<File> rootDirs = new HashSet<>();

    private class Pane {
        File root = Environment.getExternalStorageDirectory();
        File dir = root;
        final List<File> files = new ArrayList<>();
        final Deque<File> back = new ArrayDeque<>(), forward = new ArrayDeque<>();
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return files.size() + 1; }
            @Override public Object getItem(int pos) { return pos; }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View old, ViewGroup parent) {
                return row(pos == 0 ? null : files.get(pos - 1));
            }
        };
        ListView list;

        View build(int index) {
            list = new ListView(MainActivity.this);
            list.setDivider(null);
            list.setAdapter(adapter);
            list.setOnTouchListener((v, e) -> { activate(index); return false; });
            list.setOnItemClickListener((parent, v, pos, id) -> {
                if (pos == 0) up();
                else if (isDir(files.get(pos - 1))) go(files.get(pos - 1));
                else open(files.get(pos - 1), panes[1 - index].dir);
            });
            list.setOnItemLongClickListener((parent, v, pos, id) -> {
                if (pos > 0) longPress(files.get(pos - 1), panes[1 - index].dir);
                return true;
            });
            return list;
        }

        void go(File target) {
            if (target.equals(dir)) return;
            back.push(dir);
            forward.clear();
            dir = target;
            load();
            animate(1);
        }

        void up() { if (!dir.equals(root) && dir.getParentFile() != null) go(dir.getParentFile()); }

        void step(Deque<File> from, Deque<File> to) {
            if (from.isEmpty()) return;
            to.push(dir);
            dir = from.pop();
            load();
            animate(-1);
        }

        void animate(int direction) {
            list.animate().cancel();
            list.setAlpha(0f);
            list.setTranslationX(direction * dp(32));
            android.view.animation.AnimationSet rise = new android.view.animation.AnimationSet(true);
            rise.addAnimation(new android.view.animation.AlphaAnimation(0f, 1f));
            rise.addAnimation(new android.view.animation.TranslateAnimation(0, 0, dp(16), 0));
            rise.setDuration(180);
            list.setLayoutAnimation(new android.view.animation.LayoutAnimationController(rise, 0.08f));
            list.scheduleLayoutAnimation();
            list.animate().alpha(1f).translationX(0).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator());
        }

        void load() {
            files.clear();
            File archive = rootMode ? null : Arc.find(dir);
            if (archive != null) {
                try {
                    String at = Arc.inner(archive, dir), prefix = at.isEmpty() ? "" : at + "/";
                    for (Map.Entry<String, Arc.Item> e : Arc.list(archive).entrySet()) {
                        String name = e.getKey();
                        if (!name.startsWith(prefix) || name.indexOf('/', prefix.length()) >= 0) continue;
                        File f = new File(archive, name);
                        virtual.put(f, e.getValue());
                        files.add(f);
                    }
                } catch (IOException e) { toast(e.getMessage()); }
            } else if (rootMode) {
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
            int sort = prefs().getInt("sort", 0);
            Comparator<File> order = Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER);
            if (sort == 1) order = Comparator.comparingLong((File f) -> time(f)).reversed().thenComparing(order);
            if (sort == 2) order = Comparator.comparingLong((File f) -> size(f)).reversed().thenComparing(order);
            Comparator<File> folders = Comparator.comparing(f -> !isDir(f));
            files.sort(folders.thenComparing(order));
            adapter.notifyDataSetChanged();
            updateBar();
        }
    }

    private android.content.SharedPreferences prefs() { return getPreferences(MODE_PRIVATE); }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private int color(int attribute) {
        return com.google.android.material.color.MaterialColors.getColor(this, attribute, 0xFF888888);
    }

    private static android.animation.Animator scale(View view, float to) {
        return android.animation.ObjectAnimator.ofPropertyValuesHolder(view,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, to),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, to)).setDuration(120);
    }

    private View row(File f) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(5), dp(4), dp(4), dp(4));
        ImageView icon = new ImageView(this);
        String n = f == null ? "" : f.getName().toLowerCase(Locale.ROOT);
        int image = R.drawable.ic_file, tile = 0xFF607D8B;
        if (f == null || isDir(f)) { image = R.drawable.ic_folder;
            tile = color(com.google.android.material.R.attr.colorPrimaryContainer); }
        else if (n.matches(".*\\.(png|jpe?g|webp|gif|bmp|heic|svg)")) { image = R.drawable.ic_image; tile = 0xFF26A69A; }
        else if (n.matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)")) { image = R.drawable.ic_audio; tile = 0xFFEC407A; }
        else if (n.matches(".*\\.(mp4|mkv|webm|3gp|mov)")) { image = R.drawable.ic_video; tile = 0xFFEF5350; }
        else if (n.matches(".*\\.(zip|jar|rar|cbr|cbz|7z|tar|tgz|tbz2|txz|gz|bz2|xz|aar|war|epub|apks|xapk)")) { image = R.drawable.ic_archive; tile = 0xFF8D6E63; }
        else if (n.endsWith(".apk")) { image = R.drawable.ic_apk; tile = 0xFF43A047; }
        else if (n.endsWith(".dex")) { image = R.drawable.ic_dex; tile = 0xFF2E7D32; }
        else if (n.endsWith(".arsc")) { image = R.drawable.ic_archive; tile = 0xFFFB8C00; }
        else if (n.endsWith(".xml")) { image = R.drawable.ic_xml; tile = 0xFF7E57C2; }
        else if (n.matches(".*\\.(java|kt|kts|c|h|hpp|hh|hxx|cpp|cc|cxx|cs|py|js|jsx|ts|tsx|json|html|css|sh|smali|go|rs|php|rb|swift|dart|lua|sql|gradle|yml|yaml|toml|ini|cfg|conf|properties|pro|cmake|mk|glsl|vert|frag)")) { image = R.drawable.ic_code; tile = 0xFF1E88E5; }
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setColor(tile);
        back.setCornerRadius(dp(12));
        icon.setBackground(back);
        icon.setImageResource(image);
        icon.setColorFilter(f == null || isDir(f)
                ? color(com.google.android.material.R.attr.colorOnPrimaryContainer) : 0xFFFFFFFF);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        if (!rootMode && f != null && !isDir(f)) Thumbs.load(icon, f);
        row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(6), 0, 0, 0);
        TextView name = new TextView(this);
        name.setText(f == null ? ".." : f.getName());
        name.setTextSize(14);
        name.setMaxLines(2);
        text.addView(name);
        if (f != null && time(f) > 0 && prefs().getBoolean("dates", true)) {
            TextView date = new TextView(this);
            date.setText(new java.text.SimpleDateFormat("yy-MM-dd HH:mm", Locale.US).format(new Date(time(f)))
                    + (isDir(f) ? "" : "  " + android.text.format.Formatter.formatShortFileSize(this, size(f))));
            date.setTextSize(11);
            date.setAlpha(0.6f);
            text.addView(date);
        }
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        // rows shrink slightly while pressed
        android.animation.StateListAnimator press = new android.animation.StateListAnimator();
        press.addState(new int[]{android.R.attr.state_pressed}, scale(row, 0.96f));
        press.addState(new int[0], scale(row, 1f));
        row.setStateListAnimator(press);
        return row;
    }

    private void activate(int index) {
        if (active == index) return;
        active = index;
        updateBar();
    }

    private void updateBar() {
        if (panes[0] == null || panes[1] == null || panes[0].list == null || panes[1].list == null) return;
        Pane pane = panes[active];
        int folders = 0;
        for (File f : pane.files) if (isDir(f)) folders++;
        bar.setTitle((rootMode ? "# " : "") + pane.dir.getPath());
        String memory = "";
        try {
            StatFs stat = new StatFs(pane.dir.getPath());
            memory = String.format(Locale.US, "  Storage: %.1fG/%.1fG",
                    (stat.getTotalBytes() - stat.getAvailableBytes()) / 1e9, stat.getTotalBytes() / 1e9);
        } catch (IllegalArgumentException ignored) { }
        bar.setSubtitle("Folders: " + folders + "  Files: " + (pane.files.size() - folders) + memory);
        for (int i = 0; i < 2; i++) panes[i].list.setBackgroundColor(i == active ? 0x18888888 : 0);
    }

    @Override protected void attachBaseContext(android.content.Context base) {
        android.content.res.Configuration config = new android.content.res.Configuration(base.getResources().getConfiguration());
        config.fontScale = base.getSharedPreferences("MainActivity", 0).getInt("font", 14) / 14f;
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(nightMode(prefs().getInt("theme", 2)));
        super.onCreate(state);
        int accent = prefs().getInt("accent", 0);
        if (accent > 0) com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this,
                new com.google.android.material.color.DynamicColorsOptions.Builder()
                        .setContentBasedSource(ACCENTS[accent]).build());
        showHidden = prefs().getBoolean("hidden", false);
        Access.custom = prefs().getString("su", "");
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setFitsSystemWindows(true);
        bar = new MaterialToolbar(this);
        bar.setTitleTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        bar.setNavigationIcon(R.drawable.ic_menu);
        bar.setNavigationOnClickListener(v -> places());
        bar.getMenu().add("Search").setIcon(R.drawable.ic_search).setOnMenuItemClickListener(i -> {
            if (rootMode) toast("Search is not available in root mode"); else Tools.search(this, panes[active].dir);
            return true;
        }).setShowAsAction(2);
        bar.getMenu().add("Apps").setOnMenuItemClickListener(i -> { Apps.open(this, panes[0].dir, panes[1].dir); return true; });
        bar.getMenu().add("Settings").setOnMenuItemClickListener(i -> settings());
        bar.getMenu().add("Terminal").setOnMenuItemClickListener(i -> terminal());
        bar.getMenu().add("Root on/off").setOnMenuItemClickListener(i -> toggleRoot());
        screen.addView(bar);
        barSpace(prefs().getInt("barSpace", 6));
        LinearLayout row = new LinearLayout(this);
        rootMode = state != null && state.getBoolean("root");
        for (int i = 0; i < 2; i++) {
            panes[i] = new Pane();
            if (rootMode) panes[i].root = new File("/");
            if (state != null) panes[i].dir = new File(state.getString("dir" + i, panes[i].dir.getPath()));
            row.addView(panes[i].build(i), new LinearLayout.LayoutParams(0, -1, 1));
        }
        screen.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        String[] labels = {"Back", "Next", "New", "Sync", "Up"};
        int[] icons = {R.drawable.ic_back, R.drawable.ic_forward, R.drawable.ic_add, R.drawable.ic_swap, R.drawable.ic_up};
        Runnable[] taps = {
                () -> panes[active].step(panes[active].back, panes[active].forward),
                () -> panes[active].step(panes[active].forward, panes[active].back),
                this::create,
                () -> panes[1 - active].go(panes[active].dir),
                () -> panes[active].up()};
        LinearLayout bottom = new LinearLayout(this);
        for (int i = 0; i < labels.length; i++) {
            Runnable tap = taps[i];
            // Material 3 icon buttons; "New" is the emphasized tonal one
            MaterialButton button = new MaterialButton(this, null, i == 2
                    ? com.google.android.material.R.attr.materialIconButtonFilledTonalStyle
                    : com.google.android.material.R.attr.materialIconButtonStyle);
            button.setIconResource(icons[i]);
            button.setIconPadding(0);
            button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            button.setPadding(0, 0, 0, 0);
            button.setGravity(Gravity.CENTER);
            button.setContentDescription(labels[i]);
            button.setOnClickListener(v -> {
                v.animate().scaleX(0.75f).scaleY(0.75f).setDuration(80)
                        .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120));
                tap.run();
            });
            FrameLayout slot = new FrameLayout(this);
            slot.addView(button, new FrameLayout.LayoutParams(dp(i == 2 ? 64 : 48), dp(48), Gravity.CENTER));
            bottom.addView(slot, new LinearLayout.LayoutParams(0, dp(72), 1));
        }
        android.graphics.drawable.GradientDrawable panel = new android.graphics.drawable.GradientDrawable();
        panel.setColor(color(com.google.android.material.R.attr.colorSurfaceContainer));
        panel.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        bottom.setBackground(panel);
        screen.addView(bottom);
        // the snow lies above the whole screen but lets every touch through
        FrameLayout stage = new FrameLayout(this);
        stage.addView(screen);
        snow = new Snow(this, bottom);
        snow.setVisibility(prefs().getBoolean("snow", true) ? View.VISIBLE : View.GONE);
        stage.addView(snow);
        setContentView(stage);
        if (state == null) requestAccess();
        screen.setAlpha(0f);
        screen.animate().alpha(1f).setDuration(300);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            private long lastPress;
            @Override public void handleOnBackPressed() {
                Pane pane = panes[active];
                if (!pane.back.isEmpty()) pane.step(pane.back, pane.forward);
                else if (!pane.dir.equals(pane.root) && pane.dir.getParentFile() != null) {
                    pane.dir = pane.dir.getParentFile();
                    pane.load();
                    pane.animate(-1);
                } else if (System.currentTimeMillis() - lastPress < 2000) finish();
                else {
                    lastPress = System.currentTimeMillis();
                    toast("Press back again to exit");
                }
            }
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("root", rootMode);
        for (int i = 0; i < 2; i++) state.putString("dir" + i, panes[i].dir.getPath());
    }

    private static int nightMode(int choice) {
        return choice == 0 ? -1 : choice == 1 ? 1 : 2;
    }

    private void places() {
        List<String> names = new ArrayList<>();
        List<File> targets = new ArrayList<>();
        for (String folder : new String[]{"", "Download", "DCIM", "Music", "Documents"}) {
            names.add(folder.isEmpty() ? "Internal storage" : folder);
            targets.add(new File(Environment.getExternalStorageDirectory(), folder));
        }
        for (String path : prefs().getStringSet("pins", new HashSet<>())) {
            names.add("Pinned: " + new File(path).getName());
            targets.add(new File(path));
        }
        new MaterialAlertDialogBuilder(this).setTitle("Go to").setItems(names.toArray(new String[0]), (d, i) -> {
            File target = targets.get(i);
            if (i < 5) panes[active].go(target);
            else if (target.getParentFile().isDirectory() || rootMode) {
                panes[active].go(target.getParentFile());
                open(target, panes[1 - active].dir);
            } else toast("File no longer exists");
        }).show();
    }

    private void create() {
        File parent = panes[active].dir;
        new MaterialAlertDialogBuilder(this).setTitle("New").setItems(new String[]{"Folder", "File"}, (d, i) -> {
            if (i == 0) newFolder(parent);
            else ask("File name", "", name -> run(() -> {
                File f = new File(parent, name);
                if (rootMode) su("[ ! -e " + q(f) + " ] && touch " + q(f)); else Files.createFile(f.toPath());
            }));
        }).show();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Environment.isExternalStorageManager()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        }
        reload();
    }

    void reload() { for (Pane p : panes) p.load(); }

    private void actions(File src, File otherDir) {
        String[] items = {"Copy →", "Move →", "Rename", "Delete", "Compress →"};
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
            if (which == 4) Pack.choose(this, src, otherDir);
        }).show();
    }

    private void open(File f, File otherDir) {
        File archive = rootMode ? null : Arc.find(f);
        if (archive != null) {
            if (!archive.equals(f)) openInside(archive, f, otherDir);
            else if (f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(apk|apks|xapk)"))
                Installer.open(this, f, () -> panes[active].go(f));
            else panes[active].go(f);
            return;
        }
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (rootMode) {
            try {
                File tmp = new File(Access.shell ? getExternalCacheDir() : getCacheDir(), f.getName());
                tmp.createNewFile();
                su("cat " + q(f) + " > " + q(tmp));
                if (n.matches(".*\\.(apk|zip|jar)")) { toast("Copy it to phone storage first"); return; }
                if (!view(tmp, n)) edit(tmp, f);
            } catch (IOException e) { toast(e.getMessage()); }
            return;
        }
        if (view(f, n)) return;
        if (n.matches(".*\\.(7z|tar|tar\\.gz|tgz)")) {
            new MaterialAlertDialogBuilder(this).setTitle("Extract to the other pane?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Extract", (d, w) -> run(() -> Pack.unpack(f, new File(otherDir, f.getName() + "_files")))).show();
            return;
        }
        if (n.endsWith(".html") || n.endsWith(".htm")) { Tools.html(this, f); return; }
        if (n.endsWith(".dex")) { DexTools.open(this, f); return; }
        if (n.endsWith(".arsc")) { DexTools.arsc(this, f); return; }
        if (n.endsWith(".xml")) { xmlTools(f); return; }
        if (n.endsWith(".apk")) {
            new MaterialAlertDialogBuilder(this).setTitle(f.getName())
                    .setItems(new String[]{"Install", "View contents", "Extract", "Sign"}, (d, w) -> {
                        if (w == 0) install(f);
                        if (w == 1) Tools.viewZip(this, f);
                        if (w == 2) run(() -> unzip(f, new File(otherDir, f.getName() + "_files")));
                        if (w == 3) Tools.sign(this, f);
                    }).show();
        } else if (n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apks")) {
            new MaterialAlertDialogBuilder(this).setTitle(f.getName())
                    .setItems(new String[]{"View contents", "Extract"}, (d, w) -> {
                        if (w == 0) Tools.viewZip(this, f);
                        else run(() -> unzip(f, new File(otherDir, f.getName() + "_files")));
                    }).show();
        } else if (n.endsWith(".svg")) {
            Tools.svg(this, f);
        } else if (n.endsWith(".p12") || n.endsWith(".pfx")) {
            new MaterialAlertDialogBuilder(this).setTitle("Use this key for signing?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Import", (d, w) -> run(() -> Files.copy(f.toPath(),
                            new File(getFilesDir(), "sign.p12").toPath(),
                            StandardCopyOption.REPLACE_EXISTING))).show();
        } else if (n.endsWith(".sh")) {
            new MaterialAlertDialogBuilder(this).setTitle(f.getName())
                    .setItems(new String[]{"Edit", "Run"}, (d, w) -> {
                        if (w == 0) edit(f, f);
                        else run(() -> {
                            String out = exec("sh " + q(f), new File[]{f.getParentFile()}, rootMode);
                            runOnUiThread(() -> new MaterialAlertDialogBuilder(this).setTitle("Output")
                                    .setMessage(out).setPositiveButton("Close", null).show());
                        });
                    }).show();
        } else if (f.length() > 1024 * 1024) {
            hex(f);
        } else edit(f, f);
    }

    private void xmlTools(File f) {
        new MaterialAlertDialogBuilder(this).setTitle(f.getName())
                .setItems(new String[]{"Open as text", "Decompile", "String list"}, (d, w) -> {
                    try {
                        if (w == 0) {
                            if (Axml.isBinary(Axml.read(f))) toast("Binary XML: use Decompile");
                            else edit(f, f);
                        }
                        if (w == 1) decompile(f);
                        if (w == 2) stringList(f);
                    } catch (IOException e) { toast(e.getMessage()); }
                }).show();
    }

    private void decompile(File f) throws IOException {
        byte[] data = Axml.read(f);
        if (!Axml.isBinary(data)) { toast("This XML is already text"); edit(f, f); return; }
        File out = new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.xml$", "") + "_decoded.xml");
        Tools.editor(this, out.getName(), new Axml(data).xml, out, body -> run(() ->
                Files.write(out.toPath(), body.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }

    private void stringList(File f) throws IOException {
        String[] items = Axml.list(f).toArray(new String[0]);
        new MaterialAlertDialogBuilder(this).setTitle("Strings: " + items.length)
                .setItems(items, (d, i) -> {
                    android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("string", items[i]));
                    toast("Copied");
                })
                .setPositiveButton("Close", null).show();
    }

    void edit(File f, File target) {
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            java.nio.charset.Charset charset = java.nio.charset.StandardCharsets.UTF_8;
            String text;
            try {
                text = charset.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            } catch (java.nio.charset.CharacterCodingException e) {
                // zero bytes mean a binary file; otherwise it is most likely an old Cyrillic text
                for (byte b : bytes) if (b == 0) throw e;
                charset = java.nio.charset.Charset.forName("windows-1251");
                text = new String(bytes, charset);
            }
            java.nio.charset.Charset encoding = charset;
            Tools.editor(this, f.getName(), text, target, body -> run(() -> {
                Files.write(f.toPath(), body.getBytes(encoding));
                if (!f.equals(target)) su("cat " + q(f) + " > " + q(target));
            }));
        } catch (IOException e) { hex(f); }
    }

    private boolean view(File f, String n) {
        if (n.matches(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)")) { Player.open(this, f); return true; }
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
                image.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline outline) {
                        android.graphics.RectF r = new android.graphics.RectF(image.getDrawable().getBounds());
                        image.getImageMatrix().mapRect(r);
                        r.offset(image.getPaddingLeft(), image.getPaddingTop());
                        int radius = dp(18);
                        // the top edge is pushed above the picture, so only the bottom corners are rounded
                        outline.setRoundRect((int) r.left, (int) r.top - radius, (int) r.right, (int) r.bottom, radius);
                    }
                });
                image.setClipToOutline(true);
                image.addOnLayoutChangeListener((v, l, t, rt, b, ol, ot, orr, ob) -> v.invalidateOutline());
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
            com.google.android.material.dialog.MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this).setTitle(f.getName()).setView(content);
            if (content instanceof ImageView) builder.setNeutralButton("Crop", (d, w) -> Crop.open(this, f));
            builder.setPositiveButton("Close", null).show();
        } catch (Exception e) { toast("Could not open: " + e.getMessage()); }
        return true;
    }

    private boolean settings() {
        String[] sorts = {"name", "date", "size"}, themes = {"system", "light", "dark"};
        String[] items = {
                "Show hidden files: " + (showHidden ? "on" : "off"),
                "Show dates: " + (prefs().getBoolean("dates", true) ? "on" : "off"),
                "Sort by: " + sorts[prefs().getInt("sort", 0)],
                "Theme: " + themes[prefs().getInt("theme", 2)],
                "Font size: " + prefs().getInt("font", 14) + " sp",
                "Colors: " + ACCENT_NAMES[prefs().getInt("accent", 0)],
                "Custom su command: " + (Access.custom.isEmpty() ? "auto" : Access.custom),
                "Request root access: " + (prefs().getBoolean("rootStart", false) ? "on" : "off"),
                "Request shell access: " + (prefs().getBoolean("shellStart", false) ? "on" : "off"),
                "Space before toolbar: " + prefs().getInt("barSpace", 6) + " dp",
                "Snow: " + (prefs().getBoolean("snow", true) ? "on" : "off")};
        new MaterialAlertDialogBuilder(this).setTitle("Settings").setItems(items, (d, i) -> {
            android.content.SharedPreferences.Editor edit = prefs().edit();
            if (i == 0) { showHidden = !showHidden; edit.putBoolean("hidden", showHidden); }
            if (i == 1) edit.putBoolean("dates", !prefs().getBoolean("dates", true));
            if (i == 2) edit.putInt("sort", (prefs().getInt("sort", 0) + 1) % 3);
            if (i == 3 || i == 5) {
                boolean colors = i == 5;
                String key = colors ? "accent" : "theme";
                new MaterialAlertDialogBuilder(this).setTitle(colors ? "Colors (Android 12+)" : "Theme")
                        .setSingleChoiceItems(colors ? ACCENT_NAMES : themes, prefs().getInt(key, colors ? 0 : 2), (x, choice) -> {
                            prefs().edit().putInt(key, choice).apply();
                            x.dismiss();
                            if (colors) recreate(); else getDelegate().setLocalNightMode(nightMode(choice));
                        }).show();
                return;
            }
            if (i == 4) edit.putInt("font", prefs().getInt("font", 14) >= 20 ? 12 : prefs().getInt("font", 14) + 1);
            if (i == 6) { suDialog(); return; }
            if (i == 7) accessDialog("rootStart", "Request root access",
                    "Request root permissions at startup. Restart the app after changing this option.");
            if (i == 8) accessDialog("shellStart", "Request shell access",
                    "If root access is not obtained at startup, the app will try to use Shizuku to get shell access. "
                            + "Restart the app after changing this option.");
            if (i == 9) { spaceDialog(); return; }
            if (i == 10) {
                boolean on = !prefs().getBoolean("snow", true);
                prefs().edit().putBoolean("snow", on).apply();
                snow.setVisibility(on ? View.VISIBLE : View.GONE);
                settings();
                return;
            }
            if (i >= 7) return;
            edit.apply();
            if (i == 4) { recreate(); return; }
            reload();
            settings();
        }).setPositiveButton("Close", null).show();
        return true;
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
        Term.open(this, panes[active].dir, rootMode);
        return true;
    }

    static String exec(String command, File[] cwd, boolean asRoot) {
        try {
            String script = "cd " + q(cwd[0]) + " || exit 1\n" + command + "\necho; echo __CWD__$PWD";
            java.lang.Process p = asRoot ? Access.start(script, null)
                    : new ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start();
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

    private void barSpace(int value) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) bar.getLayoutParams();
        params.topMargin = dp(value);
        bar.setLayoutParams(params);
    }

    /** Slider from 6 to 30 dp with a live preview; Cancel restores the old value. */
    private void spaceDialog() {
        int old = prefs().getInt("barSpace", 6);
        SeekBar slider = new SeekBar(this);
        slider.setMin(6);
        slider.setMax(30);
        slider.setProgress(old);
        slider.setPadding(dp(32), dp(24), dp(32), dp(8));
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Space before toolbar: " + old + " dp").setView(slider)
                .setNegativeButton("Cancel", (d, w) -> barSpace(old))
                .setPositiveButton("Save", (d, w) -> prefs().edit().putInt("barSpace", slider.getProgress()).apply())
                .setOnCancelListener(d -> barSpace(old)).show();
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
                dialog.setTitle("Space before toolbar: " + value + " dp");
                barSpace(value);
            }
            @Override public void onStartTrackingTouch(SeekBar view) { }
            @Override public void onStopTrackingTouch(SeekBar view) { }
        });
    }

    private void suDialog() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setText(Access.custom);
        input.setHint("auto");
        new MaterialAlertDialogBuilder(this).setTitle("Custom su command")
                .setMessage("The command used to request root access. Leave empty to detect it automatically.")
                .setView(input).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    Access.custom = input.getText().toString().trim();
                    prefs().edit().putString("su", Access.custom).apply();
                }).show();
    }

    private void accessDialog(String key, String title, String message) {
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message)
                .setNegativeButton("Off", (d, w) -> prefs().edit().putBoolean(key, false).apply())
                .setPositiveButton("On", (d, w) -> prefs().edit().putBoolean(key, true).apply()).show();
    }

    /** Applies the startup options: root first, then shell through Shizuku. */
    private void requestAccess() {
        boolean root = prefs().getBoolean("rootStart", false), viaShell = prefs().getBoolean("shellStart", false);
        if (!root && !viaShell) return;
        new Thread(() -> {
            boolean granted = false;
            if (root) {
                try { granted = su("id -u").trim().equals("0"); }
                catch (IOException ignored) { }
            }
            boolean ok = granted;
            runOnUiThread(() -> {
                if (ok) enterPrivileged();
                else if (viaShell) Access.requestShell(this, this::enterPrivileged);
                else toast("Root is not available");
            });
        }).start();
    }

    private void enterPrivileged() {
        if (rootMode || isDestroyed()) return;
        rootMode = true;
        for (Pane p : panes) p.root = new File("/");
        reload();
    }

    private boolean toggleRoot() {
        if (busy) return true;
        if (!rootMode) {
            try {
                if (!su("id -u").trim().equals(Access.shell ? "2000" : "0")) throw new IOException("no access");
            } catch (IOException e) { toast("Root is not available"); return true; }
        }
        rootMode = !rootMode;
        for (Pane p : panes) {
            p.root = rootMode ? new File("/") : Environment.getExternalStorageDirectory();
            p.dir = Environment.getExternalStorageDirectory();
            p.back.clear();
            p.forward.clear();
        }
        reload();
        return true;
    }

    private boolean isDir(File f) {
        if (rootMode) return rootDirs.contains(f);
        Arc.Item item = virtual.get(f);
        return item != null ? item.dir : f.isDirectory();
    }

    private long time(File f) { return virtual.containsKey(f) ? virtual.get(f).time : f.lastModified(); }

    private long size(File f) { return virtual.containsKey(f) ? virtual.get(f).size : f.length(); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String q(File f) { return "'" + f.getPath().replace("'", "'\\''") + "'"; }

    private static String su(String command) throws IOException {
        java.lang.Process p = Access.start(command, null);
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

    private void install(File f) { Installer.open(this, f, () -> panes[active].go(f)); }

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

    private void openInside(File archive, File f, File otherDir) {
        String inner = Arc.inner(archive, f);
        File folder = new File(getCacheDir(), "arc/" + Integer.toHexString((archive.getPath() + f.getParent()).hashCode()));
        File out = new File(folder, f.getName());
        run(() -> {
            Files.createDirectories(folder.toPath());
            if (inner.endsWith(".dex")) {
                String parent = inner.substring(0, inner.lastIndexOf('/') + 1);
                for (String name : Arc.list(archive).keySet())
                    if (name.startsWith(parent) && name.endsWith(".dex") && name.indexOf('/', parent.length()) < 0)
                        Arc.extract(archive, name, new File(folder, name.substring(parent.length())));
            } else Arc.extract(archive, inner, out);
        }, () -> {
            toast("Opened a copy: changes are not written back to the archive");
            open(out, otherDir);
        });
    }

    private void longPress(File f, File otherDir) {
        File archive = rootMode ? null : Arc.find(f);
        if (archive == null) { actions(f, otherDir); return; }
        List<String> items = new ArrayList<>();
        items.add("Extract →");
        boolean real = archive.equals(f);
        String kind = f.getName().toLowerCase(Locale.ROOT);
        if (real && kind.matches(".*\\.(apk|apks|xapk)")) items.add("Install");
        if (real && kind.endsWith(".apk")) items.add("Sign");
        if (real) items.add("More…");
        new MaterialAlertDialogBuilder(this).setTitle(f.getName()).setItems(items.toArray(new String[0]), (d, w) -> {
            String choice = items.get(w);
            if (choice.equals("Install")) install(f);
            else if (choice.equals("Sign")) Tools.sign(this, f);
            else if (choice.equals("More…")) actions(f, otherDir);
            else run(() -> {
                File out = new File(otherDir, real ? f.getName() + "_files" : f.getName());
                if (out.exists()) throw new IOException("Already exists: " + out.getName());
                if (isDir(f) && !real) Files.createDirectory(out.toPath());
                if (real) Files.createDirectory(out.toPath());
                Arc.extract(archive, Arc.inner(archive, f), out);
            });
        }).show();
    }

    private boolean newFolder(File parent) {
        ask("Folder name", "", name -> run(() -> {
            File f = new File(parent, name);
            if (rootMode) su("mkdir " + q(f)); else Files.createDirectory(f.toPath());
        }));
        return true;
    }

    interface Name { void accept(String s); }

    void ask(String title, String initial, Name done) {
        EditText input = new EditText(this);
        input.setText(initial);
        new MaterialAlertDialogBuilder(this).setTitle(title).setView(input)
                .setPositiveButton("OK", (d, w) -> {
                    String s = input.getText().toString().trim();
                    if (!s.isEmpty() && !s.contains("/") && !s.equals(".") && !s.equals("..")) done.accept(s);
                }).show();
    }

    interface Job { void run() throws IOException; }

    void reveal(File folder) { panes[active].go(folder); }

    void run(Job job) { run(job, null); }

    void run(Job job, Runnable then) {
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
                if (then != null && result == null) then.run();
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
