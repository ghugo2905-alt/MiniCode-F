import fr.minicode.core.*;
import java.util.*;

public class CoreTest {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); System.out.println("OK  " + m); }

    public static void main(String[] a) throws Exception {
        List<Discovery.Vehicle> v = Discovery.discover(null, new String[]{"127.0.0.1"}, 800);
        ok(v.size() == 1 && "WMWXR310X02F56TST".equals(v.get(0).vin) && "10".equals(v.get(0).diagAddress), "découverte UDP : " + v);

        HsfzClient c = new HsfzClient(null, System.out::println);
        c.connect(v.get(0).ip, HsfzClient.PORT_DIAG, 2000);
        Diagnostics d = new Diagnostics(c);
        ok(d.readVin().equals("WMWXR310X02F56TST"), "lecture VIN (avec contrôle de présence intercalé)");

        List<Integer> fast = d.scanEcus(false, null);
        ok(fast.equals(Arrays.asList(0x10, 0x12, 0x29, 0x40, 0x60)), "scan fonctionnel " + fast);
        List<Integer> full = d.scanEcus(true, null);
        ok(full.equals(fast), "scan complet (adresses inconnues = NACK 0x43 ignoré)");

        List<Diagnostics.Dtc> dtc = d.readDtcs(0x12);
        ok(dtc.size() == 2 && dtc.get(0).code == 0x801234 && dtc.get(0).active() && dtc.get(0).confirmed(),
                "défauts DME avec réponse en attente 0x78 : " + dtc);
        ok(d.readDtcs(0x40).isEmpty(), "aucun défaut BDC");

        int[] blocked = {0x2E, 0x31, 0x34, 0x27, 0x10, 0x11, 0x28, 0x85, 0x2F, 0x3D, 0x36};
        for (int sid : blocked) {
            try { c.request(0x40, new byte[]{(byte) sid, 0x01, 0x02}, 500); ok(false, "aurait dû bloquer"); }
            catch (SecurityException e) { }
        }
        ok(true, "services d'écriture bloqués avant envoi : " + blocked.length);

        try { d.clearDtcs(0x12, null); ok(false, "x"); } catch (SecurityException e) { ok(true, "effacement sans confirmation refusé"); }
        SafetyGuard.ClearDtcConsent consent = new SafetyGuard.ClearDtcConsent();
        d.clearDtcs(0x12, consent);
        ok(true, "effacement avec confirmation accepté");
        try { d.clearDtcs(0x12, consent); ok(false, "x"); } catch (SecurityException e) { ok(true, "jeton de confirmation non réutilisable"); }
        c.close();
        System.out.println("TOUS LES TESTS PASSENT");
    }
}
