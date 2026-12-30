package com.rafiq.naql.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Map;

/** Line-delimited JSON framing shared by both ends of the transfer. */
public final class Wire {

    public static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_LINE = 1 << 21;

    public static void writeLine(OutputStream out, Map<String, Object> m) throws IOException {
        byte[] b = MiniJson.write(m).getBytes(UTF8);
        out.write(b);
        out.write('\n');
        out.flush();
    }

    /** Reads one line, returns null at clean EOF. */
    public static Map<String, Object> readLine(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream(256);
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                String line = new String(buf.toByteArray(), UTF8).trim();
                if (line.isEmpty()) continue;
                return MiniJson.parseObject(line);
            }
            buf.write(c);
            if (buf.size() > MAX_LINE) throw new IOException("line too long");
        }
        return null;
    }

    public static String str(Map<String, Object> m, String k, String def) {
        Object v = m.get(k);
        return v == null ? def : String.valueOf(v);
    }

    public static long num(Map<String, Object> m, String k, long def) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        return def;
    }

    public static boolean bool(Map<String, Object> m, String k, boolean def) {
        Object v = m.get(k);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).longValue() != 0;
        return def;
    }

    private Wire() {}
}
