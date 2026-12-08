package fr.minicode.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Trame BMW HSFZ (ENET) :
 *   [longueur 4 octets BE][contrôle 2 octets BE][données ...]
 * La longueur compte uniquement les données (pas l'en-tête de 6 octets).
 * Pour un message de diagnostic (contrôle 0x0001), données = [source][cible][UDS...].
 */
public final class HsfzFrame {
    public static final int CTRL_DIAG = 0x0001;
    public static final int CTRL_ACK = 0x0002;
    public static final int CTRL_VEHICLE_IDENT = 0x0011;
    public static final int CTRL_ALIVE_CHECK = 0x0012;
    public static final int CTRL_ALIVE_RESPONSE = 0x0013;

    /** Taille max acceptée en réception, pour ne jamais allouer n'importe quoi. */
    public static final int MAX_DATA = 0x10000;

    public final int control;
    public final byte[] data;

    public HsfzFrame(int control, byte[] data) {
        this.control = control;
        this.data = data;
    }

    public static byte[] encode(int control, byte[] data) {
        int len = data.length;
        byte[] out = new byte[6 + len];
        out[0] = (byte) (len >>> 24);
        out[1] = (byte) (len >>> 16);
        out[2] = (byte) (len >>> 8);
        out[3] = (byte) len;
        out[4] = (byte) (control >>> 8);
        out[5] = (byte) control;
        System.arraycopy(data, 0, out, 6, len);
        return out;
    }

    public static byte[] encodeDiag(int source, int target, byte[] uds) {
        byte[] d = new byte[2 + uds.length];
        d[0] = (byte) source;
        d[1] = (byte) target;
        System.arraycopy(uds, 0, d, 2, uds.length);
        return encode(CTRL_DIAG, d);
    }

    /** Lit exactement une trame. Lève IOException si le flux est fermé ou la trame invalide. */
    public static HsfzFrame read(InputStream in) throws IOException {
        byte[] hdr = readFully(in, 6);
        long len = ((hdr[0] & 0xFFL) << 24) | ((hdr[1] & 0xFF) << 16) | ((hdr[2] & 0xFF) << 8) | (hdr[3] & 0xFF);
        int ctrl = ((hdr[4] & 0xFF) << 8) | (hdr[5] & 0xFF);
        if (len > MAX_DATA) throw new IOException("Trame HSFZ trop longue : " + len);
        return new HsfzFrame(ctrl, readFully(in, (int) len));
    }

    private static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new IOException("Connexion fermée par la voiture");
            off += r;
        }
        return b;
    }

    public int source() { return data.length > 0 ? data[0] & 0xFF : -1; }
    public int target() { return data.length > 1 ? data[1] & 0xFF : -1; }

    public byte[] udsPayload() {
        if (data.length < 2) return new byte[0];
        byte[] p = new byte[data.length - 2];
        System.arraycopy(data, 2, p, 0, p.length);
        return p;
    }

    public static String controlName(int c) {
        switch (c) {
            case 0x0001: return "diagnostic";
            case 0x0002: return "accusé";
            case 0x0011: return "identification véhicule";
            case 0x0012: return "contrôle de présence";
            case 0x0040: return "erreur : adresse testeur incorrecte";
            case 0x0041: return "erreur : mot de contrôle incorrect";
            case 0x0042: return "erreur : format incorrect";
            case 0x0043: return "erreur : adresse cible inconnue";
            case 0x0044: return "erreur : message trop long";
            case 0x0045: return "erreur : passerelle pas prête";
            default: return String.format("0x%04X", c);
        }
    }

    public static String hex(byte[] b) {
        if (b == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02X", b[i] & 0xFF));
        }
        return sb.toString();
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }
}
