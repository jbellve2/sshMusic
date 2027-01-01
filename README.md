# sshMusic

[![Llenguatge: Kotlin](https://img.shields.io/badge/Llenguatge-Kotlin-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Plataforma: Android 12+](https://img.shields.io/badge/Plataforma-Android%2012%2B%20(API%2031%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Android Auto](https://img.shields.io/badge/Android%20Auto-compatible-4285F4)](#android-auto)
[![Compilació: Gradle](https://img.shields.io/badge/Compilació-Gradle-02303A?logo=gradle&logoColor=white)](#compilació)
![Versió: 2.2](https://img.shields.io/badge/Versi%C3%B3-2.2-blue)
[![Llicència: MIT](https://img.shields.io/badge/Llicència-MIT-yellow.svg)](LICENSE)

Aplicació Android per connectar-se a un servidor **SSH/SFTP** (amb host, usuari, contrasenya i **port configurable**) i reproduir en *streaming* la música que hi tens guardada (`.mp3`, `.flac`, `.m4a`, `.aac`, `.ogg`, `.opus`, `.wav`, `.mka`…), sense descarregar-la al telèfon.

Feta amb Kotlin, Jetpack Compose, JSch (SSH/SFTP) i Media3/ExoPlayer. Pensada per funcionar a **Android 12 o superior** (`minSdk 31`, `targetSdk 36`).

## Captures de pantalla

| Connexió al servidor | Reproductor al mòbil | Android Auto al cotxe |
| :---: | :---: | :---: |
| ![Pantalla de connexió](images/01-menu.jpg) | ![Explorador de carpetes i reproductor](images/02-reproductorMobil.png) | ![Reproducció a Android Auto](images/03-androidAuto.png) |

## Funcionalitats

- Formulari de connexió amb **servidor, port (22 per defecte), usuari, contrasenya i carpeta remota inicial opcional**.
- Contrasenya xifrada amb **AES-GCM mitjançant Android Keystore** si marques «Recorda la contrasenya». La contrasenya no es desa mai en text pla.
- Verificació de la clau del servidor **TOFU** (*Trust On First Use*): la primera connexió desa l'empremta i, si el servidor en presenta una de diferent, la connexió es rebutja. Les claus es poden esborrar des de la pantalla de connexió.
- Navegació per carpetes SFTP amb:
  - ruta en engrunes clicables i botó per pujar de carpeta;
  - filtre de cerca per nom (ignora majúscules i accents);
  - només carpetes i fitxers d'àudio compatibles (`.mp3`, `.flac`, `.m4a`, `.m4b`, `.mp4`, `.aac`, `.ogg`, `.oga`, `.opus`, `.wav`, `.mka`, `.webm`); els fitxers ocults i la resta de formats no es mostren;
  - botó d'actualitzar i gestió d'errors (permisos, carpeta inexistent, connexió perduda…).
- Reproducció **en streaming per SFTP**: cada lectura obre un canal SFTP independent i comença directament a la posició sol·licitada, de manera que es pot cercar dins la cançó sense descarregar-la sencera.
- **Buffer i còpia en disc** per a connexions fluixes: en segon pla es **descarrega sencera la cançó actual i la següent de la cua** a la carpeta de memòria cau de l'app, fins a **512 MB**, amb esborrat LRU. Tot el que es reprodueix queda desat al disc, de manera que es poden continuar escoltant sense cobertura. El reproductor inferior mostra el percentatge de la cançó que ja és al buffer.
- **Recàrrega manual després d'un error**: quan apareix un error de reproducció (p. ex. «Source error» en quedar-se sense cobertura), el reproductor mostra un botó **«Recarrega»** que torna a connectar la sessió SSH i recarrega la pista a la mateixa posició, sense haver de reiniciar l'app ni desendollar el cotxe. La sessió SSH es conserva encara que falli una reconnexió transitòria.
- **Actualitzacions des de GitHub**: el botó d'actualitzacions (a la capçalera del navegador i a la pantalla de connexió) consulta l'última release publicada al GitHub del projecte, en descarrega automàticament l'APK si és més nova i obre l'instal·lador del sistema. La primera vegada cal permetre la instal·lació d'aplicacions desconegudes per a sshMusic; després n'hi ha prou amb confirmar el diàleg d'Android.
- Cua amb totes les cançons visibles de la carpeta: anterior, següent, pujar/baixar, barra de progrés, pausa i aturada.
- **Reproducció aleatòria**: botó per reproduir a l'atzar totes les cançons de la carpeta actual, incloent les de les subcarpetes. El recorregut SFTP es fa en profunditat i en ordre aleatori: comença a sonar de seguida una cançó del primer lot trobat i, mentre continua recorrent la resta de carpetes en segon pla, acaba d'omplir la cua amb totes les cançons barrejades. Les caràtules (imatge local o, si no n'hi ha, des d'internet) es carreguen en segon pla a mesura que cada cançó passa a sonar i es redueixen de mida per no superar el límit del Binder amb cues grans. Android Auto també ofereix l'opció «Aleatori» dins de cada carpeta.
- **Represa de l'última sessió**: es desa la cua, la cançó actual i la posició de reproducció. En tornar a obrir l'app (o el cotxe) i connectar-se al mateix servidor, la mateixa cançó queda preparada i en pausa al punt exacte on s'havia quedat, a punt per continuar amb el botó de reproduir. Si la cançó havia arribat al final, es reprèn des del principi.
- La cançó que s'està reproduint queda **ressaltada** al llistat.
- Mostra la **caràtula** de la carpeta (Cover/folder/front/albumart...) quan les cançons no tenen imatge incrustada.
- **Reproducció en segon pla** amb un servei en primer pla (`MediaLibraryService` / `MediaSessionService`): continua sonant amb la pantalla apagada i apareix a la notificació i als controls multimèdia del sistema.
- **Android Auto**: l'app apareix a la pantalla de mitjans del cotxe. Des del cotxe es poden navegar les mateixes carpetes SFTP i reproduir-ne les cançons (amb la cua de la carpeta); els controls del volant i de la pantalla funcionen gràcies a la `MediaLibrarySession`. Si la contrasenya està desada, el servei es pot connectar sol en arrencar des d'Android Auto.
- Títol i artista extrets del nom del fitxer (`Artista - Títol.mp3`).
- Tema clar/fosc amb la paleta de marca de l'app.

## Instal·lació ràpida

L'APK recomanat ja compilat és a l'arrel del projecte:

```
sshMusic.apk
```

És la versió **release** optimitzada amb R8 (uns **3,9 MB**, en lloc dels ~63 MB de la de depuració), signada amb la mateixa clau de depuració per poder instal·lar-se com a actualització de les versions anteriors. No és per publicar a Google Play.

També es pot generar amb `.\gradlew.bat :app:assembleRelease` (`app/build/outputs/apk/release/app-release.apk`). L'APK de depuració (`app/build/outputs/apk/debug/app-debug.apk`) continua sent molt més gran i triga més a instal·lar-se.

Per instal·lar-lo en un Android 12+:

1. Copia l'APK al telèfon i obre'l (cal permetre la instal·lació d'aplicacions de fonts desconegudes).
2. O bé, amb el telèfon connectat per USB i la depuració USB activada:

```powershell
adb install -r sshMusic.apk
```

Si el telèfon mostra **«No s'ha instal·lat l'aplicació»**:

- Comprova que hi hagi prou espai lliure: la memòria cau de les cançons pot arribar a ocupar 512 MB. Allibera espai o esborra les dades de sshMusic (perdràs la contrasenya desada).
- Amb `adb install -r sshMusic.apk` veuràs el motiu exacte (`INSTALL_FAILED_...`). Si és `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, desinstal·la abans la versió anterior i torna a instal·lar.
- Si Google Play Protect bloqueja la instal·lació, tria **«Instal·la igualment»** o desactiva temporalment l'anàlisi d'apps.

## Ús

1. Obre **sshMusic**.
2. Introdueix el **servidor** (nom o IP), el **port** (per defecte 22), l'**usuari** i la **contrasenya**.
   - Opcionalment, indica una **carpeta remota** inicial, p. ex. `/home/usuari/Música` o `/mnt/musica`. Si la deixes buida, s'obre la carpeta inicial de l'usuari.
3. Prem **Connecta**.
4. Navega fins a la carpeta que contingui les cançons i toca'n una per començar a reproduir.
   - El botó de cerca filtra carpetes i cançons dins de la carpeta actual.
   - El reproductor inferior permet pausar, passar de pista, cercar dins de la cançó i aturar.
   - Amb el botó de desconnectar (a dalt a la dreta) es tanca la sessió SSH i s'atura la reproducció.
5. Per aturar la reproducció sense desconnectar, fes servir la «X» del reproductor inferior.

### Android Auto

> **Important per a APKs instal·lats fora de Google Play (com aquest):** Android Auto només mostra apps de mitjans instal·lades manualment si tens activada l'opció **«Fonts desconegudes»** (*Unknown sources*) de la configuració de desenvolupador. Si no està activada, l'app funciona al telèfon però no apareix al cotxe. **Aquesta és la causa més habitual quan l'app no surt al cotxe** i s'ha de fer un sol cop (es pot desactivar en actualitzar Android Auto).

Passos per activar les **fonts desconegudes** (provat amb Android Auto 18.2.664664):

1. Al telèfon, obre la configuració d'**Android Auto** → **«Veure més»** / **«Quant a»** → toca **Versió** unes 10 vegades fins que aparegui el missatge de mode desenvolupador.
2. Torna enrere, obre el menú **⋮** → **Configuració per a desenvolupadors** → activa **Fonts desconegudes**.
3. Comprova-ho a **Personalitza el llançador** (*Customize launcher*): **sshMusic** ja hi ha d'aparèixer; marca'l si no ho està.
4. Força la detenció d'Android Auto (Configuració → Aplicacions → Android Auto → Força la detenció), reconnecta el telèfon al cotxe (per cable o sense fil) i obre la pantalla de **mitjans** del cotxe.
5. Tria **sshMusic** a la llista d'apps de mitjans, navega per les carpetes SFTP i tria una cançó. La reproducció continua amb els controls del cotxe i del volant.

Notes:

- Cada actualització d'Android Auto pot desactivar el mode desenvolupador i tornar a amagar «Fonts desconegudes»: si l'app desapareix després d'una actualització, repeteix els passos 1 i 2.
- Android Auto 18.0 tenia una cursa interna que feia desaparèixer les apps de mitjans instal·lades manualment en algunes sessions (aproximadament 3 de cada 4); reconnectar o forçar la detenció d'Android Auto ho sol resoldre. Si passa sovint, una alternativa és instal·lar l'APK amb una eina que registri el Play Store com a instal·lador (p. ex. KingInstaller): llavors Android Auto l'accepta sense dependre de «Fonts desconegudes».
- Perquè funcioni sense haver d'obrir abans l'app al telèfon, cal que hagis connectat alguna vegada amb **«Recorda la contrasenya»** marcat: el servei de reproducció recupera la configuració desada i es connecta sol. Si no hi ha cap sessió ni contrasenya desada, Android Auto mostrarà la biblioteca buida fins que connectis des de l'app.
- Diagnòstic: `adb logcat -s SshMusicAuto` mostra les connexions acceptades o rebutjades (p. ex. `com.google.android.projection.gearhead`), i `adb logcat -s CAR.VALIDATOR` mostra si Android Auto rebutja el paquet.

### Servidor SSH necessari

Al servidor hi ha d'haver un dimoni SSH amb el subsistema **SFTP** actiu (és el cas habitual a OpenSSH). L'autenticació suportada és per **contrasenya** (o *keyboard-interactive* si el servidor ho permet).

## Seguretat i privadesa

- **Contrasenya**: xifrada amb una clau AES de 256 bits generada i custodiada per l'Android Keystore. Si desmarques «Recorda la contrasenya», s'esborra del dispositiu.
- **Clau del servidor**: es desa l'empremta de la clau pública a `ssh_music_known_hosts`. Si canvia, l'app mostra un error i no es connecta. Pots esborrar les claus desades des de la pantalla de connexió (botó «Esborra les claus de servidor desades»).
- **Còpies de seguretat**: desactivades (`android:allowBackup="false"`, `dataExtractionRules` i `fullBackupContent` sense cap domini inclòs) perquè les dades de connexió no surtin del dispositiu.
- **Servei de reproducció exportat només per a Android Auto**: el servei s'ha d'exportar perquè Android Auto (una altra app) s'hi pugui enllaçar, però el callback `onConnect` només accepta la mateixa app, els controladors de confiança del sistema i les apps d'Android Auto / Assistència / Gemini (`com.google.android.projection.gearhead`, `com.google.android.googlequicksearchbox`, `com.google.android.carassistant` i `com.google.android.apps.bard`). La resta de connexions es rebutgen.
- **Àudio i buffer**: les cançons es llegeixen per SFTP a mesura que sonen i els trossos descarregats es desen en una còpia temporal dins de la carpeta de memòria cau de l'app (`cacheDir/media_cache`, màxim 512 MB, esborrat LRU). Aquesta còpia no conté cap credencial, el sistema la pot esborrar quan necessiti espai i no s'inclou a les còpies de seguretat. Si un fitxer remot canvia amb el mateix nom, es pot reproduir la versió desada fins que surti de la còpia.
- **Actualitzacions**: l'app només es connecta a l'API pública de GitHub (`api.github.com`) i a l'enllaç de descàrrega de l'APK de l'última release; no envia cap dada personal. Els APK descarregats es guarden temporalment a `cacheDir/updates`, es comprova que el paquet sigui `vicent.Bellver.sshmusic` i es comparteixen amb l'instal·lador del sistema mitjançant un `FileProvider` restringit a aquesta carpeta. Cal el permís `REQUEST_INSTALL_PACKAGES`, que l'usuari autoritza des de la configuració d'Android.
- L'empremta de la clau del servidor es mostra al diàleg de desconnexió.

## Arquitectura del projecte

```
app/src/main/java/vicent/Bellver/sshmusic/
├── MainActivity.kt                 # Activitat única + navegació Compose
├── SshMusicApplication.kt          # Manté SshManager (sessió compartida)
├── data/SettingsStore.kt           # Preferències + xifrat de contrasenya + claus TOFU
├── ssh/
│   ├── SshManager.kt               # Sessió JSch, SFTP, reconnexió, errors en català
│   ├── TofuHostKeyRepository.kt    # Verificació de clau del servidor
│   └── RemoteModels.kt             # Models i utilitats de rutes/filtre
├── playback/
│   ├── PlaybackService.kt          # MediaLibraryService + ExoPlayer en primer pla
│   ├── AutoLibraryCallback.kt      # Biblioteca navegable per a Android Auto
│   ├── MediaCache.kt               # Còpia en disc (LRU, 512 MB) i descàrrega anticipada
│   ├── SftpDataSource.kt           # Font de dades Media3 que llegeix per SFTP
│   └── TrackMetadata.kt            # Artista/títol i URI sshmusic://
├── update/
│   ├── GitHubUpdater.kt            # Consulta l'última release de GitHub i baixa l'APK
│   ├── UpdateUiState.kt            # Estats del diàleg d'actualització
│   └── VersionUtils.kt             # Comparació de versions
└── ui/
    ├── MainViewModel.kt            # Estat de connexió, navegació, reproductor i actualitzacions
    ├── screens/ConnectScreen.kt    # Pantalla de connexió
    ├── screens/BrowserScreen.kt    # Explorador de carpetes i cua
    ├── components/MiniPlayer.kt    # Reproductor inferior
    ├── components/UpdateDialog.kt  # Diàleg de comprovació, descàrrega i instal·lació
    └── theme/                      # Tema Material 3
```

- **JSch** (`com.github.mwiede:jsch`): SSH i SFTP.
- **Media3 ExoPlayer + MediaLibrarySession**: reproducció, cua, audio focus, notificació, segon pla i biblioteca per a Android Auto.
- **SftpDataSource**: implementa `DataSource` de Media3. ExoPlayer demana una posició i una mida, i la font obre un `ChannelSftp` nou amb `get(path, monitor, offset)`.
- **CacheDataSource + SimpleCache**: embolcalla `SftpDataSource` per desar al disc el que es descarrega; el servei descarrega anticipadament sencers la pista actual i la següent amb `CacheWriter`, i `DefaultLoadErrorHandlingPolicy` reintenta fins a 10 vegades amb esperes de fins a 5 s si cau la connexió.
- **Actualitzacions**: `GitHubUpdater` consulta `https://api.github.com/repos/jbellve2/sshMusic/releases/latest`, compara el `tag_name` amb `versionName`, descarrega l'asset `.apk` i l'obre amb `FileProvider` + `ACTION_VIEW` perquè l'instal·lador del sistema demani confirmació.
- **Android Auto**: `MediaLibraryService` amb els filtres `androidx.media3.session.MediaLibraryService` i `android.media.browse.MediaBrowserService`, `res/xml/automotive_app_desc.xml` declarat amb la metadada `com.google.android.gms.car.application`, icona d'atribució (`androidx.car.app.TintableAttributionIcon`) i color d'accent (`com.google.android.gms.car.application.theme`). Els registres de diagnòstic surten amb l'etiqueta `SshMusicAuto`.

## Compilació

Requisits: JDK 17 o superior (provat amb JDK 21) i l'SDK d'Android amb la plataforma 36.1.

### Amb Android Studio (Gradle > build)

1. Obre la carpeta del projecte a Android Studio (**File → Open**).
2. Espera que Gradle faci la sincronització inicial.
3. Al menú, fes **Build → Build App Bundle(s) / APK(s) → Build APK(s)**. Quan acabi, clica **«locate»** a l'avís per obrir la carpeta de sortida.
   - Alternativa des del panell **Gradle** (a la dreta): desplega **sshMusic → app → Tasks → build** i executa **assembleRelease** (APK optimitzat, el recomanat) o **assembleDebug**.
4. L'APK queda a:
   - release: `app/build/outputs/apk/release/app-release.apk` (la tasca `assembleRelease` el signa amb la clau de depuració per poder-lo instal·lar directament);
   - debug: `app/build/outputs/apk/debug/app-debug.apk`.

També pots executar-lo directament en un dispositiu o emulador Android 12+ amb el botó **Run** (▶).

### Des de la línia d'ordres (Gradle Wrapper)

```powershell
# Windows: APK recomanat (release optimitzat, ~3,9 MB)
.\gradlew.bat :app:assembleRelease

# Linux / macOS
./gradlew :app:assembleRelease
```

Per desenvolupament també hi ha `:app:assembleDebug` (APK més gran, sense R8).

Tests unitaris (rutes remotes, filtre i parseig de noms):

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Lint (0 errors exigits):

```powershell
.\gradlew.bat :app:lintDebug
```

## Limitacions conegudes

- Només es reprodueixen els formats d'àudio que Media3/ExoPlayer suporta de sèrie (`.mp3`, `.flac`, `.m4a`, `.m4b`, `.mp4`, `.aac`, `.ogg`, `.oga`, `.opus`, `.wav`, `.mka`, `.webm`); formats com `.wma`, `.ape`, `.aiff` o `.dsf` no es mostren.
- Només autenticació per contrasenya (no s'ha implementat clau privada ni agent SSH).
- La cua i el punt de reproducció no es conserven en tancar l'app.
- Els enllaços simbòlics es resolen en llegir la carpeta; els fitxers ocults (començats per `.`) no es mostren.
- Si el servidor canvia de clau, cal esborrar les claus desades manualment abans de tornar a connectar.
- La descàrrega anticipada cobreix la cançó actual i la següent de la cua; si la cobertura es perd abans que s'acabin de descarregar (cançons molt llargues o xarxa molt lenta), caldrà prémer «Recarrega» quan torni la connexió.
- La cerca per veu d'Android Auto no està implementada: es navega per carpetes i es reprodueix des de la biblioteca.
- L'actualització des de GitHub requereix que la release `latest` tingui un APK adjunt i que l'usuari confirmi la instal·lació al diàleg del sistema; a més, l'APK nou ha d'estar signat amb la mateixa clau que l'instal·lat. L'API de GitHub sense autenticar permet 60 consultes per hora i IP.
- Les apps instal·lades fora de Google Play depenen de l'opció «Fonts desconegudes» d'Android Auto i de la validació d'apps del sistema; Android Auto 18.x pot amagar-les temporalment per una cursa interna (vegeu la secció d'Android Auto).
- S'ha provat en un cotxe real amb Android Auto 18.2.664664 (cal activar «Fonts desconegudes» perquè l'app aparegui); no s'ha provat en emulador ni en altres versions d'Android Auto.

## Llicència

Aquest projecte es distribueix sota la llicència **MIT**. Consulta el fitxer [`LICENSE`](LICENSE).

Copyright (c) 2026 Vicent Bellver.

## Repositori

Codi font: <https://github.com/jbellve2/sshMusic>
