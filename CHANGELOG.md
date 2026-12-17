# Changelog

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
