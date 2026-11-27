# Ofisiant və Sahib tətbiqləri (Android indi, iOS sonra) — dizayn

Tarix: 2026-11-27. Status: təsdiq gözləyir.

## Niyə

- **Ofisiant:** bəzi ofisiantların telefonu iPhone-dur. Bu gün onlar üçün tətbiq yoxdur; Android kassanın telefon görünüşü yalnız Android-dədir. Ofisiant üçün ayrıca, yüngül tətbiq lazımdır və o, sonra iPhone-da da işləməlidir.
- **Sahib:** restoran sahibi telefondan yalnız əsas şeylərə baxmaq istəyir: hesabatlar, satış, anbar qalığı. Kassa, menyu redaktəsi, ayarlar onun tətbiqində olmamalıdır.
- **iOS:** DUNS nömrəsi var, Apple Developer hesabı sonrakı mərhələdə açılacaq. İndi Android tətbiqləri çıxır, amma kod iOS-a köçürülmədən işləyəcək şəkildə yazılır.

## Məqsədlər

1. Android-də iki yeni tətbiq: **AlfaPOS Ofisiant** və **AlfaPOS Sahib**. Hər birinin öz paket adı, ikonu, APK-sı və yeniləməsi var.
2. Hər iki tətbiqin ekranları və məntiqi Kotlin Multiplatform + Compose Multiplatform ortaq modulunda yazılır ki, iOS versiyası eyni koddan yığılsın.
3. iOS mərhələsi üçün hazır yol: Xcode layihəsi, GitHub Actions macOS-da yığma, TestFlight. Apple hesabı açılanda işə düşür.

## Məqsəd olmayanlar

- Mövcud Android kassanı (`app.alfapos.android`, 2.22.x) bu layihədə ortaq modula köçürmək. Kassa toxunulmaz qalır.
- iOS kassa (planşet kassası). Yalnız ofisiant və sahib.
- Play Store / App Store-a yükləmə (App Store iOS mərhələsindədir; Android əvvəlki kimi APK ilə paylanır).
- Veb/PWA versiyası.

## Anti-məqsədlər (texniki işləsə də uğursuzluq sayılır)

- İşləyən restoranlarda Android kassanın sınması və ya davranışının dəyişməsi.
- Sahib tətbiqindən nəyisə dəyişmək (satış, anbar, ayar) mümkün olması — tətbiq yalnız oxuyur.
- Ofisiantın PIN-dən başqa girişlə (email/parol) daxil olması; ofisiantın sahib hesabatlarını görməsi.
- Windows kassalı restoranda ofisiantın sifarişi buluda yazması (bulud yazmanı bloklayır; ofisiant kassaya şəbəkədən qoşulmalıdır).

## Yollar

1. **Kotlin Multiplatform + Compose Multiplatform (seçildi).** Ortaq modul: modellər, API, vəziyyət, ekranlar. Android tətbiqləri indi, iOS sonra eyni koddan. Mənfisi: indiki iş bir az uzundur (OkHttp → Ktor, Android API-ləri expect/actual arxasına).
2. **İndi Android, iOS sonra Swift ilə.** Android tez çıxır, amma iOS-da hər şey sıfırdan və sonra iki kod bazası. İstifadəçi rədd etdi.
3. **Veb/PWA.** Mac və Apple hesabı lazım deyil, amma kassaya şəbəkədən qoşulma, çap, bildiriş zəifdir. Təklif edilmədi.

## Qurulacaq şey

### Layihə strukturu (`android/` içində)

- `:shared` — KMP modulu (`commonMain`, `androidMain`, sonra `iosMain`).
  - Şəbəkə: Ktor client (Android-də OkHttp engine, iOS-da Darwin), cookie saxlama, CSRF, `X-AlfaPOS-Native` başlığı — kassanın `data/Api.kt`-sindəki kimi.
  - Modellər: kotlinx.serialization (kassanın `Models.kt`, `Json.kt`-dən uyğunlaşdırılır).
  - Saxlama: `expect/actual` (Android `SharedPreferences`, iOS `NSUserDefaults`; həssas açar Android Keystore / iOS Keychain).
  - Ekranlar: Compose Multiplatform (Material 3, ikonlar, şəkillər üçün Coil 3).
  - Çap (ofisiant üçün): ESC/POS raster qəbzi. Şəkil yaratma və TCP 9100 göndərmə `expect/actual` arxasında (Android: indiki kod; iOS: Network/Ktor sockets).
- `:waiter` — Android tətbiqi `app.alfapos.waiter`, yalnız ofisiant ekranlarını açır.
- `:owner` — Android tətbiqi `app.alfapos.owner`, yalnız sahib ekranlarını açır.
- `:app` — mövcud kassa, dəyişmir.
- `iosApp/` — iOS mərhələsində: Xcode layihəsi, iki target (Ofisiant, Sahib).

Hər iki yeni tətbiq kassanın release açarı ilə imzalanır (`alfapos-release.jks`); paket adları fərqli olduğu üçün kassa ilə yan-yana quraşdırılır.

### Ofisiant tətbiqi

- **Qoşulma** kassadakı kimi: 6 rəqəmli kod.
  - Bulud restoranı: alfapos.app → Ayarlar → Android kassalar.
  - Windows kassalı restoran: kassanın özünə şəbəkədən (`http://<ip>:8090`, Ayarlar → Əlavə kassalar).
- **Giriş:** işçi PIN ilə (`native/login`). Yalnız `ORDERS`/`POS` icazəsi olan işçilər.
- **Ekranlar** (kassanın telefon görünüşündəki ofisiant axını): masalar, masanın sifarişi, menyudan əlavə, mətbəxə göndərmə, məhsulu başqa masaya köçürmə, masa köçürmə, çeki çap etdirmə (hesab), ofisiant çağırışları, rezervasiyalar (icazə varsa).
- **Ödəniş qəbulu ofisiant tətbiqində yoxdur** (kassada qalır) — mənim qərarım, düzəldə bilərsən.
- **Çap:** mətbəx çekləri və hesab çeki restoranın şəbəkə printerinə (ayarlarda printer ünvanı), kassadakı kimi `autoPrintKot` qaydası ilə.
- İnternetsiz rejim yoxdur (bağlantı yoxdursa aydın mesaj).

### Sahib tətbiqi

- **Qoşulma:** həmişə alfapos.app (Windows kassalı restoranda da — bulud kassanın məlumatının nüsxəsini saxlayır, oxumaq icazəlidir).
- **Giriş:** email + parol, cihazda sessiya qalır. Serverdə yeni endpoint `POST native/owner-login`: yalnız `admin` rolu (və ya `REPORTS` icazəsi olan), sınaq limiti (`throttle:login` kimi), JSON cavab. Çıxış düyməsi.
- **Ekranlar (yalnız oxumaq):**
  - Bu gün: satış, çek sayı, açıq masalar, ləğvlər (dashboard).
  - Hesabatlar: serverdə qurulan mövcud hesabatlar (Satış xülasəsi, Gəlir və xərc, Ofisiant maaşı və s.), tarix və filial seçimi.
  - Anbar qalığı: məhsul/xammal qalığı, az qalanlar yuxarıda.
  - Ləğv və qaytarmalar: siyahı.
  - Fakturalar: siyahı və detal.
- Sonra (bu layihədə yox): bildirişlər (push) — ləğv, böyük qaytarma.

### Server dəyişiklikləri

- `native/owner-login` (yeni) + testlər.
- Android yeniləmə (`AndroidUpdateController`): tətbiqə görə kanal (`kassa`, `waiter`, `owner`), hər biri öz APK-sı.
- Superadmin → Buraxılışlar: yeni tətbiqlərin APK-sını yükləmək.
- Ofisiant/sahib tətbiqi üçün lazım olan JSON endpoint-lər əsasən var (`native/*`, `dashboard/*`); çatmayan olsa, mövcud üslubda əlavə olunur.

### iOS mərhələsi (Apple hesabı açılandan sonra)

- `iosApp` Xcode layihəsi, ortaq modulu framework kimi bağlayır.
- GitHub Actions macOS runner-də yığma, imzalama, TestFlight-a yükləmə.
- Windows kassalı restoranda iPhone kassaya `http://` ilə qoşulur: Info.plist-də yerli şəbəkə icazəsi (`NSLocalNetworkUsageDescription`, ATS istisnası yalnız yerli şəbəkə üçün).
- App Store icmalı üçün sınaq hesabı.

## Mərhələlər

1. `:shared` modulu, Ktor, saxlama, qoşulma + PIN girişi; boş `:waiter` tətbiqi qoşulub girir.
2. Ofisiant ekranları və çap; Android APK; yeniləmə kanalı.
3. `native/owner-login`, sahib ekranları; Android APK.
4. (Sonra) iOS: `iosApp`, CI, TestFlight.

## Yoxlama

- Server: PHPUnit (`owner-login` icazələri, limit, yeniləmə kanalları).
- Ortaq kod: `commonTest` (modellər, cəmlər, qoşulma axını).
- Ekranlar: kompüterdə Robolectric + Roborazzi ilə render və klik (emulyator yoxdur), hər buraxılışdan əvvəl.
- Real telefonda yoxlama: istifadəçi (printer, şəbəkə).
- iOS: yalnız CI-də yığılma; real iPhone yoxlaması Apple hesabından sonra.

## Qurucuya buraxılanlar

- Compose Multiplatform / Ktor / Coil versiyalarının dəqiq seçimi (Kotlin 2.0.21 ilə uyğun, gərəkirsə Kotlin yüksəldilir — yalnız yeni modullarda; kassa modulu eyni versiyada qalmalıdır).
- Kassa kodundan nəyin köçürülüb uyğunlaşdırılacağı (Kassa.kt `AndroidViewModel`-dir; ortaq modulda platformasız vəziyyət sinfi yazılır).
- Ekranların dəqiq görünüşü — kassanın telefon görünüşünə və saytın üslubuna uyğun.

## Mənim qərarlarım (yoxla)

- Kassa bu layihədə ortaq modula köçmür (risk). Bir müddət ofisiant ekranlarının iki nüsxəsi olacaq.
- Ofisiant tətbiqində ödəniş yoxdur (server də ofisiant cihazının sessiyasına ödənişi bağlayır).
- **İstifadəçinin qərarı:** ofisiant telefonları Windows lisenziyasının kassa sayına və bulud planının cihaz limitinə düşmür.
- Sahib tətbiqi həmişə buluda qoşulur və yalnız oxuyur.
- Hər iki tətbiq əvvəlki kimi APK ilə paylanır, Play Store yox.
- Yeni asılılıqlar (Compose Multiplatform, Ktor, Coil 3, multiplatform saxlama) — layihənin asılılığını dəyişir, sənin təsdiqinlə.
