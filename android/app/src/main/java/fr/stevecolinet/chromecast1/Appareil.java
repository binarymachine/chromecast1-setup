package fr.stevecolinet.chromecast1;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dialogue avec la Chromecast pendant sa configuration (meme dialogue que chromecast1_setup.py) :
 * GET  /setup/eureka_info      nom, version, cle publique
 * POST /setup/scan_wifi        lancer la recherche des reseaux
 * GET  /setup/scan_results     reseaux vus
 * POST /setup/set_eureka_info  nouveau nom
 * POST /setup/connect_wifi     reseau + mot de passe chiffre
 * POST /setup/save_wifi        enregistrer
 * Aucune classe d'Android ici : essaye sur l'ordinateur contre la fausse Chromecast des essais.
 */
final class Appareil {

    /** Adresse et port de la Chromecast sur son propre Wi-Fi de configuration. */
    static final String HOTE = "192.168.255.249";
    static final int PORT = 8443;

    static final int DELAI_GET_MS = 8000;
    static final int DELAI_POST_MS = 12000;
    static final int TENTATIVES = 4;
    static final int PAUSE_TENTATIVES_MS = 3000;
    static final int DELAI_RECHERCHE_MS = 8000;

    interface Dormeur {
        void dormir(long ms) throws InterruptedException;
    }

    static final Dormeur VRAI_DORMEUR = new Dormeur() {
        @Override
        public void dormir(long ms) throws InterruptedException {
            Thread.sleep(ms);
        }
    };

    static final class ErreurAppareil extends Exception {
        ErreurAppareil(String message) {
            super(message);
        }
    }

    /** Ce qu'on garde de /setup/eureka_info (jamais le reste : adresses, reseaux...). */
    static final class Info {
        final String nom;
        final String version;
        final String cle;

        Info(String nom, String version, String cle) {
            this.nom = nom;
            this.version = version;
            this.cle = cle;
        }
    }

    private final ClientHttps client;

    Appareil(ClientHttps client) {
        this.client = client;
    }

    ClientHttps client() {
        return client;
    }

    private static String resume(Throwable e) {
        Throwable c = e;
        while (c.getCause() != null && c.getCause() != c && c.getMessage() == null) c = c.getCause();
        String texte = c.getClass().getSimpleName() + (c.getMessage() != null ? " : " + c.getMessage() : "");
        return texte.length() > 160 ? texte.substring(0, 160) : texte;
    }

    /** Une requete ; renvoie le JSON lu (Map, List...), le texte brut s'il n'est pas JSON, ou null. */
    Object requete(String chemin, Object donnees) throws ErreurAppareil {
        ClientHttps.Reponse r;
        try {
            if (donnees == null) {
                r = client.envoyer("GET", chemin, null, DELAI_GET_MS);
            } else {
                r = client.envoyer("POST", chemin, Json.ecrire(donnees).getBytes(StandardCharsets.UTF_8), DELAI_POST_MS);
            }
        } catch (IOException | RuntimeException e) {
            throw new ErreurAppareil(resume(e));
        }
        if (r.code >= 400) throw new ErreurAppareil("HTTP " + r.code);
        String texte = new String(r.corps, StandardCharsets.UTF_8).trim();
        if (texte.isEmpty()) return null;
        try {
            return Json.lire(texte);
        } catch (IllegalArgumentException e) {
            return texte;
        }
    }

    /** Lit le nom, la version et la cle publique ; plusieurs essais si l'appareil ne repond pas. */
    Info contacter(int tentatives, Dormeur dormeur) throws ErreurAppareil, InterruptedException {
        ErreurAppareil derniere = null;
        for (int i = 1; i <= tentatives; i++) {
            try {
                Object info = requete("/setup/eureka_info", null);
                if (info instanceof Map) return info((Map<?, ?>) info);
                derniere = new ErreurAppareil("reponse inattendue");
            } catch (ErreurAppareil e) {
                derniere = e;
            }
            if (i < tentatives) dormeur.dormir(PAUSE_TENTATIVES_MS);
        }
        throw derniere;
    }

    private static Info info(Map<?, ?> m) {
        Object nom = m.get("name");
        String version = null;
        for (String cle : new String[]{"cast_build_revision", "build_version"}) {
            Object v = m.get(cle);
            if ((v instanceof String && !((String) v).isEmpty()) || v instanceof Long) {
                version = String.valueOf(v);
                break;
            }
        }
        Object cle = m.get("public_key");
        return new Info(nom instanceof String ? (String) nom : "", version,
                cle instanceof String && !((String) cle).isEmpty() ? (String) cle : null);
    }

    /**
     * Fait chercher les reseaux par la Chromecast et renvoie la liste ;
     * null si la reponse n'a pas le format attendu.
     */
    List<Reseaux.Reseau> chercherReseaux(Dormeur dormeur) throws ErreurAppareil, InterruptedException {
        requete("/setup/scan_wifi", new LinkedHashMap<String, Object>());
        dormeur.dormir(DELAI_RECHERCHE_MS);
        List<Reseaux.Reseau> reseaux = null;
        for (int essai = 0; essai < 3; essai++) {
            reseaux = Reseaux.extraire(requete("/setup/scan_results", null));
            if (reseaux == null || !reseaux.isEmpty() || essai == 2) break;
            dormeur.dormir(4000);  // liste encore vide : un peu plus de temps
        }
        return reseaux;
    }

    /**
     * Envoie la configuration : le mot de passe est chiffre AVANT tout envoi (s'il est trop long,
     * rien n'est envoye), puis le nom (un echec n'arrete pas), puis le reseau et l'enregistrement.
     * Renvoie true si le nom a ete accepte. Le tableau "motDePasse" est efface par l'appelant.
     */
    boolean envoyer(String nom, Reseaux.Reseau reseau, RSAPublicKey cle, byte[] motDePasse)
            throws ErreurAppareil, CleRsa.ErreurCle {
        byte[] chiffre = CleRsa.chiffrer(cle, motDePasse);
        boolean nomAccepte = true;
        Map<String, Object> renommage = new LinkedHashMap<String, Object>();
        renommage.put("name", nom);
        try {
            requete("/setup/set_eureka_info", renommage);
        } catch (ErreurAppareil e) {
            nomAccepte = false;
        }
        Map<String, Object> charge = new LinkedHashMap<String, Object>();
        charge.put("ssid", reseau.ssid);
        charge.put("wpa_auth", reseau.champ("wpa_auth"));
        charge.put("wpa_cipher", reseau.champ("wpa_cipher"));
        charge.put("enc_passwd", Base64Simple.encoder(chiffre));
        Arrays.fill(chiffre, (byte) 0);
        requete("/setup/connect_wifi", charge);
        Map<String, Object> enregistrer = new LinkedHashMap<String, Object>();
        enregistrer.put("keep_hotspot_until_connected", Boolean.TRUE);
        requete("/setup/save_wifi", enregistrer);
        return nomAccepte;
    }
}
