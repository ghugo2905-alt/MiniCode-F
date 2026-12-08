package fr.minicode.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Fonctions de diagnostic de haut niveau, toutes en lecture (sauf effacement des défauts). */
public final class Diagnostics {

    public static final class Dtc {
        public final int code;
        public final int status;
        Dtc(int code, int status) { this.code = code; this.status = status; }
        public boolean active() { return (status & 0x01) != 0; }
        public boolean confirmed() { return (status & 0x08) != 0; }
        public boolean pending() { return (status & 0x04) != 0; }
        public String describeStatus() {
            List<String> s = new ArrayList<>();
            if (active()) s.add("présent");
            if (confirmed()) s.add("mémorisé");
            if (pending()) s.add("intermittent");
            if (s.isEmpty()) s.add("historique");
            return String.join(", ", s);
        }
        @Override public String toString() {
            return String.format("%06X  (%s, statut %02X)", code, describeStatus(), status);
        }
    }

    public interface Progress { void onProgress(int done, int total); }

    private final HsfzClient client;

    public Diagnostics(HsfzClient client) { this.client = client; }

    /** VIN lu sur la passerelle (DID F190). */
    public String readVin() throws IOException {
        HsfzClient.Response r = client.request(HsfzClient.GATEWAY, new byte[]{0x22, (byte) 0xF1, (byte) 0x90}, 3000);
        if (r == null) throw new IOException("Pas de réponse de la passerelle");
        if (r.isNegative()) throw new IOException("Refus : " + Uds.nrcName(r.nrc()));
        if (r.uds.length < 4) throw new IOException("Réponse VIN trop courte");
        String vin = new String(r.uds, 3, r.uds.length - 3, StandardCharsets.US_ASCII).trim();
        return vin.replaceAll("[^A-Z0-9]", "");
    }

    /**
     * Liste des calculateurs présents. D'abord requête fonctionnelle (rapide),
     * puis, si demandé, balayage adresse par adresse.
     */
    public List<Integer> scanEcus(boolean fullScan, Progress progress) throws IOException {
        TreeSet<Integer> found = new TreeSet<>();
        for (HsfzClient.Response r : client.requestFunctional(new byte[]{0x3E, 0x00}, 2000)) {
            found.add(r.ecu);
        }
        if (fullScan) {
            int total = 0x80;
            for (int a = 0x01; a < total; a++) {
                if (progress != null) progress.onProgress(a, total - 1);
                if (found.contains(a)) continue;
                try {
                    HsfzClient.Response r = client.request(a, new byte[]{0x3E, 0x00}, 300);
                    if (r != null) found.add(r.ecu);
                } catch (HsfzClient.HsfzException e) {
                    if (e.control != 0x43) throw e; // 0x43 = adresse inconnue : normal pendant un scan
                }
            }
        }
        return new ArrayList<>(found);
    }

    /** Défauts (0x19 02, masque 0x0D : présents + intermittents + mémorisés). */
    public List<Dtc> readDtcs(int ecu) throws IOException {
        HsfzClient.Response r = client.request(ecu, new byte[]{0x19, 0x02, 0x0D}, 4000);
        if (r == null) throw new IOException("Pas de réponse");
        if (r.isNegative()) throw new IOException("Refus : " + Uds.nrcName(r.nrc()));
        return parseDtcs(r.uds);
    }

    static List<Dtc> parseDtcs(byte[] uds) throws IOException {
        if (uds.length < 3 || (uds[0] & 0xFF) != 0x59) throw new IOException("Réponse défauts invalide");
        List<Dtc> list = new ArrayList<>();
        for (int i = 3; i + 3 < uds.length; i += 4) {
            int code = ((uds[i] & 0xFF) << 16) | ((uds[i + 1] & 0xFF) << 8) | (uds[i + 2] & 0xFF);
            list.add(new Dtc(code, uds[i + 3] & 0xFF));
        }
        return list;
    }

    /** Efface la mémoire défauts d'un calculateur. Exige un consentement explicite à usage unique. */
    public void clearDtcs(int ecu, SafetyGuard.ClearDtcConsent consent) throws IOException {
        HsfzClient.Response r = client.request(ecu,
                new byte[]{0x14, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}, 5000, consent);
        if (r == null) throw new IOException("Pas de réponse");
        if (r.isNegative()) throw new IOException("Refus : " + Uds.nrcName(r.nrc()));
    }
}
