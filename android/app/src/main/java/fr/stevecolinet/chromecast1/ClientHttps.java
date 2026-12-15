package fr.stevecolinet.chromecast1;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.SocketFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Petit client HTTPS (HTTP/1.1, une requete par connexion) pour parler a la Chromecast.
 *
 * Securite : la Chromecast presente un certificat autosigne, que personne ne peut verifier.
 * Ce client l'accepte, mais SEULEMENT pour cette connexion locale :
 * - les prises TCP viennent de la fabrique donnee (sur Android : celle du reseau Wi-Fi de la
 *   Chromecast), vers une seule adresse et un seul port ;
 * - le premier certificat recu est retenu (empreinte SHA-256) et seul ce certificat est accepte
 *   ensuite, pendant toute la session ;
 * - rien n'est change dans les reglages globaux de Java ou d'Android.
 * Le mot de passe du Wi-Fi est de toute facon chiffre (RSA) avec la cle de l'appareil avant l'envoi.
 *
 * TLS : 1.2 et 1.3 d'abord ; si la poignee de main echoue, nouvel essai en mode compatible
 * (TLS 1.0 et 1.1 permis, une suite ancienne de plus), comme le script Python.
 */
final class ClientHttps {

    static final int DELAI_CONNEXION_MS = 8000;
    static final int TAILLE_MAX = 1024 * 1024;

    interface Repli {
        void signaler();
    }

    /** Reponse HTTP : code et corps. */
    static final class Reponse {
        final int code;
        final byte[] corps;

        Reponse(int code, byte[] corps) {
            this.code = code;
            this.corps = corps;
        }
    }

    /** La poignee de main TLS a echoue (et pas a cause d'un certificat qui a change). */
    static final class EchecPoignee extends IOException {
        EchecPoignee(IOException cause, String[] proposes) {
            super(premiereLigne(cause.getMessage()) + " [TLS : " + joindre(proposes) + "]", cause);
        }
    }

    private static String premiereLigne(String texte) {
        if (texte == null) return "";
        int n = texte.indexOf('\n');
        return n < 0 ? texte : texte.substring(0, n);
    }

    private static String joindre(String[] mots) {
        StringBuilder s = new StringBuilder();
        for (String m : mots) {
            if (s.length() > 0) s.append(", ");
            s.append(m);
        }
        return s.toString();
    }

    /** Le certificat presente n'est pas celui retenu au debut de la session. */
    static final class CertificatChange extends IOException {
        CertificatChange(Throwable cause) {
            super("certificat different de celui du debut", cause);
        }
    }

    private final String hote;
    private final int port;
    private final SocketFactory fabriqueTcp;
    private final Repli repli;
    private final Epingle epingle = new Epingle();
    private SSLContext contexte;
    private volatile boolean compatible;
    private volatile String protocole;
    private volatile String suite;

    ClientHttps(String hote, int port, SocketFactory fabriqueTcp, Repli repli) {
        this.hote = hote;
        this.port = port;
        this.fabriqueTcp = fabriqueTcp;
        this.repli = repli;
    }

    boolean modeCompatible() {
        return compatible;
    }

    /** Version de TLS negociee lors du dernier echange (par exemple "TLSv1.2"), ou null. */
    String protocole() {
        return protocole;
    }

    /** Suite de chiffrement negociee lors du dernier echange, ou null. */
    String suite() {
        return suite;
    }

    String empreinte() {
        byte[] e = epingle.empreinte;
        if (e == null) return null;
        StringBuilder s = new StringBuilder();
        for (byte b : e) s.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return s.toString();
    }

    /** Retient le premier certificat, puis n'accepte que lui. */
    static final class Epingle implements X509TrustManager {
        volatile byte[] empreinte;
        volatile boolean refus;

        @Override
        public void checkClientTrusted(X509Certificate[] chaine, String type) throws CertificateException {
            throw new CertificateException("pas de certificat client ici");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chaine, String type) throws CertificateException {
            if (chaine == null || chaine.length == 0) throw new CertificateException("aucun certificat");
            byte[] e;
            try {
                e = MessageDigest.getInstance("SHA-256").digest(chaine[0].getEncoded());
            } catch (GeneralSecurityException ex) {
                throw new CertificateException(ex);
            }
            synchronized (this) {
                if (empreinte == null) {
                    empreinte = e;
                } else if (!MessageDigest.isEqual(empreinte, e)) {
                    refus = true;
                    throw new CertificateException("certificat different de celui du debut");
                }
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }

    private synchronized SSLContext contexte() throws IOException {
        if (contexte == null) {
            try {
                SSLContext c = SSLContext.getInstance("TLS");
                c.init(null, new TrustManager[]{epingle}, new SecureRandom());
                contexte = c;
            } catch (GeneralSecurityException e) {
                throw new IOException("TLS indisponible : " + e.getMessage(), e);
            }
        }
        return contexte;
    }

    /** Envoie une requete ; repli en mode compatible si la poignee de main TLS echoue. */
    Reponse envoyer(String methode, String chemin, byte[] corps, int delaiMs) throws IOException {
        try {
            return uneFois(methode, chemin, corps, delaiMs);
        } catch (EchecPoignee e) {
            if (compatible) throw e;
            compatible = true;
            if (repli != null) repli.signaler();
            return uneFois(methode, chemin, corps, delaiMs);
        }
    }

    private static List<String> garder(String[] disponibles, String... voulus) {
        List<String> gardes = new ArrayList<String>();
        List<String> liste = Arrays.asList(disponibles);
        for (String v : voulus) if (liste.contains(v)) gardes.add(v);
        return gardes;
    }

    private SSLSocket ouvrir(int delaiMs) throws IOException {
        Socket tcp = fabriqueTcp.createSocket();
        SSLSocket s = null;
        try {
            tcp.setSoTimeout(delaiMs);
            tcp.connect(new InetSocketAddress(InetAddress.getByName(hote), port), DELAI_CONNEXION_MS);
            s = (SSLSocket) contexte().getSocketFactory().createSocket(tcp, hote, port, true);
            s.setSoTimeout(delaiMs);
            if (!compatible) {
                List<String> p = garder(s.getSupportedProtocols(), "TLSv1.3", "TLSv1.2");
                if (!p.isEmpty()) s.setEnabledProtocols(p.toArray(new String[0]));
            } else {
                List<String> p = garder(s.getSupportedProtocols(), "TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1");
                if (!p.contains("TLSv1")) {
                    // Certaines versions d'Android ne listent plus TLS 1.0 / 1.1 : on les demande quand
                    // meme ; si la plateforme refuse, on garde ce qu'elle propose.
                    try {
                        s.setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.1", "TLSv1"});
                        p = Arrays.asList(s.getEnabledProtocols());
                    } catch (IllegalArgumentException refuse) {
                        // ci-dessous
                    }
                }
                if (!p.isEmpty()) s.setEnabledProtocols(p.toArray(new String[0]));
                List<String> suites = new ArrayList<String>(Arrays.asList(s.getEnabledCipherSuites()));
                for (String ancienne : garder(s.getSupportedCipherSuites(),
                        "TLS_RSA_WITH_AES_128_CBC_SHA", "TLS_RSA_WITH_AES_256_CBC_SHA",
                        "SSL_RSA_WITH_3DES_EDE_CBC_SHA", "TLS_RSA_WITH_3DES_EDE_CBC_SHA")) {
                    if (!suites.contains(ancienne)) suites.add(ancienne);
                }
                s.setEnabledCipherSuites(suites.toArray(new String[0]));
            }
            try {
                s.startHandshake();
            } catch (IOException e) {
                if (epingle.refus) throw new CertificatChange(e);
                throw new EchecPoignee(e, s.getEnabledProtocols());
            }
            SSLSession session = s.getSession();
            protocole = session.getProtocol();
            suite = session.getCipherSuite();
            return s;
        } catch (IOException | RuntimeException e) {
            fermer(s);
            fermer(tcp);
            throw e;
        }
    }

    private static void fermer(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignore) {
            // rien a faire
        }
    }

    private Reponse uneFois(String methode, String chemin, byte[] corps, int delaiMs) throws IOException {
        SSLSocket s = ouvrir(delaiMs);
        try {
            StringBuilder entete = new StringBuilder();
            entete.append(methode).append(' ').append(chemin).append(" HTTP/1.1\r\n");
            entete.append("Host: ").append(hote).append(':').append(port).append("\r\n");
            entete.append("Accept: */*\r\n");
            entete.append("Connection: close\r\n");
            if (corps != null) {
                entete.append("Content-Type: application/json\r\n");
                entete.append("Content-Length: ").append(corps.length).append("\r\n");
            }
            entete.append("\r\n");
            OutputStream sortie = s.getOutputStream();
            sortie.write(entete.toString().getBytes(StandardCharsets.US_ASCII));
            if (corps != null) sortie.write(corps);
            sortie.flush();
            return lireReponse(new BufferedInputStream(s.getInputStream()), "HEAD".equals(methode));
        } finally {
            fermer(s);
        }
    }

    // ----------------------------------------------------------------------------------------
    // Lecture d'une reponse HTTP/1.x (separee pour etre essayee sans reseau)
    // ----------------------------------------------------------------------------------------

    private static String ligne(InputStream entree) throws IOException {
        ByteArrayOutputStream tampon = new ByteArrayOutputStream();
        while (true) {
            int c = entree.read();
            if (c < 0) {
                if (tampon.size() == 0) throw new IOException("reponse HTTP tronquee");
                break;
            }
            if (c == '\n') break;
            if (tampon.size() > 8192) throw new IOException("ligne HTTP trop longue");
            tampon.write(c);
        }
        byte[] o = tampon.toByteArray();
        int n = o.length;
        if (n > 0 && o[n - 1] == '\r') n--;
        return new String(o, 0, n, StandardCharsets.ISO_8859_1);
    }

    private static void lireExactement(InputStream entree, ByteArrayOutputStream corps, long n) throws IOException {
        byte[] tampon = new byte[8192];
        long reste = n;
        while (reste > 0) {
            int lu = entree.read(tampon, 0, (int) Math.min(tampon.length, reste));
            if (lu < 0) throw new IOException("corps HTTP tronque");
            corps.write(tampon, 0, lu);
            reste -= lu;
            if (corps.size() > TAILLE_MAX) throw new IOException("reponse trop longue");
        }
    }

    static Reponse lireReponse(InputStream entree, boolean sansCorps) throws IOException {
        String statut = ligne(entree);
        String[] morceaux = statut.split(" ", 3);
        if (morceaux.length < 2 || !morceaux[0].startsWith("HTTP/1.")) throw new IOException("reponse non HTTP");
        int code;
        try {
            code = Integer.parseInt(morceaux[1]);
        } catch (NumberFormatException e) {
            throw new IOException("code HTTP invalide");
        }
        Map<String, String> entetes = new HashMap<String, String>();
        for (int n = 0; ; n++) {
            if (n > 100) throw new IOException("trop d'en-tetes");
            String l = ligne(entree);
            if (l.isEmpty()) break;
            int deux = l.indexOf(':');
            if (deux > 0) entetes.put(l.substring(0, deux).trim().toLowerCase(Locale.ROOT), l.substring(deux + 1).trim());
        }
        ByteArrayOutputStream corps = new ByteArrayOutputStream();
        if (sansCorps || code == 204 || code == 304 || (code >= 100 && code < 200)) {
            return new Reponse(code, corps.toByteArray());
        }
        String transfert = entetes.get("transfer-encoding");
        String longueur = entetes.get("content-length");
        if (transfert != null && transfert.toLowerCase(Locale.ROOT).contains("chunked")) {
            while (true) {
                String taille = ligne(entree);
                int pv = taille.indexOf(';');
                if (pv >= 0) taille = taille.substring(0, pv);
                long n;
                try {
                    n = Long.parseLong(taille.trim(), 16);
                } catch (NumberFormatException e) {
                    throw new IOException("morceau HTTP invalide");
                }
                if (n < 0 || n > TAILLE_MAX) throw new IOException("morceau HTTP invalide");
                if (n == 0) {
                    while (!ligne(entree).isEmpty()) {
                        // en-tetes de fin ignores
                    }
                    break;
                }
                lireExactement(entree, corps, n);
                ligne(entree);  // fin de ligne apres le morceau
            }
        } else if (longueur != null) {
            long n;
            try {
                n = Long.parseLong(longueur);
            } catch (NumberFormatException e) {
                throw new IOException("Content-Length invalide");
            }
            if (n < 0 || n > TAILLE_MAX) throw new IOException("reponse trop longue");
            lireExactement(entree, corps, n);
        } else {
            byte[] tampon = new byte[8192];
            int lu;
            while ((lu = entree.read(tampon)) >= 0) {
                corps.write(tampon, 0, lu);
                if (corps.size() > TAILLE_MAX) throw new IOException("reponse trop longue");
            }
        }
        return new Reponse(code, corps.toByteArray());
    }
}
