# MINO DROID 1.2 — serveur direct Note9 → ESP32

Cette version conserve la capture Android MediaProjection et le serveur HTTP local. Elle corrige la conversion des images : les pixels RGBA sont maintenant lus ligne par ligne en tenant compte de `rowStride` et `pixelStride`, au lieu de supposer que le buffer contient le padding complet de toutes les lignes. Cela évite une erreur de copie du buffer qui pouvait empêcher la génération des JPEG.

> Important : RustDesk n'est pas intégré dans cette version. Son moteur est un projet distinct et ne peut pas être remplacé par une simple dépendance Gradle. Cette version utilise l'autorisation officielle de capture d'écran Android.

## Construire l'APK avec GitHub Actions

1. Décompresse l'archive.
2. Dans le dépôt GitHub `sohaib5514/mini-droid`, remplace les fichiers du dépôt par ceux de cette archive, en conservant les dossiers cachés comme `.github`.
3. Fais un commit sur la branche `main`.
4. Ouvre **Actions** et attends que `MINO DROID V2` soit terminé en vert.
5. Télécharge l'artefact `MINO-DROID-V2`, puis récupère `app-debug.apk`.

## Installation sur le Note9

1. Installe l'APK (version 1.2). Si Android refuse une mise à jour à cause de la signature, désinstalle l'ancienne version puis installe la nouvelle. La désinstallation peut effacer le token enregistré.
2. Ouvre MINO DROID Server.
3. Note le token affiché dans l'application.
4. Appuie sur **Démarrer la capture d'écran** et accepte la fenêtre Android de partage d'écran.
5. Garde l'application ouverte pendant le test.
6. Active **MINO DROID** dans les paramètres Accessibilité pour autoriser les taps venant de l'ESP32.

## Vérifier la capture

Depuis PowerShell sur le même Wi-Fi, remplace l'adresse IP et le token par ceux affichés/configurés actuellement :

```powershell
$token = Read-Host "Token MINO DROID"
Invoke-WebRequest "http://IP_DU_NOTE9:8080/diagnostics" -Headers @{"X-Mino-Token"=$token} -UseBasicParsing
```

Valeurs attendues après une capture fonctionnelle : `capture=RUNNING`, `frames` supérieur à zéro, `frameReady=True`.

Pour récupérer une image :

```powershell
Invoke-WebRequest "http://IP_DU_NOTE9:8080/frame" -Headers @{"X-Mino-Token"=$token} -UseBasicParsing -OutFile "$env:TEMP\mino-frame.jpg"
```

## API

Toutes les routes sauf `/health` exigent l'en-tête `X-Mino-Token` :
- `GET /health` : test simple du serveur.
- `GET /status` : test d'authentification.
- `GET /diagnostics` : état de capture, nombre d'images, taille de la dernière image et dernière erreur.
- `GET /frame` : dernière image JPEG (320 × 240).
- `GET /touch?x=160&y=120` : demande un tap via le service Accessibilité.

## Sécurité et limites

- Capture d'écran Android soumise à une autorisation explicite à chaque nouvelle session.
- Les taps exigent l'activation du service Accessibilité MINO DROID.
- Le serveur utilise HTTP sans chiffrement : reste sur un réseau Wi-Fi de confiance. Ne redirige pas le port 8080 vers Internet.
- Pour un accès hors du domicile, utiliser un VPN privé (par exemple WireGuard/Tailscale), pas une exposition directe du port.
- Le client ESP32 n'est pas inclus dans cette archive ; il doit utiliser le même token et les routes ci-dessus.
- La compilation GitHub Actions doit réussir et l'APK doit être testé sur le Note9 : aucune compilation distante ni validation sur appareil n'a été effectuée lors de la préparation de cette archive.
