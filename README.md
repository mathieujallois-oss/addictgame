# PRISMA

Jeu d'action roguelite à cartes vivantes pour Android, en Kotlin, sans dépendance externe.

## Le jeu

- Arène d'action en portrait : glisser pour bouger, tir automatique, dash.
- Main de 3 cartes vivantes, énergie, deck qui se construit pendant la partie.
- 12 cartes : Nova, Foudre, Gel, Météores, Vortex, Soin, Bouclier, Furie, Dash spectral, Étoile, Magnéto, Clone.
- Combos, fièvre, gemmes d'expérience, niveaux avec choix de cartes ou d'améliorations.
- Ennemis variés, élites et boss périodiques.
- Éclats permanents et améliorations entre les parties.
- Boucle musicale chiptune originale et entêtante, impact clair quand un ennemi est touché, choc grave différent quand le joueur encaisse, vibrations, particules, secousses et effets de lumière.
- Boutons au libellé automatiquement ajusté à leur largeur, sans texte qui dépasse.

## Build

GitHub Actions compile l'APK debug à chaque push sur `main` et le publie dans les artifacts (`Prisma-v1.2.1-APK`). Signature stable dès la v1.0 pour installer les mises à jour par-dessus.

Version 1.2.1 (`versionCode` 4), package `com.prisma.game`.
