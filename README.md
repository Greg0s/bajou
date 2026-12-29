# Magicwand

Application Android pour trier, ranger et alléger ses photos et vidéos, sans perdre leur date ni leur lieu.

Pour l'instant, le dépôt contient une **application d'essai**. Elle compresse des copies, sans jamais toucher aux originaux, et mesure le poids, la fidélité, la durée et les métadonnées conservées.

- `core` : code sans dépendance Android. Remplacement de l'image dans un JPEG, mesure de fidélité, débit vidéo.
- `app` : application d'essai (Compose, Media3).

```bash
./gradlew :core:test                 # tests rapides
./gradlew :app:assembleRelease       # APK optimisé, à utiliser pour mesurer des durées
```

Tests sur appareil ou émulateur : installer les deux APK de debug avec `adb install -g`, puis
`adb shell am instrument -w fr.magicwand.essai.test/androidx.test.runner.AndroidJUnitRunner`.

La clé `app/essai.keystore` ne sert qu'aux versions d'essai. La clé du Play Store ne doit jamais être ajoutée au dépôt.
