package fr.stevecolinet.chromecast1;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import javax.net.SocketFactory;

/**
 * Essais sur l'ordinateur (sans emulateur ni telephone) de la logique de l'application :
 * base64, JSON, liste des reseaux, cle RSA et chiffrement (verifie par la commande openssl),
 * lecture des reponses HTTP, epinglage du certificat, et dialogue complet avec la fausse
 * Chromecast des essais du script (tests/fausse_chromecast.py, lancee par
 * android/tests/fausse_pour_java.py).
 *
 * Usage : java ... TestsUnitaires DOSSIER_ANDROID DOSSIER_TEMPORAIRE
 * Fin : "N bons, M mauvais" ; code de sortie 0 si aucun mauvais.
 */
public final class TestsUnitaires {

    // Mots de passe inventes pour les essais (aucun n'est reel).
    static final String MDP_ACCENTS = "Été à Noël : ça coûte 5 € ! \"#$%&'()*+,-./;<=>?@[\\]^_`{|}~ ok";
    static final String MDP_63 = "Essai-63-caracteres-AbCdEfGhIjKlMnOpQrStUvWxYz-0123456789-xyz!?";
    static final String MDP_SIMPLE = "motdepasse-invente-42";

    static int bons;
    static int mauvais;
    static File android;
    static File tmp;

    interface Essai {
        void lancer() throws Exception;
    }

    static void essai(String nom, Essai e) {
        try {
            e.lancer();
            bons++;
            System.out.println("  ok      " + nom);
        } catch (Throwable t) {
            mauvais++;
            System.out.println("  MAUVAIS " + nom + " : " + t);
        }
    }

    static void vrai(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void egal(Object attendu, Object obtenu, String message) {
        if (attendu == null ? obtenu != null : !attendu.equals(obtenu)) {
            throw new AssertionError(message + " : attendu <" + attendu + ">, obtenu <" + obtenu + ">");
        }
    }

    interface Lance {
        void lancer() throws Exception;
    }

    static void echoue(Class<? extends Throwable> type, Lance l, String message) {
        try {
            l.lancer();
        } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError(message + " : mauvaise exception " + t);
        }
        throw new AssertionError(message + " : aucune exception");
    }

    // --------------------------------------------------------------------------------------------
    // openssl
    // --------------------------------------------------------------------------------------------

    static byte[] lireTout(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] t = new byte[8192];
        int n;
        while ((n = in.read(t)) >= 0) o.write(t, 0, n);
        return o.toByteArray();
    }

    static byte[] openssl(byte[] entree, String... args) throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add("openssl");
        cmd.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Process p = pb.start();
        OutputStream o = p.getOutputStream();
        if (entree != null) o.write(entree);
        o.close();
        byte[] sortie = lireTout(p.getInputStream());
        byte[] erreurs = lireTout(p.getErrorStream());
        if (p.waitFor() != 0) {
            throw new IOException("openssl " + args[0] + " : " + new String(erreurs, StandardCharsets.UTF_8));
        }
        return sortie;
    }

    static final class Cle {
        File privee;
        String spki;
        String pkcs1;
        BigInteger n;
    }

    static final Map<Integer, Cle> CLES = new LinkedHashMap<Integer, Cle>();

    static Cle cle(int bits) throws Exception {
        Cle c = CLES.get(bits);
        if (c != null) return c;
        c = new Cle();
        c.privee = new File(tmp, "rsa" + bits + ".pem");
        openssl(null, "genrsa", "-out", c.privee.getPath(), String.valueOf(bits));
        c.spki = Base64Simple.encoder(openssl(null, "rsa", "-in", c.privee.getPath(), "-pubout", "-outform", "DER"));
        c.pkcs1 = Base64Simple.encoder(openssl(null, "rsa", "-in", c.privee.getPath(), "-RSAPublicKey_out", "-outform", "DER"));
        String module = new String(openssl(null, "rsa", "-in", c.privee.getPath(), "-noout", "-modulus"), StandardCharsets.US_ASCII).trim();
        c.n = new BigInteger(module.substring(module.indexOf('=') + 1), 16);
        CLES.put(bits, c);
        return c;
    }

    static byte[] dechiffrer(Cle c, byte[] chiffre) throws Exception {
        return openssl(chiffre, "rsautl", "-decrypt", "-inkey", c.privee.getPath());
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    // --------------------------------------------------------------------------------------------
    // Fausse Chromecast (processus Python)
    // --------------------------------------------------------------------------------------------

    static final class Fausse {
        final Process p;
        final Writer vers;
        final BufferedReader depuis;

        Fausse() throws Exception {
            File lanceur = new File(new File(android, "tests"), "fausse_pour_java.py");
            File dossier = new File(tmp, "fausse");
            ProcessBuilder pb = new ProcessBuilder("python3", "-B", lanceur.getPath(), dossier.getPath());
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            pb.environment().put("PYTHONDONTWRITEBYTECODE", "1");
            p = pb.start();
            vers = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8);
            depuis = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            Object pret = Json.lire(depuis.readLine());
            vrai(pret instanceof Map, "fausse Chromecast pas prete");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> commande(Map<String, Object> cmd) throws Exception {
            vers.write(Json.ecrire(cmd) + "\n");
            vers.flush();
            String ligne = depuis.readLine();
            if (ligne == null) throw new IOException("la fausse Chromecast ne repond plus");
            return (Map<String, Object>) Json.lire(ligne);
        }

        Map<String, Object> demarrer(int bits, String forme, String attendu, boolean tlsAncien,
                                     boolean avecCle, String enveloppe) throws Exception {
            Map<String, Object> cmd = new LinkedHashMap<String, Object>();
            cmd.put("cmd", "demarrer");
            cmd.put("bits", Long.valueOf(bits));
            cmd.put("forme", forme);
            cmd.put("attendu", attendu);
            cmd.put("tls_ancien", Boolean.valueOf(tlsAncien));
            cmd.put("avec_cle", Boolean.valueOf(avecCle));
            cmd.put("enveloppe", enveloppe);
            cmd.put("nom", "Chromecast-essai");
            return commande(cmd);
        }

        Map<String, Object> etat(Object id) throws Exception {
            Map<String, Object> cmd = new LinkedHashMap<String, Object>();
            cmd.put("cmd", "etat");
            cmd.put("id", id);
            return commande(cmd);
        }

        void arreter() {
            try {
                Map<String, Object> cmd = new LinkedHashMap<String, Object>();
                cmd.put("cmd", "arreter");
                commande(cmd);
            } catch (Exception ignore) {
                // ci-dessous
            }
            p.destroy();
        }
    }

    static final Appareil.Dormeur SANS_PAUSE = new Appareil.Dormeur() {
        @Override
        public void dormir(long ms) {
        }
    };

    static int portFerme() throws IOException {
        ServerSocket s = new ServerSocket(0);
        int port = s.getLocalPort();
        s.close();
        return port;
    }

    /** Dialogue complet, comme l'application. Renvoie l'etat de la fausse Chromecast. */
    static Map<String, Object> dialogue(Fausse f, int bits, String forme, String mdp, boolean tlsAncien,
                                        String enveloppe, String nouveauNom, int[] replis,
                                        ClientHttps[] clientSortie) throws Exception {
        Map<String, Object> d = f.demarrer(bits, forme, mdp, tlsAncien, true, enveloppe);
        int port = ((Long) d.get("port")).intValue();
        final int[] compte = replis;
        ClientHttps client = new ClientHttps("127.0.0.1", port, SocketFactory.getDefault(), new ClientHttps.Repli() {
            @Override
            public void signaler() {
                compte[0]++;
            }
        });
        if (clientSortie != null) clientSortie[0] = client;
        Appareil a = new Appareil(client);
        Appareil.Info info = a.contacter(2, SANS_PAUSE);
        egal("Chromecast-essai", info.nom, "nom actuel");
        egal("1.36.159268", info.version, "version");
        vrai(info.cle != null, "cle publique presente");
        RSAPublicKey cle = CleRsa.lire(info.cle);
        List<Reseaux.Reseau> reseaux = a.chercherReseaux(SANS_PAUSE);
        vrai(reseaux != null && reseaux.size() == 3, "3 reseaux attendus");
        Reseaux.Reseau choisi = reseaux.get(0);
        egal("MonWifi", choisi.ssid, "premier reseau");
        byte[] octets = CleRsa.utf8(mdp.toCharArray());
        boolean nomOk = a.envoyer(nouveauNom, choisi, cle, octets);
        Arrays.fill(octets, (byte) 0);
        vrai(nomOk, "nom accepte");
        return f.etat(d.get("id"));
    }

    @SuppressWarnings("unchecked")
    static void verifierEtat(Map<String, Object> e, String nom, int bits) {
        egal(Boolean.TRUE, e.get("mdp_ok"), "mot de passe dechiffre par openssl = celui envoye");
        egal(nom, e.get("renomme"), "nouveau nom recu");
        egal(Long.valueOf(bits / 8), e.get("taille_chiffre"), "taille du chiffre");
        Map<String, Object> c = (Map<String, Object>) e.get("connect");
        egal("MonWifi", c.get("ssid"), "ssid envoye");
        egal(Long.valueOf(7), c.get("wpa_auth"), "wpa_auth");
        egal(Long.valueOf(4), c.get("wpa_cipher"), "wpa_cipher");
        Map<String, Object> s = (Map<String, Object>) e.get("save");
        egal(Boolean.TRUE, s.get("keep_hotspot_until_connected"), "save_wifi");
        List<Object> chemins = (List<Object>) e.get("chemins");
        List<String> vus = new ArrayList<String>();
        for (Object o : chemins) {
            List<Object> l = (List<Object>) o;
            vus.add(l.get(0) + " " + l.get(1));
        }
        egal(Arrays.asList("GET /setup/eureka_info", "POST /setup/scan_wifi", "GET /setup/scan_results",
                "POST /setup/set_eureka_info", "POST /setup/connect_wifi", "POST /setup/save_wifi"),
                vus, "ordre des requetes");
    }

    // --------------------------------------------------------------------------------------------

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage : TestsUnitaires DOSSIER_ANDROID DOSSIER_TEMPORAIRE");
            System.exit(2);
        }
        // Le mode compatible doit pouvoir parler TLS 1.0 a la fausse Chromecast "ancienne" :
        // Java 17 l'interdit par defaut, on le permet pour CE processus d'essai seulement.
        Security.setProperty("jdk.tls.disabledAlgorithms", "SSLv3, RC4, DES, MD5withRSA, DH keySize < 1024, NULL");
        android = new File(args[0]);
        tmp = new File(args[1]);
        tmp.mkdirs();

        System.out.println("Base64");
        essai("aller-retour sur des octets au hasard (comparaison avec java.util.Base64)", () -> {
            Random r = new Random(42);
            for (int i = 0; i < 300; i++) {
                byte[] o = new byte[r.nextInt(70)];
                r.nextBytes(o);
                String b = Base64Simple.encoder(o);
                egal(java.util.Base64.getEncoder().encodeToString(o), b, "encodage");
                vrai(Arrays.equals(o, Base64Simple.decoder(b)), "decodage");
                vrai(Arrays.equals(o, Base64Simple.decoder(b.replace("=", ""))), "sans =");
            }
        });
        essai("blancs ignores, caracteres invalides refuses", () -> {
            vrai(Arrays.equals(utf8("abc"), Base64Simple.decoder(" YW\nJj ")), "blancs");
            echoue(IllegalArgumentException.class, () -> Base64Simple.decoder("YW*j"), "etoile");
            echoue(IllegalArgumentException.class, () -> Base64Simple.decoder("Y"), "un seul caractere");
        });

        System.out.println("JSON");
        essai("lecture d'un document complet", () -> {
            Object o = Json.lire("{\"a\": [1, -2, 3.5, true, false, null], \"b\": {\"c\": \"\\u00e9\\n\\\"x\\\"\"}, \"d\": []}");
            Map<?, ?> m = (Map<?, ?>) o;
            egal(Arrays.asList(1L, -2L, 3.5, true, false, null), m.get("a"), "tableau");
            egal("é\n\"x\"", ((Map<?, ?>) m.get("b")).get("c"), "chaine");
            egal(new ArrayList<Object>(), m.get("d"), "tableau vide");
        });
        essai("JSON invalide refuse", () -> {
            for (String t : new String[]{"", "{", "[1,]", "{\"a\" 1}", "tru", "\"abc", "1 2", "{\"a\":1}x"}) {
                echoue(IllegalArgumentException.class, () -> Json.lire(t), "texte <" + t + ">");
            }
        });
        essai("ecriture comme json.dumps (non ASCII en \\u, ordre garde)", () -> {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", "Salon d'Été \"2\"");
            m.put("n", 7L);
            m.put("ok", Boolean.TRUE);
            m.put("rien", null);
            egal("{\"name\": \"Salon d'\\u00c9t\\u00e9 \\\"2\\\"\", \"n\": 7, \"ok\": true, \"rien\": null}",
                    Json.ecrire(m), "texte");
            egal(m, Json.lire(Json.ecrire(m)), "aller-retour");
        });

        System.out.println("Reseaux");
        essai("doublons, nom vide, meilleur signal garde, ordre garde", () -> {
            Object r = Json.lire("[{\"ssid\": \"MonWifi\", \"wpa_auth\": 7, \"wpa_cipher\": 4, \"signal_level\": -70},"
                    + "{\"ssid\": \"Voisin 2.4\", \"wpa_auth\": 5, \"wpa_cipher\": 3, \"signal_level\": -81},"
                    + "{\"ssid\": \"MonWifi\", \"wpa_auth\": 7, \"wpa_cipher\": 4, \"signal_level\": -48},"
                    + "{\"ssid\": \"\", \"signal_level\": -60}, 12, {\"pas_de_ssid\": 1},"
                    + "{\"ssid\": \"Café l'Étoile\", \"wpa_auth\": 7, \"wpa_cipher\": 4}]");
            List<Reseaux.Reseau> l = Reseaux.extraire(r);
            egal(3, l.size(), "nombre");
            egal("MonWifi", l.get(0).ssid, "premier");
            egal(Integer.valueOf(-48), l.get(0).signal(), "meilleur signal");
            egal("Voisin 2.4", l.get(1).ssid, "second");
            egal("Café l'Étoile", l.get(2).ssid, "troisieme");
            egal(null, l.get(2).signal(), "pas de signal");
            egal(Long.valueOf(5), l.get(1).champ("wpa_auth"), "wpa_auth");
            egal(Long.valueOf(0), new Reseaux.Reseau("x", new LinkedHashMap<String, Object>()).champ("wpa_auth"), "defaut 0");
        });
        essai("enveloppes wifi_networks / networks / scan_results, format inconnu", () -> {
            for (String cle : new String[]{"wifi_networks", "networks", "scan_results"}) {
                List<Reseaux.Reseau> l = Reseaux.extraire(Json.lire("{\"" + cle + "\": [{\"ssid\": \"A\"}]}"));
                egal(1, l.size(), cle);
            }
            egal(null, Reseaux.extraire(Json.lire("{\"autre\": []}")), "objet sans liste");
            egal(null, Reseaux.extraire("texte"), "texte");
            egal(null, Reseaux.extraire(null), "rien");
            egal(0, Reseaux.extraire(Json.lire("[]")).size(), "liste vide");
        });
        essai("barres de signal", () -> {
            egal(4, Reseaux.barres(-40), "-40");
            egal(2, Reseaux.barres(-75), "-75");
            egal(0, Reseaux.barres(-95), "-95");
            egal(-1, Reseaux.barres(null), "inconnu");
        });

        System.out.println("Cle RSA et chiffrement (verifie par openssl)");
        for (int bits : new int[]{512, 1024, 2048}) {
            final int b = bits;
            essai("lecture des deux formes, " + bits + " bits", () -> {
                Cle c = cle(b);
                egal(c.n, CleRsa.lire(c.spki).getModulus(), "SubjectPublicKeyInfo");
                egal(c.n, CleRsa.lire(c.pkcs1).getModulus(), "PKCS#1");
                StringBuilder pem = new StringBuilder("-----BEGIN PUBLIC KEY-----\n");
                for (int i = 0; i < c.spki.length(); i += 64) {
                    pem.append(c.spki, i, Math.min(c.spki.length(), i + 64)).append('\n');
                }
                pem.append("-----END PUBLIC KEY-----\n");
                egal(c.n, CleRsa.lire(pem.toString()).getModulus(), "avec lignes ----- et retours a la ligne");
                egal(c.n, CleRsa.lire(c.spki.replace("=", "")).getModulus(), "sans =");
            });
        }
        essai("cles illisibles refusees", () -> {
            for (String t : new String[]{"", "   ", "pas du base64 !", Base64Simple.encoder(new byte[]{0x30, 0x03, 0x02, 0x01, 0x05}),
                    Base64Simple.encoder(new byte[]{0x04, 0x01, 0x00}), Base64Simple.encoder(new byte[]{0x30, (byte) 0x82, 0x10})}) {
                echoue(CleRsa.ErreurCle.class, () -> CleRsa.lire(t), "cle <" + t + ">");
            }
            // n trop petit (un octet) et e pair
            byte[] petite = {0x30, 0x06, 0x02, 0x01, 0x77, 0x02, 0x01, 0x03};
            echoue(CleRsa.ErreurCle.class, () -> CleRsa.lire(Base64Simple.encoder(petite)), "n trop petit");
            Cle c = cle(1024);
            byte[] der = Base64Simple.decoder(c.pkcs1);
            der[der.length - 1] = 0x02;  // e = ...02 : pair
            echoue(CleRsa.ErreurCle.class, () -> CleRsa.lire(Base64Simple.encoder(der)), "e pair");
        });
        essai("cle qui n'est pas RSA (courbe elliptique) refusee", () -> {
            File ec = new File(tmp, "ec.pem");
            openssl(null, "ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", ec.getPath());
            String spki = Base64Simple.encoder(openssl(null, "ec", "-in", ec.getPath(), "-pubout", "-outform", "DER"));
            echoue(CleRsa.ErreurCle.class, () -> CleRsa.lire(spki), "cle EC");
        });
        for (int bits : new int[]{1024, 2048}) {
            final int b = bits;
            essai("chiffrement dechiffre par openssl, " + bits + " bits, 3 mots de passe", () -> {
                Cle c = cle(b);
                for (String mdp : new String[]{MDP_ACCENTS, MDP_63, MDP_SIMPLE}) {
                    RSAPublicKey k = CleRsa.lire(c.pkcs1);
                    byte[] chiffre = CleRsa.chiffrer(k, CleRsa.utf8(mdp.toCharArray()));
                    egal(b / 8, chiffre.length, "longueur");
                    egal(mdp, new String(dechiffrer(c, chiffre), StandardCharsets.UTF_8), "dechiffre");
                }
            });
        }
        essai("deux chiffrements du meme mot de passe sont differents (alea)", () -> {
            RSAPublicKey k = CleRsa.lire(cle(1024).spki);
            vrai(!Arrays.equals(CleRsa.chiffrer(k, utf8(MDP_SIMPLE)), CleRsa.chiffrer(k, utf8(MDP_SIMPLE))), "identiques");
        });
        essai("mot de passe trop long pour une cle de 512 bits (53 octets au plus)", () -> {
            RSAPublicKey k = CleRsa.lire(cle(512).pkcs1);
            egal(53, CleRsa.maximum(k), "maximum");
            byte[] c = CleRsa.chiffrer(k, utf8(MDP_SIMPLE));
            egal(MDP_SIMPLE, new String(dechiffrer(cle(512), c), StandardCharsets.UTF_8), "court : dechiffre");
            try {
                CleRsa.chiffrer(k, utf8(MDP_63));
                throw new AssertionError("aucune exception");
            } catch (CleRsa.MotDePasseTropLong e) {
                egal(53, e.maximum, "maximum dans l'exception");
            }
        });
        essai("caracteres -> UTF-8 sans String (accents, euro, emoji)", () -> {
            String s = MDP_ACCENTS + " 😀";
            vrai(Arrays.equals(utf8(s), CleRsa.utf8(s.toCharArray())), "octets");
            echoue(java.nio.charset.CharacterCodingException.class,
                    () -> CleRsa.utf8(new char[]{'a', '\uD83D'}), "demi-caractere refuse");
        });

        System.out.println("Reponses HTTP");
        essai("Content-Length, chunked, jusqu'a la fermeture, 204", () -> {
            ClientHttps.Reponse r = ClientHttps.lireReponse(new ByteArrayInputStream(utf8(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 4\r\n\r\n[12]reste")), false);
            egal(200, r.code, "code");
            egal("[12]", new String(r.corps, StandardCharsets.UTF_8), "Content-Length");
            r = ClientHttps.lireReponse(new ByteArrayInputStream(utf8(
                    "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3;x=1\r\n{\"a\r\n5\r\n\": 1}\r\n0\r\nX-Fin: 1\r\n\r\n")), false);
            egal("{\"a\": 1}", new String(r.corps, StandardCharsets.UTF_8), "chunked");
            r = ClientHttps.lireReponse(new ByteArrayInputStream(utf8("HTTP/1.0 200 OK\nServer: x\n\nabc")), false);
            egal("abc", new String(r.corps, StandardCharsets.UTF_8), "jusqu'a la fermeture, fins de ligne \\n");
            r = ClientHttps.lireReponse(new ByteArrayInputStream(utf8("HTTP/1.1 204 No Content\r\n\r\n")), false);
            egal(0, r.corps.length, "204");
            r = ClientHttps.lireReponse(new ByteArrayInputStream(utf8("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")), false);
            egal(404, r.code, "404");
        });
        essai("reponses invalides ou tronquees refusees", () -> {
            for (String t : new String[]{"", "SSH-2.0\r\n\r\n", "HTTP/1.1 abc OK\r\n\r\n",
                    "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nabc",
                    "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n",
                    "HTTP/1.1 200 OK\r\nContent-Length: 99999999\r\n\r\n"}) {
                echoue(IOException.class, () -> ClientHttps.lireReponse(new ByteArrayInputStream(utf8(t)), false),
                        "reponse <" + t.replace("\r\n", "|") + ">");
            }
        });

        System.out.println("Epinglage du certificat");
        essai("le premier certificat est retenu, un autre est refuse ensuite", () -> {
            X509Certificate a = certificat("a");
            X509Certificate b = certificat("b");
            ClientHttps.Epingle e = new ClientHttps.Epingle();
            e.checkServerTrusted(new X509Certificate[]{a}, "RSA");
            e.checkServerTrusted(new X509Certificate[]{a}, "RSA");
            echoue(CertificateException.class, () -> e.checkServerTrusted(new X509Certificate[]{b}, "RSA"), "autre certificat");
            vrai(e.refus, "refus note");
            echoue(CertificateException.class, () -> e.checkServerTrusted(new X509Certificate[0], "RSA"), "aucun certificat");
            echoue(CertificateException.class, () -> e.checkClientTrusted(new X509Certificate[]{a}, "RSA"), "client");
        });

        System.out.println("Dialogue complet avec la fausse Chromecast");
        Fausse f = null;
        try {
            f = new Fausse();
        } catch (Exception e) {
            mauvais++;
            System.out.println("  MAUVAIS fausse Chromecast impossible a lancer : " + e);
        }
        if (f != null) {
            final Fausse fausse = f;
            try {
                essai("clé PKCS#1 2048 bits, mot de passe accentué, nom accentué, TLS moderne", () -> {
                    int[] replis = {0};
                    ClientHttps[] client = new ClientHttps[1];
                    Map<String, Object> e = dialogue(fausse, 2048, "pkcs1", MDP_ACCENTS, false, null, "Salon d'Été", replis, client);
                    verifierEtat(e, "Salon d'Été", 2048);
                    egal(0, replis[0], "aucun repli");
                    vrai(!client[0].modeCompatible(), "pas de mode compatible");
                    egal("TLSv1.2", client[0].protocole(), "TLS negocie (cote client)");
                    egal(Arrays.asList("TLSv1.2"), e.get("versions_tls"), "TLS vu par la fausse Chromecast");
                    vrai(client[0].suite() != null && client[0].empreinte().length() == 64, "suite et empreinte notees");
                });
                essai("clé SubjectPublicKeyInfo 1024 bits, mot de passe de 63 caractères", () -> {
                    Map<String, Object> e = dialogue(fausse, 1024, "spki", MDP_63, false, null, "Chambre", new int[1], null);
                    verifierEtat(e, "Chambre", 1024);
                });
                essai("appareil ancien (TLS 1.0 seulement) : repli en mode compatible", () -> {
                    int[] replis = {0};
                    ClientHttps[] client = new ClientHttps[1];
                    Map<String, Object> e = dialogue(fausse, 2048, "spki", MDP_SIMPLE, true, null, "Ancienne", replis, client);
                    verifierEtat(e, "Ancienne", 2048);
                    egal(1, replis[0], "un seul repli signale");
                    vrai(client[0].modeCompatible(), "mode compatible");
                    egal("TLSv1", client[0].protocole(), "TLS negocie");
                    egal(Arrays.asList("TLSv1"), e.get("versions_tls"), "TLS vu par la fausse Chromecast");
                });
                essai("liste des réseaux dans une enveloppe « wifi_networks »", () -> {
                    Map<String, Object> e = dialogue(fausse, 2048, "pkcs1", MDP_SIMPLE, false, "wifi_networks", "Bureau", new int[1], null);
                    verifierEtat(e, "Bureau", 2048);
                });
                essai("mauvais mot de passe : la fausse Chromecast le voit", () -> {
                    Map<String, Object> d = fausse.demarrer(1024, "pkcs1", MDP_SIMPLE, false, true, null);
                    Appareil a = new Appareil(new ClientHttps("127.0.0.1", ((Long) d.get("port")).intValue(), SocketFactory.getDefault(), null));
                    Appareil.Info info = a.contacter(1, SANS_PAUSE);
                    List<Reseaux.Reseau> l = a.chercherReseaux(SANS_PAUSE);
                    a.envoyer("X", l.get(1), CleRsa.lire(info.cle), utf8("autre-mot-de-passe"));
                    Map<String, Object> e = fausse.etat(d.get("id"));
                    egal(Boolean.FALSE, e.get("mdp_ok"), "mot de passe faux detecte");
                    egal("Voisin 2.4", ((Map<?, ?>) e.get("connect")).get("ssid"), "second reseau");
                });
                essai("appareil sans clé publique", () -> {
                    Map<String, Object> d = fausse.demarrer(2048, "pkcs1", "", false, false, null);
                    Appareil a = new Appareil(new ClientHttps("127.0.0.1", ((Long) d.get("port")).intValue(), SocketFactory.getDefault(), null));
                    egal(null, a.contacter(1, SANS_PAUSE).cle, "cle absente");
                });
                essai("mot de passe trop long : rien n'est envoyé", () -> {
                    Map<String, Object> d = fausse.demarrer(512, "pkcs1", "", false, true, null);
                    Appareil a = new Appareil(new ClientHttps("127.0.0.1", ((Long) d.get("port")).intValue(), SocketFactory.getDefault(), null));
                    Appareil.Info info = a.contacter(1, SANS_PAUSE);
                    List<Reseaux.Reseau> l = a.chercherReseaux(SANS_PAUSE);
                    echoue(CleRsa.MotDePasseTropLong.class, () -> a.envoyer("Y", l.get(0), CleRsa.lire(info.cle), utf8(MDP_63)), "trop long");
                    Map<String, Object> e = fausse.etat(d.get("id"));
                    egal(null, e.get("renomme"), "aucun renommage");
                    egal(null, e.get("connect"), "aucun connect_wifi");
                });
                essai("route inconnue : erreur HTTP 404 remontée", () -> {
                    Map<String, Object> d = fausse.demarrer(1024, "pkcs1", "", false, true, null);
                    Appareil a = new Appareil(new ClientHttps("127.0.0.1", ((Long) d.get("port")).intValue(), SocketFactory.getDefault(), null));
                    try {
                        a.requete("/setup/inconnu", null);
                        throw new AssertionError("aucune erreur");
                    } catch (Appareil.ErreurAppareil e) {
                        egal("HTTP 404", e.getMessage(), "message");
                    }
                });
            } finally {
                fausse.arreter();
            }
        }
        essai("appareil absent (port fermé) : erreur, sans repli TLS", () -> {
            int[] replis = {0};
            ClientHttps c = new ClientHttps("127.0.0.1", portFerme(), SocketFactory.getDefault(), () -> replis[0]++);
            echoue(Appareil.ErreurAppareil.class, () -> new Appareil(c).contacter(2, SANS_PAUSE), "absent");
            egal(0, replis[0], "pas de repli");
            vrai(!c.modeCompatible(), "pas de mode compatible");
        });

        System.out.println();
        System.out.println(bons + " bons, " + mauvais + " mauvais");
        System.exit(mauvais == 0 && bons > 0 ? 0 : 1);
    }

    static X509Certificate certificat(String nom) throws Exception {
        File cle = new File(tmp, "cert-" + nom + ".key.pem");
        File crt = new File(tmp, "cert-" + nom + ".pem");
        openssl(null, "req", "-x509", "-newkey", "rsa:1024", "-nodes", "-keyout", cle.getPath(),
                "-out", crt.getPath(), "-days", "1", "-subj", "/CN=essai-" + nom);
        InputStream in = new FileInputStream(crt);
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        } finally {
            in.close();
        }
    }
}
