package fr.minicode.core;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

import javax.net.SocketFactory;

/**
 * Client diagnostic BMW HSFZ (ENET) sur TCP port 6801.
 * Toutes les requêtes passent par {@link SafetyGuard} avant d'être envoyées.
 */
public final class HsfzClient implements Closeable {

    public static final int PORT_DIAG = 6801;
    public static final int TESTER = 0xF4;
    public static final int GATEWAY = 0x10;
    /** Adresse fonctionnelle (tous les calculateurs) sur la gamme F. */
    public static final int FUNCTIONAL = 0xDF;

    public static final class Response {
        public final int ecu;
        public final byte[] uds;
        Response(int ecu, byte[] uds) { this.ecu = ecu; this.uds = uds; }
        public boolean isNegative() { return uds.length >= 3 && (uds[0] & 0xFF) == 0x7F; }
        public int nrc() { return isNegative() ? uds[2] & 0xFF : 0; }
    }

    public static final class HsfzException extends IOException {
        public final int control;
        HsfzException(int control) {
            super("Passerelle : " + HsfzFrame.controlName(control));
            this.control = control;
        }
    }

    public interface Logger { void log(String line); }

    private final SocketFactory factory;
    private final Logger logger;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private boolean verbose;

    public HsfzClient(SocketFactory factory, Logger logger) {
        this.factory = factory != null ? factory : SocketFactory.getDefault();
        this.logger = logger;
    }

    public void setVerbose(boolean v) { verbose = v; }

    public synchronized void connect(String host, int port, int timeoutMs) throws IOException {
        close();
        Socket s = factory.createSocket();
        s.setTcpNoDelay(true);
        s.setKeepAlive(true);
        s.connect(new InetSocketAddress(host, port), timeoutMs);
        socket = s;
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    public synchronized boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    /** Requête vers un seul calculateur. Renvoie null si pas de réponse. */
    public Response request(int target, byte[] uds, int timeoutMs) throws IOException {
        return request(target, uds, timeoutMs, null);
    }

    public Response request(int target, byte[] uds, int timeoutMs, SafetyGuard.ClearDtcConsent consent)
            throws IOException {
        List<Response> r = exchange(target, uds, timeoutMs, false, consent);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Requête fonctionnelle : collecte les réponses de tous les calculateurs pendant la fenêtre. */
    public List<Response> requestFunctional(byte[] uds, int windowMs) throws IOException {
        return exchange(FUNCTIONAL, uds, windowMs, true, null);
    }

    private synchronized List<Response> exchange(int target, byte[] uds, int timeoutMs, boolean functional,
                                                 SafetyGuard.ClearDtcConsent consent) throws IOException {
        SafetyGuard.check(uds, consent); // jamais contourné
        if (!isConnected()) throw new IOException("Non connecté");

        int sid = uds[0] & 0xFF;
        byte[] frame = HsfzFrame.encodeDiag(TESTER, target, uds);
        if (verbose) log(String.format("→ %02X : %s", target, HsfzFrame.hex(uds)));
        out.write(frame);
        out.flush();

        List<Response> results = new ArrayList<>();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            HsfzFrame f = readFrame((int) left);
            if (f == null) break; // délai écoulé

            switch (f.control) {
                case HsfzFrame.CTRL_ACK:
                    continue;
                case HsfzFrame.CTRL_ALIVE_CHECK:
                    out.write(HsfzFrame.encode(HsfzFrame.CTRL_ALIVE_RESPONSE, new byte[]{(byte) TESTER, 0x00}));
                    out.flush();
                    continue;
                case HsfzFrame.CTRL_DIAG:
                    break;
                default:
                    if (f.control >= 0x40 && f.control <= 0x45) throw new HsfzException(f.control);
                    continue; // contrôle inconnu : ignoré
            }

            if (f.target() != TESTER) continue;
            byte[] p = f.udsPayload();
            if (p.length == 0) continue;
            int first = p[0] & 0xFF;
            boolean matches = first == sid + 0x40 || (first == 0x7F && p.length >= 2 && (p[1] & 0xFF) == sid);
            if (!matches) continue; // réponse tardive d'une ancienne requête
            if (verbose) log(String.format("← %02X : %s", f.source(), HsfzFrame.hex(p)));

            if (first == 0x7F && p.length >= 3 && (p[2] & 0xFF) == 0x78) {
                // "réponse en attente" : le calculateur demande plus de temps
                deadline = Math.max(deadline, System.currentTimeMillis() + 5000);
                continue;
            }
            results.add(new Response(f.source(), p));
            if (!functional && f.source() == target) break;
        }
        return results;
    }

    /** Lit une trame, ou renvoie null si rien n'arrive avant le délai. */
    private HsfzFrame readFrame(int timeoutMs) throws IOException {
        socket.setSoTimeout(Math.max(1, timeoutMs));
        int b0;
        try {
            b0 = in.read();
        } catch (SocketTimeoutException e) {
            return null;
        }
        if (b0 < 0) throw new IOException("Connexion fermée par la voiture");
        // Une trame a commencé : on la lit entièrement avec un délai de sécurité.
        socket.setSoTimeout(3000);
        try {
            byte[] rest = new byte[5];
            readFully(rest);
            long len = ((long) b0 << 24) | ((rest[0] & 0xFF) << 16) | ((rest[1] & 0xFF) << 8) | (rest[2] & 0xFF);
            int ctrl = ((rest[3] & 0xFF) << 8) | (rest[4] & 0xFF);
            if (len > HsfzFrame.MAX_DATA) throw new IOException("Trame HSFZ trop longue : " + len);
            byte[] data = new byte[(int) len];
            readFully(data);
            return new HsfzFrame(ctrl, data);
        } catch (SocketTimeoutException e) {
            close(); // flux désynchronisé : on préfère couper proprement
            throw new IOException("Trame incomplète, connexion réinitialisée");
        }
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int r = in.read(b, off, b.length - off);
            if (r < 0) throw new IOException("Connexion fermée par la voiture");
            off += r;
        }
    }

    private void log(String s) { if (logger != null) logger.log(s); }

    @Override
    public synchronized void close() {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        socket = null;
        in = null;
        out = null;
    }
}
