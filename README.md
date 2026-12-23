# sshMusic

Aplicació Android per connectar-se a un servidor **SSH/SFTP** (amb host, usuari, contrasenya i **port configurable**) i reproduir en *streaming* la música **.mp3** que hi tens guardada, sense descarregar-la al telèfon.

Feta amb Kotlin, Jetpack Compose, JSch (SSH/SFTP) i Media3/ExoPlayer. Pensada per funcionar a **Android 12 o superior** (`minSdk 31`, `targetSdk 36`).

## Funcionalitats

- Formulari de connexió amb **servidor, port (22 per defecte), usuari, contrasenya i carpeta remota inicial opcional**.
- Contrasenya xifrada amb **AES-GCM mitjançant Android Keystore** si marques «Recorda la contrasenya». La contrasenya no es desa mai en text pla.
- Verificació de la clau del servidor **TOFU** (*Trust On First Use*): la primera connexió desa l'empremta i, si el servidor en presenta una de diferent, la connexió es rebutja. Les claus es poden esborrar des de la pantalla de connexió.
- Navegació per carpetes SFTP amb:
  - ruta en engrunes clicables i botó per pujar de carpeta;
  - filtre de cerca per nom (ignora majúscules i accents);
  - només carpetes i fitxers `.mp3` (els fitxers ocults i altres formats no es mostren);
  - botó d'actualitzar i gestió d'errors (permisos, carpeta inexistent, connexió perduda…).
- Reproducció **en streaming per SFTP**: cada lectura obre un canal SFTP independent i comença directament a la posició sol·licitada, de manera que es pot cercar dins del MP3 sense descarregar-lo sencer.
- **Buffer i còpia en disc** per a connexions fluixes: ExoPlayer descarrega fins a **2 minuts per endavant** de la cançó actual i desa al disc (carpeta de memòria cau de l'app, fins a **512 MB**, amb esborrat LRU) tot el que ja ha llegit. Si es perd la cobertura, la reproducció continua des del buffer; els trossos ja desats es poden tornar a reproduir sense xarxa. El reproductor inferior mostra el percentatge de la cançó que ja és al buffer.
- Cua amb tots els MP3 visibles de la carpeta: anterior, següent, pujar/baixar, barra de progrés, pausa i aturada.
- **Reproducció en segon pla** amb un servei en primer pla (`MediaLibraryService` / `MediaSessionService`): continua sonant amb la pantalla apagada i apareix a la notificació i als controls multimèdia del sistema.
- **Android Auto**: l'app apareix a la pantalla de mitjans del cotxe. Des del cotxe es poden navegar les mateixes carpetes SFTP i reproduir-ne els MP3 (amb la cua de la carpeta); els controls del volant i de la pantalla funcionen gràcies a la `MediaLibrarySession`. Si la contrasenya està desada, el servei es pot connectar sol en arrencar des d'Android Auto.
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
4. Navega fins a la carpeta que contingui els `.mp3` i toca'n un per començar a reproduir.
   - El botó de cerca filtra carpetes i MP3 dins de la carpeta actual.
   - El reproductor inferior permet pausar, passar de pista, cercar dins de la cançó i aturar.
   - Amb el botó de desconnectar (a dalt a la dreta) es tanca la sessió SSH i s'atura la reproducció.
5. Per aturar la reproducció sense desconnectar, fes servir la «X» del reproductor inferior.

### Android Auto

> **Important per a APKs instal·lats fora de Google Play (com aquest):** Android Auto només mostra apps de mitjans instal·lades manualment si tens activada l'opció **«Fonts desconegudes»** (*Unknown sources*) de la configuració de desenvolupador. Si no està activada, l'app funciona al telèfon però no apareix al cotxe.

1. Al telèfon, obre la configuració d'**Android Auto** → **Veure més** (o la secció «Quant a») i toca **Versió** 10 vegades fins que s'activi el mode desenvolupador.
2. Torna enrere, obre el menú **⋮** → **Configuració per a desenvolupadors** i activa **Fonts desconegudes**.
3. Opcionalment, a **Personalitza el llançador** (*Customize launcher*) comprova que **sshMusic** està marcat.
4. Força la detenció d'Android Auto (Configuració → Aplicacions → Android Auto → Força la detenció), reconnecta el telèfon al cotxe (per cable o sense fil) i obre la pantalla de **mitjans** del cotxe.
5. Tria **sshMusic** a la llista d'apps de mitjans, navega per les carpetes SFTP i tria un MP3. La reproducció continua amb els controls del cotxe i del volant.

Notes:

- Cada actualització d'Android Auto pot desactivar el mode desenvolupador i tornar a amagar «Fonts desconegudes»: si l'app desapareix després d'una actualització, torna a activar-ho.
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
- **Àudio i buffer**: els MP3 es llegeixen per SFTP a mesura que sonen i els trossos descarregats es desen en una còpia temporal dins de la carpeta de memòria cau de l'app (`cacheDir/media_cache`, màxim 512 MB, esborrat LRU). Aquesta còpia no conté cap credencial, el sistema la pot esborrar quan necessiti espai i no s'inclou a les còpies de seguretat. Si un fitxer remot canvia amb el mateix nom, es pot reproduir la versió desada fins que surti de la còpia.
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
│   ├── MediaCache.kt               # Còpia en disc (LRU, 512 MB) del buffer
│   ├── SftpDataSource.kt           # Font de dades Media3 que llegeix per SFTP
│   └── TrackMetadata.kt            # Artista/títol i URI sshmusic://
└── ui/
    ├── MainViewModel.kt            # Estat de connexió, navegació i reproductor
    ├── screens/ConnectScreen.kt    # Pantalla de connexió
    ├── screens/BrowserScreen.kt    # Explorador de carpetes i cua
    ├── components/MiniPlayer.kt    # Reproductor inferior
    └── theme/                      # Tema Material 3
```

- **JSch** (`com.github.mwiede:jsch`): SSH i SFTP.
- **Media3 ExoPlayer + MediaLibrarySession**: reproducció, cua, audio focus, notificació, segon pla i biblioteca per a Android Auto.
- **SftpDataSource**: implementa `DataSource` de Media3. ExoPlayer demana una posició i una mida, i la font obre un `ChannelSftp` nou amb `get(path, monitor, offset)`.
- **CacheDataSource + SimpleCache**: embolcalla `SftpDataSource` per desar al disc el que es descarrega; `DefaultLoadControl` demana fins a 2 minuts de buffer i `DefaultLoadErrorHandlingPolicy` reintenta fins a 10 vegades amb esperes de fins a 5 s si cau la connexió.
- **Android Auto**: `MediaLibraryService` amb els filtres `androidx.media3.session.MediaLibraryService` i `android.media.browse.MediaBrowserService`, `res/xml/automotive_app_desc.xml` declarat amb la metadada `com.google.android.gms.car.application`, icona d'atribució (`androidx.car.app.TintableAttributionIcon`) i color d'accent (`com.google.android.gms.car.application.theme`). Els registres de diagnòstic surten amb l'etiqueta `SshMusicAuto`.

## Compilació

Requisits: JDK 17 o superior (provat amb JDK 21) i l'SDK d'Android amb la plataforma 36.1.

```powershell
# Windows: APK recomanat (release optimitzat)
.\gradlew.bat :app:assembleRelease

# Linux / macOS
./gradlew :app:assembleRelease
```

Per desenvolupament també hi ha `:app:assembleDebug` (APK més gran, sense R8).

També es pot obrir el projecte directament amb Android Studio i executar-lo en un dispositiu o emulador Android 12+.

Tests unitaris (rutes remotes, filtre i parseig de noms):

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

## Limitacions conegudes

- Només es reprodueixen fitxers `.mp3`; altres formats d'àudio no es mostren.
- Només autenticació per contrasenya (no s'ha implementat clau privada ni agent SSH).
- La cua i el punt de reproducció no es conserven en tancar l'app.
- Els enllaços simbòlics es resolen en llegir la carpeta; els fitxers ocults (començats per `.`) no es mostren.
- Si el servidor canvia de clau, cal esborrar les claus desades manualment abans de tornar a connectar.
- El buffer cobreix la cançó actual (fins a 2 minuts per endavant); per passar a la cançó següent durant una caiguda de cobertura cal que ja s'hagi descarregat o que torni la connexió.
- La cerca per veu d'Android Auto no està implementada: es navega per carpetes i es reprodueix des de la biblioteca.
- Les apps instal·lades fora de Google Play depenen de l'opció «Fonts desconegudes» d'Android Auto i de la validació d'apps del sistema; Android Auto 18.x pot amagar-les temporalment per una cursa interna (vegeu la secció d'Android Auto).
- No s'ha pogut provar en un dispositiu Android Auto real ni en emulador; la integració s'ha verificat compilant, passant lint/tests i revisant el manifest fusionat.

## Llicència

Aquest projecte es distribueix sota la llicència **MIT**. Consulta el fitxer [`LICENSE`](LICENSE).

Copyright (c) 2026 Vicent Bellver.

## Repositori

Codi font: <https://github.com/jbellve2/sshMusic>
