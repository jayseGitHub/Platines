# Changelog

## À venir

- PC : menu ≡ → **Vue par pistes** : voix, batterie, basse et reste du morceau qu'on entend, à
  couper ou isoler pendant la lecture
- PC : karaoké **sans la voix** (bouton ou touche `V`)
- PC : le jeu, le karaoké et la vue par pistes ne s'ouvrent plus ensemble
- PC : **Analyser** devient trois entrées du menu ≡ : BPM, tonalité, volume ; paroles ; pistes
  séparées, chacune à lancer sur toute la bibliothèque et arrêter à part (pour les pistes, les
  platines et les files passent d'abord)
- PC : séparation d'un morceau en batterie, basse, voix et reste (Demucs au format ONNX, modèle à
  installer à part), aussi au clic droit ; les pistes sont gardées
- PC : menu ≡ → **Karaoké** : les paroles en grand, la ligne chantée colorée à mesure, en plein
  écran ou en fenêtre
- PC : Quatre pistes passe du plein écran à une fenêtre, et retour (bouton ou `F11`)
- PC : **Quatre pistes** en plein écran, sur le second écran s'il y en a un, et jusqu'à trois
  joueurs sur un même clavier : chacun son niveau, son score et ses touches, à choisir
- PC : menu ≡ → **Annonces en plein écran** : artiste et titre en grand au début et à la fin de
  chaque morceau, jamais pendant un fondu, sur un second écran s'il y en a un
- Linux (expérimental) : paquet autonome `./gradlew :desktop:pcTar`, données dans
  `~/.local/share/Platines`, dossier de musique du bureau, base de Mixxx trouvée. Le son n'a pas
  été essayé
- macOS (expérimental, jamais lancé sur un Mac) : `./gradlew :desktop:pcMacZip`, données dans
  `~/Library/Application Support/Platines`, ffmpeg de Homebrew trouvé depuis le Finder, ⌘Q qui
  enregistre avant de quitter

## 0.25.0 — 2026-12-26

- Android : les boutons des écouteurs commandent Platines (un clic : lecture ou pause ; deux :
  morceau suivant de la file), tout comme l'écran verrouillé et la notification. Après une pause,
  la notification reste dix minutes pour pouvoir reprendre
- PC (Windows) : les boutons des écouteurs et les touches multimédia commandent aussi Platines,
  qui apparaît avec le titre et l'artiste dans le contrôle multimédia de Windows
- PC : après cinq secondes sans lecture, les sorties audio sont fermées, ce qui laisse un casque
  Bluetooth couplé à deux appareils passer à l'autre
- Java 25 sur PC et sur Android (au lieu de 21) : il faut un JDK 25 pour construire

## 0.24.0 — 2026-12-26

- Android : l'identifiant de l'application devient `com.gtour.platines`. Elle s'installe **à côté**
  des versions précédentes, sans reprendre leur historique, leurs pouces ni leurs files
- Sources sous licence Apache 2.0

## 0.23.0 — 2026-12-26

- Android, **Platines** : l'onde du PC. En haut une vue zoomée de 12 s qui défile sous une tête de
  lecture fixe, avec une ligne par seconde ; en bas le morceau entier et le cadre de la partie
  visible. Glisser l'onde zoomée ou toucher le morceau entier déplace la lecture quand le doigt se
  lève
- PC : même dessin qu'avant, les couleurs et le lissage de la position sont passés dans `core`
- PC, corrigé : à la reprise après une pause, l'onde sautait d'un dixième de seconde puis se figeait
  un instant

## 0.22.0 — 2026-12-25

- Android, **Morceaux** : un bouton **Historique d'écoute** montre ce qui a été joué, le plus récent
  en haut, avec la date et le type d'écoute ; la recherche, ◀ ▶ et le menu y marchent, avec en plus
  **Montrer dans la bibliothèque**
- Android, **Platines** : les boutons **File gauche** et **File droite** sont retirés, les deux bouts
  de la barre du bas ouvrent les files
- Android, corrigé : la fin d'une écoute n'était jamais notée (depuis la 0.18.0), donc aucune écoute
  n'était marquée « En entier » ou « Lancé seul » et le compteur « En entier » restait à zéro. Les
  écoutes déjà faites restent sans type

## 0.21.0 — 2026-12-25

- Android, **Morceaux** : à côté de Mélanger, **Scinder en deux** répartit toute la liste affichée
  (recherche et mélange compris), un morceau sur deux, à la suite des files gauche et droite ; il
  annonce la taille qu'auront les files et demande confirmation
- Android : les files de plus de mille morceaux s'enregistrent plus vite

## 0.20.0 — 2026-12-25

- Android : la barre du bas passe en pictos, avec un écran pour chaque file (File gauche à gauche,
  File droite à droite) : toucher un morceau, puis **Monter**, **Descendre**, **Charger sur la
  platine** ou **Retirer** ; la corbeille vide la file après confirmation
- Android : le bouton **File** d'une platine ouvre cet écran, à la place de l'ancienne fenêtre
- Tests : JUnit 4.13.2 → JUnit 6.1.3 (Jupiter), mêmes cas avant et après.
- Android : plus de `kotlin-stdlib` dans l'APK (`kotlin.stdlib.default.dependency=false`), rien ne s'en servait.
- Serveur de debug resynchronisé avec `android-kit` (format seul).

## 0.19.0 — 2026-12-25

- **Quatre pistes** : les notes sont enregistrées dans la base et relues ensuite (PC et Android) ;
  elles sont refaites si le fichier ou son BPM change
- Android, préparation des notes et de l'onde bien plus rapide : sur un téléphone d'entrée de gamme, écran allumé, le
  décodage d'un Ogg de 4 min 30 passe d'environ 45 s à 3 s, celui d'un MP3 d'environ 4 s à 1 s
- Android : les morceaux des platines puis les quatre premiers de chaque file sont préparés dès
  qu'ils y sont, sans ouvrir le jeu, plusieurs à la fois
- Android : le crossfader est dessiné comme sur PC (glissière, repères, curseur à trait orange,
  « Gauche » et « Droite » en couleur) ; un double appui le remet au milieu
- Android : version `release`, à préférer au quotidien ; la version `debug` calcule plusieurs fois
  plus lentement

## 0.18.0 — 2026-12-22

- **Version Android** (`app`, Android 11 et plus), en portrait : deux platines l'une au-dessus de
  l'autre, crossfader, Auto DJ, files, bibliothèque du téléphone (recherche, mélange, pouces),
  lecture écran éteint, dans les 24 langues
- **Quatre pistes au doigt** : un doigt par colonne, notes à maintenir, flammes, records, latence
- Sans les fonctions d'analyse sur le téléphone : ni BPM, ni tonalité, ni volume, ni paroles
- PC : le clic droit de l'historique a les mêmes entrées que celui de la liste (scinder en deux,
  paroles, écriture dans les fichiers)
- PC : les flammes de « Quatre pistes » sont celles d'Android, des halos dont les lumières
  s'additionnent
- La logique du jeu et les flammes passent dans `core` (`FourLanes`, `Flames`), partagées par le PC
  et le téléphone

## 0.17.0 — 2026-12-22

- Interface dans les 24 langues officielles de l'Union européenne, au choix dans **≡ › Langue /
  Language** ; au départ, celle de Windows si elle en fait partie, sinon l'anglais
- Dans la liste, les colonnes étroites s'élargissent pour garder leur titre entier

## 0.16.1 — 2026-12-22

- Les écritures de l'Inde et le thaï s'affichent (liste, files, platines, paroles, éditeur, jeu) au
  lieu de petits carrés : Platines prend pour eux les polices Nirmala UI et Leelawadee UI de Windows
- Moins de travail pendant la lecture : la bibliothèque n'est relue et réaffichée que si elle a
  changé (elle l'était chaque seconde), la vue d'ensemble de l'onde n'est dessinée qu'une fois
- Analyse des morceaux un peu plus rapide, mêmes résultats
- Construction avec Gradle 9.9.4 ; `tools/bench_paroles.py` compare des réglages de transcription

## 0.16.0 — 2026-12-18

- Paroles : « Refaire » montre son avancement (pourcentage, temps restant estimé, ou l'attente
  quand l'analyse de la bibliothèque termine un autre morceau)

## 0.15.0 — 2026-12-18

- Quatre pistes : notes à maintenir, meilleur score gardé par morceau et par niveau, flammes quand
  on enchaîne
- Quatre pistes : chaque morceau est une manche, le score repart de zéro (il s'accumulait avant)
- Quatre pistes : l'image ne tremble plus en pause, ni quand le bouton de latence apparaît

## 0.14.0 — 2026-12-18

- Menu ≡ → **Quatre pistes…** : un jeu de rythme dans sa propre fenêtre, qui suit la platine qu'on
  entend (Auto DJ compris), avec trois niveaux, un fond animé et les paroles quand on les a

## 0.13.0 — 2026-12-18

- Clic droit → **Paroles…** : corriger, ajouter, supprimer des lignes en les écoutant, retranscrire
  dans une langue choisie, ou masquer les paroles d'un morceau ; ces choix sont conservés

## 0.12.0 — 2026-12-18

- La recherche (liste et historique) cherche aussi dans les paroles, sans les afficher
- Clic droit : écrire le BPM, la tonalité et le volume (ReplayGain) dans les fichiers MP3 et OGG

## 0.11.1 — 2026-12-18

- Paroles : la langue est détectée une seule fois par morceau (au lieu de chaque passage), ce qui
  est aussi plus rapide ; l'essai Demucs est retiré

## 0.11.0 — 2026-12-18

- Paroles : **Analyser** transcrit aussi les morceaux (faster-whisper, en local, à installer à
  part), ceux des platines et des files d'abord ; la ligne chantée et la suivante s'affichent en
  bas de l'onde de chaque platine
- La langue est détectée à chaque passage (revu en 0.11.1)

## 0.10.0 — 2026-12-17

- Historique d'écoute : plus d'entrée dans le menu ≡, un bouton picto (horloge) au bout de la barre
  au-dessus de la liste bascule entre l'historique et la liste normale ; mêmes colonnes et même
  barre (recherche, files, préécoute), la date et le type d'écoute sont dans l'infobulle d'une
  ligne ; l'ordre mélangé/alphabétique est grisé pendant l'historique
- Boutons sous les files gauche et droite : quatre pictos (monter, descendre, retirer, vider) sur
  une ligne

## 0.9.1 — 2026-12-17

- Historique d'écoute sans limite : chargé par pages de 500 écoutes, la suivante vient en
  descendant dans la liste ; chercher ou trier charge tout le reste

## 0.9.0 — 2026-12-17

- Clic droit sur un titre de la liste : **Pouce en haut** et **Pouce en bas** (sur toute la
  sélection ; coché quand elle l'a déjà, recliquer retire l'avis)
- Menu ≡ → **Historique d'écoute** : la zone centrale montre toutes les écoutes, Mixxx comprises, la
  plus récente en haut (date, titre, en entier / lancé seul / Mixxx, avis), avec recherche
- Clic droit dans l'historique : charger à gauche ou à droite, mettre en file, pouces, montrer dans
  la bibliothèque ; le bouton « ← Bibliothèque » ou le menu ramène la liste

## 0.8.1 — 2026-12-17

- ↑ et ↓ restent à la liste des morceaux (plus de raccourci pour recentrer le crossfader : double-clic)

## 0.8.0 — 2026-12-17

- Raccourcis clavier, une main par platine : A Z E R Q S X à gauche (lecture, début, suivant,
  éjecter, casque, pouce en haut, pouce en bas), L M P O K J N à droite
- Barre d'espace : lecture ou pause de la platine en cours (celle qui joue ; si les deux jouent, la
  plus audible ; si aucune, celle du côté du crossfader)
- ← → déplacent le crossfader (Maj : grands pas) ; D = Auto DJ, F = fondu, + et - =
  zoom de l'onde
- Les touches sont indiquées dans les infobulles et listées dans le menu ≡ → Raccourcis clavier ;
  elles ne font rien pendant qu'on écrit dans un champ ou qu'un menu est ouvert

## 0.7.0 — 2026-12-17

- Forme d'onde en deux étages : en haut l'onde zoomée qui défile sous une tête de lecture fixe
  (au tiers), avec une ligne par seconde ; en bas le morceau entier, cliquable pour avancer ou
  reculer
- Glisser sur l'onde zoomée déplace la lecture, la molette règle le zoom (4 à 40 s, 12 s au départ,
  le même pour les deux platines)
- Formes d'onde dix fois plus fines (50 tranches par seconde) : recalculées au premier chargement
  de chaque morceau, la base grossit d'environ 25 Ko par morceau analysé

## 0.6.0 — 2026-12-17

- Pictos à la place des textes sous les platines et au-dessus de la liste (lecture/pause, début,
  suivant, éjecter, casque, ajouter à gauche/droite, scinder, préécoute)
- Un seul bouton **ordre** pour Mélanger et A→Z : le clic mélange, la flèche ▾ choisit mélangé ou
  alphabétique
- Infobulles partout, avec un titre puis ce que fait le bouton (français et anglais)
- Colonne Mixxx supprimée : les lectures comptées par Mixxx sont ajoutées aux lancements
- Galerie des boutons dans `docs/galerie.html`, refaite à partir de l'interface

## 0.5.1 — 2026-12-17

- Vu-mètres refaits : stéréo, en segments aux couleurs de la platine, échelle en dB, crête retenue
  et témoin rouge au maximum. Mesurés avant le crossfader : on voit aussi la platine qu'on prépare

## 0.5.0 — 2026-12-17

- Pouce en haut / pouce en bas sur chaque platine, visibles dans la colonne **Avis** de la liste
- **Mélanger** en tient compte : les pouces en haut plutôt vers le début, en bas plutôt vers la fin
- Interface resserrée : platines moins hautes, files moins larges, plus de place pour la liste

## 0.4.1 — 2026-12-17

- Bouton **Mélanger** : nouvel ordre de la liste à chaque clic, en étalant les morceaux d'un même
  artiste ; **A→Z** revient à l'ordre alphabétique. L'ordre est gardé d'un lancement à l'autre

## 0.4.0 — 2026-12-17

- Interface en français et en anglais, au choix dans le menu **≡ › Langue / Language**, sans relancer
- À la réouverture, tout est à sa place : morceaux sur les platines et leur position, crossfader,
  volumes, Casque, Auto DJ, fenêtre. Une écoute coupée par la fermeture reste une seule écoute
- Formes d'onde en trois tons (graves, médiums, aigus) : roses à gauche, bleus à droite
- Déplacés dans `core`, pour qu'Android ne les réécrive pas : rôles et routage des sorties, boucle
  d'analyse, réglages conservés d'un lancement à l'autre
- Les travaux de fond (scan, import, analyse) remontent des faits (`Progress`), l'interface écrit
  les phrases

## 0.3.1 — 2026-12-16

- Musique hors de `Music` : ajout de dossiers ou de morceaux par l'explorateur ou en glisser-déposer
- Choix de la base Mixxx dans un explorateur ; l'import reprend aussi les morceaux hors de `Music`
- Corrigé : « Fondu » éjectait la platine quittée et chargeait le morceau suivant
- Corrigé : le texte de la fenêtre Sorties audio se repliait mot par mot
- Corrigé : erreur de base quand deux lancements d'un morceau tombaient au même instant

## 0.3.0 — 2026-12-16

- Crossfader et Mix casque en potards horizontaux
- Actions de la barre du haut regroupées dans un menu hamburger
- Corrigé : écho quand « Périphérique audio principal » était cochée en plus du même périphérique
  choisi par son nom (la sortie par défaut est maintenant ignorée dans ce cas)
- Corrigé : avec plusieurs sorties principales, les suivantes jouaient ~140 ms après la première

## 0.2.0 — 2026-12-16

- Sortie audio au choix sous chaque platine
- Crossfader en potard
- Contrôles casque grisés quand aucune sortie n'a le rôle Casque
- Corrigé : avec Auto DJ, « Suivant » à droite relançait la platine gauche
- Corrigé : avec Auto DJ, « Éjecter » lançait l'autre platine et « Début » en pause relançait
- Corrigé : le crossfader touché pendant un fondu automatique était repris aussitôt
- Corrigé : « Pause » pendant un fondu ne figeait pas le fondu
- Corrigé : « Lecture » sur une platine cachée par le crossfader jouait en silence
- Corrigé : le scan et l'import attendaient la fin de l'analyse
- Les volumes des platines et Mix casque sont conservés entre deux lancements

## 0.1.0 — 2026-12-16

Première version PC.

- Deux platines avec forme d'onde, files gauche et droite, « Scinder en deux »
- Crossfader manuel, fondu à la demande, Auto DJ
- Plusieurs sorties audio avec rôles, retard par sortie, mode câble en Y, préécoute au casque
- Base SQLite : morceaux, ordre des files, lancements et écoutes en entier
- Scan incrémental du dossier Music, import depuis Mixxx
- Analyse maison : silences, volume (BS.1770), BPM, tonalité
- `Platines.exe` autonome avec Java et ffmpeg inclus (`gradlew :desktop:pcZip`, zip d'environ 115 Mo : pas de ffprobe,
  sqlite-jdbc réduit à Windows x64)
