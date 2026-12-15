package fr.stevecolinet.chromecast1;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lecture et ecriture JSON minimales (org.json n'existe pas sur l'ordinateur, ou les essais tournent).
 * Objets : LinkedHashMap ; tableaux : ArrayList ; nombres : Long (entiers) ou Double ;
 * true/false : Boolean ; null : null.
 */
final class Json {

    private final String texte;
    private int pos;

    private Json(String texte) {
        this.texte = texte;
    }

    /** Lit un document JSON complet ; IllegalArgumentException s'il est invalide. */
    static Object lire(String texte) {
        Json j = new Json(texte);
        j.blancs();
        Object valeur = j.valeur(0);
        j.blancs();
        if (j.pos != texte.length()) throw new IllegalArgumentException("JSON : texte en trop");
        return valeur;
    }

    private void blancs() {
        while (pos < texte.length()) {
            char c = texte.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
            else break;
        }
    }

    private IllegalArgumentException erreur(String quoi) {
        return new IllegalArgumentException("JSON : " + quoi + " (position " + pos + ")");
    }

    private Object valeur(int profondeur) {
        if (profondeur > 64) throw erreur("trop imbrique");
        if (pos >= texte.length()) throw erreur("fin inattendue");
        char c = texte.charAt(pos);
        if (c == '{') return objet(profondeur);
        if (c == '[') return tableau(profondeur);
        if (c == '"') return chaine();
        if (texte.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
        if (texte.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
        if (texte.startsWith("null", pos)) { pos += 4; return null; }
        if (c == '-' || (c >= '0' && c <= '9')) return nombre();
        throw erreur("caractere inattendu");
    }

    private Map<String, Object> objet(int profondeur) {
        Map<String, Object> objet = new LinkedHashMap<String, Object>();
        pos++;
        blancs();
        if (pos < texte.length() && texte.charAt(pos) == '}') { pos++; return objet; }
        while (true) {
            blancs();
            if (pos >= texte.length() || texte.charAt(pos) != '"') throw erreur("cle attendue");
            String cle = chaine();
            blancs();
            if (pos >= texte.length() || texte.charAt(pos) != ':') throw erreur("':' attendu");
            pos++;
            blancs();
            objet.put(cle, valeur(profondeur + 1));
            blancs();
            if (pos >= texte.length()) throw erreur("fin inattendue");
            char c = texte.charAt(pos++);
            if (c == '}') return objet;
            if (c != ',') throw erreur("',' ou '}' attendu");
        }
    }

    private List<Object> tableau(int profondeur) {
        List<Object> liste = new ArrayList<Object>();
        pos++;
        blancs();
        if (pos < texte.length() && texte.charAt(pos) == ']') { pos++; return liste; }
        while (true) {
            blancs();
            liste.add(valeur(profondeur + 1));
            blancs();
            if (pos >= texte.length()) throw erreur("fin inattendue");
            char c = texte.charAt(pos++);
            if (c == ']') return liste;
            if (c != ',') throw erreur("',' ou ']' attendu");
        }
    }

    private String chaine() {
        pos++;
        StringBuilder sortie = new StringBuilder();
        while (true) {
            if (pos >= texte.length()) throw erreur("chaine non terminee");
            char c = texte.charAt(pos++);
            if (c == '"') return sortie.toString();
            if (c < 0x20) throw erreur("caractere de controle dans une chaine");
            if (c != '\\') { sortie.append(c); continue; }
            if (pos >= texte.length()) throw erreur("chaine non terminee");
            char e = texte.charAt(pos++);
            switch (e) {
                case '"': sortie.append('"'); break;
                case '\\': sortie.append('\\'); break;
                case '/': sortie.append('/'); break;
                case 'b': sortie.append('\b'); break;
                case 'f': sortie.append('\f'); break;
                case 'n': sortie.append('\n'); break;
                case 'r': sortie.append('\r'); break;
                case 't': sortie.append('\t'); break;
                case 'u':
                    if (pos + 4 > texte.length()) throw erreur("\\u incomplet");
                    try {
                        sortie.append((char) Integer.parseInt(texte.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw erreur("\\u invalide");
                    }
                    pos += 4;
                    break;
                default:
                    throw erreur("echappement inconnu");
            }
        }
    }

    private Object nombre() {
        int debut = pos;
        if (texte.charAt(pos) == '-') pos++;
        boolean decimal = false;
        while (pos < texte.length()) {
            char c = texte.charAt(pos);
            if (c >= '0' && c <= '9') pos++;
            else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') { decimal = true; pos++; }
            else break;
        }
        String brut = texte.substring(debut, pos);
        try {
            if (!decimal) return Long.valueOf(brut);
            return Double.valueOf(brut);
        } catch (NumberFormatException ex) {
            if (!decimal) {
                try {
                    return Double.valueOf(brut);  // entier trop grand pour un long
                } catch (NumberFormatException ignore) {
                    // ci-dessous
                }
            }
            throw erreur("nombre invalide");
        }
    }

    // ----------------------------------------------------------------------------------------
    // Ecriture (comme json.dumps de Python : caracteres non ASCII ecrits en \\uXXXX)
    // ----------------------------------------------------------------------------------------

    static String ecrire(Object valeur) {
        StringBuilder sortie = new StringBuilder();
        ecrire(valeur, sortie);
        return sortie.toString();
    }

    private static void ecrire(Object v, StringBuilder s) {
        if (v == null) {
            s.append("null");
        } else if (v instanceof String) {
            ecrireChaine((String) v, s);
        } else if (v instanceof Boolean || v instanceof Long || v instanceof Integer || v instanceof Short) {
            s.append(v.toString());
        } else if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("nombre non representable");
            if (d == Math.rint(d) && Math.abs(d) < 1e15) s.append((long) d).append(".0");
            else s.append(Double.toString(d));
        } else if (v instanceof Map) {
            s.append('{');
            Iterator<?> it = ((Map<?, ?>) v).entrySet().iterator();
            boolean premier = true;
            while (it.hasNext()) {
                Map.Entry<?, ?> e = (Map.Entry<?, ?>) it.next();
                if (!premier) s.append(", ");
                premier = false;
                ecrireChaine(String.valueOf(e.getKey()), s);
                s.append(": ");
                ecrire(e.getValue(), s);
            }
            s.append('}');
        } else if (v instanceof List) {
            s.append('[');
            boolean premier = true;
            for (Object o : (List<?>) v) {
                if (!premier) s.append(", ");
                premier = false;
                ecrire(o, s);
            }
            s.append(']');
        } else {
            throw new IllegalArgumentException("type non gere : " + v.getClass().getName());
        }
    }

    private static void ecrireChaine(String t, StringBuilder s) {
        s.append('"');
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '"': s.append("\\\""); break;
                case '\\': s.append("\\\\"); break;
                case '\n': s.append("\\n"); break;
                case '\r': s.append("\\r"); break;
                case '\t': s.append("\\t"); break;
                case '\b': s.append("\\b"); break;
                case '\f': s.append("\\f"); break;
                default:
                    if (c < 0x20 || c > 0x7E) s.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else s.append(c);
            }
        }
        s.append('"');
    }
}
