# Suivi-PPO Android 0.1

## Obtenir l'APK
1. Android Studio : File > Open, choisir le dossier SuiviPPO, attendre la synchronisation Gradle (Internet requis).
2. En cas d'erreur de JDK : Settings > Build Tools > Gradle > Gradle JDK = 17 ou 21. Refuser les mises à niveau proposées.
3. Menu Build > générer les APK. Résultat : app/build/outputs/apk/debug/app-debug.apk
4. Galaxy A35 : copier l'APK sur le téléphone, l'ouvrir et autoriser l'installation.
   Si elle est bloquée : Paramètres > Sécurité et confidentialité > Bloqueur auto (le réactiver ensuite).

## État
Testé (hors Android) : moteur (5 tests), import de Suivi-PPO.xlsx (52 exercices, 16 performances, 4 réglages).
Jamais compilé : écrans, base Room, configuration Gradle.
Non développé : synchronisation Supabase (script SQL seul), IA distante, objectifs, sauvegarde/export,
graphiques, affichage 1RM et volume, réglages par exercice, cycle automatique, ajout de la renfo à une séance.
Attention : un nouvel import écrase les modifications du programme et des réglages.

## GitHub
Mettre le contenu de ce dossier à la racine d’un dépôt privé. L’APK est produit par .github/workflows/apk.yml (onglet Actions).
app/debug.keystore garde la même signature d’une version à l’autre : ne pas le supprimer.
