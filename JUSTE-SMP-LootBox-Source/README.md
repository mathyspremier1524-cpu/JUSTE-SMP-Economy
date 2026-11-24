# JUSTE-SMP LootBox — code source (v1.0.1 corrigée)

Projet Maven pour Paper 26.3, avec intégration Vault (EssentialsX Economy).

## Commandes
- `/lootbox give <joueur> <citoyen|guerrier|heros|dieux|olympe|all>` (admin)
- `/lootbox shop` (tous les joueurs)
- `/lootbox reload` (admin)

Permission admin : `justesmp.lootbox.admin` (OP par défaut). Alias : `/lb`.

## Compilation
1. JDK 25 + Maven.
2. `mvn clean package` dans le dossier du `pom.xml`.
3. Récupérer `target/JUSTE-SMP-LootBox.jar`.
4. Installer Vault + EssentialsX, puis déposer le JAR dans `plugins/`.

## Fonctionnement
- 5 caisses (Citoyen, Guerrier, Héros, Dieux, Olympe), chacune avec sa clé.
- Clic droit avec la caisse en main : 1 clé assortie + 1 caisse consommées, 1 récompense tirée selon `config.yml`.
- Les clés s'achètent dans `/lootbox shop` avec l'argent EssentialsX (prix dans `config.yml`).
- Objets spéciaux : Épée du Guerrier, Armures Silence/Ward (avec ornements), Bottes d'Hermès (Vitesse 30 + Saut III),
  Foudre de Zeus (50 % de foudre + 10 dégâts), Tête de Méduse (immobilise les mobs regardés),
  Générateurs de mobs (zombie, creeper, golem de fer).
- Les générateurs sont sauvegardés dans `generators.yml`.

## Corrections de la v1.0.1
- Le tirage de la récompense n'est plus fait deux fois (avant : la vérification d'espace portait sur un autre objet).
- Caisse dans la main secondaire : n'efface plus l'objet de la main principale.
- Objets vanilla (diamant, émeraude…) : plus de nom/lore/marquage, ils se cumulent normalement.
- Inventaire plein : l'objet est déposé au sol au lieu d'être perdu (clés, caisses, achats, récompenses).
- Armures Silence/Ward : les ornements sont réellement appliqués.
- Spawner posé : neutralisé côté vanilla (plus de cochons en plus), pose annulée par une protection = non enregistrée.
- Casser un générateur le fait revenir en objet et le retire de `generators.yml`.
- Tâche des générateurs : ne charge plus les chunks, ne supprime plus les données si un monde est déchargé,
  n'agit que si un joueur est proche, compte uniquement les mobs du même type, vérifie l'espace de spawn.
- Tête de Méduse : suppression du Saut 128 (qui faisait au contraire sauter très haut), vérification de la ligne de vue.
- Foudre de Zeus : vrais dégâts attribués au joueur, respecte les protections (PvP/WorldGuard), pas de boucle.
- Boutique : menu identifié par un InventoryHolder (et non par son titre), drag bloqué, paiement vérifié,
  objet affiché non copiable en créatif, solde rafraîchi sans rouvrir le menu.
- Vault : l'économie est cherchée à la demande ; `softdepend: Essentials` pour l'ordre de chargement.
- Textes via Adventure (plus de style italique par défaut), complétion par tabulation, pom : compiler-plugin 3.14.1.
