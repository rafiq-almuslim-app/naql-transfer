package com.rafiq.naql;

import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Turns a failed connection into a sentence the user can act on:
 * which address was tried, on which ports, and what the network actually answered.
 */
public final class NetDiag {

    public static final int[] PORTS = new int[]{TransferService.PORT, TransferService.RELAY_PORT};

    public static String reason(Throwable e) {
        if (e instanceof SocketTimeoutException) {
            return "مفيش أي رد من الجهاز (مهلة ٦ ثواني). يا إما التطبيق مش مفتوح على شاشة «أنا المستقبل»، يا إما الراوتر مانع الأجهزة تشوف بعض.";
        }
        if (e instanceof ConnectException) {
            String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
            if (m.contains("refused")) {
                return "الجهاز ردّ بس رفض الاتصال — التطبيق مش شغال على شاشة «أنا المستقبل» على الموبايل التاني.";
            }
            if (m.contains("unreachable") || m.contains("no route")) {
                return "الشبكة مش موصّلة للعنوان ده — الجهازين مش على نفس الشبكة.";
            }
            return "الاتصال اترفض من الجهاز التاني.";
        }
        if (e instanceof NoRouteToHostException) {
            return "مفيش طريق للعنوان ده — الجهازين مش على نفس الشبكة.";
        }
        if (e instanceof java.net.UnknownHostException) {
            return "العنوان مش صحيح.";
        }
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        if (m.toLowerCase().contains("network is unreachable")) {
            return "الموبايل مش متصل بأي شبكة.";
        }
        return m;
    }

    /** Blocking: call from a worker thread. Tries every port and reports what happened. */
    public static String test(String host) {
        StringBuilder sb = new StringBuilder();
        String myIp = TransferService.localIp();
        sb.append("عنوانك: ").append(myIp.isEmpty() ? "مش متصل" : myIp).append('\n');
        sb.append("بجرّب: ").append(host).append('\n');
        boolean anyOk = false;
        for (int port : PORTS) {
            long t0 = System.currentTimeMillis();
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(host, port), 6000);
                long ms = System.currentTimeMillis() - t0;
                sb.append("✓ المنفذ ").append(port).append(": رد في ").append(ms).append(" مللي ثانية\n");
                anyOk = true;
            } catch (Exception e) {
                sb.append("✗ المنفذ ").append(port).append(": ").append(reason(e)).append('\n');
            } finally {
                try { s.close(); } catch (Exception ignored) {}
            }
        }
        if (anyOk) {
            sb.append("\nالنتيجة: الجهازين شايفين بعض — جرّب زرار «اتصل».");
        } else {
            sb.append("\nالنتيجة: مفيش وصول للجهاز التاني. ");
            if (myIp.startsWith("192.168.") || myIp.startsWith("10.") || myIp.startsWith("172.")) {
                sb.append("أغلب الظن الراوتر بيمنع الأجهزة تشوف بعض. افتح «نقطة اتصال» من موبايل ووصّل التاني بيها، وبعدها اكتب العنوان الجديد اللي هيظهر على شاشة الاستلام.");
            } else {
                sb.append("اتأكد إن الموبايلين على نفس شبكة الواي فاي، أو افتح نقطة اتصال من واحد فيهم.");
            }
        }
        return sb.toString();
    }

    /** True when the address looks like a private LAN address (so isolation is a plausible cause). */
    public static boolean isPrivate(String ip) {
        if (ip == null) return false;
        return ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
                || ip.startsWith("192.168.49.");
    }

    public static String describeLocal() {
        String ip = TransferService.localIp();
        if (ip.isEmpty()) return "مش متصل بأي شبكة";
        return ip + (isPrivate(ip) ? " (شبكة محلية)" : "");
    }

    private NetDiag() {}
}
