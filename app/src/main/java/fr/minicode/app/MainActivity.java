package fr.minicode.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Network;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fr.minicode.core.Diagnostics;
import fr.minicode.core.Discovery;
import fr.minicode.core.HsfzClient;
import fr.minicode.core.SafetyGuard;
import fr.minicode.core.Uds;

public class MainActivity extends Activity {

    private static final int BG = Color.rgb(14, 17, 22);
    private static final int CARD = Color.rgb(26, 31, 40);
    private static final int ACCENT = Color.rgb(0, 150, 214);
    private static final int DANGER = Color.rgb(190, 50, 50);
    private static final int TEXT = Color.rgb(232, 236, 241);
    private static final int MUTED = Color.rgb(140, 150, 165);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Button> actionButtons = new ArrayList<>();
    private final StringBuilder report = new StringBuilder();

    private CarLink carLink;
    private volatile Network network;
    private volatile String localIp;
    private volatile int localPrefix;
    private HsfzClient client;
    private Diagnostics diag;
    private List<Integer> ecus = new ArrayList<>();
    private String vin;

    private TextView status, console;
    private ScrollView consoleScroll;
    private EditText manualIp;
    private CheckBox wifiMode, fullScan, verbose;
    private Button connectBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        buildUi();
        carLink = new CarLink(this);
        startLink();
        log("Branchez : prise OBD → câble ENET → adaptateur USB-C/Ethernet → téléphone. Contact mis.");
    }

    // ------------------------------------------------------------------ interface

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int p = dp(16);
        root.setPadding(p, p, p, p);

        TextView title = text("MiniCode F", 26, TEXT, true);
        root.addView(title);
        root.addView(text("Diagnostic BMW / MINI gamme F via ENET · lecture seule", 13, MUTED, false));

        LinearLayout card = card();
        status = text("Recherche de l'adaptateur…", 15, TEXT, true);
        card.addView(status);
        wifiMode = check("Adaptateur Wi-Fi ENET (au lieu du câble USB-C)");
        wifiMode.setOnCheckedChangeListener((v, c) -> startLink());
        card.addView(wifiMode);
        manualIp = new EditText(this);
        manualIp.setHint("IP voiture (optionnel, ex. 169.254.x.x)");
        manualIp.setHintTextColor(MUTED);
        manualIp.setTextColor(TEXT);
        manualIp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        manualIp.setSingleLine(true);
        card.addView(manualIp);
        connectBtn = button("Se connecter à la voiture", ACCENT, v -> connect());
        card.addView(connectBtn);
        root.addView(card);

        LinearLayout actions = card();
        actions.addView(addAction(button("Lire le VIN", ACCENT, v -> readVin())));
        fullScan = check("Scan complet (plus lent, plus exhaustif)");
        actions.addView(fullScan);
        actions.addView(addAction(button("Scanner les calculateurs", ACCENT, v -> scan())));
        actions.addView(addAction(button("Lire tous les défauts", ACCENT, v -> readAllDtcs())));
        actions.addView(addAction(button("Effacer les défauts d'un calculateur…", DANGER, v -> askClear())));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button share = button("Partager le rapport", CARD, v -> shareReport());
        Button help = button("Aide connexion", CARD, v -> showHelp());
        row.addView(share, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(help, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(row);
        verbose = check("Afficher les trames échangées");
        verbose.setOnCheckedChangeListener((v, c) -> { if (client != null) client.setVerbose(c); });
        actions.addView(verbose);
        root.addView(actions);
        setActionsEnabled(false);

        console = text("", 12, Color.rgb(170, 220, 170), false);
        console.setTypeface(Typeface.MONOSPACE);
        console.setTextIsSelectable(true);
        consoleScroll = new ScrollView(this);
        consoleScroll.setBackgroundColor(Color.BLACK);
        consoleScroll.setPadding(dp(8), dp(8), dp(8), dp(8));
        consoleScroll.addView(console);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = dp(8);
        root.addView(consoleScroll, lp);

        setContentView(root);
    }

    private Button addAction(Button b) { actionButtons.add(b); return b; }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private CheckBox check(String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextColor(MUTED);
        return c;
    }

    private Button button(String s, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), Color.rgb(60, 70, 85));
        b.setBackground(g);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void setActionsEnabled(boolean e) {
        for (Button b : actionButtons) { b.setEnabled(e); b.setAlpha(e ? 1f : 0.4f); }
    }

    private void log(String s) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date()) + "  " + s + "\n";
        ui.post(() -> {
            console.append(line);
            consoleScroll.post(() -> consoleScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void setStatus(String s) { ui.post(() -> status.setText(s)); }

    // ------------------------------------------------------------------ liaison

    private void startLink() {
        network = null;
        localIp = null;
        setStatus(wifiMode != null && wifiMode.isChecked()
                ? "En attente du Wi-Fi de l'adaptateur ENET…"
                : "En attente de l'adaptateur Ethernet USB-C…");
        carLink.start(wifiMode != null && wifiMode.isChecked(), new CarLink.Listener() {
            @Override public void onUp(Network n, String ip, int prefix, String iface) {
                network = n;
                localIp = ip;
                localPrefix = prefix;
                if (ip == null) {
                    setStatus("Interface " + iface + " détectée mais sans adresse IPv4 → voir « Aide connexion »");
                } else {
                    setStatus("Interface " + iface + " prête : " + ip + "/" + prefix);
                }
            }
            @Override public void onDown() {
                network = null;
                setStatus("Adaptateur débranché");
                ui.post(() -> disconnect("liaison perdue"));
            }
        });
    }

    private void connect() {
        if (client != null) { disconnect("déconnexion demandée"); return; }
        final Network n = network;
        final String typed = manualIp.getText().toString().trim();
        if (n == null) {
            log("Aucune interface voiture détectée. Vérifiez l'adaptateur (voir « Aide connexion »).");
            return;
        }
        connectBtn.setEnabled(false);
        worker.execute(() -> {
            try {
                String ip = typed;
                if (ip.isEmpty()) {
                    log("Recherche de la passerelle (UDP 6811)…");
                    List<String> targets = new ArrayList<>();
                    targets.add("255.255.255.255");
                    if (localIp != null) {
                        String bc = CarLink.broadcastOf(localIp, localPrefix);
                        if (bc != null) targets.add(bc);
                    }
                    List<Discovery.Vehicle> found = Discovery.discover(n::bindSocket, targets.toArray(new String[0]), 2000);
                    if (found.isEmpty()) {
                        log("Aucune voiture trouvée. Contact mis ? Câble ENET bien enfoncé ? Vous pouvez saisir l'IP.");
                        return;
                    }
                    Discovery.Vehicle v = found.get(0);
                    ip = v.ip;
                    vin = v.vin;
                    log("Passerelle trouvée : " + v);
                }
                if (!isSafeIp(ip)) {
                    log("Adresse refusée : " + ip + " (seules les adresses locales/privées sont acceptées)");
                    return;
                }
                HsfzClient c = new HsfzClient(n.getSocketFactory(), this::log);
                c.setVerbose(verbose.isChecked());
                c.connect(ip, HsfzClient.PORT_DIAG, 4000);
                client = c;
                diag = new Diagnostics(c);
                log("Connecté à " + ip + ":" + HsfzClient.PORT_DIAG + " (mode lecture seule)");
                report.setLength(0);
                report.append("Rapport MiniCode F – ").append(new Date()).append("\nPasserelle : ").append(ip).append('\n');
                ui.post(() -> {
                    setActionsEnabled(true);
                    connectBtn.setText("Se déconnecter");
                });
                setStatus("Connecté à la voiture");
            } catch (Exception e) {
                log("Échec de connexion : " + e.getMessage());
            } finally {
                ui.post(() -> connectBtn.setEnabled(true));
            }
        });
    }

    /** N'accepte que des adresses de réseau local, pour ne jamais parler à Internet. */
    private static boolean isSafeIp(String ip) {
        return ip.matches("^(169\\.254|192\\.168|10|172\\.(1[6-9]|2\\d|3[01]))(\\.\\d{1,3}){1,3}$");
    }

    private void disconnect(String why) {
        HsfzClient c = client;
        client = null;
        diag = null;
        ecus = new ArrayList<>();
        if (c != null) {
            worker.execute(c::close);
            log("Déconnecté (" + why + ")");
        }
        setActionsEnabled(false);
        connectBtn.setText("Se connecter à la voiture");
    }

    // ------------------------------------------------------------------ actions

    private interface Job { void run() throws Exception; }

    private void runJob(String name, Job job) {
        if (diag == null) return;
        setActionsEnabled(false);
        worker.execute(() -> {
            try {
                job.run();
            } catch (SecurityException e) {
                log("BLOQUÉ par le garde-fou : " + e.getMessage());
            } catch (Exception e) {
                log(name + " : erreur – " + e.getMessage());
                if (client == null || !client.isConnected()) ui.post(() -> disconnect("connexion perdue"));
            } finally {
                ui.post(() -> setActionsEnabled(client != null));
            }
        });
    }

    private void readVin() {
        runJob("VIN", () -> {
            vin = diag.readVin();
            log("VIN : " + vin);
            report.append("VIN : ").append(vin).append('\n');
        });
    }

    private void scan() {
        boolean full = fullScan.isChecked();
        runJob("Scan", () -> {
            log(full ? "Scan complet des adresses 0x01–0x7F…" : "Scan rapide (requête fonctionnelle)…");
            ecus = diag.scanEcus(full, (d, t) -> { if (d % 16 == 0) setStatus("Scan " + d + "/" + t); });
            setStatus("Connecté à la voiture");
            log(ecus.size() + " calculateur(s) trouvé(s) :");
            report.append("\nCalculateurs :\n");
            for (int a : ecus) {
                log("   " + Uds.ecuLabel(a));
                report.append("  ").append(Uds.ecuLabel(a)).append('\n');
            }
        });
    }

    private void readAllDtcs() {
        runJob("Défauts", () -> {
            if (ecus.isEmpty()) ecus = diag.scanEcus(false, null);
            int total = 0;
            report.append("\nDéfauts :\n");
            for (int a : ecus) {
                try {
                    List<Diagnostics.Dtc> list = diag.readDtcs(a);
                    total += list.size();
                    log(Uds.ecuLabel(a) + " : " + (list.isEmpty() ? "aucun défaut" : list.size() + " défaut(s)"));
                    for (Diagnostics.Dtc d : list) {
                        log("      " + d);
                        report.append("  ").append(Uds.ecuLabel(a)).append(" : ").append(d).append('\n');
                    }
                } catch (Exception e) {
                    log(Uds.ecuLabel(a) + " : " + e.getMessage());
                }
            }
            log("Total : " + total + " défaut(s). Codes BMW hexadécimaux – à rechercher dans ISTA ou un forum.");
        });
    }

    private void askClear() {
        if (ecus.isEmpty()) { log("Lancez d'abord un scan des calculateurs."); return; }
        String[] labels = new String[ecus.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = Uds.ecuLabel(ecus.get(i));
        new AlertDialog.Builder(this)
                .setTitle("Effacer les défauts de…")
                .setItems(labels, (d, which) -> confirmClear(ecus.get(which)))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void confirmClear(int ecu) {
        new AlertDialog.Builder(this)
                .setTitle("Confirmer l'effacement")
                .setMessage("Effacer la mémoire défauts de " + Uds.ecuLabel(ecu) + " ?\n\n"
                        + "Cela ne répare rien : un défaut réel reviendra. Pensez à partager le rapport avant.\n"
                        + "Aucun codage n'est modifié.")
                .setPositiveButton("Effacer", (d, w) -> {
                    SafetyGuard.ClearDtcConsent consent = new SafetyGuard.ClearDtcConsent();
                    runJob("Effacement", () -> {
                        diag.clearDtcs(ecu, consent);
                        log("Défauts effacés : " + Uds.ecuLabel(ecu));
                        report.append("Défauts effacés sur ").append(Uds.ecuLabel(ecu)).append('\n');
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void shareReport() {
        String body = report.length() > 0 ? report.toString() : console.getText().toString();
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "Rapport diagnostic" + (vin != null ? " " + vin : ""));
        i.putExtra(Intent.EXTRA_TEXT, body);
        startActivity(Intent.createChooser(i, "Partager le rapport"));
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Aide connexion ENET")
                .setMessage("1. Câble ENET dans la prise OBD (sous le volant), contact mis (ou moteur tournant).\n\n"
                        + "2. Adaptateur USB-C → Ethernet branché au téléphone, câble ENET dessus.\n\n"
                        + "3. La voiture n'a pas de serveur DHCP : le téléphone doit avoir une IP fixe.\n"
                        + "   Samsung : Paramètres → Connexions → Autres paramètres → Ethernet → IP statique\n"
                        + "   IP 169.254.250.250, masque 255.255.0.0 (passerelle vide).\n"
                        + "   Sans ce réglage, l'interface reste « sans adresse IPv4 ».\n\n"
                        + "4. Sur certains téléphones l'Ethernet USB n'est pas pris en charge : "
                        + "un adaptateur Wi-Fi ENET fonctionne alors (cochez l'option).\n\n"
                        + "5. Batterie : pour de longues séances, branchez un chargeur sur la voiture.")
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        carLink.stop();
        HsfzClient c = client;
        client = null;
        if (c != null) worker.execute(c::close);
        worker.shutdown();
        super.onDestroy();
    }
}
