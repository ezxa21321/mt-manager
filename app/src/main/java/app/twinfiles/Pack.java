package app.twinfiles;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.*;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.*;
import org.apache.commons.compress.archivers.tar.*;

/** Creating ZIP, 7z and TAR archives, and unpacking 7z and TAR. */
final class Pack {
    static void choose(MainActivity a, File src, File folder) {
        String[] formats = {"zip", "7z", "tar", "tar.gz", "jar"};
        new MaterialAlertDialogBuilder(a).setTitle("Compress as").setItems(formats, (d, i) -> a.run(() -> {
            File out = new File(folder, src.getName() + "." + formats[i]);
            if (out.exists()) throw new IOException("Already exists: " + out.getName());
            if (out.getCanonicalPath().startsWith(src.getCanonicalPath() + File.separator))
                throw new IOException("Cannot compress a folder into itself");
            write(src, out, formats[i]);
        })).show();
    }

    private static void write(File src, File out, String format) throws IOException {
        List<File> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(src.toPath())) { walk.forEach(p -> files.add(p.toFile())); }
        int skip = src.getParentFile().getPath().length() + 1;
        if (format.equals("7z")) {
            try (SevenZOutputFile seven = new SevenZOutputFile(out)) {
                for (File f : files) {
                    seven.putArchiveEntry(seven.createArchiveEntry(f, f.getPath().substring(skip)));
                    if (f.isFile()) try (InputStream in = Files.newInputStream(f.toPath())) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = in.read(buffer)) > 0; ) seven.write(buffer, 0, n);
                    }
                    seven.closeArchiveEntry();
                }
            }
        } else if (format.startsWith("tar")) {
            OutputStream raw = Files.newOutputStream(out.toPath());
            try (TarArchiveOutputStream tar = new TarArchiveOutputStream(format.endsWith("gz") ? new GZIPOutputStream(raw) : raw)) {
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
                tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);
                for (File f : files) {
                    tar.putArchiveEntry(new TarArchiveEntry(f, f.getPath().substring(skip)));
                    if (f.isFile()) Files.copy(f.toPath(), tar);
                    tar.closeArchiveEntry();
                }
            }
        } else {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(out.toPath()))) {
                for (File f : files) {
                    zip.putNextEntry(new ZipEntry(f.getPath().substring(skip) + (f.isDirectory() ? "/" : "")));
                    if (f.isFile()) Files.copy(f.toPath(), zip);
                }
            }
        }
    }

    static void unpack(File archive, File dest) throws IOException {
        Files.createDirectory(dest.toPath());
        String name = archive.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".7z")) {
            try (SevenZFile seven = SevenZFile.builder().setFile(archive).get()) {
                for (SevenZArchiveEntry e; (e = seven.getNextEntry()) != null; ) {
                    File out = safe(dest, e.getName());
                    if (e.isDirectory()) { Files.createDirectories(out.toPath()); continue; }
                    Files.createDirectories(out.getParentFile().toPath());
                    try (OutputStream o = Files.newOutputStream(out.toPath())) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = seven.read(buffer)) > 0; ) o.write(buffer, 0, n);
                    }
                }
            }
            return;
        }
        InputStream raw = Files.newInputStream(archive.toPath());
        try (TarArchiveInputStream tar = new TarArchiveInputStream(name.endsWith("gz") ? new GZIPInputStream(raw) : raw)) {
            for (ArchiveEntry e; (e = tar.getNextEntry()) != null; ) {
                File out = safe(dest, e.getName());
                if (e.isDirectory()) { Files.createDirectories(out.toPath()); continue; }
                if (((TarArchiveEntry) e).isSymbolicLink()) continue;
                Files.createDirectories(out.getParentFile().toPath());
                Files.copy(tar, out.toPath());
            }
        }
    }

    private static File safe(File dest, String name) throws IOException {
        File out = new File(dest, name);
        if (!(out.getCanonicalPath() + File.separator).startsWith(dest.getCanonicalPath() + File.separator))
            throw new IOException("Unsafe path in archive");
        return out;
    }
}
