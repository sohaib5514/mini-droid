# MINO DROID 1.0 — Serveur local sécurisé

Cette version est un premier serveur de test pour le Samsung Galaxy Note9 (Android 10) et l'ESP32 Yellow Display.

## Compilation GitHub Actions

1. Décompresse cette archive.
2. Dans le dépôt GitHub `mini-droid`, remplace les fichiers existants par ceux de cette archive, en conservant exactement les chemins et dossiers, notamment `.github/workflows`.
3. Valide les modifications (Commit changes).
4. Ouvre l'onglet Actions et attends le workflow vert.
5. Dans l'exécution, télécharge l'artefact `MINO-DROID-final`, puis extrais `app-debug.apk`.

## Sur le Note9

1. Installe l'APK.
2. Ouvre MINO DROID Server.
3. Appuie sur « Demarrer la capture d'ecran » et accepte l'autorisation Android.
4. Appuie sur « Activer le controle tactile », puis active le service MINO DROID dans Accessibilite.
5. L'application affiche une cle privee aleatoire. Garde-la secrete : l'ESP32 devra l'envoyer dans l'en-tete HTTP `X-Mino-Token`.

## API locale

Toutes les routes sauf `/health` exigent l'en-tete `X-Mino-Token` :
- `GET /health` : test simple du serveur.
- `GET /status` : etat authentifie.
- `GET /frame` : derniere image JPEG.
- `GET /touch?x=160&y=120` : demande un tap.

Sur le reseau actuel, l'ancienne adresse connue du Note9 etait `192.168.3.117`, mais elle peut changer. Verifie l'adresse Wi-Fi actuelle du telephone.

## Securite et limites

- Cette version ajoute une cle aleatoire et protege la capture et les commandes tactiles.
- Le serveur n'utilise pas HTTPS : utilise-le uniquement sur un Wi-Fi de confiance.
- Ne redirige pas le port 8080 sur Internet et n'expose pas ce serveur directement au reseau public.
- La cle change a chaque lancement de l'application. Il faudra la recopier dans la configuration ESP32.
- La capture d'ecran exige l'autorisation Android et le service Accessibilite doit etre active pour les taps.
- L'application doit rester ouverte au premier plan pour ce prototype.
- Le client ESP32 final n'est pas inclus dans cette version.
