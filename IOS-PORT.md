# Limusic → iOS (IPA)

Ce dossier contient le code de [limusic-android](https://github.com/SimoHypers/limusic-android)
(GPL‑3.0) et tout le travail de portage vers iOS.

---

## 1. Réponse courte

**On ne peut pas « convertir » cette app en IPA en une commande.**

Deux verrous, indépendants l'un de l'autre :

1. **Compiler pour iOS exige macOS + Xcode.** Cette machine est sous Linux : pas de SDK iOS,
   pas de `xcodebuild`, et Kotlin/Native ne linke pas les frameworks Apple ailleurs que sur macOS.
   Aucun outil ne contourne ça.
2. **Ce n'est pas une app web déguisée.** C'est une app Android native (~152 000 lignes de Kotlin,
   908 fichiers) qui utilise Media3 pour l'audio, des services Android, un widget, Android Auto,
   CameraX, WorkManager… Un port iOS est une **réécriture de la couche plateforme**, pas une
   conversion de binaire. Un APK ne se transforme jamais en IPA.

La bonne nouvelle : le projet est déjà architecturé en **Kotlin Multiplatform / Compose
Multiplatform** (736 fichiers dans `commonMain`, 162 déclarations `expect`, `ktor-client-darwin`
déjà présent dans le catalogue de versions). L'UI et la logique métier sont donc *pensées* pour
être partagées ; il « suffit » d'écrire les `actual` iOS et le lecteur audio.

---

## 2. Ce qui bloque, concrètement

| Sujet | Android aujourd'hui | iOS demain |
|---|---|---|
| UI | Compose Multiplatform (`commonMain`) | Réutilisable tel quel via la cible iOS de CMP |
| Lecture audio | Media3 / ExoPlayer | `AVPlayer` + `AVAudioSession` (à écrire) |
| Session média, écran verrouillé | `MediaSessionService` | `MPNowPlayingInfoCenter` + `MPRemoteCommandCenter` |
| Téléchargements | WorkManager + MediaStore | URLSession + `FileManager` (background transfer) |
| Widget | Glance / AppWidget | WidgetKit (SwiftUI) |
| Android Auto | Car App Library | CarPlay (entitlement Apple, à demander) |
| Signature des streams YouTube | QuickJS / Faraday (Android) | JavaScriptCore (à écrire) |
| Notifications, permissions, partage, PIP | APIs Android | `UNUserNotificationCenter`, `Photos`, `ShareLink`… |
| QR (Listen Together) | CameraX + ZXing | `AVCaptureSession` + Vision |
| Chiffrement / Brotli | JVM | CommonCrypto / libbrotli |

Les 162 `expect` sont répartis ainsi : `composeApp` 55, `core/data` 16, `ktorExt` 4,
`kotlinYtmusicScraper` 4, `lyricsService` 3.

---

## 3. Stratégie retenue : porter le vrai projet, par phases

On garde le code, on ajoute une cible iOS, et on remplace la couche Android par des `actual` iOS.
C'est plus long qu'un MVP SwiftUI séparé, mais c'est la seule voie qui garde Limusic *entier*
(comptes, paroles, Last.fm, Listen Together, téléchargements, thèmes…).

### Phase 0 — Fondations (cette session)
- [x] Code importé dans ce dossier, dépôt git initialisé, licence GPL‑3.0 conservée.
- [x] Ce document.
- [ ] Dépôt GitHub + workflow macOS (voir §5).
- [ ] Ajout des cibles `iosArm64` / `iosSimulatorArm64` aux modules KMP.
- [ ] `iosApp/` : coquille Xcode (XcodeGen) qui embarque le framework Kotlin.

### Phase 1 — Cœur partagé qui compile pour iOS
- [ ] `ktorExt` : moteur `Darwin`, Brotli (libbrotli), logging.
- [ ] `kotlinYtmusicScraper` : `QuickJsEngine`/`FaradayJsDecoder` via JavaScriptCore,
      PO token via `WKWebView`, signature des streams.
- [ ] `core/data` : SQLDelight/Room‑KMP ou SQLite, Keychain pour les cookies, DataStore.
- [ ] `lyricsService`, `lastfm`, `listenTogether` : `actual` iOS.
- [ ] Critère de sortie : `./gradlew :kotlinYtmusicScraper:compileKotlinIosArm64` passe en CI.

### Phase 2 — UI + lecteur
- [ ] Activer la cible iOS de Compose Multiplatform sur `composeApp`.
- [ ] Remplacer les 55 `expect` d'UI par leurs `actual` iOS (barres système, permissions,
      partage, PIP, caméra, dynamic color, WebView…).
- [ ] Lecteur `AVPlayer` + file d'attente + crossfade/égaliseur (AVAudioEngine) + vitesse.
- [ ] Navigation, thèmes, animations : devraient passer sans réécriture.

### Phase 3 — Le reste
- [ ] Lecture en arrière-plan, écran verrouillé, interruptions, AirPods.
- [ ] Téléchargements hors ligne, sauvegarde/restauration, partage d'images.
- [ ] Widget WidgetKit, CarPlay (optionnel, entitlement Apple).
- [ ] Signature, icônes, TestFlight.

### Phase 4 — Distribution
- [ ] IPA non signé via CI → signature Sideloadly/AltStore (voir §4).
- [ ] Plus tard : compte développeur Apple (99 $/an) pour TestFlight / 1 an de validité.

---

## 4. Comment obtenir un IPA sideloadable

L'IPA sera produit par un **runner macOS de GitHub Actions** (gratuit pour un dépôt public) :

```bash
xcodebuild -project iosApp/Limusic.xcodeproj \
  -scheme Limusic -configuration Release \
  -sdk iphoneos -derivedDataPath build \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO
mkdir -p Payload && cp -R build/Build/Products/Release-iphoneos/Limusic.app Payload/
zip -r Limusic-unsigned.ipa Payload
```

Puis, sur ton PC (Windows ou Mac) ou directement depuis l'iPhone :

1. **Sideloadly** (Windows/Mac) ou **AltStore** : connecte l'iPhone, glisse l'IPA,
   connecte-toi avec ton Apple ID.
2. Avec un **Apple ID gratuit** : l'app tourne **7 jours**, 3 apps max, il faut re-signer.
3. Avec un **compte développeur payant** (99 $/an) : 1 an, TestFlight possible.

> Une IPA non signée ne s'installe pas telle quelle : iOS refuse tout binaire non signé.
> La CI ne peut donc pas produire un IPA « prêt à installer », seulement l'IPA à signer.

---

## 5. Publier sur ton GitHub

Le dossier est déjà un dépôt git avec un premier commit. Il ne manque que l'authentification.

### Option A — GitHub CLI (recommandé)
```bash
# installer gh (aucun sudo nécessaire)
mkdir -p ~/.local/bin
curl -fsSL https://github.com/cli/cli/releases/latest/download/gh_*_linux_amd64.tar.gz \
  | tar -xz -C /tmp && cp /tmp/gh_*/bin/gh ~/.local/bin/
export PATH="$HOME/.local/bin:$PATH"

gh auth login            # choisir GitHub.com → HTTPS → login par navigateur
gh repo create <ton-compte>/limusic-ios --private --source=. --remote=origin --push
```

### Option B — à la main
```bash
git remote add origin git@github.com:<ton-compte>/limusic-ios.git
git push -u origin main
```

### Remarques
- Le projet amont est sous **GPL‑3.0** : un port dérivé doit rester GPL‑3.0 et publier ses sources.
  Le fichier `LICENSE` et l'attribution à SimoHypers / SimpMusic sont conservés.
- Pense à `git config user.name` / `user.email` avant de pousser.
- Remote amont ajouté sous le nom `upstream` pour pouvoir suivre les mises à jour Android.

---

## 6. Réalité des délais

| Jalon | Effort réaliste |
|---|---|
| Phase 0 + CI | 1–2 jours |
| Cœur partagé compilant sur iOS | 1–2 semaines |
| UI + lecteur utilisables | 3–6 semaines |
| Parité complète | plusieurs mois |

Aucune de ces phases ne peut être exécutée *et testée* sur cette machine Linux : la CI macOS
est l'environnement de build, et un iPhone physique est nécessaire pour valider la lecture,
le sideloading et les sessions audio.
