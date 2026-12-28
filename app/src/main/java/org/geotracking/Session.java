package org.geotracking;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

final class Session implements Closeable {
    static final String[] FILES = {"gnss.jsonl", "location.jsonl"};
    final File directory;
    private final FileOutputStream raw;
    private final FileOutputStream fixes;

    Session(File root) throws IOException {
        String utc = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss'Z'")
                .withZone(ZoneOffset.UTC).format(Instant.now());
        directory = new File(root, utc + "_" + UUID.randomUUID().toString().substring(0, 8));
        if (!directory.mkdirs()) throw new IOException("Cannot create session");
        raw = new FileOutputStream(new File(directory, FILES[0]));
        try {
            fixes = new FileOutputStream(new File(directory, FILES[1]));
        } catch (IOException e) {
            raw.close();
            throw e;
        }
    }

    void append(boolean gnss, String json) throws IOException {
        // One unbuffered write per event. Newline commits the row for export.
        FileOutputStream out = gnss ? raw : fixes;
        out.write((json + "\n").getBytes(StandardCharsets.UTF_8));
    }

    @Override public void close() throws IOException {
        try (FileOutputStream a = raw; FileOutputStream b = fixes) {
            a.flush();
            b.flush();
            a.getFD().sync();
            b.getFD().sync();
        }
    }

    static void export(File source, OutputStream target) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(source, "r")) {
            long length = in.length();
            // A killed process may leave an incomplete final record.
            while (length > 0) {
                in.seek(length - 1);
                if (in.read() == '\n') break;
                length--;
            }
            in.seek(0);
            byte[] buffer = new byte[65536];
            while (length > 0) {
                int n = (int) Math.min(length, buffer.length);
                in.readFully(buffer, 0, n);
                target.write(buffer, 0, n);
                length -= n;
            }
        }
    }
}
