# Platines

Un Mixxx en plus simple : deux platines, une file d'attente de chaque côté, fondu manuel ou
automatique, plusieurs sorties audio. Sur PC (Java 25 + Swing) et sur Android, avec le même
`core`.

*A lightweight two-deck DJ player for Windows and Android, with experimental Linux and macOS
builds. [English summary](#in-english) below; the rest of this page is in French.*

![La fenêtre de Platines sur PC, avec des morceaux inventés](docs/capture.png)

## In English

Platines is a simpler take on [Mixxx](https://mixxx.org): two decks, one queue on each side, manual
or automatic crossfading (Auto DJ). It is written in Java 25, without Kotlin, and the PC and Android
apps share the same `core`. The interface is translated into 24 languages, English included.

How does it compare? See [Platines vs Mixxx, VLC and Winamp](docs/COMPARISON.md).

**On both Windows and Android**

- Two decks with scrolling waveforms, crossfader, Auto DJ and on-demand fade
- A queue per side, library search and shuffle, split the list between the two decks
- Listening history, thumbs up and down
- "Four lanes", a rhythm game that follows the track being played (on PC: full screen, up to
  three players on one keyboard)
- Headset and media buttons: play, pause, next track

**On PC only** (written and used on Windows)

- Several audio outputs: speakers, headphones for pre-listening, or a Y splitter cable
- BPM, key, loudness (ITU-R BS.1770) and silence analysis; these are estimates
- Write BPM, key and ReplayGain into MP3 and Ogg Vorbis files, only when you ask
- Local lyrics transcription with faster-whisper: nothing is uploaded
- Local stem separation (drums, bass, vocals, the rest) with the Demucs model, on the CPU, then a
  stem view to mute or solo a line while the track plays, and a "no vocals" karaoke
- Full-screen artist and title announcements at the start and end of each track, on a second
  screen if there is one
- Karaoke: the transcribed lyrics of the track you hear, full screen or in a window
- Import of an existing Mixxx library, keyboard shortcuts

**Linux and macOS (experimental)**

- Linux: builds, passes its tests and opens its window, checked in containers on a virtual screen.
  **Sound has never been listened to.**
- macOS: **never run on a Mac.** The code and the build are written for it, nothing more.
- Headset buttons do not control Platines on either. Reports are welcome.

On Linux and macOS you need JDK 25 and FFmpeg: `./gradlew installDist` runs from source,
`./gradlew :desktop:pcTar` makes the Linux package and `./gradlew :desktop:pcMacZip` makes
`Platines.app` (see [Linux](#linux-expérimental) and [macOS](#macos-expérimental-jamais-essayé)).

**Build from source** (on Windows 10 or 11, with Git and JDK 25)

| Target | Also needs | Command |
|---|---|---|
| Run on PC | FFmpeg in the PATH | `.\gradlew installDist`, then `.\desktop\build\install\Platines\bin\Platines.bat` |
| Standalone `.exe` | FFmpeg in the PATH | `.\gradlew :desktop:pcZip` |
| Android APK (Android 11+) | Android SDK, platform 37 and build-tools 36.0.0 | `.\gradlew :app:assembleRelease` |

Lyrics transcription also needs [uv](https://docs.astral.sh/uv/): see the two commands under
[Paroles](#paroles); stem separation then needs one model file, see
[Pistes séparées](#pistes-séparées). The APK is signed with your machine's debug key, and the Windows zip bundles your
own FFmpeg, so redistributing it means providing FFmpeg's source as well.

Code under the [Apache 2.0 license](LICENSE). Pull requests are welcome; please run `.\gradlew test`
first (it needs the Android SDK; without it, `.\gradlew :core:test :desktop:test`).

## Prérequis

Pour Windows 10 ou 11 (voir plus bas pour [Linux](#linux-expérimental) et
[macOS](#macos-expérimental-jamais-essayé)). Les outils s'installent avec `winget` (rouvrir le terminal ensuite) ; Gradle est
fourni par `gradlew`.

| Pour | Outil | Installation |
|---|---|---|
| Tout | Git | `winget install Git.Git` |
| Tout | JDK 25 | `winget install EclipseAdoptium.Temurin.25.JDK` |
| PC | FFmpeg, dans le PATH | `winget install Gyan.FFmpeg` |
| APK | SDK Android : plateforme 37 et build-tools 36.0.0 | `winget install Google.AndroidStudio` |
| Paroles | uv | `winget install astral-sh.uv` |

Pour l'APK, lancer Android Studio une fois, y installer la plateforme 37 et les build-tools 36.0.0
(**SDK Manager**), puis déclarer le SDK :

```powershell
[Environment]::SetEnvironmentVariable('ANDROID_HOME', "$env:LOCALAPPDATA\Android\Sdk", 'User')
```

Rouvrir le terminal pour que `ANDROID_HOME` soit pris en compte.

La version PC se construit sans le SDK Android.

Récupérer les sources :

```powershell
git clone https://github.com/jayseGitHub/Platines.git
```

Les commandes suivantes se lancent depuis le dossier `Platines`.

## Lancer

La version PC, sans fabriquer d'exe :

```powershell
.\gradlew installDist
```

```powershell
.\desktop\build\install\Platines\bin\Platines.bat
```

Au premier lancement, la bibliothèque se remplit seule : import de Mixxx s'il est installé, puis
scan de `%USERPROFILE%\Music`. La base est `%LOCALAPPDATA%\Platines\platines.db`. La base de Mixxx
n'est jamais modifiée, et les fichiers de musique seulement à la demande (voir
[Écrire dans les fichiers](#écrire-dans-les-fichiers)).

## Platines.exe (autonome)

Java et ffmpeg inclus, rien à installer sur le PC de destination :

```powershell
.\gradlew :desktop:pcZip
```

Résultat : `dist\release\Platines-windows.zip` (environ 115 Mo) à dézipper n'importe où, et la
version déjà dézippée dans `dist\release\windows\Platines\Platines.exe`. ffmpeg est copié depuis
le PATH de la machine de build, avec sa licence (GPL) dans `app\ffmpeg-LICENSE.txt`. Ce zip est fait
pour un usage personnel : le redistribuer demande aussi de fournir le code source de ce ffmpeg.

## Linux (expérimental)

La version PC se compile, passe ses tests et s'ouvre sous Linux (essayée dans des conteneurs
Ubuntu 24.04 et Debian 13, sur un écran virtuel). **Le son n'a jamais été écouté** sur une machine
Linux : la lecture, la préécoute au casque et le branchement d'un appareil en cours de route restent
à vérifier.

Il faut un JDK 25, `ffmpeg` et `binutils`. Depuis les sources :

```bash
./gradlew installDist
./desktop/build/install/Platines/bin/Platines
```

Application autonome, Java inclus :

```bash
./gradlew :desktop:pcTar
```

Résultat : `dist/release/Platines-linux.tar.gz` (environ 35 Mo), à décompresser n'importe où, puis
lancer `Platines/bin/Platines`. `ffmpeg` n'est pas dedans : l'installer avec la distribution.

La base est dans `~/.local/share/Platines/` (ou `$XDG_DATA_HOME/Platines/`) et la musique est prise
dans le dossier de musique du bureau (`~/Music`, `~/Musique`…). Les boutons d'un casque ne
commandent pas Platines sous Linux.

Pour les paroles (pas essayé sous Linux) :

```bash
uv venv ~/.local/share/Platines/paroles/venv --python 3.12
uv pip install --python ~/.local/share/Platines/paroles/venv/bin/python faster-whisper==1.2.1
```

## macOS (expérimental, jamais essayé)

**Rien n'a été lancé sur un Mac.** Le code et le build sont prévus pour, sans aucune vérification
sur place : les retours sont bienvenus.

Il faut un JDK 25 (Temurin) et ffmpeg (`brew install ffmpeg`). Depuis les sources :

```bash
./gradlew installDist
./desktop/build/install/Platines/bin/Platines
```

Application `Platines.app`, Java inclus, pour le processeur du Mac qui la construit (Apple ou
Intel) :

```bash
./gradlew :desktop:pcMacZip
```

Résultat : `dist/release/Platines-macos.zip`. macOS refusant une version qui commence par 0,
l'application s'y annonce en 1.25.0. Elle n'est pas signée avec un compte développeur Apple : copiée
sur un autre Mac, il faut l'autoriser dans Réglages Système › Confidentialité et sécurité.
`ffmpeg` n'est pas dedans ; celui de Homebrew ou de MacPorts est trouvé tout seul.

La base est dans `~/Library/Application Support/Platines/`. Les boutons d'un casque ne commandent
pas Platines. Pour les paroles :

```bash
uv venv "$HOME/Library/Application Support/Platines/paroles/venv" --python 3.12
uv pip install --python "$HOME/Library/Application Support/Platines/paroles/venv/bin/python" faster-whisper==1.2.1
```

## Utiliser

- Les boutons sont des pictos ; au survol, une infobulle donne le nom du bouton et ce qu'il fait.
  Toutes sont dans la [galerie](docs/galerie.html) (une page à
  télécharger puis à ouvrir dans un navigateur).
- Sélectionner des morceaux dans la liste, puis le picto **flèche vers la barre** de gauche ou de
  droite (ajouter à la file) ou le **Y** (scinder en deux).
- La **recherche** porte sur l'artiste, le titre, l'album, le chemin et, à partir de trois
  caractères, les paroles transcrites (sans les afficher).
- Le bouton **ordre** (mélange ou A↓Z, avec sa petite flèche ▾) change l'ordre de la liste : le clic
  mélange (les morceaux d'un même artiste sont étalés), la flèche permet de revenir à l'ordre
  alphabétique. Les files ne bougent pas : pour écouter dans cet ordre, les vider, Ctrl+A, puis
  **Scinder en deux**.
- Les deux **pouces** d'une platine notent le morceau qu'elle porte : 0 au départ, +1 ou -1 ;
  recliquer le même pouce remet à 0. Ils comptent au prochain mélange.
- **Lecture** (▶) sur une platine vide charge le premier morceau de sa file.
- **Auto DJ** enchaîne seul en alternant les deux côtés ; la durée du fondu est à côté.
- **Suivant** enchaîne sur la même platine si elle joue. **Pause** et **Éjecter** arrêtent pour de
  bon : Auto DJ attend qu'on relance.
- **Fondu** passe tout de suite sur l'autre platine, comme le potard à la main : la platine quittée
  garde son morceau et continue en silence (ou se met en pause), pour pouvoir y revenir. Seul le
  fondu de fin de morceau d'Auto DJ la vide. Le crossfader et **Mix casque** sont des potards
  horizontaux (glisser, molette, double-clic pour centrer). Toucher au crossfader reprend la main.
- **Casque** envoie une platine au casque ; **Préécoute** y joue le morceau sélectionné. Les deux
  sont grisés tant qu'aucune sortie n'a le rôle « Casque » ou « Câble en Y ».
- **Mix casque** règle ce qu'entend le casque : de la préécoute seule à la même chose que les
  enceintes.
- La liste à droite de **Casque** choisit la sortie de la platine : la principale, ou un
  périphérique à elle. Le crossfader s'applique toujours à cette platine. Changer de sortie relance
  le moteur audio (courte coupure sur les deux platines).
- Le menu **≡** en haut à gauche : ajouter un dossier ou des morceaux, chercher les nouveaux
  morceaux, importer depuis Mixxx (base trouvée seule, ou choisie à la main), analyse, sorties audio,
  langue (les 24 officielles de l'Union européenne ; au départ, celle de Windows, sinon l'anglais).
- On peut aussi glisser des dossiers ou des morceaux depuis l'explorateur sur la fenêtre. Un dossier
  ajouté est rescanné à chaque lancement. Les chemins sont enregistrés relatifs à `Music` pour ce qui
  s'y trouve, complets pour le reste ; les fichiers ne sont pas copiés.
- Sous Windows, les boutons des écouteurs et les touches multimédia commandent la lecture, la
  pause et le morceau suivant de la file. Si un autre programme joue (navigateur, lecteur), Windows
  peut les lui envoyer.
- Après cinq secondes sans lecture, les sorties audio sont fermées ; elles se rouvrent à la lecture.
  Un casque Bluetooth couplé aussi au téléphone n'est ainsi pas retenu par le PC.
- **Sorties audio…** : un rôle par périphérique (principale, casque, ou câble en Y avec le mix à
  gauche et le casque à droite) et un retard en ms pour compenser le Bluetooth.
- À chaque lancement, les nouveaux fichiers sont repérés et analysés en arrière-plan (BPM,
  tonalité, volume, silences). **Analyser BPM, tonalité, volume**, dans le menu, arrête ou reprend
  cette analyse.
- **Transcrire les paroles** cherche celles des morceaux qui n'en ont pas, si la transcription est
  installée (voir [Paroles](#paroles)). Elles défilent en bas de l'onde de la platine : la ligne
  chantée, puis la suivante.
- **Séparer les pistes** prépare batterie, basse, voix et le reste, si le modèle est installé (voir
  [Pistes séparées](#pistes-séparées)).

À la fermeture comme après un plantage, Platines rouvre dans le même état : morceaux sur les
platines à la même position, crossfader, volumes, Auto DJ, fenêtre. Rien ne joue avant d'appuyer sur
**Lecture**, qui relance les platines qui jouaient.

La galerie de tous les boutons, avec ce que fait chacun, est dans [docs/galerie.html](docs/galerie.html).
Pour la refaire après un changement d'interface :
`.\gradlew :desktop:test --tests '*GalleryTest' -Pshots=<dossier>` (elle y écrit `galerie.html` ; y mettre
avant une capture `vue.png` faite avec `--shot` pour l'image d'ouverture).

## Analyse : BPM, tonalité, volume

Sur PC seulement, sans rien installer de plus que FFmpeg.

- Elle part seule à chaque lancement, en arrière-plan, pour les nouveaux fichiers : BPM, tonalité,
  volume (ITU-R BS.1770) et silences de début et de fin. Menu ≡ → **Analyser BPM, tonalité,
  volume** l'arrête ou la reprend.
- Les morceaux importés de Mixxx gardent ses valeurs.
- Ce sont des estimations : sur 30 morceaux comparés à Mixxx, 22 BPM étaient justes (ou au double,
  à la moitié) et 15 tonalités justes ou relatives.
- Rien n'est écrit dans les fichiers sans le demander : voir
  [Écrire dans les fichiers](#écrire-dans-les-fichiers).

## Paroles

Transcription locale par [faster-whisper](https://github.com/SYSTRAN/faster-whisper) (modèle
`small`, sur le processeur) : rien n'est envoyé sur Internet, hormis le téléchargement du modèle
(environ 480 Mo) la première fois. Sur PC seulement. Platines ne l'installe pas : avec `uv` (qui
télécharge Python 3.12 au besoin) :

```powershell
uv venv "$env:LOCALAPPDATA\Platines\paroles\venv" --python 3.12
```

```powershell
uv pip install --python "$env:LOCALAPPDATA\Platines\paroles\venv\Scripts\python.exe" faster-whisper==1.2.1
```

- Les paroles ne sont cherchées qu'après un clic sur **Transcrire les paroles**, et jusqu'à ce qu'on arrête ou
  qu'on ferme Platines. Les morceaux des platines puis des files passent d'abord.
- Compter de 0,3 à 1,1 fois la durée d'un morceau (mesuré sur cinq morceaux) et 1 Go de
  mémoire.
- C'est une transcription automatique : elle contient des erreurs, et peut inventer quelques mots
  sur un passage sans chant. La langue est détectée une fois, au début du morceau : un passage dans
  une autre langue peut ressortir traduit.
- Elles sont gardées dans la base de Platines ; un fichier modifié est retranscrit.
- En cas de problème, voir `%LOCALAPPDATA%\Platines\paroles\worker.log`.
- Pour comparer vitesse et texte obtenu avec d'autres réglages (il refuse de démarrer tant que Platines
  transcrit) :

```powershell
& "$env:LOCALAPPDATA\Platines\paroles\venv\Scripts\python.exe" tools\bench_paroles.py "morceau.mp3"
```

## Pistes séparées

Sépare un morceau en quatre pistes : batterie, basse, voix et le reste, avec le modèle `htdemucs`
de [Demucs](https://github.com/adefossez/demucs) au format ONNX, sur le processeur. Sur PC
seulement, et rien n'est envoyé sur Internet. Une fois préparées, les pistes s'entendent dans la
[vue par pistes](#vue-par-pistes) et dans le [karaoké sans la voix](#karaoké).

Il faut le Python des [paroles](#paroles) (il apporte `numpy` et `onnxruntime`), puis le modèle
(166 Mo, conversion publiée par [StemSplit](https://huggingface.co/StemSplitio/htdemucs-onnx)), que
Platines ne télécharge pas lui-même :

```powershell
New-Item -ItemType Directory -Force "$env:LOCALAPPDATA\Platines\pistes"
```

```powershell
Invoke-WebRequest https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx -OutFile "$env:LOCALAPPDATA\Platines\pistes\htdemucs_fp16weights.onnx"
```

Son empreinte SHA-256, à comparer avec `Get-FileHash`, commence par `d05c269d0178d2a7`. Sous Linux et
macOS, le mettre dans le dossier `pistes` des données de Platines (pas essayé).

- Menu ≡ → **Séparer les pistes** : toute la bibliothèque, les morceaux des platines et des files
  d'abord. Recliquer arrête. Comme pour les paroles, il faut recliquer après avoir fermé Platines ;
  les morceaux déjà faits sont sautés.
- Clic droit → **Séparer les pistes** : la sélection, qui passe devant le reste, avec une
  confirmation au-delà d'une demi-heure de musique. C'est aussi ce qui retente un échec.
- Après trois échecs de suite, la séparation s'arrête : voir le journal.
- Compter environ la durée du morceau (de 1 à 1,5 fois sur un processeur de portable à 6 cœurs) et 2,7 Go de mémoire.
  La séparation ne tourne pas en même temps que la transcription : des paroles demandées passent
  après le morceau en cours de séparation, puis vont jusqu'au bout ; seul un clic droit
  s'intercale entre deux morceaux transcrits.
- Un fichier `<numéro>.ogg` par morceau (quatre pistes Opus, environ 18 Mo pour 4 minutes), dans
  `%LOCALAPPDATA%\Platines\pistes` : rien n'est écrit dans le dossier de musique. VLC 3.0 s'arrête
  aussitôt sur ces fichiers à plusieurs pistes ; `ffmpeg` les lit.
- Menu ≡ → **Supprimer les pistes séparées** libère la place. Un fichier de musique modifié perd ses
  pistes.
- En cas de problème, voir `%LOCALAPPDATA%\Platines\pistes\stems.log`.

## Vue par pistes

Menu ≡ → **Vue par pistes…** : les quatre lignes du morceau qu'on entend (voix, batterie, basse,
autre), chacune avec son onde qui défile, un bouton pour la couper et **Solo** pour n'entendre
qu'elle. Ce qu'on coupe s'entend sur la vraie sortie, aussi sur la préécoute.

- `1` à `4` : couper ou remettre une ligne. `Espace` : lecture ou pause. `F11` : fenêtre. `Échap` :
  fermer, et tout rejoue depuis le fichier d'origine.
- Il faut les pistes du morceau (voir [Pistes séparées](#pistes-séparées)) ; sinon un bouton propose
  de le séparer, et les lignes apparaissent quand c'est fini.
- Guitare, piano et synthés restent ensemble dans « Autre ».
- La vue, le karaoké et Quatre pistes ne sont pas ouverts en même temps : en ouvrir un ferme les
  autres.

## Corriger les paroles

Clic droit sur un morceau de la liste : **Paroles…**.

- Une ligne par vers ; un clic sur son heure la fait écouter sur la platine choisie (le morceau y est
  chargé, sauf si la platine en joue un autre). L'écoute compte dans les lancements.
- On corrige, supprime ou ajoute des lignes (à l'endroit qu'on écoute), puis **Enregistrer**.
- **Refaire** retranscrit le morceau en français, en anglais ou en langue détectée ; le résultat
  reste à enregistrer.
- Des paroles corrigées à la main ou masquées ne sont plus effacées ni retranscrites, même si le
  fichier change.

Pendant un **Refaire**, une barre montre l'avancement. Il monte par tranches d'environ 30 s de
morceau, après quelques secondes de préparation.

## Annonces en plein écran

Menu ≡ → **Annonces en plein écran** : l'artiste et le titre s'affichent en grand, pendant 8 s, au
début et à la fin de chaque morceau (sur PC seulement ; le choix est retenu).

- L'annonce de début vient 2 s après l'arrivée du morceau, une fois le fondu fini ; celle de fin
  s'efface 3 s avant le fondu (ou avant la fin du morceau sans Auto DJ). Elles ne se chevauchent
  donc jamais.
- Rien pendant un fondu, ni quand on entend les deux platines. Un fondu ou un morceau suivant
  lancé à la main n'a pas d'annonce de fin.
- L'écran n'est pris que le temps de l'annonce : le second écran s'il y en a un, sinon celui de la
  fenêtre. Elle ne prend pas le clavier, et un clic la chasse.
- Sur l'écran de **Quatre pistes**, c'est le jeu qui montre l'annonce.

## Karaoké

Menu ≡ → **Karaoké** : les paroles du morceau qu'on entend, en grand sur fond noir, sur le second
écran s'il y en a un (PC). La ligne chantée se colore à mesure, la suivante attend dessous, et trois
points annoncent la reprise après un silence d'au moins 5 s.

- `Échap` : fermer. `F11` : passer en fenêtre, et revenir. `Espace` : lecture ou pause.
- **Sans la voix** (bouton visible quand la souris bouge, ou touche `V`) : les morceaux dont les
  [pistes](#pistes-séparées) sont prêtes se jouent sans le chant. Les autres gardent leur voix, et
  l'écran le dit.
- Il faut des paroles : transcrites ou corrigées (voir [Paroles](#paroles)). Sans elles, comme
  pendant une longue introduction, l'artiste et le titre s'affichent en grand. Des paroles masquées
  restent masquées.
- Sur l'écran du karaoké, les annonces en plein écran ne s'affichent pas : le titre y est déjà.
- La transcription donne l'heure de chaque ligne, pas de chaque mot : la couleur avance
  régulièrement d'un bout à l'autre de la ligne. Un calage faux se corrige dans **Paroles…**.

## Quatre pistes

Menu ≡ → **Quatre pistes…** ouvre un jeu de rythme en plein écran, sur le second écran s'il y en a
un ; sur PC, **En fenêtre** (ou `F11`) le pose à côté des platines, et le choix est retenu. Il ne joue
aucun son : il suit la platine qu'on entend et passe à l'autre quand Auto DJ
enchaîne. Les paroles s'affichent quand le morceau en a. Sur PC :

- `D` `F` `J` `K` : les quatre pistes, du grave à l'aigu. `Espace` : lecture ou pause de la platine
  suivie. `Échap` : fermer. Ces touches agissent quand le jeu est devant.
- **Joueurs** (1 à 3) : chacun sa colonne, son niveau, son score et ses flammes. Sur un clavier
  français : `Q` `S` `D` `F`, puis `J` `K` `L` `M`, puis les flèches ; ailleurs `A` `S` `D` `F`,
  puis `H` `J` `K` `L`. Le record reste un par morceau et par niveau.
- **Touches…** : on tape ses touches l'une après l'autre (`Échap` annule).
- Beaucoup de claviers ne lisent que quelques touches à la fois. Pour le savoir, les enfoncer
  ensemble : chaque cible reçue s'allume, même en pause. Un second clavier USB aide, avec d'autres
  touches que le premier.
- Si les **Annonces en plein écran** sont cochées, l'artiste et le titre s'affichent en grand dans
  le jeu.
- **Niveau** : Facile, Moyen, Difficile (accords de deux notes).
- **Notes à maintenir** : une note avec une traîne se garde enfoncée jusqu'au bout ; elle rapporte
  100 points par seconde tenue.
- **Score et record** : chaque morceau est une manche. Le meilleur score est gardé par morceau et
  par niveau ; une manche jouée, même en partie, en jeu automatique ne compte pas.
- **Flammes** : à partir de 10 notes d'affilée, et de plus en plus fortes à 20 et 30.
- **Latence** : à augmenter si les frappes sont jugées en retard ; elle ne déplace que le jugement.
  Après vingt frappes, un bouton propose la valeur.
- Les notes sont tirées du son (attaques dans quatre bandes de fréquences, calées sur les temps),
  sans modèle d'IA. Calculées une fois par morceau (environ 1,5 s sur PC), elles sont gardées dans
  la base avec les records, et refaites si le fichier ou son BPM change.

## Android

Il faut le SDK Android (`ANDROID_HOME`, ou `sdk.dir` dans `local.properties`).

```powershell
.\gradlew :app:assembleRelease
```

```powershell
& "$env:ANDROID_HOME\platform-tools\adb.exe" install -r dist\release\android\Platines.apk
```

`adb` demande le débogage USB activé sur le téléphone. Sans lui, copier l'APK sur le téléphone,
l'ouvrir et autoriser l'installation depuis cette source.

L'APK est signé avec la clé de debug de la machine qui le construit : celui d'un autre PC ne
s'installe pas par-dessus (il faut désinstaller d'abord, ce qui efface les données de
l'application).

La version `debug` (`:app:assembleDebug`, `dist\debug\android\Platines-debug.apk`) porte le serveur
d'essai, mais calcule plusieurs fois plus lentement. Les deux ont la même signature : passer de
l'une à l'autre garde la base.

Android 11 ou plus, en portrait. Au premier lancement, autoriser l'accès à la musique : tout ce
qu'Android recense est listé, plus les fichiers posés dans
`Android/data/com.gtour.platines/files/Music`.

- **Platines** : les deux platines, le crossfader, **Auto DJ** et **Fondu**. L'onde zoomée défile
  comme sur le PC : la glisser, ou toucher le morceau entier en dessous, déplace la lecture. Un double appui sur le crossfader le remet au milieu.
- **File gauche** et **File droite** (les deux bouts de la barre du bas) : toucher un morceau, puis
  le monter, le descendre, le charger sur la platine ou le retirer ; la corbeille vide la file.
- **Morceaux** : ◀ ▶ ajoutent à la file de gauche ou de droite, toucher la ligne permet aussi de
  charger ou de noter. Le mélange s'annule par un appui long. **Scinder en deux**, à côté, répartit
  toute la liste affichée entre les deux files, un morceau sur deux, après confirmation.
  **Historique d'écoute** remplace la liste par ce qui a été joué, le plus récent en haut.
- **Quatre pistes** : plein écran, un doigt par colonne sur le bas de l'écran. Toucher l'écran
  relance après une pause. Niveau, jeu automatique, fond et latence sous le bouton des réglages.
- La musique continue écran éteint ou application quittée (notification), se coupe quand le casque
  est débranché et laisse la place à un appel.
- Les boutons des écouteurs, l'écran verrouillé et la notification commandent la lecture : un clic
  pour lecture ou pause, deux pour le morceau suivant de la file.

Absent sur le téléphone : l'analyse (BPM, tonalité, volume, paroles), l'import de Mixxx, l'écriture
dans les fichiers, le casque en préécoute et les sorties multiples.

Les notes du jeu et l'onde sont préparées, pour les morceaux de moins d'une heure, dès qu'ils sont
sur une platine ou parmi les quatre premiers d'une file, puis gardées dans la base. Le décodage
prend l'essentiel du temps : les MP3 passent par de gros paquets, les Ogg Vorbis aussi à partir
d'Android 15 (avant, compter près d'une minute par morceau).

La variante `debug` écoute en plus sur le port 8783, en boucle locale seulement et après activation
par `adb` (routes dans `app/src/debug/java/com/platines/android/DebugApi.java`).

## Écrire dans les fichiers

Clic droit sur une sélection de la liste (Ctrl+A pour tout) : **Écrire BPM, tonalité et volume dans
les fichiers**. Platines ne le fait jamais de lui-même.

- MP3 (ID3v2.3) : `TBPM`, `TKEY`, `REPLAYGAIN_TRACK_GAIN` ; Ogg Vorbis : `BPM`, `INITIALKEY`,
  `REPLAYGAIN_TRACK_GAIN` (référence -18 LUFS). Les autres formats sont ignorés.
- Seuls ces trois champs changent ; les valeurs qu'ils avaient sont remplacées. Tout le reste est
  recopié tel quel, et ffmpeg vérifie que l'audio est identique avant de remplacer le fichier.
- Les morceaux chargés sur une platine ou en préécoute sont ignorés. Un fichier dont la forme n'est
  pas reconnue est laissé intact et compté en échec.
- Aucune sauvegarde des originaux n'est faite.

## Compteurs d'écoute

- **Lancé** : le morceau est sorti sur la sortie principale (la préécoute au casque ne compte pas).
  Les lectures que Mixxx avait comptées avant l'import y sont ajoutées (Mixxx ne dit pas si elles
  étaient entières) ; réimporter ne les compte pas deux fois.
- **En entier** : la lecture a atteint 90 % du morceau *et* au moins 75 % ont été entendus. Sauter à
  la fin ne compte pas.
- La colonne **Lancé seul** = lancés − en entier.
- Chaque lancement est aussi une ligne datée de la table `plays` (historique Mixxx compris).

## Code

- `core/` : mixer, fondus, files, comptage, analyse, routage des sorties, réglages, règles et notes du jeu (`core/game`). Java pur, sans
  Swing, JavaSound ni JDBC, pour être repris tel quel par Android. Aucun texte d'interface : les
  travaux de fond remontent des `Progress`. Schéma SQL dans `core/src/main/resources/schema.sql`.
- `desktop/` : ffmpeg, JavaSound, sqlite-jdbc, parcours des dossiers, import Mixxx, interface Swing,
  et les deux scripts Python (`paroles/worker.py`, `pistes/stems.py`).
- Textes de l'interface : `desktop/src/main/resources/i18n/messages_*.properties`, partagés avec
  Android. Un test vérifie qu'ils ont tous les mêmes clés.

## Vérifier

```powershell
.\gradlew test
```

Cette commande couvre aussi l'application Android et demande son SDK. Sans lui :

```powershell
.\gradlew :core:test :desktop:test
```

Les tests n'ouvrent aucune sortie audio. Deux outils en plus :

- `Platines.bat --db <copie.db> --bench 30` compare l'analyse maison à celle de Mixxx.
- `Platines.bat --db <copie.db> --shot <image.png>` dessine la fenêtre hors écran. À lancer sur une
  copie de la base : la commande remplit les files. `--lang de` (ou un autre code de langue) force la langue.

## Licence

Code sous [licence Apache 2.0](LICENSE), © 2026 jayseGitHub. Composants tiers : voir
[CREDITS.md](CREDITS.md).
