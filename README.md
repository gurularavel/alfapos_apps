# AlfaPOS mobil tətbiqləri

Ofisiant və Sahib tətbiqləri (Android indi, iOS sonra). Ortaq kod Kotlin Multiplatform + Compose Multiplatform.

- Dizayn: [docs/design.md](docs/design.md)
- Plan: [docs/plan.md](docs/plan.md)

| Modul | Nə | Paket |
|---|---|---|
| `:shared` | ortaq kod (şəbəkə, ekranlar, çap, yeniləmə) | `app.alfapos.shared` |
| `:waiter` | AlfaPOS Ofisiant | `app.alfapos.waiter` |
| `:owner` | AlfaPOS Sahib (yalnız oxuyur) | `app.alfapos.owner` |

## Yığma (Windows, Git Bash)

Gradle `gradlew` olmadan, `C:\lara\bin` altındakı quraşdırmalarla işləyir. Repo kökündən:

```bash
export TEMP='C:\lara\bin\android-sdk\.tmp' TMP='C:\lara\bin\android-sdk\.tmp' JAVA_HOME='C:\lara\bin\jdk-17'
/c/lara/bin/gradle-8.9/bin/gradle.bat :waiter:assembleRelease :owner:assembleRelease --no-daemon
```

Release yığması üçün `gradle.properties`-də `org.gradle.jvmargs=-Xmx2g` var (standart yaddaşla yığma çatışmır).

APK-lar burada yaranır:

- `waiter/build/outputs/apk/release/waiter-release.apk`
- `owner/build/outputs/apk/release/owner-release.apk`

Paylaşmaq üçün `dist/` qovluğuna (gitignored) bu adlarla köçürün:

```bash
mkdir -p dist
cp waiter/build/outputs/apk/release/waiter-release.apk dist/AlfaPOS-Ofisiant-1.0.0.apk
cp owner/build/outputs/apk/release/owner-release.apk   dist/AlfaPOS-Sahib-1.0.0.apk
```

Versiya `waiter/build.gradle.kts` və `owner/build.gradle.kts`-də `versionName` / `versionCode`-dur. Yeni buraxılışda
`versionCode` həmişə artmalıdır (yoxsa Android köhnənin üstünə qurmur).

### Testlər

```bash
/c/lara/bin/gradle-8.9/bin/gradle.bat test --no-daemon
```

(`:shared`, `:waiter`, `:owner` debug testləri; release unit testləri söndürülüb.) Ekran şəkilləri
(`waiter/src/test/screenshots`, `owner/src/test/screenshots`, Roborazzi) **yoxlanır**: ekran dəyişəndə test uğursuz olur.
Şəkilləri qəsdən yeniləmək üçün:

```bash
/c/lara/bin/gradle-8.9/bin/gradle.bat :waiter:testDebugUnitTest :owner:testDebugUnitTest -Proborazzi.test.record=true --no-daemon
```

və dəyişən PNG-ləri nəzərdən keçirib commit edin.

## İmza

Release APK kassanın açarı ilə imzalanır (eyni imza ilə yeniləmə köhnənin üstünə qurulur). Məlumat repo kökündəki
`keystore.properties`-dədir; o **heç vaxt repoya düşmür** (`.gitignore`-dadır), açarın `.jks` faylı da.

```properties
storeFile=C:/Users/<istifadəçi>/.alfapos/alfapos-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

`keystore.properties` yoxdursa `assembleRelease` imzasız APK verir; belə APK telefona qurulmur.

## Yeniləmə (tətbiq özü yenilənir)

Tətbiqlər Play Store-dan deyil, serverdən yenilənir (kassanın Updater-i ilə eyni):

1. Açılışda tətbiq `POST https://alfapos.app/api/android/update` sorğusu göndərir: `{version, key?, app}`.
   `app` = `waiter` (Ofisiant) və ya `owner` (Sahib). Ofisiant buluda qoşulubsa cihaz açarını (`key`) göndərir,
   Windows kassaya qoşulubsa açarsız soruşur. Sahib giriş etdikdən sonra soruşur: restoran sessiyadan tanınır.
2. Cavab `{update: {version, url, size, sha256, notes}}` və ya `{update: null}`-dir.
3. Yeni versiya varsa APK səssiz yüklənir, sha256 yoxlanır, sonra "Yeni versiya X hazırdır: Yenilə / Sonra" sualı çıxır.
4. "Yenilə" sistemin quraşdırma pəncərəsini açır. Birinci dəfə Android "naməlum mənbələrdən quraşdırma" icazəsini
   istəyir (tətbiq icazə səhifəsini özü açır). Köhnə versiyanın üstünə qurulur, məlumatlar qalır.

## Serverdə buraxılış yaymaq

Yeni APK-nı serverə yükləmək üçün (`alfapos.app` serverində, layihə qovluğunda, sahib istifadəçi adı ilə):

```bash
php artisan hub:release /yol/AlfaPOS-Ofisiant-1.1.0.apk 1.1.0 --app=waiter --notes="Nə dəyişib"
php artisan hub:release /yol/AlfaPOS-Sahib-1.1.0.apk    1.1.0 --app=owner  --notes="Nə dəyişib"
```

- `--app=waiter|owner` Android tətbiqinin növünü seçir (`--android` kassa planşeti üçündür). Versiya `X.Y.Z` formatındadır,
  eyni versiya təkrar yayımlanmır.
- Əmr APK-nı imzalayıb (sha256 + Ed25519) saxlayır. `--all` verilməsə buraxılış **qaralama** olur: heç kimə göstərilmir.
- `--all` ilə dərhal bütün restoranlara təklif olunur.

Qaralamanı yaymaq: superadmin → **Yeniləmələr** (buraxılışlar) səhifəsi. Orada platformaya görə tablar var:
**Ofisiant tətbiqi** və **Sahib tətbiqi** (Windows kassa və Android planşet tabları ilə yanaşı). Buraxılışı seçib kimə
göndəriləcəyini təyin edin: qaralama, seçilmiş restoranlar və ya bütün müştərilər; "Nə dəyişib" mətni də oradan dəyişir.
Telefonlar növbəti açılışda təklifi görür.

## iOS

iOS tətbiqləri (Ofisiant `app.alfapos.waiter`, Sahib `app.alfapos.owner`) eyni `:shared` modulundan yığılır; yalnız macOS-da.

- Kotlin tərəfi: `shared/src/iosMain` (Darwin HTTP, NSUserDefaults, Sahib sessiyası Keychain-də, printer çapı Skia + Ktor socket,
  printer axtarışı `getifaddrs`, şəbəkə növü NWPathMonitor). Giriş: `WaiterViewController()` / `OwnerViewController()`.
- Xcode layihəsi `iosApp/project.yml`-dən yaranır (repoda `.xcodeproj` yoxdur):

```bash
brew install xcodegen
cd iosApp && xcodegen generate && open AlfaPOS.xcodeproj
```

  Hər target yığılmazdan əvvəl `./gradlew :shared:embedAndSignAppleFrameworkForXcode -Palfapos.ios=true` işləyir (JDK 17 lazımdır).
- Versiya `iosApp/project.yml`-də `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`-dur. Yeniləmə App Store / TestFlight-dandır,
  tətbiqdaxili yeniləmə iOS-da yoxdur.
- CI: `.github/workflows/ios.yml` (macos-14) ortaq testləri iOS simulatorda işlədir və hər iki tətbiqi simulator üçün yığır.
  İmza və TestFlight Apple Developer hesabı açılanda əlavə olunacaq.
- Windows-da `-Palfapos.ios=true` ilə yalnız ortaq kodun metadata yığması yoxlanır (`:shared:compileCommonMainKotlinMetadata`).
