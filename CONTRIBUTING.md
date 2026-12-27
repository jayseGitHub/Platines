# Contribuer / Contributing

## Français

Les Pull requests sont les bienvenues.

1. Faites un fork du dépôt et créez une branche dans votre copie.
2. Gardez la modification petite : un sujet par Pull request. Pour un changement important,
   expliquez d'abord l'idée dans une Pull request en brouillon.
3. Lancez `.\gradlew spotlessApply test` (sans le SDK Android :
   `.\gradlew :core:test :desktop:test`).
4. Ouvrez la Pull request vers `main`, en disant ce qui change et comment vous l'avez essayé.

Les essais sous Linux (le son) et sur un Mac (tout) sont particulièrement attendus : voir le
[README](README.md#linux-expérimental).

Quelques règles du projet : Java seulement (pas de Kotlin ni d'AndroidX), le moins de dépendances
possible, `core` sans Swing, JavaSound ni JDBC, et aucune donnée personnelle ni musique protégée
dans les commits. En proposant une contribution, vous acceptez qu'elle soit publiée sous
[licence Apache 2.0](LICENSE).

## English

Pull requests are welcome.

1. Fork the repository and create a branch in your copy.
2. Keep it small: one topic per pull request. For a large change, explain the idea first in a draft
   pull request.
3. Run `.\gradlew spotlessApply test` (without the Android SDK:
   `.\gradlew :core:test :desktop:test`).
4. Open the pull request against `main`, saying what changes and how you tried it.

Reports from Linux (sound) and from a Mac (anything) are especially welcome: see the
[README](README.md#in-english).

Project rules: Java only (no Kotlin, no AndroidX), as few dependencies as possible, `core` free of
Swing, JavaSound and JDBC, and no personal data or copyrighted music in commits. By contributing you
agree that your work is released under the [Apache 2.0 license](LICENSE).
