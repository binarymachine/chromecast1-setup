package fr.stevecolinet.chromecast1;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Vérification facultative après la configuration : une Chromecast connectée s'annonce sur le
 * réseau local (mDNS, service « _googlecast._tcp »). La recherche est faite par Android (NsdManager) :
 * aucune autorisation de plus que INTERNET (tant que l'application cible Android 16 ou moins).
 */
final class Verification {

    static final class Appareil {
        final String nom;
        final String modele;
        final String adresse;

        Appareil(String nom, String modele, String adresse) {
            this.nom = nom;
            this.modele = modele;
            this.adresse = adresse;
        }

        boolean estChromecast() {
            return modele.trim().toLowerCase(Locale.ROOT).startsWith("chromecast");
        }
    }

    interface Fin {
        /** Sur le fil principal ; erreur = null si la recherche a pu se faire. */
        void fini(List<Appareil> appareils, String erreur);
    }

    private static final String SERVICE = "_googlecast._tcp";
    private static final long DUREE_MS = 8000;
    private static final long DELAI_RESOLUTION_MS = 3000;

    private final NsdManager nsd;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private final List<NsdServiceInfo> vus = new ArrayList<NsdServiceInfo>();
    private final List<Appareil> trouves = new ArrayList<Appareil>();
    private NsdManager.DiscoveryListener ecoute;
    private Fin fin;
    private boolean termine;
    private int enCours;

    Verification(Context contexte) {
        nsd = (NsdManager) contexte.getSystemService(Context.NSD_SERVICE);
    }

    void lancer(Fin f) {
        fin = f;
        ecoute = new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String type, final int code) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        ecoute = null;
                        terminer("code " + code);
                    }
                });
            }

            @Override
            public void onStopDiscoveryFailed(String type, int code) {
            }

            @Override
            public void onDiscoveryStarted(String type) {
            }

            @Override
            public void onDiscoveryStopped(String type) {
            }

            @Override
            public void onServiceFound(final NsdServiceInfo info) {
                principal.post(new Runnable() {
                    @Override
                    public void run() {
                        for (NsdServiceInfo v : vus) {
                            if (v.getServiceName().equals(info.getServiceName())) return;
                        }
                        vus.add(info);
                    }
                });
            }

            @Override
            public void onServiceLost(NsdServiceInfo info) {
            }
        };
        try {
            nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, ecoute);
        } catch (RuntimeException e) {
            ecoute = null;
            terminer(e.getClass().getSimpleName());
            return;
        }
        principal.postDelayed(new Runnable() {
            @Override
            public void run() {
                arreterRecherche();
                resoudreSuivant();
            }
        }, DUREE_MS);
    }

    private void arreterRecherche() {
        if (ecoute == null) return;
        try {
            nsd.stopServiceDiscovery(ecoute);
        } catch (RuntimeException ignore) {
            // déjà arrêtée
        }
        ecoute = null;
    }

    /** Les anciennes versions d'Android ne résolvent qu'un service à la fois : l'un après l'autre. */
    private void resoudreSuivant() {
        if (termine) return;
        if (vus.isEmpty()) {
            terminer(null);
            return;
        }
        final NsdServiceInfo info = vus.remove(0);
        final int numero = ++enCours;
        final Runnable delai = new Runnable() {
            @Override
            public void run() {
                if (numero == enCours) resoudreSuivant();
            }
        };
        try {
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo i, int code) {
                    principal.post(new Runnable() {
                        @Override
                        public void run() {
                            if (numero != enCours) return;
                            principal.removeCallbacks(delai);
                            enCours++;
                            resoudreSuivant();
                        }
                    });
                }

                @Override
                public void onServiceResolved(final NsdServiceInfo i) {
                    principal.post(new Runnable() {
                        @Override
                        public void run() {
                            if (numero != enCours) return;
                            principal.removeCallbacks(delai);
                            ajouter(i);
                            enCours++;
                            resoudreSuivant();
                        }
                    });
                }
            });
            principal.postDelayed(delai, DELAI_RESOLUTION_MS);
        } catch (RuntimeException e) {
            resoudreSuivant();
        }
    }

    @SuppressWarnings("deprecation")
    private void ajouter(NsdServiceInfo i) {
        Map<String, byte[]> attributs = i.getAttributes();
        String nom = texte(attributs.get("fn"));
        String modele = texte(attributs.get("md"));
        String adresse = i.getHost() != null ? i.getHost().getHostAddress() : "?";
        if (nom.isEmpty()) nom = i.getServiceName();
        trouves.add(new Appareil(nom, modele.isEmpty() ? "?" : modele, adresse));
    }

    private static String texte(byte[] o) {
        return o == null ? "" : new String(o, StandardCharsets.UTF_8).trim();
    }

    private void terminer(String erreur) {
        if (termine) return;
        termine = true;
        if (fin != null) fin.fini(trouves, erreur);
    }

    /** À l'arrêt de l'écran : plus de rappel. */
    void annuler() {
        arreterRecherche();
        termine = true;
        fin = null;
        principal.removeCallbacksAndMessages(null);
    }
}
