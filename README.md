# ClavierIA

Clavier Android de style iPhone, thèmes clair et sombre, sans espace entre la barre d'outils et les touches.
## Première installation

1. Créer le secret `SIGNING_KEY` : **Settings → Secrets and variables → Actions → New repository secret**.
2. Onglet **Actions → Compiler l'APK → Run workflow**.
3. Dans **Releases**, télécharger `ClavierIA.apk` et l'installer.
4. Ouvrir ClavierIA : **Activer**, puis **Choisir le clavier**.

## Mettre à jour

Bouton **Mettre à jour** dans l'application. Chaque fusion dans `main` publie une nouvelle version.

## Permissions

Internet et installation de paquets, utilisées uniquement par le bouton de mise à jour.
Vibreur, pour la vibration des touches.
Le clavier n'envoie ni n'enregistre ce qui est tapé.

## Utiliser

- Bouton grille : paramètres (thème, police, édition, langue, chiffres, son, vibration, une main, tailles).
- Panneau de réglages : quatre affichages au choix en bas (Pastilles, Tuiles, Couleurs, Liste).
- Appui long sur Vibration : intensité sur cinq niveaux.
- Saisie glissée : passer le doigt de lettre en lettre écrit le mot (français, anglais, russe) ; le mot deviné s'affiche pendant le tracé, les propositions dans la barre du haut, et effacer retire le mot entier.
- Correcteur : pendant la frappe, la barre du haut propose corrections et fins de mots ; l'espace applique la proposition du centre, effacer juste après rend le mot tapé, la ponctuation corrige aussi le mot et s'y colle.
- Glisser sur la barre d'espace : déplacer le curseur.
- Appui long : espace = langue (EN·FR en QWERTY, FR en AZERTY, RU) ou autre clavier, virgule = saisie vocale, lettre ou point = menu (glisser pour choisir).
- Pages de chiffres et symboles : l'apostrophe et la barre d'espace ramènent aux lettres.
- ?123, =\\< et 123 : symboles et pavé numérique.
- Deux appuis sur ⇧ : verrouillage des majuscules. Deux espaces : virgule, point ou rien (réglage « Double espace »).
- Un point ajoute un espace et passe en majuscule (sauf après un chiffre, et dans les adresses et mots de passe).
- Effacer maintenu accélère en trois paliers ; maintenu puis glissé vers la gauche, il vide tout le champ.
- Une virgule ajoute tout de suite un espace (sauf après un chiffre, et dans les adresses et mots de passe).
- Loupe : recherche web du texte sélectionné.

## Dictionnaires

Listes de mots tirées de [wordfreq](https://github.com/rspeer/wordfreq) (Robyn Speer), données sous licence CC BY-SA 4.0.

- Emojis : tous ceux du téléphone, par catégories, avec récents, défilement horizontal et couleurs de peau par appui long (liste : unicode-emoji-json, MIT).
