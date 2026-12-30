package com.rafiq.naql;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.HashMap;
import java.util.Map;

/** Offline QR generation: the receiving phone shows this, the sending phone scans it. */
public final class QrUtil {

    public static Bitmap bitmap(String payload, int sizePx) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<EncodeHintType, Object>();
            hints.put(EncodeHintType.MARGIN, 2);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
            int w = m.getWidth();
            int h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    px[y * w + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        } catch (Exception e) {
            return null;
        }
    }

    public static final class Payload {
        public String ssid = "";
        public String pass = "";
        public String host = "";
        public int port = TransferService.PORT;
    }

    private static String b64(String s) {
        try {
            return android.util.Base64.encodeToString(s.getBytes("UTF-8"),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private static String unb64(String s) {
        try {
            return new String(android.util.Base64.decode(s,
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** Everything the sending phone needs, in one code. */
    public static String build(String ssid, String pass, String host, int port) {
        return "NAQL2|" + b64(ssid) + "|" + b64(pass) + "|" + host + "|" + port;
    }

    public static Payload parsePayload(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("NAQL2|")) {
            String[] p = s.split("\\|", -1);
            if (p.length < 5) return null;
            Payload out = new Payload();
            out.ssid = unb64(p[1]);
            out.pass = unb64(p[2]);
            out.host = p[3];
            try { out.port = Integer.parseInt(p[4]); } catch (Exception e) { out.port = TransferService.PORT; }
            if (out.host.isEmpty()) return null;
            return out;
        }
        String[] hp = parse(s);
        if (hp == null) return null;
        Payload out = new Payload();
        out.host = hp[0];
        try { out.port = Integer.parseInt(hp[1]); } catch (Exception e) { out.port = TransferService.PORT; }
        return out;
    }

    /** "naql://192.168.1.5:8988" -> {"192.168.1.5", "8988"} */
    public static String[] parse(String payload) {
        if (payload == null) return null;
        String s = payload.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        String host = s;
        String port = String.valueOf(TransferService.PORT);
        int colon = s.lastIndexOf(':');
        if (colon > 0) {
            host = s.substring(0, colon);
            String p = s.substring(colon + 1);
            if (!p.isEmpty() && p.matches("\\d{1,5}")) port = p;
        }
        if (host.isEmpty()) return null;
        return new String[]{host, port};
    }

    private QrUtil() {}
}
