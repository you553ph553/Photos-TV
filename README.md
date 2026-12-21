# PhotoCast

Application Android et Google TV de partage privé de photos et vidéos en **Wi-Fi local uniquement** : aucun cloud, aucun compte, aucune publicité, aucun suivi.

## État actuel : Étape 1 / 6

Structure multi-modules prête et compilable :

- **`:phone`** (`com.photocast.phone`, `minSdk 26`) : application téléphone Material 3 (futur serveur HTTPS local et sélecteur d'albums).
- **`:tv`** (`com.photocast.tv`, `minSdk 26`) : application Google TV / Android TV (Compose for TV, navigation D-pad, `LEANBACK_LAUNCHER`, bannière).
- **`:shared`** (`com.photocast.shared`, `minSdk 26`) : constantes partagées (`_photocast._tcp.`, limites) et gestionnaire de cache temporaire dédié `cacheDir/photocast_tmp` avec purge automatique et tests unitaires.
- **`:app`** : module hôte d'aperçu pour l'environnement Android.

## Emplacements des icônes et bannière à remplacer

- **Icône téléphone (512×512 PNG)** : `phone/src/main/res/drawable-nodpi/icon.png`
- **Icône TV (512×512 PNG)** : `tv/src/main/res/drawable-nodpi/icon.png`
- **Bannière Android TV (320×180 PNG)** : `tv/src/main/res/drawable-xhdpi/banner.png`

Les icônes adaptatives (`ic_launcher_foreground.xml`) pointent directement vers ces fichiers.

## Compilation locale

```bash
./gradlew :shared:testDebugUnitTest
./gradlew :phone:assembleDebug :tv:assembleDebug
```

Les APK générés se trouvent dans :
- `phone/build/outputs/apk/debug/phone-debug.apk`
- `tv/build/outputs/apk/debug/tv-debug.apk`

## GitHub Actions & Releases

Le workflow `.github/workflows/build-apks.yml` :
1. Lance les tests unitaires `:shared:testDebugUnitTest`.
2. Compile `:phone:assembleDebug` et `:tv:assembleDebug`.
3. Publie les deux APK en artefacts à chaque push / PR.
4. Publie automatiquement les APK dans **GitHub Releases** lors d'un push de tag `v*` (ex. `v0.1.0`) ou via un lancement manuel (`workflow_dispatch`). Aucune clé secrète n'est stockée dans le dépôt.

## Sécurité et fichiers temporaires

- `android:allowBackup="false"` sur les deux applications.
- Aucun SDK cloud, Firebase, analytics ou publicité dans `:phone`, `:tv` et `:shared`.
- Tout fichier temporaire est confiné dans `cacheDir/photocast_tmp`, purgé immédiatement au démarrage, à la fermeture (`:phone` uniquement lorsque l'activité se ferme réellement, pas écran éteint) et dès que l'application TV quitte l'écran (`onStop`).

## Étapes prévues

1. Structure du projet et compilation des deux APK *(terminée)*
2. Découverte mDNS et appairage par code à 6 chiffres (J-PAKE)
3. Serveur local HTTPS et grille de photos
4. Vidéos, albums, dates, favoris, recherche
5. Diaporama et musique
6. Écran éteint, tests de sécurité, README complet
