package fr.stevecolinet.chromecast1;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.nio.charset.CharacterCodingException;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.SocketFactory;

/**
 * Écran unique : les étapes de la configuration, l'une après l'autre.
 * Le mot de passe n'est jamais journalisé (aucun Log dans l'application), jamais enregistré
 * (champ sans état sauvegardé, sans autoremplissage ni suggestions, sauvegardes Android coupées),
 * et le champ est vidé après l'envoi.
 */
public final class MainActivity extends Activity {

    private final ExecutorService fond = Executors.newSingleThreadExecutor();
    private final Handler principal = new Handler(Looper.getMainLooper());

    // Adresse de la Chromecast. Seule la variante d'essai (Essai.ACTIF, fixé à la construction)
    // peut viser l'ordinateur vu depuis l'émulateur (10.0.2.2) ; l'APK publiée vise 192.168.255.249:8443.
    private String hote = Appareil.HOTE;
    private int port = Appareil.PORT;
    private String modeEssai;           // null (APK publiée), "defaut", "wifi" ou "fenetre"
    private String prefixeSsid = ReseauChromecast.PREFIXE_SSID;

    private ReseauChromecast reseauCc;
    private boolean manuel;
    private boolean contactEnCours;
    private boolean fini;
    private int generation;
    private Appareil appareil;
    private RSAPublicKey cle;
    private List<Reseaux.Reseau> reseaux;
    private Reseaux.Reseau choisi;
    private boolean mdpVisible;
    private String nomActuel = "";
    private int couleurTexte;
    private Verification verification;

    private ScrollView defilement;
    private Button e1Oui, e1Non, e1Fait, e2Fenetre, e2Manuel, e2Reglages, e2Continuer, e2Reessayer;
    private Button e4Rechercher, e5Voir, envoyer, e6Verifier;
    private TextView e1Reset, e2Texte, e2Etat, e3Info, e4Etat, e5Etat, e6Texte, e6Resultat, details;
    private View etape2, etape3, etape4, etape5, etape6;
    private ProgressBar e2Progres, e4Progres, e5Progres, e6Progres;
    private EditText e3Nom, e5Mdp;
    private RadioGroup e4Liste;

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        setContentView(R.layout.activite);
        lireReglagesEssai(getIntent());
        reseauCc = new ReseauChromecast(this, "wifi".equals(modeEssai));

        defilement = (ScrollView) findViewById(R.id.defilement);
        e1Oui = (Button) findViewById(R.id.e1_oui);
        e1Non = (Button) findViewById(R.id.e1_non);
        e1Reset = (TextView) findViewById(R.id.e1_reset);
        e1Fait = (Button) findViewById(R.id.e1_fait);
        etape2 = findViewById(R.id.etape2);
        e2Texte = (TextView) findViewById(R.id.e2_texte);
        e2Fenetre = (Button) findViewById(R.id.e2_fenetre);
        e2Manuel = (Button) findViewById(R.id.e2_manuel);
        e2Reglages = (Button) findViewById(R.id.e2_reglages);
        e2Continuer = (Button) findViewById(R.id.e2_continuer);
        e2Progres = (ProgressBar) findViewById(R.id.e2_progres);
        e2Etat = (TextView) findViewById(R.id.e2_etat);
        e2Reessayer = (Button) findViewById(R.id.e2_reessayer);
        etape3 = findViewById(R.id.etape3);
        e3Info = (TextView) findViewById(R.id.e3_info);
        e3Nom = (EditText) findViewById(R.id.e3_nom);
        etape4 = findViewById(R.id.etape4);
        e4Etat = (TextView) findViewById(R.id.e4_etat);
        e4Progres = (ProgressBar) findViewById(R.id.e4_progres);
        e4Liste = (RadioGroup) findViewById(R.id.e4_liste);
        e4Rechercher = (Button) findViewById(R.id.e4_rechercher);
        etape5 = findViewById(R.id.etape5);
        e5Mdp = (EditText) findViewById(R.id.e5_mdp);
        e5Voir = (Button) findViewById(R.id.e5_voir);
        envoyer = (Button) findViewById(R.id.envoyer);
        e5Progres = (ProgressBar) findViewById(R.id.e5_progres);
        e5Etat = (TextView) findViewById(R.id.e5_etat);
        etape6 = findViewById(R.id.etape6);
        e6Texte = (TextView) findViewById(R.id.e6_texte);
        e6Verifier = (Button) findViewById(R.id.e6_verifier);
        e6Progres = (ProgressBar) findViewById(R.id.e6_progres);
        e6Resultat = (TextView) findViewById(R.id.e6_resultat);
        details = (TextView) findViewById(R.id.details);
        couleurTexte = e3Info.getCurrentTextColor();

        // Pas d'apprentissage du clavier pour le mot de passe (Android 8.0 et plus ; ignoré avant).
        e5Mdp.setImeOptions(e5Mdp.getImeOptions() | 0x1000000 /* IME_FLAG_NO_PERSONALIZED_LEARNING */);

        e1Oui.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                e1Oui.setEnabled(false);
                e1Non.setEnabled(false);
                montrerEtape2();
            }
        });
        e1Non.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                e1Oui.setEnabled(false);
                e1Non.setEnabled(false);
                e1Reset.setVisibility(View.VISIBLE);
                e1Fait.setVisibility(View.VISIBLE);
                descendreVers(e1Fait);
            }
        });
        e1Fait.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                e1Fait.setEnabled(false);
                montrerEtape2();
            }
        });
        e2Fenetre.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                parFenetre();
            }
        });
        e2Manuel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                modeManuel();
            }
        });
        e2Reglages.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ouvrirReglagesWifi();
            }
        });
        e2Continuer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Network n = reseauCc.meilleurWifi();
                if (n == null && modeEssai == null) {
                    etat(e2Etat, getString(R.string.e2_pas_de_wifi), true);
                    return;
                }
                if (n != null) reseauCc.retenir(n);
                contacter(n);
            }
        });
        e2Reessayer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                e2Reessayer.setVisibility(View.GONE);
                montrerEtape2();
            }
        });
        e4Rechercher.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lancerRecherche();
            }
        });
        e4Liste.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup groupe, int id) {
                choisirReseau(id);
            }
        });
        e5Voir.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                montrerMotDePasse(!mdpVisible);
            }
        });
        envoyer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                envoyer();
            }
        });
        e6Verifier.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                verifier();
            }
        });
        findViewById(R.id.recommencer).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                generation++;
                reseauCc.liberer();
                recreate();
            }
        });
    }

    /** Variante d'essai seulement : adresse de la fausse Chromecast sur l'ordinateur (émulateur). */
    private void lireReglagesEssai(Intent intent) {
        if (!Essai.ACTIF || intent == null) return;
        String h = intent.getStringExtra("hote");
        if (!"10.0.2.2".equals(h)) return;
        hote = h;
        port = intent.getIntExtra("port", Appareil.PORT);
        String m = intent.getStringExtra("reseau");
        modeEssai = "fenetre".equals(m) || "wifi".equals(m) ? m : "defaut";
        String p = intent.getStringExtra("prefixe");
        prefixeSsid = p != null && !p.isEmpty() ? p : "AndroidWifi";
    }

    @Override
    protected void onDestroy() {
        generation++;
        fond.shutdownNow();
        reseauCc.liberer();
        if (verification != null) verification.annuler();
        e5Mdp.getText().clear();
        principal.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // --------------------------------------------------------------------------------------------
    // Outils d'affichage
    // --------------------------------------------------------------------------------------------

    private void etat(TextView vue, String texte, boolean erreur) {
        vue.setText(texte);
        vue.setTextColor(erreur ? getResources().getColor(R.color.erreur) : couleurTexte);
        vue.setVisibility(View.VISIBLE);
    }

    private void descendreVers(final View vue) {
        defilement.post(new Runnable() {
            @Override
            public void run() {
                defilement.smoothScrollTo(0, Math.max(0, vue.getBottom() + ((View) vue.getParent()).getTop() - defilement.getHeight() / 2));
            }
        });
    }

    private void montrerDetails() {
        if (appareil == null) return;
        ClientHttps c = appareil.client();
        if (c.protocole() == null) return;
        String texte = getString(R.string.details_tls, c.protocole(), c.suite());
        if (c.modeCompatible()) texte += ", " + getString(R.string.details_compatible);
        details.setText(texte);
        details.setVisibility(View.VISIBLE);
    }

    private interface Tache {
        void faire() throws Exception;
    }

    /** Lance un travail réseau hors du fil principal ; ignoré si l'écran a été recommencé entre-temps. */
    private void enFond(final Tache tache) {
        try {
            fond.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        tache.faire();
                    } catch (Throwable ignore) {
                        // chaque tâche traite ses erreurs ; rien n'est journalisé
                    }
                }
            });
        } catch (RuntimeException ignore) {
            // écran fermé
        }
    }

    private void surLEcran(final int gen, final Runnable r) {
        principal.post(new Runnable() {
            @Override
            public void run() {
                if (gen == generation && !isFinishing()) r.run();
            }
        });
    }

    // --------------------------------------------------------------------------------------------
    // 2. Rejoindre le Wi-Fi de la Chromecast
    // --------------------------------------------------------------------------------------------

    private void montrerEtape2() {
        etape2.setVisibility(View.VISIBLE);
        e2Etat.setVisibility(View.GONE);
        e2Progres.setVisibility(View.GONE);
        e2Fenetre.setEnabled(true);
        e2Manuel.setEnabled(true);
        e2Reglages.setEnabled(true);
        e2Continuer.setEnabled(true);
        boolean fenetre = "fenetre".equals(modeEssai) || "defaut".equals(modeEssai)
                || (modeEssai == null && ReseauChromecast.fenetrePossible());
        if (fenetre) {
            manuel = false;
            e2Texte.setText(R.string.e2_texte_fenetre);
            e2Fenetre.setVisibility(View.VISIBLE);
            e2Manuel.setVisibility(View.VISIBLE);
            e2Reglages.setVisibility(View.GONE);
            e2Continuer.setVisibility(View.GONE);
        } else {
            modeManuel();
        }
        descendreVers(etape2);
    }

    private void parFenetre() {
        if ("defaut".equals(modeEssai)) {  // essai sans Wi-Fi : réseau par défaut de l'émulateur
            contacter(null);
            return;
        }
        if (!ReseauChromecast.fenetrePossible()) {
            modeManuel();
            return;
        }
        e2Fenetre.setEnabled(false);
        e2Progres.setVisibility(View.VISIBLE);
        e2Etat.setVisibility(View.GONE);
        reseauCc.demanderParFenetre(prefixeSsid, new ReseauChromecast.Suite() {
            @Override
            public void trouve(Network reseau) {
                contacter(reseau);
            }

            @Override
            public void indisponible() {
                e2Progres.setVisibility(View.GONE);
                e2Fenetre.setEnabled(true);
                etat(e2Etat, getString(R.string.e2_fenetre_echec), true);
            }

            @Override
            public void perdu() {
                reseauPerdu();
            }
        });
    }

    private void modeManuel() {
        if ("defaut".equals(modeEssai)) {
            contacter(null);
            return;
        }
        manuel = true;
        reseauCc.liberer();
        e2Texte.setText(R.string.e2_texte_manuel);
        e2Fenetre.setVisibility(View.GONE);
        e2Manuel.setVisibility(View.GONE);
        e2Reglages.setVisibility(View.VISIBLE);
        e2Continuer.setVisibility(View.VISIBLE);
        e2Progres.setVisibility(View.VISIBLE);
        etat(e2Etat, getString(R.string.e2_attente), false);
        reseauCc.attendreWifi(new ReseauChromecast.Suite() {
            @Override
            public void trouve(Network reseau) {
                contacter(reseau);
            }

            @Override
            public void indisponible() {
            }

            @Override
            public void perdu() {
                reseauPerdu();
            }
        });
        descendreVers(e2Continuer);
    }

    private void ouvrirReglagesWifi() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startActivity(new Intent(Settings.Panel.ACTION_WIFI));
                return;
            }
        } catch (ActivityNotFoundException ignore) {
            // ci-dessous
        }
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (ActivityNotFoundException ignore) {
            // rien d'autre à proposer
        }
    }

    private void reseauPerdu() {
        if (fini || appareil == null && !contactEnCours) return;
        generation++;
        contactEnCours = false;
        e2Progres.setVisibility(View.GONE);
        e4Progres.setVisibility(View.GONE);
        e5Progres.setVisibility(View.GONE);
        envoyer.setEnabled(false);
        etat(e2Etat, getString(R.string.e2_reseau_perdu), true);
        e2Reessayer.setVisibility(View.VISIBLE);
        descendreVers(e2Reessayer);
    }

    // --------------------------------------------------------------------------------------------
    // 3. Contact avec la Chromecast
    // --------------------------------------------------------------------------------------------

    private void contacter(Network reseau) {
        if (contactEnCours) return;
        contactEnCours = true;
        final int gen = ++generation;
        e2Fenetre.setEnabled(false);
        e2Manuel.setEnabled(false);
        e2Reglages.setEnabled(false);
        e2Continuer.setEnabled(false);
        e2Reessayer.setVisibility(View.GONE);
        e2Progres.setVisibility(View.VISIBLE);
        SocketFactory tcp = reseau != null ? reseau.getSocketFactory() : SocketFactory.getDefault();
        final ClientHttps client = new ClientHttps(hote, port, tcp, new ClientHttps.Repli() {
            @Override
            public void signaler() {
                surLEcran(gen, new Runnable() {
                    @Override
                    public void run() {
                        etat(e2Etat, getString(R.string.e2_repli), false);
                    }
                });
            }
        });
        final Appareil a = new Appareil(client);
        enFond(new Tache() {
            @Override
            public void faire() throws Exception {
                Appareil.Info info = null;
                String detail = "";
                for (int i = 1; i <= Appareil.TENTATIVES && info == null; i++) {
                    final int n = i;
                    surLEcran(gen, new Runnable() {
                        @Override
                        public void run() {
                            etat(e2Etat, getString(R.string.e2_contact, n, Appareil.TENTATIVES), false);
                        }
                    });
                    try {
                        info = a.contacter(1, Appareil.VRAI_DORMEUR);
                    } catch (Appareil.ErreurAppareil e) {
                        detail = e.getMessage();
                        if (i < Appareil.TENTATIVES) Thread.sleep(Appareil.PAUSE_TENTATIVES_MS);
                    }
                }
                final Appareil.Info trouvee = info;
                final String raison = detail;
                RSAPublicKey k = null;
                String erreurCle = null;
                if (trouvee != null && trouvee.cle != null) {
                    try {
                        k = CleRsa.lire(trouvee.cle);
                    } catch (CleRsa.ErreurCle e) {
                        erreurCle = e.getMessage();
                    }
                }
                final RSAPublicKey cleLue = k;
                final String cleIllisible = erreurCle;
                surLEcran(gen, new Runnable() {
                    @Override
                    public void run() {
                        contactEnCours = false;
                        e2Progres.setVisibility(View.GONE);
                        if (trouvee == null) {
                            etat(e2Etat, getString(R.string.e2_injoignable) + "\n"
                                    + getString(R.string.detail, raison), true);
                            e2Reessayer.setVisibility(View.VISIBLE);
                            return;
                        }
                        appareil = a;
                        montrerDetails();
                        if (trouvee.cle == null) {
                            etat(e2Etat, getString(R.string.e2_pas_de_cle), true);
                            return;
                        }
                        if (cleLue == null) {
                            etat(e2Etat, getString(R.string.e2_cle_illisible, cleIllisible), true);
                            return;
                        }
                        cle = cleLue;
                        e2Etat.setVisibility(View.GONE);
                        montrerEtape3(trouvee);
                    }
                });
            }
        });
    }

    private void montrerEtape3(Appareil.Info info) {
        StringBuilder t = new StringBuilder(getString(R.string.e3_repond));
        if (!info.nom.isEmpty()) t.append('\n').append(getString(R.string.e3_nom_actuel, info.nom));
        if (info.version != null) t.append('\n').append(getString(R.string.e3_version, info.version));
        e3Info.setText(t.toString());
        nomActuel = info.nom;
        e3Nom.setText(info.nom.isEmpty() ? "Chromecast" : info.nom);
        e3Nom.setSelection(e3Nom.getText().length());
        etape3.setVisibility(View.VISIBLE);
        lancerRecherche();
    }

    // --------------------------------------------------------------------------------------------
    // 4. Réseaux vus par la Chromecast
    // --------------------------------------------------------------------------------------------

    private void lancerRecherche() {
        final int gen = generation;
        final Appareil a = appareil;
        etape4.setVisibility(View.VISIBLE);
        etat(e4Etat, getString(R.string.e4_recherche), false);
        e4Progres.setVisibility(View.VISIBLE);
        e4Rechercher.setVisibility(View.GONE);
        e4Liste.setOnCheckedChangeListener(null);
        e4Liste.clearCheck();
        e4Liste.removeAllViews();
        e4Liste.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup groupe, int id) {
                choisirReseau(id);
            }
        });
        choisi = null;
        etape5.setVisibility(View.GONE);
        descendreVers(etape4);
        enFond(new Tache() {
            @Override
            public void faire() throws Exception {
                List<Reseaux.Reseau> liste = null;
                String erreur = null;
                try {
                    liste = a.chercherReseaux(Appareil.VRAI_DORMEUR);
                } catch (Appareil.ErreurAppareil e) {
                    erreur = e.getMessage();
                }
                final List<Reseaux.Reseau> l = liste;
                final String err = erreur;
                surLEcran(gen, new Runnable() {
                    @Override
                    public void run() {
                        afficherReseaux(l, err);
                    }
                });
            }
        });
    }

    private static String barres(Integer dbm) {
        int b = Reseaux.barres(dbm);
        if (b < 0) return "";
        StringBuilder s = new StringBuilder("   ");
        for (int i = 1; i <= 4; i++) s.append(i <= b ? '●' : '○');  // ● et ○
        return s.toString();
    }

    private void afficherReseaux(List<Reseaux.Reseau> liste, String erreur) {
        e4Progres.setVisibility(View.GONE);
        e4Rechercher.setVisibility(View.VISIBLE);
        if (erreur != null) {
            etat(e4Etat, getString(R.string.e4_echec) + "\n" + getString(R.string.detail, erreur), true);
            return;
        }
        if (liste == null) {
            etat(e4Etat, getString(R.string.e4_format), true);
            return;
        }
        reseaux = liste;
        if (liste.isEmpty()) {
            etat(e4Etat, getString(R.string.e4_aucun), true);
            return;
        }
        etat(e4Etat, getString(R.string.e4_liste), false);
        for (int i = 0; i < liste.size(); i++) {
            Reseaux.Reseau r = liste.get(i);
            RadioButton b = new RadioButton(this);
            b.setId(1000 + i);
            b.setText(r.ssid + barres(r.signal()));
            b.setTextSize(17);
            b.setPadding(b.getPaddingLeft(), 16, b.getPaddingRight(), 16);
            e4Liste.addView(b);
        }
        descendreVers(e4Liste);
    }

    private void choisirReseau(int id) {
        int i = id - 1000;
        if (reseaux == null || i < 0 || i >= reseaux.size()) return;
        choisi = reseaux.get(i);
        e5Mdp.setHint(getString(R.string.e5_indication, choisi.ssid));
        e5Etat.setVisibility(View.GONE);
        envoyer.setEnabled(true);
        etape5.setVisibility(View.VISIBLE);
        descendreVers(envoyer);
    }

    // --------------------------------------------------------------------------------------------
    // 5. Mot de passe et envoi
    // --------------------------------------------------------------------------------------------

    private void montrerMotDePasse(boolean visible) {
        mdpVisible = visible;
        int debut = e5Mdp.getSelectionStart();
        int fin = e5Mdp.getSelectionEnd();
        e5Mdp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (visible ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        e5Mdp.setImeOptions(e5Mdp.getImeOptions() | 0x1000000);
        e5Mdp.setTypeface(Typeface.DEFAULT);  // sinon Android passe en police à chasse fixe
        if (debut >= 0 && fin >= 0) e5Mdp.setSelection(debut, fin);
        e5Voir.setText(visible ? R.string.e5_masquer : R.string.e5_afficher);
        // Mot de passe lisible : pas de capture d'écran ni d'aperçu dans les applications récentes.
        if (visible) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void envoyer() {
        if (choisi == null || appareil == null || cle == null) return;
        Editable texte = e5Mdp.getText();
        if (texte.length() == 0) {
            etat(e5Etat, getString(R.string.e5_vide), true);
            return;
        }
        String nom = e3Nom.getText().toString().trim();
        if (nom.isEmpty()) nom = nomActuel.isEmpty() ? "Chromecast" : nomActuel;
        char[] caracteres = new char[texte.length()];
        texte.getChars(0, texte.length(), caracteres, 0);
        final byte[] octets;
        try {
            octets = CleRsa.utf8(caracteres);
        } catch (CharacterCodingException e) {
            Arrays.fill(caracteres, '\0');
            etat(e5Etat, getString(R.string.envoi_refus), true);
            return;
        }
        Arrays.fill(caracteres, '\0');
        if (octets.length > CleRsa.maximum(cle)) {
            Arrays.fill(octets, (byte) 0);
            etat(e5Etat, getString(R.string.e5_trop_long, CleRsa.maximum(cle)), true);
            return;
        }
        final String nomFinal = nom;
        final Reseaux.Reseau reseau = choisi;
        final RSAPublicKey k = cle;
        final Appareil a = appareil;
        final int gen = generation;
        envoyer.setEnabled(false);
        e4Liste.setEnabled(false);
        e5Progres.setVisibility(View.VISIBLE);
        etat(e5Etat, getString(R.string.envoi_en_cours), false);
        enFond(new Tache() {
            @Override
            public void faire() {
                String erreur = null;
                boolean tropLong = false;
                boolean nomOk = false;
                try {
                    nomOk = a.envoyer(nomFinal, reseau, k, octets);
                } catch (CleRsa.MotDePasseTropLong e) {
                    tropLong = true;
                } catch (CleRsa.ErreurCle e) {
                    erreur = e.getMessage();
                } catch (Appareil.ErreurAppareil e) {
                    erreur = e.getMessage();
                } finally {
                    Arrays.fill(octets, (byte) 0);
                }
                final String err = erreur;
                final boolean trop = tropLong;
                final boolean nomAccepte = nomOk;
                surLEcran(gen, new Runnable() {
                    @Override
                    public void run() {
                        e5Progres.setVisibility(View.GONE);
                        if (trop) {
                            envoyer.setEnabled(true);
                            etat(e5Etat, getString(R.string.e5_trop_long, CleRsa.maximum(k)), true);
                        } else if (err != null) {
                            envoyer.setEnabled(true);
                            etat(e5Etat, getString(R.string.envoi_refus) + "\n" + getString(R.string.detail, err), true);
                        } else {
                            terminer(reseau.ssid, nomAccepte);
                        }
                    }
                });
            }
        });
    }

    // --------------------------------------------------------------------------------------------
    // 6. Fin et vérification
    // --------------------------------------------------------------------------------------------

    private void terminer(String ssid, boolean nomAccepte) {
        fini = true;
        e5Mdp.getText().clear();
        montrerMotDePasse(false);
        e5Mdp.setEnabled(false);
        e5Voir.setEnabled(false);
        e3Nom.setEnabled(false);
        for (int i = 0; i < e4Liste.getChildCount(); i++) e4Liste.getChildAt(i).setEnabled(false);
        e4Rechercher.setVisibility(View.GONE);
        if (nomAccepte) e5Etat.setVisibility(View.GONE);
        else etat(e5Etat, getString(R.string.envoi_nom_non_confirme), true);
        montrerDetails();
        // Le Wi-Fi de la Chromecast n'est plus utile : avec la fenêtre d'Android (Android 10 et plus),
        // le téléphone revient seul sur son Wi-Fi habituel.
        reseauCc.liberer();
        String texte = getString(R.string.e6_texte, ssid);
        if (manuel) texte += "\n" + getString(R.string.e6_texte_manuel);
        e6Texte.setText(texte);
        etape6.setVisibility(View.VISIBLE);
        descendreVers(e6Verifier);
    }

    private void verifier() {
        e6Verifier.setEnabled(false);
        e6Progres.setVisibility(View.VISIBLE);
        etat(e6Resultat, getString(R.string.e6_recherche), false);
        if (verification != null) verification.annuler();
        verification = new Verification(this);
        verification.lancer(new Verification.Fin() {
            @Override
            public void fini(List<Verification.Appareil> appareils, String erreur) {
                e6Progres.setVisibility(View.GONE);
                e6Verifier.setEnabled(true);
                StringBuilder t = new StringBuilder();
                if (erreur != null) t.append(getString(R.string.v_erreur, erreur)).append('\n');
                boolean chromecast = false;
                StringBuilder autres = new StringBuilder();
                for (Verification.Appareil a : appareils) {
                    if (a.estChromecast()) {
                        chromecast = true;
                        t.append(getString(R.string.v_trouve, a.nom, a.modele, a.adresse)).append('\n');
                    } else {
                        autres.append("\n- ").append(a.nom).append(" (").append(a.modele).append(')');
                    }
                }
                if (autres.length() > 0) t.append(getString(R.string.v_autres)).append(autres).append('\n');
                if (!chromecast) t.append(getString(autres.length() > 0 ? R.string.v_aucun_mais_autres : R.string.v_aucun));
                etat(e6Resultat, t.toString().trim(), false);
                descendreVers(e6Resultat);
            }
        });
    }
}
