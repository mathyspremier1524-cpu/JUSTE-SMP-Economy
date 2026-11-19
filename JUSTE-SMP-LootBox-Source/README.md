# JUSTE-SMP LootBox — code source

Projet Maven pour Paper 26.3, avec intégration Vault (EssentialsX Economy).

## Commandes
- `/lootbox give <joueur> <citoyen|guerrier|heros|dieux|olympe|all>`
- `/lootbox shop`
- `/lootbox reload`

Permission admin : `justesmp.lootbox.admin` (OP par défaut).

## Compilation
1. Installer un JDK compatible avec Java 25 et Maven.
2. Ouvrir un terminal dans le dossier contenant `pom.xml`.
3. Lancer `mvn clean package`.
4. Récupérer `target/JUSTE-SMP-LootBox.jar`.
5. Installer Vault et EssentialsX, puis déposer le JAR dans `plugins/`.

## Utilisation
Les caisses sont des objets à tenir en main : clic droit avec la caisse, puis une clé de même catégorie est consommée et une récompense est tirée.
La boutique s'ouvre avec `/lootbox shop` afin de ne pas écraser la commande `/shop` déjà utilisée par d'autres plugins.

Les générateurs sont des objets personnalisés JUSTE-SMP. En les posant, ils enregistrent un générateur de mobs à cet emplacement. Les emplacements sont sauvegardés dans `generators.yml`.

## Important
Ce ZIP contient le **code source**, pas un JAR compilé. Le projet est fourni pour Paper 26.3, mais la compilation doit être testée sur la version exacte de l'API disponible sur votre hébergeur. Les modèles 3D/textures définitifs sont dans un pack de ressources séparé, non inclus ici.
