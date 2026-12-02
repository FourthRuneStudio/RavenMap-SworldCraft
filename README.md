# SworldCraft — RavenMap

RavenMap ajoute une mini-carte ronde cerclée de runes, un atlas grand écran avec relief et grille de chunks et des territoires liés au solde RunePurse. Le menu reprend la pierre sombre, les runes cyan et les accents bronze de RuneGuild.

## Installation

Minecraft Java **26.3**, **NeoForge 26.3.0.102**, **Java 25**, **RunePurse 0.1.1**. Place les deux JAR dans `mods/`. En multijoueur, installe-les sur le serveur et chaque client. RuneGuild peut rester installé pour alimenter le même solde avec ses récompenses.

## En jeu

- **M** ou **`/ravenmap`** ouvre la carte. Clique pour sélectionner un chunk, glisse pour déplacer la carte et utilise la molette pour zoomer autour du curseur. Le contour doré indique la sélection.
- Utilise les flèches en haut du menu pour passer d’une dimension visitée à l’autre. Overworld, Nether, End et dimensions de mods sont enregistrés séparément. La carte se remplit en explorant, à raison d’un échantillon de surface par bloc. Les zones de la 0.1.0 restent visibles et gagnent en détail lorsque tu les revisites. Dans les dimensions à plafond, elle échantillonne le terrain près de ta hauteur.
- **B** ouvre le menu pour créer un repère à ta position. Tu peux aussi sélectionner un point sur la carte, le nommer et cliquer sur **Ajouter un repère**. Le petit **>** à côté permet de parcourir les repères. Ils sont visibles sur la carte et la mini-carte de leur dimension.
- Sélectionne un chunk chargé à huit chunks de toi au maximum, dans ta dimension actuelle, puis clique sur **Acheter le chunk**. Les **20 premiers territoires détenus** sont gratuits, toutes dimensions confondues. Les suivants coûtent **100 pièces RunePurse** par défaut. Le menu affiche le prix et demande confirmation avant le débit.
- Tes territoires apparaissent en cyan et ceux des autres en cuivre lorsqu’ils sont proches. Les chunks revendiqués protègent notamment la casse, la pose, l’usage direct de blocs, les dégâts de blocs par explosion et les mouvements de pistons depuis un autre territoire. Un propriétaire peut libérer son chunk sans remboursement.

## Revendiquer plusieurs chunks

Active **Claims** dans la carte. Maintiens le **clic gauche** et passe sur les chunks à revendiquer. Maintiens le **clic droit** pour libérer les tiens. La sélection est envoyée au relâchement, par gestes de 64 chunks maximum. Un geste payant affiche le prix total et demande une seule confirmation. Glisse avec le clic de la molette pour déplacer la carte pendant ce mode.

## Vide astral, guildes et repères

La carte et l’annuaire des guildes partagent le cadre de pierre et de bronze **RAVEN**, avec son titre gravé, ses corbeaux et le médaillon d’Yggdrasil.

- Le ciel étoilé apparaît derrière les zones inexplorées et le vide naturel, dans toutes les dimensions. Le bouton **Grille** affiche le quadrillage des chunks.
- Ouvre **M → Guildes** pour créer une guilde, rejoindre une guilde à adhésion libre ou consulter ses territoires avec **Carte**. Les noms apparaissent sur la carte et au survol des claims. Le bouton **Carte** centre la vue sur un territoire de la guilde.
- Les nouveaux claims d’un membre sont communs à sa guilde. La guilde dispose de **20 claims gratuits partagés**. Au-delà, le membre qui achète paie depuis son RunePurse. Les membres peuvent construire sur les claims communs et seul le chef peut les libérer. Le chef peut dissoudre une guilde une fois ses claims libérés et ses membres partis. Les claims personnels existants restent personnels.
- En jeu, un waypoint dans le champ de vision affiche son nom et sa distance. Les repères restent personnels et associés à leur dimension.

Les territoires sont enregistrés dans la sauvegarde du monde. Les cartes et repères personnels sont enregistrés sur le client dans `ravenmap/`, par monde, joueur et dimension.

## Configuration et compilation

Change `pricePerChunk` dans `config/ravenmap-local.toml` sur le serveur, ou dans la configuration locale en solo.

Avec un JDK 25, lance `./gradlew build` ou `gradlew.bat build` sous Windows. Le JAR est produit dans `build/libs/`.
