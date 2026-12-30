# TODOs

## PC
- [ ] Vue par pistes et karaoké sans la voix : essayer à l'oreille (bascule en cours de lecture,
      MP3 et OGG, pendant une séparation)
- [ ] Vue par pistes : un morceau dont la séparation échoue reste sur « Séparation demandée… »
      jusqu'à la fin de la série ; vérifier la fluidité de la fenêtre pendant une séparation
- [ ] Bascule vers les pistes : le calage prend jusqu'à 66 ms sur le fil audio, pour 100 ms de tampon ;
      le sortir de ce fil si on entend une coupure
- [ ] Sauts dans les OGG Vorbis : ffmpeg tombe jusqu'à 134 ms à côté (clic dans l'onde, calage des
      paroles)
- [ ] Pistes séparées : trois fichiers abîmés à la suite arrêtent la série à chaque relance
- [ ] Pistes séparées : vérifier la licence des poids du modèle avant de publier
- [ ] Pistes séparées : écouter des morceaux entiers ; essayer Linux et macOS
- [ ] Karaoké : essayer sur de vrais morceaux (calage des lignes, couleur) ; le temps mot par mot
      demanderait de le garder à la transcription
- [ ] Quatre pistes à plusieurs : essayer sur un vrai clavier (touches perdues à deux et trois),
      en plein écran avec un puis deux écrans
- [ ] Annonces en plein écran : essayer en vrai, avec un puis deux écrans (durées : 2 s, 8 s, 3 s)
- [ ] Améliorer la tonalité (15/30 justes ou relatives face à Mixxx) : estimation de l'accordage,
      suppression des harmoniques
- [ ] Améliorer le BPM (22/30 justes ou à l'octave)
- [ ] Sortie par platine : rafraîchir la liste quand un périphérique est branché après le lancement
- [ ] Sortie par platine : changer de sortie sans couper l'autre platine
- [ ] Fondu de retour vers un morceau qui n'a plus que quelques secondes : il finit pendant le fondu
- [ ] Mélanger : favoriser les morceaux peu écoutés, éviter ceux écoutés récemment, ou enchaîner
      par tonalité et BPM compatibles
- [ ] Listes de lecture nommées (aujourd'hui : une file par côté)
- [ ] Essayer le zip Windows sur un deuxième PC
- [ ] Faire relire les traductions par des natifs (maltais, irlandais et langues baltes d'abord)
- [ ] Choix du dossier de musique principal dans l'interface (aujourd'hui : `--music`)
- [ ] Retirer un dossier ajouté (aujourd'hui : réglage `folders` de la base)
- [ ] Analyse : un fichier inaccessible sur le moment (disque débranché, ffmpeg introuvable) est
      marqué `erreur` et n'est jamais réessayé
- [ ] Paroles : un morceau en échec n'est pas réessayé tout seul (le refaire depuis « Paroles… »)
- [ ] Paroles : mesurer avec `tools/bench_paroles.py` (nombre de fils, beam) et ne changer
      `worker.py` que si le texte reste le même
- [ ] Quatre pistes : vérifier à l'oreille le calage (le retard de la sortie est estimé d'après les
      tampons, sans le matériel)
- [ ] Quatre pistes : les pistes sont des bandes de fréquences, pas des instruments ; sur certains
      morceaux une piste reste presque vide
- [ ] Quatre pistes : régler à l'usage les notes à maintenir (au moins un temps et 0,6 s)

## Linux et macOS
- [ ] Linux : écouter sur une vraie machine (lecture, casque sur une seconde sortie, appareil
      débranché), puis mettre à jour le comparatif
- [ ] Linux : essayer la transcription des paroles
- [ ] Linux : le libellé « Headphones » est coupé dans la table de mixage
- [ ] Linux : boutons du casque (MPRIS)
- [ ] macOS : jamais lancé ; il faut un Mac (ou les machines macOS de GitHub Actions) : build,
      ouverture de `Platines.app`, ffmpeg trouvé depuis le Finder, ⌘Q, son et casque, boutons du
      casque absents

## Android
- [ ] Onde défilante : effet sur la batterie à observer
- [ ] Vérifier qu'une nouvelle écoute affiche « En entier » ou « Lancé seul » dans l'historique
- [ ] Vérifier que « Montrer dans la bibliothèque » fait défiler jusqu'au morceau
- [ ] Essayer « Charger sur la platine » depuis une file
- [ ] Vérifier que la préparation des files ne fait pas craquer la lecture
- [ ] Décodage groupé pour l'AAC (M4A) : non vérifié
- [ ] Essai à l'oreille et au doigt : calage du jeu, haut-parleur puis Bluetooth ; notes tenues sur
      de vrais morceaux
- [ ] Essai sur un téléphone Android 11 à 13
- [ ] Reprendre la base du PC (paroles, BPM, pouces ; les chemins y sont relatifs au dossier de
      musique)
- [ ] AAC (M4A) : notes préparées environ quatre fois plus lentement qu'en MP3, et position après un
      saut décalée d'environ 12 ms
- [ ] Auto DJ écran éteint, sur batterie
- [ ] Auto DJ sans analyse : le fondu part de la fin du fichier, silences compris
- [ ] Casque en préécoute (deux `AudioTrack` avec `setPreferredDevice` ; repli : câble en Y)
- [ ] Boutons des écouteurs : pause, écran éteint, attendre deux minutes, reprendre, puis deux clics
- [ ] Boutons des écouteurs sur PC : essayés par Windows, pas avec le casque ; après 30 s de pause,
      voir si le casque envoie encore le clic au PC
- [ ] Casque couplé au PC et au téléphone : vérifier que le son passe au téléphone quand le PC est
      à l'arrêt
- [ ] À descendre dans `core` si un troisième écran en a besoin : requêtes SQL de `SqliteStore` et
      `AndroidStore`
- [ ] APK de publication signé avec une clé de release

## Plus tard
- [ ] Genre (mis de côté)
- [ ] Structure des morceaux sur la forme d'onde (mesures, parties, énergie) : prototype non retenu,
      supprimé
- [ ] Écrire aussi dans les fichiers les paroles (.lrc à côté) et les pouces ; FLAC, M4A et WMA ignorés
      par l'écriture des tags (BPM, tonalité, volume faits en 0.12.0)

## Limites connues
- Deux sorties = deux horloges. La dérive est corrigée trame par trame, mais deux enceintes dans la
  même pièce ne seront pas en phase.
- Une sortie débranchée pendant la lecture n'est pas reprise seule : repasser par « Sorties audio… ».
