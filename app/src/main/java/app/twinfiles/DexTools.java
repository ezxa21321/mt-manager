package app.twinfiles;

import android.text.*;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.zip.Adler32;

final class DexTools {
    private static byte[] read(File f) throws IOException {
        if (f.length() > 40_000_000) throw new IOException("File is too large");
        return Files.readAllBytes(f.toPath());
    }

    private static ByteBuffer wrap(byte[] d) { return ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); }

    static void open(MainActivity a, File clicked) {
        File[] found = clicked.getParentFile().listFiles((dir, n) -> n.endsWith(".dex"));
        if (found == null) return;
        Arrays.sort(found);
        String[] names = new String[found.length];
        boolean[] checked = new boolean[found.length];
        for (int i = 0; i < found.length; i++) {
            names[i] = found[i].getName();
            checked[i] = found[i].equals(clicked);
        }
        new MaterialAlertDialogBuilder(a).setTitle("Select DEX files")
                .setMultiChoiceItems(names, checked, (d, i, on) -> checked[i] = on)
                .setPositiveButton("Next", (d, w) -> {
                    List<File> chosen = new ArrayList<>();
                    for (int i = 0; i < found.length; i++) if (checked[i]) chosen.add(found[i]);
                    if (!chosen.isEmpty()) menu(a, chosen);
                }).show();
    }

    private static void menu(MainActivity a, List<File> files) {
        String[] tools = {"DEX Editor Plus (classes)", "DEX Editor (strings)", "DEX Repair (checksums)"};
        new MaterialAlertDialogBuilder(a).setTitle("Selected: " + files.size()).setItems(tools, (d, tool) -> {
            try {
                if (tool == 0) classes(a, files);
                if (tool == 1) {
                    String[] names = files.stream().map(File::getName).toArray(String[]::new);
                    new MaterialAlertDialogBuilder(a).setTitle("Edit strings in")
                            .setItems(names, (x, i) -> strings(a, files.get(i))).show();
                }
                if (tool == 2) {
                    for (File f : files) { byte[] data = read(f); check(data); save(f, data); }
                    a.toast("Checksums updated, backups saved as .bak");
                }
            } catch (Exception e) { a.toast("DEX error: " + e.getMessage()); }
        }).show();
    }

    private static void check(byte[] d) throws IOException {
        if (d.length < 112 || d[0] != 'd' || d[1] != 'e' || d[2] != 'x') throw new IOException("Not a DEX file");
    }

    private static int[] stringOffsets(byte[] d) throws IOException {
        check(d);
        ByteBuffer b = wrap(d);
        int[] result = new int[b.getInt(0x38)];
        for (int i = 0; i < result.length; i++) {
            int at = b.getInt(b.getInt(0x3C) + i * 4);
            while ((d[at++] & 0x80) != 0) { }
            result[i] = at;
        }
        return result;
    }

    private static String text(byte[] d, int at) {
        int end = at;
        while (d[end] != 0) end++;
        return new String(d, at, end - at, StandardCharsets.UTF_8);
    }

    private static void classes(MainActivity a, List<File> files) throws IOException {
        List<String> names = new ArrayList<>();
        for (File f : files) {
            byte[] d = read(f);
            int[] offsets = stringOffsets(d);
            ByteBuffer b = wrap(d);
            for (int i = 0; i < b.getInt(0x60); i++) {
                int type = b.getInt(b.getInt(0x64) + i * 32);
                String s = text(d, offsets[b.getInt(b.getInt(0x44) + type * 4)]);
                names.add(s.substring(1, s.length() - 1).replace('/', '.'));
            }
        }
        Collections.sort(names);
        picker(a, "Classes: " + names.size(), names, i -> {
            a.getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("class", names.get(i)));
            a.toast("Copied");
        });
    }

    private static void strings(MainActivity a, File f) {
        try {
            byte[] d = read(f);
            int[] offsets = stringOffsets(d);
            List<String> all = new ArrayList<>();
            for (int at : offsets) all.add(text(d, at));
            picker(a, f.getName(), all, i -> replace(a, all.get(i), value -> {
                String old = all.get(i);
                if (!old.matches("\\p{ASCII}*") || !value.matches("\\p{ASCII}*") || value.length() != old.length())
                    throw new IOException("Only ASCII of the same length is supported");
                if ((i > 0 && all.get(i - 1).compareTo(value) >= 0)
                        || (i + 1 < all.size() && all.get(i + 1).compareTo(value) <= 0))
                    throw new IOException("This value would break the DEX string order");
                System.arraycopy(value.getBytes(StandardCharsets.US_ASCII), 0, d, offsets[i], value.length());
                save(f, d);
                all.set(i, value);
            }));
        } catch (Exception e) { a.toast("DEX error: " + e.getMessage()); }
    }

    /** Edits the global string pool of resources.arsc in place. */
    static void arsc(MainActivity a, File f) {
        try {
            byte[] d = read(f);
            ByteBuffer b = wrap(d);
            if (d.length < 40 || b.getShort(0) != 2 || b.getShort(12) != 1) throw new IOException("Not a resources.arsc file");
            int pool = 12, count = b.getInt(pool + 8), start = pool + b.getInt(pool + 20);
            boolean utf8 = (b.getInt(pool + 16) & 0x100) != 0;
            int[] offsets = new int[count], sizes = new int[count];
            List<String> all = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int at = start + b.getInt(pool + 28 + i * 4), size;
                if (utf8) {
                    at += (d[at] & 0x80) != 0 ? 2 : 1;
                    size = d[at++] & 0xFF;
                    if ((size & 0x80) != 0) size = ((size & 0x7F) << 8) | (d[at++] & 0xFF);
                } else {
                    size = b.getShort(at) & 0xFFFF;
                    at += 2;
                    if ((size & 0x8000) != 0) { size = ((size & 0x7FFF) << 16) | (b.getShort(at) & 0xFFFF); at += 2; }
                    size *= 2;
                }
                offsets[i] = at;
                sizes[i] = size;
                all.add(new String(d, at, size, utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE));
            }
            picker(a, "ARSC strings: " + count, all, i -> replace(a, all.get(i), value -> {
                String old = all.get(i);
                if (value.length() > old.length()) throw new IOException("New text must not be longer");
                String padded = value + " ".repeat(old.length() - value.length());
                byte[] bytes = padded.getBytes(utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
                if (bytes.length != sizes[i]) throw new IOException("Byte length differs from the original");
                System.arraycopy(bytes, 0, d, offsets[i], bytes.length);
                save(f, d);
                all.set(i, padded);
            }));
        } catch (Exception e) { a.toast("ARSC error: " + e.getMessage()); }
    }

    /** Keeps the first original as .bak and fixes DEX checksums before writing. */
    private static void save(File f, byte[] d) throws IOException {
        File backup = new File(f.getPath() + ".bak");
        if (!backup.exists()) Files.copy(f.toPath(), backup.toPath());
        if (d[0] == 'd' && d[1] == 'e' && d[2] == 'x') {
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-1");
                sha.update(d, 32, d.length - 32);
                System.arraycopy(sha.digest(), 0, d, 12, 20);
            } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
            Adler32 sum = new Adler32();
            sum.update(d, 12, d.length - 12);
            wrap(d).putInt(8, (int) sum.getValue());
        }
        Files.write(f.toPath(), d);
    }

    private interface Change { void apply(String value) throws IOException; }

    private static void replace(MainActivity a, String old, Change change) {
        EditText input = new EditText(a);
        input.setText(old);
        new MaterialAlertDialogBuilder(a).setTitle("Edit string").setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try { change.apply(input.getText().toString()); a.toast("Saved"); }
                    catch (IOException e) { a.toast(e.getMessage()); }
                }).show();
    }

    private static void picker(MainActivity a, String title, List<String> all, IntConsumer tap) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText filter = new EditText(a);
        filter.setHint("Filter");
        ListView list = new ListView(a);
        List<Integer> shown = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1);
        Runnable refresh = () -> {
            String q = filter.getText().toString().toLowerCase(Locale.ROOT);
            shown.clear();
            adapter.setNotifyOnChange(false);
            adapter.clear();
            for (int i = 0; i < all.size() && shown.size() < 500; i++)
                if (all.get(i).toLowerCase(Locale.ROOT).contains(q)) { shown.add(i); adapter.add(all.get(i)); }
            adapter.notifyDataSetChanged();
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> tap.accept(shown.get(pos)));
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            public void onTextChanged(CharSequence s, int x, int y, int z) { }
            public void afterTextChanged(Editable s) { refresh.run(); }
        });
        box.addView(filter);
        box.addView(list);
        refresh.run();
        new MaterialAlertDialogBuilder(a).setTitle(title).setView(box).setPositiveButton("Close", null).show();
    }
}
