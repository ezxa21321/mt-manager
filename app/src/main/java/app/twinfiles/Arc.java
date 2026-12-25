package app.twinfiles;

import com.github.junrar.Archive;
import com.github.junrar.rarfile.FileHeader;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Lets archives be browsed like folders. */
final class Arc {
    static final class Item {
        boolean dir;
        long size, time;
    }

    private static String cachedKey;
    private static Map<String, Item> cached;

    static boolean isArchive(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(zip|apk|jar|apks|xapk|rar)");
    }

    /** The archive file that is the path itself or one of its parents, or null. */
    static File find(File path) {
        for (File f = path; f != null; f = f.getParentFile()) {
            if (f.isDirectory()) return null;
            if (f.isFile()) return isArchive(f.getName()) ? f : null;
        }
        return null;
    }

    static String inner(File archive, File path) {
        return path.equals(archive) ? "" : path.getPath().substring(archive.getPath().length() + 1);
    }

    static synchronized Map<String, Item> list(File archive) throws IOException {
        String key = archive.getPath() + archive.lastModified() + archive.length();
        if (key.equals(cachedKey)) return cached;
        Map<String, Item> items = new HashMap<>();
        if (isRar(archive)) {
            try (Archive rar = new Archive(archive)) {
                for (FileHeader h : rar.getFileHeaders())
                    put(items, h.getFileName(), h.isDirectory(), h.getFullUnpackSize(),
                            h.getMTime() == null ? 0 : h.getMTime().getTime());
            } catch (Exception e) { throw rarError(e); }
        } else {
            try (ZipFile zip = new ZipFile(archive)) {
                for (ZipEntry e : Collections.list(zip.entries()))
                    put(items, e.getName(), e.isDirectory(), e.getSize(), e.getTime());
            }
        }
        cachedKey = key;
        cached = items;
        return items;
    }

    private static boolean isRar(File f) { return f.getName().toLowerCase(Locale.ROOT).endsWith(".rar"); }

    private static IOException rarError(Exception e) {
        return new IOException("Cannot read this RAR (RAR5 is not supported): " + e.getClass().getSimpleName(), e);
    }

    private static String clean(String name) {
        String n = name.replace('\\', '/').replaceAll("^/+|/+$", "");
        return ("/" + n + "/").contains("/../") ? "" : n;
    }

    private static void put(Map<String, Item> items, String name, boolean dir, long size, long time) {
        String path = clean(name);
        if (path.isEmpty()) return;
        for (int i = path.indexOf('/'); i > 0; i = path.indexOf('/', i + 1))
            items.computeIfAbsent(path.substring(0, i), k -> new Item()).dir = true;
        Item item = items.computeIfAbsent(path, k -> new Item());
        item.dir |= dir;
        item.size = size;
        item.time = time;
    }

    /** Writes one file, or a whole folder ("" is everything), to dest. */
    static void extract(File archive, String what, File dest) throws IOException {
        if (isRar(archive)) {
            try (Archive rar = new Archive(archive)) {
                for (FileHeader h : rar.getFileHeaders()) {
                    File out = target(clean(h.getFileName()), what, dest);
                    if (out == null) continue;
                    if (h.isDirectory()) { Files.createDirectories(out.toPath()); continue; }
                    Files.createDirectories(out.getParentFile().toPath());
                    try (OutputStream o = Files.newOutputStream(out.toPath())) { rar.extractFile(h, o); }
                }
            } catch (IOException e) { throw e;
            } catch (Exception e) { throw rarError(e); }
            return;
        }
        try (ZipFile zip = new ZipFile(archive)) {
            for (ZipEntry e : Collections.list(zip.entries())) {
                File out = target(clean(e.getName()), what, dest);
                if (out == null) continue;
                if (e.isDirectory()) { Files.createDirectories(out.toPath()); continue; }
                Files.createDirectories(out.getParentFile().toPath());
                try (InputStream in = zip.getInputStream(e)) {
                    Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static File target(String name, String what, File dest) {
        if (name.isEmpty()) return null;
        if (name.equals(what)) return dest;
        if (what.isEmpty()) return new File(dest, name);
        return name.startsWith(what + "/") ? new File(dest, name.substring(what.length() + 1)) : null;
    }
}
