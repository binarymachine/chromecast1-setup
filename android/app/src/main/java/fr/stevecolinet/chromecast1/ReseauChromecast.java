package fr.stevecolinet.chromecast1;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PatternMatcher;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;

/**
 * Trouve le réseau Wi-Fi de la Chromecast et le garde tant que l'application en a besoin.
 *
 * Le Wi-Fi « ChromecastXXXX » n'a pas Internet : Android garde alors les données mobiles comme
 * réseau par défaut. Toutes les connexions vers la Chromecast sont donc liées à CE réseau Wi-Fi
 * (Network.getSocketFactory()), jamais au réseau par défaut.
 *
 * Deux façons de l'obtenir :
 * - Android 10 et plus : WifiNetworkSpecifier + requestNetwork. Android affiche sa propre fenêtre
 *   avec les réseaux dont le nom commence par « Chromecast » ; le réseau obtenu est réservé à
 *   l'application et Android revient seul sur le Wi-Fi habituel quand on le relâche.
 * - Partout (et en secours) : l'utilisateur rejoint lui-même le Wi-Fi dans les réglages ;
 *   l'application écoute les réseaux Wi-Fi et reconnaît celui de la Chromecast à son adresse
 *   (192.168.255.x), sans lire le nom du Wi-Fi (ce qui demanderait la position).
 */
final class ReseauChromecast {

    interface Suite {
        /** Réseau trouvé (sur le fil principal). */
        void trouve(Network reseau);

        /** La fenêtre d'Android n'a pas abouti (refus, échec, Wi-Fi éteint). */
        void indisponible();

        /** Le réseau a été perdu après avoir été trouvé. */
        void perdu();
    }

    static final String PREFIXE_SSID = "Chromecast";
    private static final String SOUS_RESEAU = "192.168.255.";

    private final ConnectivityManager cm;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private final boolean adresseLibre;
    private ConnectivityManager.NetworkCallback rappel;
    private final List<Network> wifis = new ArrayList<Network>();
    private Network choisi;
    private boolean prevenu;

    /**
     * @param adresseLibre vrai seulement dans la variante d'essai (émulateur) : n'importe quel Wi-Fi
     *                     convient, sans exiger une adresse 192.168.255.x.
     */
    ReseauChromecast(Context contexte, boolean adresseLibre) {
        this.cm = (ConnectivityManager) contexte.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.adresseLibre = adresseLibre;
    }

    static boolean fenetrePossible() {
        return Build.VERSION.SDK_INT >= 29;
    }

    /** Android 10 et plus : la fenêtre d'Android propose les Wi-Fi « Chromecast… ». */
    @TargetApi(29)
    void demanderParFenetre(String prefixe, final Suite suite) {
        liberer();
        WifiNetworkSpecifier specifier = new WifiNetworkSpecifier.Builder()
                .setSsidPattern(new PatternMatcher(prefixe, PatternMatcher.PATTERN_PREFIX))
                .build();
        NetworkRequest demande = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build();
        final ConnectivityManager.NetworkCallback r = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(final Network reseau) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != this_()) return;
                        boolean premier = choisi == null;
                        choisi = reseau;
                        if (premier) suite.trouve(reseau);
                    }
                });
            }

            @Override
            public void onUnavailable() {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != this_()) return;
                        liberer();
                        suite.indisponible();
                    }
                });
            }

            @Override
            public void onLost(final Network reseau) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != this_() || !reseau.equals(choisi)) return;
                        choisi = null;
                        suite.perdu();
                    }
                });
            }

            private ConnectivityManager.NetworkCallback this_() {
                return this;
            }
        };
        rappel = r;
        try {
            cm.requestNetwork(demande, r);
        } catch (RuntimeException e) {
            rappel = null;
            suite.indisponible();
        }
    }

    /**
     * L'utilisateur rejoint lui-même le Wi-Fi : on écoute les réseaux Wi-Fi (avec ou sans Internet)
     * et on prévient dès qu'apparaît celui de la Chromecast (adresse 192.168.255.x).
     */
    void attendreWifi(final Suite suite) {
        liberer();
        prevenu = false;
        NetworkRequest demande = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        final ConnectivityManager.NetworkCallback r = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(final Network reseau) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != moi()) return;
                        if (!wifis.contains(reseau)) wifis.add(reseau);
                        examiner(reseau, suite);
                    }
                });
            }

            @Override
            public void onLinkPropertiesChanged(final Network reseau, LinkProperties lp) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != moi()) return;
                        examiner(reseau, suite);
                    }
                });
            }

            @Override
            public void onLost(final Network reseau) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rappel != moi()) return;
                        wifis.remove(reseau);
                        if (reseau.equals(choisi)) {
                            choisi = null;
                            prevenu = false;
                            suite.perdu();
                        }
                    }
                });
            }

            private ConnectivityManager.NetworkCallback moi() {
                return this;
            }
        };
        rappel = r;
        cm.registerNetworkCallback(demande, r);
    }

    private void examiner(Network reseau, Suite suite) {
        if (prevenu || !estCeluiDeLaChromecast(reseau)) return;
        prevenu = true;
        choisi = reseau;
        suite.trouve(reseau);
    }

    private boolean estCeluiDeLaChromecast(Network reseau) {
        if (adresseLibre) return true;
        LinkProperties lp = cm.getLinkProperties(reseau);
        if (lp == null) return false;
        for (LinkAddress a : lp.getLinkAddresses()) {
            if (a.getAddress() instanceof Inet4Address && a.getAddress().getHostAddress().startsWith(SOUS_RESEAU)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bouton « C'est fait » de la méthode manuelle : le Wi-Fi de la Chromecast s'il est vu,
     * sinon le premier Wi-Fi connecté (la Chromecast dira vite si ce n'est pas le bon) ; null si aucun.
     */
    Network meilleurWifi() {
        if (choisi != null) return choisi;
        for (Network n : wifis) if (estCeluiDeLaChromecast(n)) return n;
        return wifis.isEmpty() ? null : wifis.get(0);
    }

    void retenir(Network reseau) {
        choisi = reseau;
        prevenu = true;
    }

    /** Relâche le réseau (méthode Android 10 : Android revient seul sur le Wi-Fi habituel). */
    void liberer() {
        ConnectivityManager.NetworkCallback r = rappel;
        rappel = null;
        choisi = null;
        wifis.clear();
        if (r != null) {
            try {
                cm.unregisterNetworkCallback(r);
            } catch (RuntimeException ignore) {
                // déjà relâché
            }
        }
    }
}
