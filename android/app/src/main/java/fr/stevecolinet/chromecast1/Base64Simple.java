package fr.stevecolinet.chromecast1;

/**
 * Base64 standard (RFC 4648, avec "=").
 * java.util.Base64 n'existe qu'a partir d'Android 8.0 et android.util.Base64 n'existe pas sur
 * l'ordinateur : cette petite classe sert aux deux (application et essais sur l'ordinateur).
 */
final class Base64Simple {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private Base64Simple() {
    }

    static String encoder(byte[] octets) {
        StringBuilder sortie = new StringBuilder((octets.length + 2) / 3 * 4);
        int i = 0;
        while (i + 3 <= octets.length) {
            int v = ((octets[i] & 0xFF) << 16) | ((octets[i + 1] & 0xFF) << 8) | (octets[i + 2] & 0xFF);
            sortie.append(ALPHABET[(v >> 18) & 63]).append(ALPHABET[(v >> 12) & 63])
                  .append(ALPHABET[(v >> 6) & 63]).append(ALPHABET[v & 63]);
            i += 3;
        }
        int reste = octets.length - i;
        if (reste == 1) {
            int v = (octets[i] & 0xFF) << 16;
            sortie.append(ALPHABET[(v >> 18) & 63]).append(ALPHABET[(v >> 12) & 63]).append("==");
        } else if (reste == 2) {
            int v = ((octets[i] & 0xFF) << 16) | ((octets[i + 1] & 0xFF) << 8);
            sortie.append(ALPHABET[(v >> 18) & 63]).append(ALPHABET[(v >> 12) & 63])
                  .append(ALPHABET[(v >> 6) & 63]).append('=');
        }
        return sortie.toString();
    }

    private static int valeur(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+' || c == '-') return 62;
        if (c == '/' || c == '_') return 63;
        return -1;
    }

    /** Decode en ignorant les blancs ; le "=" final est facultatif. */
    static byte[] decoder(String texte) {
        StringBuilder propre = new StringBuilder(texte.length());
        for (int i = 0; i < texte.length(); i++) {
            char c = texte.charAt(i);
            if (!Character.isWhitespace(c)) propre.append(c);
        }
        int fin = propre.length();
        while (fin > 0 && propre.charAt(fin - 1) == '=') fin--;
        if (propre.length() - fin > 2) throw new IllegalArgumentException("base64 invalide");
        if (fin % 4 == 1) throw new IllegalArgumentException("base64 invalide");
        byte[] sortie = new byte[fin * 3 / 4];
        int tampon = 0;
        int bits = 0;
        int n = 0;
        for (int i = 0; i < fin; i++) {
            int v = valeur(propre.charAt(i));
            if (v < 0) throw new IllegalArgumentException("base64 invalide");
            tampon = (tampon << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                sortie[n++] = (byte) ((tampon >> bits) & 0xFF);
            }
        }
        if (n != sortie.length) {
            byte[] court = new byte[n];
            System.arraycopy(sortie, 0, court, 0, n);
            return court;
        }
        return sortie;
    }
}
