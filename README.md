# PRISMA

Jeu d'action roguelite à cartes vivantes pour Android, en Kotlin, sans dépendance externe.

## Le jeu

- Arène d'action en portrait : glisser pour bouger, tir automatique, dash.
- Main de 3 cartes vivantes, énergie, deck qui se construit pendant la partie.
- 12 cartes : Nova, Foudre, Gel, Météores, Vortex, Soin, Bouclier, Furie, Dash spectral, Étoile, Magnéto, Clone.
- Combos, fièvre, gemmes d'expérience, niveaux avec choix de cartes ou d'améliorations.
- Ennemis variés, élites et boss périodiques.
- Éclats permanents et améliorations entre les parties.
- Boucle musicale chiptune originale et entêtante à plein niveau, arpège de départ au toucher de JOUER, impact clair et fort quand un ennemi est touché, choc grave différent quand le joueur encaisse, vibrations, particules, secousses et effets de lumière. Version affichée en bas du menu.
- Boutons au libellé automatiquement ajusté à leur largeur, sans texte qui dépasse.
- v1.5 performance et stabilité : correction du force close quand le boss appelait des renforts (ajout d'ennemis pendant l'itération de la liste), musique et effets synthétisés hors fil principal et mis en cache, plafonds d'entités (ennemis, projectiles, particules, gemmes), collisions en distances au carré, séparation des ennemis une image sur deux, objets de dessin réutilisés, moins d'allocations par image.

## Build

GitHub Actions compile l'APK debug à chaque push sur `main` et le publie dans les artifacts (`Prisma-v1.5-APK`). Signature stable dès la v1.0 pour installer les mises à jour par-dessus.

Version 1.5 (`versionCode` 7), package `com.prisma.game`.
