package fr.minicode.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import java.net.Inet4Address;
import java.net.InetAddress;

/**
 * Suit l'interface vers la voiture (Ethernet USB-C ou Wi-Fi ENET) et fournit le
 * {@link Network} Android auquel lier les sockets : ainsi le trafic diagnostic ne part
 * jamais par la 4G/5G, même si les données mobiles sont actives.
 */
final class CarLink {

    interface Listener {
        void onUp(Network network, String ipv4, int prefix, String iface);
        void onDown();
    }

    private final ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback callback;

    CarLink(Context ctx) {
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    void start(boolean wifi, Listener l) {
        stop();
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(wifi ? NetworkCapabilities.TRANSPORT_WIFI : NetworkCapabilities.TRANSPORT_ETHERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) // la voiture n'a pas Internet
                .build();
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties lp) { report(n, lp, l); }
            @Override public void onAvailable(Network n) {
                LinkProperties lp = cm.getLinkProperties(n);
                if (lp != null) report(n, lp, l);
            }
            @Override public void onLost(Network n) { l.onDown(); }
        };
        cm.registerNetworkCallback(req, callback);
    }

    private static void report(Network n, LinkProperties lp, Listener l) {
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (la.getAddress() instanceof Inet4Address) {
                l.onUp(n, la.getAddress().getHostAddress(), la.getPrefixLength(), lp.getInterfaceName());
                return;
            }
        }
        l.onUp(n, null, 0, lp.getInterfaceName());
    }

    void stop() {
        if (callback != null) {
            try { cm.unregisterNetworkCallback(callback); } catch (IllegalArgumentException ignored) {}
            callback = null;
        }
    }

    /** Adresse de broadcast du sous-réseau, ex. 169.254.255.255 pour 169.254.x.x/16. */
    static String broadcastOf(String ip, int prefix) {
        try {
            byte[] b = InetAddress.getByName(ip).getAddress();
            int addr = ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
            int mask = prefix == 0 ? 0 : -1 << (32 - prefix);
            int bc = addr | ~mask;
            return ((bc >>> 24) & 0xFF) + "." + ((bc >>> 16) & 0xFF) + "." + ((bc >>> 8) & 0xFF) + "." + (bc & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }
}
