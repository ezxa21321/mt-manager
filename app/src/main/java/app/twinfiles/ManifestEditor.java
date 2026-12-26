package app.twinfiles;

import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Changes name, package, version and SDK levels in an APK's binary manifest, then re-signs a copy. */
final class ManifestEditor {
    private static final String[] FIELDS = {"App name", "Package name", "Version name", "Version code", "Min SDK", "Target SDK"};

    static void open(MainActivity a, File apk, String[] current) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 16, 48, 0);
        EditText[] inputs = new EditText[FIELDS.length];
        for (int i = 0; i < FIELDS.length; i++) {
            TextView title = new TextView(a);
            title.setText(FIELDS[i]);
            inputs[i] = new EditText(a);
            inputs[i].setSingleLine();
            inputs[i].setText(current[i]);
            box.addView(title);
            box.addView(inputs[i]);
        }
        ScrollView scroll = new ScrollView(a);
        scroll.addView(box);
        new MaterialAlertDialogBuilder(a).setTitle("Edit info").setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Build APK", (d, w) -> {
                    String[] changed = new String[FIELDS.length];
                    for (int i = 0; i < FIELDS.length; i++) {
                        String value = inputs[i].getText().toString().trim();
                        changed[i] = value.equals(current[i]) || value.isEmpty() ? null : value;
                    }
                    a.run(() -> build(apk, current[1], changed));
                }).show();
    }

    private static void build(File apk, String oldPackage, String[] v) throws IOException {
        if (v[1] != null && !v[1].matches("[A-Za-z]\\w*(\\.[A-Za-z]\\w*)+")) throw new IOException("Invalid package name");
        File temp = new File(apk.getParentFile(), apk.getName().replaceAll("(?i)\\.apk$", "") + "_edited.apk");
        if (temp.exists()) throw new IOException("Already exists: " + temp.getName());
        try (ZipFile in = new ZipFile(apk);
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp.toPath()))) {
            for (ZipEntry e : Collections.list(in.entries())) {
                if (e.getName().matches("META-INF/.*\\.(SF|RSA|DSA|EC|MF)")) continue;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream stream = in.getInputStream(e)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = stream.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
                }
                byte[] data = bytes.toByteArray();
                if (e.getName().equals("AndroidManifest.xml")) data = patch(data, oldPackage, v);
                ZipEntry copy = new ZipEntry(e.getName());
                if (e.getMethod() == ZipEntry.STORED) {
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    copy.setMethod(ZipEntry.STORED);
                    copy.setSize(data.length);
                    copy.setCrc(crc.getValue());
                }
                out.putNextEntry(copy);
                out.write(data);
            }
        } catch (RuntimeException e) {
            temp.delete();
            throw new IOException("Cannot edit this manifest: " + e.getMessage(), e);
        }
        try { Tools.signWith(temp, null, null, 0); }
        finally { temp.delete(); }
    }

    private static byte[] patch(byte[] data, String oldPackage, String[] v) throws IOException {
        List<String> pool = new ArrayList<>(new Axml(data).strings);
        int original = pool.size();
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int poolSize = b.getInt(12);
        for (int pos = 8 + poolSize; pos + 8 <= data.length; pos += b.getInt(pos + 4)) {
            if (b.getShort(pos) != 0x0102) continue;
            String tag = pool.get(b.getInt(pos + 20));
            int at = pos + 16 + b.getShort(pos + 24), step = b.getShort(pos + 26);
            for (int i = 0; i < b.getShort(pos + 28); i++, at += step) {
                String key = pool.get(b.getInt(at + 4));
                int raw = b.getInt(at + 8), type = b.get(at + 15);
                String old = type == 3 ? pool.get(b.getInt(at + 16)) : null;
                String text = null;
                Integer number = null;
                if (key.equals("package") && tag.equals("manifest")) text = v[1];
                if (key.equals("versionName")) text = v[2];
                if (key.equals("versionCode") && v[3] != null) number = Integer.parseInt(v[3]);
                if (key.equals("minSdkVersion") && v[4] != null) number = Integer.parseInt(v[4]);
                if (key.equals("targetSdkVersion") && v[5] != null) number = Integer.parseInt(v[5]);
                if (key.equals("label") && v[0] != null && tag.matches("application|activity|activity-alias")) text = v[0];
                if (v[1] != null && old != null) {
                    // relative class names must keep pointing at the old code
                    if ((key.equals("name") && tag.matches("application|activity|activity-alias|service|receiver|provider"))
                            || key.equals("targetActivity")) {
                        if (old.startsWith(".")) text = oldPackage + old;
                        else if (!old.contains(".")) text = oldPackage + "." + old;
                    } else if ((key.equals("authorities") || key.toLowerCase(Locale.ROOT).endsWith("permission")
                            || (key.equals("name") && tag.matches("permission|uses-permission"))) && old.startsWith(oldPackage + "."))
                        text = v[1] + old.substring(oldPackage.length());
                }
                if (text != null) {
                    pool.add(text);
                    raw = pool.size() - 1;
                    b.putInt(at + 8, raw);
                    b.put(at + 15, (byte) 3);
                    b.putInt(at + 16, raw);
                } else if (number != null) {
                    b.putInt(at + 8, -1);
                    b.put(at + 15, (byte) 16);
                    b.putInt(at + 16, number);
                }
            }
        }
        return pool.size() == original ? data : withPool(data, pool.subList(original, pool.size()));
    }

    /** Appends strings to the pool; existing indices stay valid. */
    private static byte[] withPool(byte[] data, List<String> added) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int size = b.getInt(12), count = b.getInt(16), flags = b.getInt(24), start = b.getInt(28);
        if (b.getInt(20) != 0) throw new IOException("Styled manifest strings are not supported");
        boolean utf8 = (flags & 0x100) != 0;
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        strings.write(data, 8 + start, size - start);
        ByteBuffer offsets = ByteBuffer.allocate((count + added.size()) * 4).order(ByteOrder.LITTLE_ENDIAN);
        offsets.put(data, 36, count * 4);
        for (String s : added) {
            if (s.length() > 127) throw new IOException("Text is too long: " + s);
            offsets.putInt(strings.size());
            byte[] encoded = s.getBytes(utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
            if (utf8) {
                if (encoded.length > 127) throw new IOException("Text is too long: " + s);
                strings.write(s.length());
                strings.write(encoded.length);
                strings.write(encoded);
                strings.write(0);
            } else {
                strings.write(s.length());
                strings.write(0);
                strings.write(encoded);
                strings.write(0);
                strings.write(0);
            }
        }
        while (strings.size() % 4 != 0) strings.write(0);
        int newStart = 28 + offsets.capacity(), newSize = newStart + strings.size();
        ByteBuffer out = ByteBuffer.allocate(data.length - size + newSize).order(ByteOrder.LITTLE_ENDIAN);
        out.put(data, 0, 8);
        out.putInt(4, out.capacity());
        out.putInt(0x001C0001).putInt(newSize).putInt(count + added.size()).putInt(0)
                .putInt(flags & 0x100).putInt(newStart).putInt(0);
        out.put(offsets.array()).put(strings.toByteArray()).put(data, 8 + size, data.length - 8 - size);
        return out.array();
    }
}
