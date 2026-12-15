package fr.stevecolinet.chromecast1;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;

/**
 * Cle publique RSA de l'appareil et chiffrement du mot de passe (RSA PKCS#1 v1.5),
 * avec les seules classes de la plateforme.
 * La cle arrive en base64 d'un DER, sous deux formes possibles :
 * RSAPublicKey (PKCS#1) ou SubjectPublicKeyInfo.
 */
final class CleRsa {

    /** OID 1.2.840.113549.1.1.1 (rsaEncryption), contenu DER. */
    private static final byte[] OID_RSA = {0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01};

    private CleRsa() {
    }

    static class ErreurCle extends Exception {
        ErreurCle(String message) {
            super(message);
        }
    }

    static final class MotDePasseTropLong extends ErreurCle {
        final int maximum;

        MotDePasseTropLong(int maximum) {
            super("trop long (" + maximum + " octets au plus)");
            this.maximum = maximum;
        }
    }

    /** Element DER : etiquette, debut et fin du contenu. */
    private static int[] tlv(byte[] d, int pos) throws ErreurCle {
        if (pos + 2 > d.length) throw new ErreurCle("DER tronque");
        int etiquette = d[pos] & 0xFF;
        int longueur = d[pos + 1] & 0xFF;
        pos += 2;
        if ((longueur & 0x80) != 0) {
            int nb = longueur & 0x7F;
            if (nb == 0 || nb > 4 || pos + nb > d.length) throw new ErreurCle("longueur DER invalide");
            long l = 0;
            for (int i = 0; i < nb; i++) l = (l << 8) | (d[pos + i] & 0xFF);
            if (l > Integer.MAX_VALUE) throw new ErreurCle("longueur DER invalide");
            longueur = (int) l;
            pos += nb;
        }
        long fin = (long) pos + longueur;
        if (fin > d.length) throw new ErreurCle("DER tronque");
        return new int[]{etiquette, pos, (int) fin};
    }

    /** RSAPublicKey (PKCS#1) : SEQUENCE { INTEGER n, INTEGER e }. */
    private static BigInteger[] rsaPublicKey(byte[] d, int pos) throws ErreurCle {
        int[] seq = tlv(d, pos);
        if (seq[0] != 0x30) throw new ErreurCle("SEQUENCE attendue");
        BigInteger[] nombres = new BigInteger[2];
        int p = seq[1];
        int n = 0;
        while (p < seq[2] && n < 2) {
            int[] entier = tlv(d, p);
            if (entier[0] != 0x02) throw new ErreurCle("INTEGER attendu");
            nombres[n++] = new BigInteger(1, Arrays.copyOfRange(d, entier[1], entier[2]));
            p = entier[2];
        }
        if (n != 2) throw new ErreurCle("n et e attendus");
        return nombres;
    }

    /** Lit la cle publique donnee par l'appareil (base64 d'un DER, lignes "-----" acceptees). */
    static RSAPublicKey lire(String texte) throws ErreurCle {
        if (texte == null || texte.trim().isEmpty()) throw new ErreurCle("cle vide");
        StringBuilder compact = new StringBuilder();
        for (String ligne : texte.trim().split("\n")) {
            if (!ligne.trim().startsWith("-----")) compact.append(ligne);
        }
        byte[] der;
        try {
            der = Base64Simple.decoder(compact.toString());
        } catch (IllegalArgumentException e) {
            throw new ErreurCle("base64 invalide");
        }
        int[] seq = tlv(der, 0);
        if (seq[0] != 0x30) throw new ErreurCle("SEQUENCE attendue");
        int[] premier = tlv(der, seq[1]);
        BigInteger[] ne;
        if (premier[0] == 0x02) {
            ne = rsaPublicKey(der, 0);
        } else if (premier[0] == 0x30) {
            // SubjectPublicKeyInfo : SEQUENCE { SEQUENCE { OID, NULL }, BIT STRING }
            int[] oid = tlv(der, premier[1]);
            if (oid[0] != 0x06 || !Arrays.equals(Arrays.copyOfRange(der, oid[1], oid[2]), OID_RSA)) {
                throw new ErreurCle("cle qui n'est pas RSA");
            }
            int[] bits = tlv(der, premier[2]);
            if (bits[0] != 0x03 || bits[2] - bits[1] < 2 || der[bits[1]] != 0) {
                throw new ErreurCle("BIT STRING attendue");
            }
            ne = rsaPublicKey(Arrays.copyOfRange(der, bits[1] + 1, bits[2]), 0);
        } else {
            throw new ErreurCle("forme de cle inconnue");
        }
        BigInteger n = ne[0];
        BigInteger e = ne[1];
        if (n.bitLength() < 256 || e.compareTo(BigInteger.valueOf(3)) < 0 || !e.testBit(0)) {
            throw new ErreurCle("valeurs RSA invalides");
        }
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
        } catch (GeneralSecurityException ex) {
            throw new ErreurCle("cle refusee par la plateforme");
        }
    }

    /** Nombre d'octets au plus pour un message chiffre avec cette cle (PKCS#1 v1.5). */
    static int maximum(RSAPublicKey cle) {
        return (cle.getModulus().bitLength() + 7) / 8 - 11;
    }

    /** Chiffrement RSA PKCS#1 v1.5 ; le resultat fait la longueur du module. */
    static byte[] chiffrer(RSAPublicKey cle, byte[] message) throws ErreurCle {
        int max = maximum(cle);
        if (message.length > max) throw new MotDePasseTropLong(max);
        try {
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.ENCRYPT_MODE, cle);
            return c.doFinal(message);
        } catch (GeneralSecurityException ex) {
            throw new ErreurCle("chiffrement impossible : " + ex.getClass().getSimpleName());
        }
    }

    /**
     * Caracteres -> octets UTF-8 sans passer par un String (les String ne s'effacent pas).
     * Le tableau intermediaire est mis a zero ; l'appelant efface le resultat apres usage.
     */
    static byte[] utf8(char[] caracteres) throws CharacterCodingException {
        CharsetEncoder encodeur = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer tampon = encodeur.encode(CharBuffer.wrap(caracteres));
        byte[] resultat = new byte[tampon.remaining()];
        tampon.get(resultat);
        if (tampon.hasArray()) Arrays.fill(tampon.array(), (byte) 0);
        return resultat;
    }
}
