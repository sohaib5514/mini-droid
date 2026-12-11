# MINO DROID — Mode 1 (Wi-Fi local)

Projet Android minimal destiné au Samsung Galaxy Note9 sous Android 10. Il expose une image JPEG de l'écran en 320×240 sur le réseau local et accepte des taps envoyés par l'ESP32.

## Compilation en ligne avec GitHub Actions

1. Crée un nouveau dépôt GitHub vide, par exemple `mino-droid`.
2. Décompresse ce projet sur ton PC.
3. Envoie tous les fichiers et dossiers du projet à la racine du dépôt (y compris `.github`).
4. Ouvre l'onglet **Actions** du dépôt.
5. Autorise les workflows si GitHub le demande.
6. Lance **Build MINO DROID APK** avec **Run workflow**, ou attends la compilation déclenchée par le push.
7. Ouvre l'exécution terminée, puis télécharge l'artefact **MINO-DROID-debug**.
8. Décompresse l'artefact et installe `app-debug.apk` sur le Note9.

## Utilisation sur le Note9

1. Connecte le Note9 et l'ESP32 au même Wi-Fi.
2. Ouvre MINO DROID Server.
3. Appuie sur **Démarrer la capture d'écran** et accepte l'autorisation Android.
4. Appuie sur **Activer le contrôle tactile**, puis active MINO DROID dans les services d'accessibilité.
5. Laisse l'application ouverte pendant le test.

Routes locales :
- `http://ADRESSE_IP_DU_NOTE9:8080/status`
- `http://ADRESSE_IP_DU_NOTE9:8080/frame`
- `http://ADRESSE_IP_DU_NOTE9:8080/touch?x=160&y=120`

Sur ton réseau actuel, l'adresse indiquée par toi est `192.168.3.117`, donc l'URL de statut est `http://192.168.3.117:8080/status`.

## Important

- Ce projet est un premier serveur local de test, pas encore le client ESP32 final.
- Le flux vidéo est une image JPEG actualisée en continu, pas un flux RustDesk.
- La capture Android demande une autorisation explicite à chaque nouvelle session.
- Le contrôle tactile nécessite l'activation manuelle du service d'accessibilité MINO DROID.
- Le téléphone et l'ESP32 doivent être sur le même réseau Wi-Fi pour ce mode.
- N'expose pas le port 8080 sur Internet et n'utilise ce serveur que sur un réseau de confiance. Le serveur de test n'a pas encore d'authentification.
- L'application doit rester ouverte au premier plan pour cette version de test.
