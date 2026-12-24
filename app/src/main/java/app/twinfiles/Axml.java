package app.twinfiles;

import android.util.TypedValue;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

/** Reader for Android binary XML. */
final class Axml {
    final List<String> strings = new ArrayList<>();
    final String xml;

    static boolean isBinary(byte[] d) { return d.length > 8 && d[0] == 3 && d[1] == 0 && d[2] == 8 && d[3] == 0; }

    static byte[] read(File f) throws IOException {
        if (f.length() > 2_000_000) throw new IOException("XML file is too large");
        return Files.readAllBytes(f.toPath());
    }

    static List<String> list(File f) throws IOException {
        byte[] data = read(f);
        if (isBinary(data)) return new Axml(data).strings;
        List<String> found = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"|>([^<>]+)<").matcher(new String(data, StandardCharsets.UTF_8));
        while (m.find()) {
            String s = m.group(1) != null ? m.group(1) : m.group(2);
            if (!s.trim().isEmpty()) found.add(s.trim());
        }
        return found;
    }

    Axml(byte[] data) throws IOException {
        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        Map<String, String> prefixes = new LinkedHashMap<>();
        StringBuilder pending = new StringBuilder();
        int[] ids = new int[0];
        int depth = 0;
        try {
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            for (int pos = 8; pos + 8 <= data.length; ) {
                int type = b.getShort(pos) & 0xFFFF, size = b.getInt(pos + 4);
                if (size < 8) throw new IOException("Damaged XML");
                if (type == 0x0001) pool(b, data, pos);
                if (type == 0x0180) {
                    ids = new int[(size - 8) / 4];
                    for (int i = 0; i < ids.length; i++) ids[i] = b.getInt(pos + 8 + i * 4);
                }
                if (type == 0x0100) {
                    String prefix = str(b.getInt(pos + 16)), uri = str(b.getInt(pos + 20));
                    prefixes.put(uri, prefix);
                    pending.append(" xmlns:").append(prefix).append("=\"").append(escape(uri)).append('"');
                }
                if (type == 0x0102) {
                    out.append("    ".repeat(depth++)).append('<').append(str(b.getInt(pos + 20))).append(pending);
                    pending.setLength(0);
                    int start = pos + 16 + b.getShort(pos + 24), step = b.getShort(pos + 26), count = b.getShort(pos + 28);
                    for (int i = 0; i < count; i++) {
                        int at = start + i * step, name = b.getInt(at + 4);
                        String key = str(name);
                        if (key.isEmpty() && name >= 0 && name < ids.length) key = "attr_0x" + Integer.toHexString(ids[name]);
                        String prefix = prefixes.get(str(b.getInt(at)));
                        out.append('\n').append("    ".repeat(depth));
                        if (prefix != null) out.append(prefix).append(':');
                        out.append(key).append("=\"").append(escape(value(b.get(at + 15) & 0xFF, b.getInt(at + 16)))).append('"');
                    }
                    out.append(">\n");
                }
                if (type == 0x0103)
                    out.append("    ".repeat(--depth)).append("</").append(str(b.getInt(pos + 20))).append(">\n");
                if (type == 0x0104) out.append(escape(str(b.getInt(pos + 16)))).append('\n');
                pos += size;
            }
        } catch (RuntimeException e) { throw new IOException("Damaged XML", e); }
        xml = out.toString();
    }

    private void pool(ByteBuffer b, byte[] data, int pos) {
        int count = b.getInt(pos + 8), start = pos + b.getInt(pos + 20);
        boolean utf8 = (b.getInt(pos + 16) & 0x100) != 0;
        for (int i = 0; i < count; i++) {
            int at = start + b.getInt(pos + 28 + i * 4);
            if (utf8) {
                at += (data[at] & 0x80) != 0 ? 2 : 1;
                int length = data[at++] & 0xFF;
                if ((length & 0x80) != 0) length = ((length & 0x7F) << 8) | (data[at++] & 0xFF);
                strings.add(new String(data, at, length, StandardCharsets.UTF_8));
            } else {
                int length = b.getShort(at) & 0xFFFF;
                at += 2;
                if ((length & 0x8000) != 0) { length = ((length & 0x7FFF) << 16) | (b.getShort(at) & 0xFFFF); at += 2; }
                strings.add(new String(data, at, length * 2, StandardCharsets.UTF_16LE));
            }
        }
    }

    private String str(int i) { return i >= 0 && i < strings.size() ? strings.get(i) : ""; }

    private String value(int type, int data) {
        String hex = String.format("%08x", data);
        if (type == 0x03) return str(data);
        if (type == 0x01) return "@0x" + hex;
        if (type == 0x02) return "?0x" + hex;
        if (type == 0x04) return String.valueOf(Float.intBitsToFloat(data));
        if (type == 0x05) {
            String[] units = {"px", "dp", "sp", "pt", "in", "mm"};
            int unit = data & 0xF;
            return TypedValue.complexToFloat(data) + (unit < units.length ? units[unit] : "");
        }
        if (type == 0x06) return TypedValue.complexToFloat(data) * 100 + "%";
        if (type == 0x12) return data != 0 ? "true" : "false";
        if (type >= 0x1c && type <= 0x1f) return "#" + hex;
        if (type == 0x10) return String.valueOf(data);
        return "0x" + hex;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
