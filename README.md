# PRISMA

Jeu d'action roguelite à cartes vivantes pour Android, en Kotlin, sans dépendance externe.

## Le jeu

- Arène d'action en portrait : glisser pour bouger, tir automatique, dash.
- Main de 3 cartes vivantes, énergie, deck qui se construit pendant la partie.
- 12 cartes : Nova, Foudre, Gel, Météores, Vortex, Soin, Bouclier, Furie, Dash spectral, Étoile, Magnéto, Clone.
- Combos, fièvre, gemmes d'expérience, niveaux avec choix de cartes ou d'améliorations.
- Ennemis variés, élites et boss périodiques.
- Éclats permanents et améliorations entre les parties.
- Sons, vibrations, particules, secousses et effets de lumière.

## Build

GitHub Actions compile l'APK debug à chaque push sur `main` et le publie dans les artifacts (`Prisma-v1.0-APK`). Signature stable dès la v1.0 pour installer les mises à jour par-dessus.

Version 1.0 (`versionCode` 1), package `com.prisma.game`.
