package fr.stevecolinet.chromecast1;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reseaux Wi-Fi vus par la Chromecast (reponse de /setup/scan_results), comme dans le script. */
final class Reseaux {

    private static final String[] ENVELOPPES = {"wifi_networks", "networks", "scan_results"};

    private Reseaux() {
    }

    /** Un reseau vu par l'appareil. Les champs d'origine sont gardes pour les renvoyer tels quels. */
    static final class Reseau {
        final String ssid;
        final Map<String, Object> brut;

        Reseau(String ssid, Map<String, Object> brut) {
            this.ssid = ssid;
            this.brut = brut;
        }

        /** Force du signal en dBm, ou null si l'appareil ne la donne pas. */
        Integer signal() {
            Object s = brut.get("signal_level");
            if (s instanceof Long) return Integer.valueOf(((Long) s).intValue());
            return null;
        }

        /** Valeur a renvoyer pour "wpa_auth" / "wpa_cipher" : celle de l'appareil, sinon 0. */
        Object champ(String cle) {
            return brut.containsKey(cle) ? brut.get(cle) : Long.valueOf(0);
        }
    }

    /**
     * Liste des reseaux, sans doublon (on garde le meilleur signal) ni reseau sans nom ;
     * null si la reponse n'a pas le format attendu.
     */
    @SuppressWarnings("unchecked")
    static List<Reseau> extraire(Object reponse) {
        if (reponse instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) reponse;
            for (String cle : ENVELOPPES) {
                if (m.get(cle) instanceof List) {
                    reponse = m.get(cle);
                    break;
                }
            }
        }
        if (!(reponse instanceof List)) return null;
        Map<String, Reseau> vus = new LinkedHashMap<String, Reseau>();
        for (Object o : (List<Object>) reponse) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            Object ssid = m.get("ssid");
            if (!(ssid instanceof String) || ((String) ssid).isEmpty()) continue;
            Reseau nouveau = new Reseau((String) ssid, m);
            Reseau ancien = vus.get(nouveau.ssid);
            if (ancien == null) {
                vus.put(nouveau.ssid, nouveau);
            } else {
                Integer a = ancien.signal();
                Integer n = nouveau.signal();
                if (n != null && (a == null || n.intValue() > a.intValue())) {
                    vus.put(nouveau.ssid, nouveau);  // meme place dans la liste, meilleur signal
                }
            }
        }
        return new ArrayList<Reseau>(vus.values());
    }

    /** Barres de signal (0 a 4) pour l'affichage. */
    static int barres(Integer dbm) {
        if (dbm == null) return -1;
        int d = dbm.intValue();
        if (d >= -55) return 4;
        if (d >= -67) return 3;
        if (d >= -78) return 2;
        if (d >= -88) return 1;
        return 0;
    }
}
