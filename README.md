# JUSTE-SMP LootBox 1.1.0

Plugin Paper 26.3 (Java 25) : caisses posées au sol, clés, boutique et objets spéciaux.

## Compiler
1. Installe Java 25 et Maven.
2. Dans ce dossier : `mvn package` (ajoute `-U` si Maven garde un ancien échec en cache).
3. Le plugin est dans `target/JUSTE-SMP-LootBox-1.1.0.jar`.

## Installer
- Mets le JAR dans `plugins/`, avec **Vault** et **EssentialsX** (pour l'argent).
- Pack de ressources : `JUSTE-SMP-LootBox-ResourcePack-1_1_0.zip` (optionnel, voir son LISEZ-MOI).

## Utiliser
- `/lootbox give <joueur> <niveau|all> [caisse|cle]` : donne caisse(s) et/ou clé(s) (admin).
- Pose une caisse au sol. Clic droit avec la clé du même niveau en main : le menu défile
  et s'arrête sur ta récompense. Clic droit sans clé : aperçu des récompenses et des chances.
- `/lootbox shop` : boutique de clés. `/lootbox reload` : recharge `config.yml`.
- Casser une caisse : seulement son poseur ou un admin (elle retourne dans l'inventaire).
- Réglages (Zeus, Hermès, générateurs, caisse consommée ou non) : `config.yml`.
