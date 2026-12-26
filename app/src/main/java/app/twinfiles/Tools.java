package app.twinfiles;

import android.app.Dialog;
import android.security.keystore.*;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.webkit.WebView;
import android.widget.*;
import com.android.apksig.ApkSigner;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.regex.*;

final class Tools {
    static void editor(MainActivity a, String name, String text, File file, MainActivity.Name save) {
        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFitsSystemWindows(true);
        MaterialToolbar bar = new MaterialToolbar(a);
        bar.setTitle(name);
        bar.setTitleTextAppearance(a, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        Lint.Editor input = new Lint.Editor(a);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setTextSize(13);
        input.setGravity(Gravity.TOP);
        input.setBackground(null);
        input.setPadding(24, 16, Math.round(32 * a.getResources().getDisplayMetrics().density), 16);
        input.setText(text);
        input.setFocusable(false);

        Deque<Edit> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
        boolean[] replaying = {false};
        String[] saved = {input.getText().toString()};
        Runnable status = () -> bar.setSubtitle((input.isFocusable() ? "Editing" : "Read only")
                + (saved[0].contentEquals(input.getText()) ? "" : " \u2022 not saved"));
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        TextView warning = new TextView(a);
        warning.setTextColor(0xFFFFB300);
        warning.setPadding(32, 12, 32, 12);
        warning.setVisibility(android.view.View.GONE);
        Runnable paint = () -> {
            highlight(input.getText(), ext);
            SortedMap<Integer, String> problems = Lint.check(input.getText().toString(), ext);
            input.show(problems);
            warning.setVisibility(problems.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
            if (!problems.isEmpty()) warning.setText("Line " + (problems.firstKey() + 1) + ": "
                    + problems.get(problems.firstKey()) + (problems.size() > 1 ? "  (+" + (problems.size() - 1) + ")" : ""));
        };
        input.addTextChangedListener(new TextWatcher() {
            private String old = "";
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                old = s.subSequence(start, start + count).toString();
            }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (replaying[0]) return;
                undo.push(new Edit(start, old, s.subSequence(start, start + count).toString()));
                if (undo.size() > 200) undo.removeLast();
                redo.clear();
            }
            public void afterTextChanged(Editable s) {
                status.run();
                input.removeCallbacks(paint);
                input.postDelayed(paint, 400);
            }
        });
        java.util.function.BiConsumer<Deque<Edit>, Deque<Edit>> step = (from, to) -> {
            Edit e = from.poll();
            if (e == null) return;
            boolean back = from == undo;
            replaying[0] = true;
            input.getText().replace(e.start, e.start + (back ? e.added : e.removed).length(), back ? e.removed : e.added);
            replaying[0] = false;
            input.setSelection(e.start + (back ? e.removed : e.added).length());
            to.push(e);
        };

        add(bar, "Edit", R.drawable.ic_edit, () -> {
            input.setFocusableInTouchMode(true);
            input.requestFocus();
            a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(input, 0);
            status.run();
        });
        add(bar, "Undo", R.drawable.ic_undo, () -> step.accept(undo, redo));
        add(bar, "Redo", R.drawable.ic_redo, () -> step.accept(redo, undo));
        add(bar, "Save", R.drawable.ic_save, () -> {
            saved[0] = input.getText().toString();
            save.accept(saved[0]);
            status.run();
        });
        if (file != null && !file.getPath().startsWith(a.getCacheDir().getPath()))
            bar.getMenu().add("Pin / unpin").setOnMenuItemClickListener(i -> {
                Set<String> pins = new HashSet<>(a.getPreferences(0).getStringSet("pins", new HashSet<>()));
                boolean added = pins.add(file.getPath());
                if (!added) pins.remove(file.getPath());
                a.getPreferences(0).edit().putStringSet("pins", pins).apply();
                a.toast(added ? "Pinned: see the side menu" : "Unpinned");
                return true;
            });

        Runnable close = () -> {
            if (saved[0].contentEquals(input.getText())) dialog.dismiss();
            else new MaterialAlertDialogBuilder(a).setTitle("Discard unsaved changes?")
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Discard", (d, w) -> dialog.dismiss()).show();
        };
        bar.getMenu().add("Close").setOnMenuItemClickListener(i -> { close.run(); return true; });
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) close.run();
            return true;
        });
        box.addView(bar);
        // the ScrollView gives momentum scrolling, which a bare EditText lacks
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setScrollbarFadingEnabled(true);
        scroll.addView(input, new FrameLayout.LayoutParams(-1, -2));
        box.setLayoutTransition(new android.animation.LayoutTransition());
        box.addView(warning);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        status.run();
        paint.run();
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        dialog.show();
    }

    private static final class Edit {
        final int start;
        final String removed, added;
        Edit(int start, String removed, String added) { this.start = start; this.removed = removed; this.added = added; }
    }

    private static void add(MaterialToolbar bar, String title, int icon, Runnable action) {
        android.view.MenuItem item = bar.getMenu().add(title);
        item.setIcon(icon);
        item.setShowAsAction(2);
        item.setOnMenuItemClickListener(i -> { action.run(); return true; });
    }

    private static void highlight(Editable text, String ext) {
        boolean hash = ext.matches("py|sh|rb|yml|yaml|toml|properties|pl|smali");
        boolean markup = ext.matches("xml|html|htm|svg");
        boolean code = hash || markup || ext.matches("java|kt|kts|c|h|hpp|hh|hxx|cpp|cc|cxx|cs|js|jsx|ts|tsx|json|go|rs|php|swift|dart|css|gradle|lua|sql|cmake|mk|glsl|vert|frag");
        for (ForegroundColorSpan s : text.getSpans(0, text.length(), ForegroundColorSpan.class)) text.removeSpan(s);
        if (!code || text.length() > 100000) return;
        paint(text, "\\b(def|class|import|from|return|if|elif|else|for|while|try|except|finally|catch|switch|case|break|continue|public|private|protected|static|final|void|int|long|float|double|boolean|char|new|this|self|fun|val|var|let|const|function|fn|func|struct|package|include|then|fi|do|done|echo|in|and|or|not|true|false|null|None|True|False|lambda|with|as|async|await)\\b", 0xFFC678DD);
        paint(text, "\\b\\w+(?=\\()", 0xFF61AFEF);
        paint(text, "\\b\\d+(\\.\\d+)?\\b", 0xFFD19A66);
        if (markup) paint(text, "</?[\\w:.-]+|/?>", 0xFFE06C75);
        paint(text, "\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'", 0xFF98C379);
        paint(text, markup ? "<!--[\\s\\S]*?-->" : hash ? "(?m)(^|\\s)#.*" : "(?m)(^|\\s)//.*|/\\*[\\s\\S]*?\\*/", 0xFF7F848E);
    }

    private static void paint(Editable text, String regex, int color) {
        Matcher m = Pattern.compile(regex).matcher(text);
        while (m.find()) text.setSpan(new ForegroundColorSpan(color), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    static void viewZip(MainActivity a, File f) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(f)) {
            List<String> names = new ArrayList<>();
            for (java.util.zip.ZipEntry e : Collections.list(zip.entries()))
                names.add(e.getName() + "  (" + e.getSize() + " B)");
            new MaterialAlertDialogBuilder(a).setTitle(f.getName()).setItems(names.toArray(new String[0]), null)
                    .setPositiveButton("Close", null).show();
        } catch (IOException e) { a.toast(e.getMessage()); }
    }

    static void html(MainActivity a, File f) {
        Dialog dialog = new Dialog(a, R.style.App);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFitsSystemWindows(true);
        MaterialToolbar bar = new MaterialToolbar(a);
        bar.setTitle(f.getName());
        WebView web = new WebView(a);
        web.getSettings().setAllowFileAccess(true);
        web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setUseWideViewPort(true);
        web.getSettings().setLoadWithOverviewMode(true);
        web.setWebChromeClient(new android.webkit.WebChromeClient());
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
                    android.webkit.WebResourceError error) {
                if (request.isForMainFrame()) a.toast("HTML error: " + error.getDescription());
            }
        });
        bar.getMenu().add("JS on/off").setOnMenuItemClickListener(i -> {
            boolean on = !web.getSettings().getJavaScriptEnabled();
            web.getSettings().setJavaScriptEnabled(on);
            web.reload();
            a.toast(on ? "JavaScript on" : "JavaScript off");
            return true;
        });
        bar.getMenu().add("Edit code").setOnMenuItemClickListener(i -> { dialog.dismiss(); a.edit(f, f); return true; });
        bar.getMenu().add("Close").setOnMenuItemClickListener(i -> { dialog.dismiss(); return true; });
        box.addView(bar);
        box.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(box);
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_InputMethod);
        dialog.setOnDismissListener(d -> web.destroy());
        try {
            String page = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            String base = android.net.Uri.fromFile(f).toString();
            web.loadDataWithBaseURL(base, page, "text/html", "utf-8", null);
        } catch (IOException e) { a.toast("Could not read: " + e.getMessage()); }
        dialog.show();
    }

    static void svg(MainActivity a, File f) {
        try {
            WebView web = new WebView(a);
            web.getSettings().setBlockNetworkLoads(true);
            web.getSettings().setAllowFileAccess(false);
            web.loadData(android.util.Base64.encodeToString(Files.readAllBytes(f.toPath()), 0), "image/svg+xml", "base64");
            new MaterialAlertDialogBuilder(a).setTitle(f.getName()).setView(web).setPositiveButton("Close", null).show();
        } catch (IOException e) { a.toast(e.getMessage()); }
    }

    static void sign(MainActivity a, File apk) {
        String[] schemes = {"Default (automatic)", "V1", "V1 + V2", "V1 + V2 + V3",
                "V2 (Android 7.0+)", "V2 + V3 (Android 7.0+)", "V3 (Android 9.0+)"};
        File key = new File(a.getFilesDir(), "sign.p12");
        int[] chosen = {0};
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(a)
                .setTitle(key.exists() ? "Sign with imported key" : "Sign with default key")
                .setSingleChoiceItems(schemes, 0, (d, i) -> chosen[0] = i)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign", (d, w) -> {
                    if (!key.exists()) a.run(() -> signWith(apk, null, null, chosen[0]));
                    else a.ask("Keystore password", "", pass -> a.run(() -> signWith(apk, key, pass.toCharArray(), chosen[0])));
                });
        if (key.exists()) dialog.setNeutralButton("Remove key", (d, w) -> {
            a.toast(key.delete() ? "Imported key removed" : "Could not remove the key");
        });
        dialog.show();
    }

    static void signWith(File apk, File file, char[] pass, int scheme) throws IOException {
        File out = new File(apk.getParentFile(), apk.getName().replaceAll("(?i)\\.apk$", "") + "_signed.apk");
        if (out.exists()) throw new IOException("Already exists: " + out.getName());
        try {
            KeyStore store = KeyStore.getInstance(file == null ? "AndroidKeyStore" : "PKCS12");
            if (file == null) {
                store.load(null);
                if (!store.containsAlias("less2")) {
                    KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
                    gen.initialize(new KeyGenParameterSpec.Builder("less2", KeyProperties.PURPOSE_SIGN)
                            .setKeySize(2048)
                            .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
                    gen.generateKeyPair();
                }
            } else {
                try (InputStream in = Files.newInputStream(file.toPath())) { store.load(in, pass); }
            }
            String alias = file == null ? "less2" : store.aliases().nextElement();
            PrivateKey key = (PrivateKey) store.getKey(alias, pass);
            X509Certificate cert = (X509Certificate) store.getCertificate(alias);
            ApkSigner.SignerConfig config = new ApkSigner.SignerConfig.Builder("CERT", key, List.of(cert)).build();
            ApkSigner.Builder signer = new ApkSigner.Builder(List.of(config)).setInputApk(apk).setOutputApk(out);
            if (scheme > 0) {
                signer.setV1SigningEnabled(scheme <= 3)
                        .setV2SigningEnabled(scheme >= 2 && scheme <= 5)
                        .setV3SigningEnabled(scheme == 3 || scheme >= 5)
                        .setV4SigningEnabled(false);
                // without V1 the package cannot target older Android than the scheme supports
                if (scheme == 4 || scheme == 5) signer.setMinSdkVersion(24);
                if (scheme == 6) signer.setMinSdkVersion(28);
            } else signer.setV4SigningEnabled(false);
            signer.build().sign();
            out.setReadable(true);
        } catch (Exception e) { throw new IOException("Signing failed: " + e.getMessage(), e); }
    }

    static void search(MainActivity a, File dir) {
        a.ask("Search in this folder", "", query -> {
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(48, 24, 48, 0);
            com.google.android.material.progressindicator.LinearProgressIndicator bar =
                    new com.google.android.material.progressindicator.LinearProgressIndicator(a);
            bar.setIndeterminate(true);
            TextView where = new TextView(a);
            where.setMaxLines(2);
            where.setEllipsize(TextUtils.TruncateAt.START);
            ListView list = new ListView(a);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1);
            list.setAdapter(adapter);
            box.addView(bar);
            box.addView(where);
            box.addView(list);
            List<File> found = new ArrayList<>();
            boolean[] stop = {false};
            androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(a).setTitle("Searching…")
                    .setView(box).setPositiveButton("Close", null)
                    .setOnDismissListener(d -> stop[0] = true).show();
            list.setOnItemClickListener((p, v, i, id) -> { dialog.dismiss(); a.reveal(found.get(i).getParentFile()); });
            new Thread(() -> {
                walk(a, dir, query.toLowerCase(Locale.ROOT), stop, new long[1], where, file -> {
                    found.add(file);
                    adapter.add(file.getPath().substring(dir.getPath().length()));
                });
                a.runOnUiThread(() -> {
                    bar.setVisibility(android.view.View.GONE);
                    dialog.setTitle("Found: " + found.size());
                    where.setText(found.isEmpty() ? "Nothing found" : "Done");
                });
            }).start();
        });
    }

    private static void walk(MainActivity a, File dir, String query, boolean[] stop, long[] state,
            TextView where, java.util.function.Consumer<File> hit) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        if (now - state[0] > 80) {
            state[0] = now;
            a.runOnUiThread(() -> where.setText(dir.getPath()));
        }
        for (File f : files) {
            if (stop[0]) return;
            if (f.getName().toLowerCase(Locale.ROOT).contains(query)) a.runOnUiThread(() -> hit.accept(f));
            if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) walk(a, f, query, stop, state, where, hit);
        }
    }
}
