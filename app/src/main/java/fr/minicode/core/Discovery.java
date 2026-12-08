package fr.minicode.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Recherche de la passerelle (ZGW) par broadcast UDP sur le port 6811. */
public final class Discovery {

    public static final int PORT_IDENT = 6811;

    public interface SocketBinder { void bind(DatagramSocket s) throws IOException; }

    public static final class Vehicle {
        public final String ip;
        public final String vin;
        public final String diagAddress;
        public final String raw;
        Vehicle(String ip, String vin, String diagAddress, String raw) {
            this.ip = ip; this.vin = vin; this.diagAddress = diagAddress; this.raw = raw;
        }
        @Override public String toString() {
            return ip + (vin != null ? "  VIN " + vin : "");
        }
    }

    private Discovery() {}

    /**
     * @param binder   lie la socket à l'interface Ethernet (Android), peut être null
     * @param targets  adresses de broadcast à essayer (ex. "255.255.255.255", "169.254.255.255")
     */
    public static List<Vehicle> discover(SocketBinder binder, String[] targets, int windowMs) throws IOException {
        List<Vehicle> found = new ArrayList<>();
        DatagramSocket s = new DatagramSocket(null);
        try {
            s.setReuseAddress(true);
            s.setBroadcast(true);
            s.bind(new InetSocketAddress(0));
            if (binder != null) binder.bind(s);

            byte[] req = HsfzFrame.encode(HsfzFrame.CTRL_VEHICLE_IDENT, new byte[0]); // 00 00 00 00 00 11
            for (String t : targets) {
                try {
                    s.send(new DatagramPacket(req, req.length, InetAddress.getByName(t), PORT_IDENT));
                } catch (IOException ignored) {
                    // une cible de broadcast peut être refusée, on essaie les autres
                }
            }

            long deadline = System.currentTimeMillis() + windowMs;
            byte[] buf = new byte[1024];
            while (true) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                s.setSoTimeout((int) left);
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    break;
                }
                Vehicle v = parse(p.getAddress().getHostAddress(), buf, p.getLength());
                if (v != null && !contains(found, v.ip)) found.add(v);
            }
        } finally {
            s.close();
        }
        return found;
    }

    static Vehicle parse(String ip, byte[] buf, int len) {
        if (len < 6) return null;
        int ctrl = ((buf[4] & 0xFF) << 8) | (buf[5] & 0xFF);
        if (ctrl != HsfzFrame.CTRL_VEHICLE_IDENT) return null;
        String text = new String(buf, 6, len - 6, StandardCharsets.US_ASCII);
        if (text.isEmpty()) return null; // notre propre requête renvoyée en écho
        String vin = after(text, "BMWVIN", 17);
        String diag = after(text, "DIAGADR", 2);
        return new Vehicle(ip, vin, diag, text);
    }

    private static String after(String text, String key, int n) {
        int i = text.indexOf(key);
        if (i < 0 || i + key.length() + n > text.length()) return null;
        String v = text.substring(i + key.length(), i + key.length() + n);
        for (char c : v.toCharArray()) if (!Character.isLetterOrDigit(c)) return null;
        return v;
    }

    private static boolean contains(List<Vehicle> l, String ip) {
        for (Vehicle v : l) if (v.ip.equals(ip)) return true;
        return false;
    }
}
