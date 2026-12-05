JUSTE-SMP-WorldSwitch 2.0.1

Fonctions :
- /setlobby : enregistre le point exact où se trouve l'administrateur.
- /lobby : téléporte au point enregistré.
- /survie : cherche une position sûre aléatoire dans le monde nommé "survie",
  dans un rayon de 5 000 blocs autour du spawn du monde.

Installation :
1. Le fichier final du plugin sera target/JUSTE-SMP-WorldSwitch-2.0.1.jar
2. Dépose ce JAR dans le dossier plugins du serveur.
3. Redémarre complètement le serveur.
4. Dans le lobby, place-toi au point voulu et tape /setlobby.
5. Teste /lobby puis /survie.

Compilation :
- Nécessite Java 25 et Maven.
- Dans le dossier du projet, exécuter : mvn package

Important :
Ce ZIP contient le projet source, pas le JAR compilé. Le JAR doit être généré
avec Maven et la dépendance Paper 26.3.build.263-stable. Ne supprime pas d'ancien
fichier de plugin avant d'avoir testé cette version.
