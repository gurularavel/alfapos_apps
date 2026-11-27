# Ofisiant və Sahib tətbiqləri — icra planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ortaq Kotlin Multiplatform modulundan iki yeni Android tətbiqi (AlfaPOS Ofisiant, AlfaPOS Sahib) çıxarmaq; kod sonra iOS-da da yığılsın.

**Architecture:** Yeni `alfapos_apps` reposunda Gradle layihəsi: `:shared` (KMP: commonMain + androidMain, iOS hədəfləri bayraqla), `:waiter` və `:owner` Android tətbiq modulları əlavə olunur. Şəbəkə Ktor, ekranlar Compose Multiplatform. Mövcud `:app` (kassa) dəyişmir. Serverdə sahib girişi (`native/owner-login`) və tətbiqə görə yeniləmə kanalı əlavə olunur.

**Tech Stack:** Kotlin 2.0.21, Compose Multiplatform 1.7.3, Ktor 3.0.3 (OkHttp / Darwin engine), kotlinx-serialization 1.7.3, coroutines 1.9.0, Coil 3.0.4, AGP 8.7.3. Laravel 13 / PHPUnit (server).

**Spec:** `docs/superpowers/specs/2026-11-27-waiter-owner-apps-design.md`


## Repolar (istifadəçinin qərarı, 2026-11-27)

- **Mobil tətbiqlər** ayrıca repodadır: `gurularavel/alfapos_apps` → lokal `C:\lara\www\alfapos_apps`, branch `main`. Bu planda `shared/…`, `waiter/…`, `owner/…`, `iosApp/…`, `.github/…`, `settings.gradle.kts`, `build.gradle.kts`, `README.md` yolları həmin repoya aiddir. Gradle əmrləri onun kökündə işləyir.
- **Server** dəyişiklikləri (Task 9, 9a) `gurularavel/alfapos` reposundadır: worktree `C:\lara\www\pos-mobile`, branch `feature/waiter-owner-apps`. `app/…`, `routes/…`, `tests/Feature/…` yolları oradadır.
- Mövcud kassa (`pos/android`, `:app`) bu işdə dəyişmir. Ondan kod (Api.kt, Json.kt, print/, Updater.kt, ikonlar, network_security_config.xml) `C:\lara\www\pos\android` qovluğundan oxunub köçürülür.
- Kassa ilə "hər tapşırıqdan sonra `:app` yığılsın" şərti yeni repoda tətbiq olunmur (kassa başqa repodadır); yerinə: `gradle.bat build` yeni repoda keçməlidir.

## Global Constraints

- Mövcud kassa (`pos/android`, `app.alfapos.android`) dəyişmir.
- Paket adları: `app.alfapos.waiter`, `app.alfapos.owner`. Ortaq kod paketi: `app.alfapos.shared`.
- İmza: kassanın açarı (`keystore.properties` repo kökündə, gitignored; `storeFile=C:/Users/vps_admin/.alfapos/alfapos-release.jks`). Açar və parol repoya düşmür.
- `minSdk = 24`, `compileSdk = targetSdk = 35`, JVM 17 — kassa ilə eyni.
- Server sorğuları kassanın protokolu ilə: `X-AlfaPOS-Native: 1` başlığı, sessiya cookie-si, `X-XSRF-TOKEN`. Biznes qaydaları serverdədir.
- iOS hədəfləri (`iosArm64`, `iosSimulatorArm64`) yalnız `-Palfapos.ios=true` olanda qoşulur; Windows-da yığma onlarsız keçməlidir.
- Sahib tətbiqi yalnız oxuyur (GET). Ofisiant tətbiqində ödəniş yoxdur.
- Mətnlər Azərbaycan dilindədir, kassanın mesajları ilə eyni üslubda.
- Yığma mühiti: `TEMP/TMP='C:\lara\bin\android-sdk\.tmp' JAVA_HOME='C:\lara\bin\jdk-17'`, `/c/lara/bin/gradle-8.9/bin/gradle.bat ... --no-daemon` (`alfapos_apps` kökündə).

## Review Focus

1. **Sessiyanın vaxtı keçir (401/419)** — tətbiq çökmür, PIN (ofisiant) və ya giriş (sahib) ekranına qayıdır. Test: Task 2 `ApiClientTest.expired_session_raises_SessionExpired`, Task 5/10 ekran testləri.
2. **Windows kassalı restoranda bulud kodu** — server 422 "Bu restoranda Windows kassa var…" qaytarır; mesaj olduğu kimi göstərilir. Test: Task 4 `pair_shows_server_validation_message`.
3. **Göndərmə zamanı şəbəkə kəsilir** — sifariş iki dəfə yaranmır: düymə sorğu bitənə qədər bağlıdır, sorğu `client_uuid` daşıyır. Test: Task 6 `send_reuses_client_uuid_on_retry`.
4. **Yanlış rol** — ofisiant tətbiqinə `ORDERS`/`POS` icazəsiz işçi, sahib tətbiqinə admin olmayan istifadəçi girə bilmir. Test: Task 4 `login_refuses_user_without_order_scope`, Task 9 `test_non_admin_cannot_use_owner_login`.
5. **Yerli şəbəkə `http://`** — Android `cleartext` icazəsi ofisiant tətbiqində də olmalıdır, yoxsa Windows kassaya qoşulma səssizcə alınmır. Test: Task 5 manifest testi `waiter_manifest_allows_cleartext`.

---

### Task 1: `:shared` KMP modulu və Gradle quruluşu

**Files:**
- Create: `settings.gradle.kts` (yeni: `rootProject.name = "AlfaPOSApps"`, include `:shared`, `:waiter`, `:owner`)
- Create: `build.gradle.kts` (yeni; plugin-lər `apply false`: `com.android.application` 8.7.3, `org.jetbrains.kotlin.android` 2.0.21, `org.jetbrains.kotlin.plugin.compose` 2.0.21, `org.jetbrains.kotlin.multiplatform` 2.0.21, `org.jetbrains.compose` 1.7.3, `org.jetbrains.kotlin.plugin.serialization` 2.0.21, `com.android.library` 8.7.3)
- Create: `shared/build.gradle.kts`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/Platform.kt`
- Test: `shared/src/commonTest/kotlin/app/alfapos/shared/PlatformTest.kt`

**Interfaces:**
- Produces: `expect fun platformName(): String` (Android: `"android"`, iOS: `"ios"`); modul `:shared` — Android kitabxanası `namespace = "app.alfapos.shared"`.

- [ ] **Step 1:** `PlatformTest.platform_name_is_known` yaz: `assertTrue(platformName() in setOf("android", "ios"))`.
- [ ] **Step 2:** Modulu qur: `kotlin { androidTarget(); if (findProperty("alfapos.ios") == "true") { iosArm64(); iosSimulatorArm64() } }`, commonMain asılılıqları: compose runtime/foundation/material3/materialIconsExtended, ktor-client-core 3.0.3, ktor-client-content-negotiation, ktor-serialization-kotlinx-json, kotlinx-coroutines-core 1.9.0, coil-compose 3.0.4, coil-network-ktor3; androidMain: ktor-client-okhttp; commonTest: kotlin-test, ktor-client-mock, kotlinx-coroutines-test.
- [ ] **Step 3:** Run: `gradle.bat :shared:testDebugUnitTest --no-daemon` → BUILD SUCCESSFUL.
- [ ] **Step 4:** Commit: `git add settings.gradle.kts build.gradle.kts gradle.properties shared` → "Android: shared KMP module for waiter and owner apps".

### Task 2: Ortaq API klienti

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/net/ApiClient.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/net/J.kt` (kassanın `data/Json.kt`-dəki `J` sarğısının platformasız nüsxəsi)
- Create: `shared/src/androidMain/kotlin/app/alfapos/shared/net/Engine.android.kt`
- Test: `shared/src/commonTest/kotlin/app/alfapos/shared/net/ApiClientTest.kt`

**Interfaces:**
- Produces:
  - `class ApiClient(baseUrl: String, engine: HttpClientEngine = defaultEngine())` — `suspend fun get(path: String): J`, `suspend fun post(path: String, body: Map<String, Any?> = emptyMap()): J`, `suspend fun put(...)`, `suspend fun delete(path: String): J`, `fun clearSession()`.
  - Xətalar: `class ApiError(val status: Int, override val message: String, val fields: Map<String, String>) : Exception()`; `class SessionExpired : Exception()` (401, 419); `class Offline : Exception()` (bağlantı/timeout).
  - `expect fun defaultEngine(): HttpClientEngine`.

- [ ] **Step 1:** `ApiClientTest` (Ktor `MockEngine`):
  - `sends_native_header_and_xsrf_from_cookie` — ilk cavab `Set-Cookie: XSRF-TOKEN=abc%3D`; növbəti POST-da `X-AlfaPOS-Native == "1"`, `X-XSRF-TOKEN == "abc="`, `Accept == "application/json"`.
  - `validation_error_becomes_ApiError_with_first_field_message` — 422 `{"message":"x","errors":{"pin":["PIN yanlışdır."]}}` → `ApiError.message == "PIN yanlışdır."`, `fields["pin"]`.
  - `expired_session_raises_SessionExpired` — 401 və 419 hər ikisi.
  - `network_failure_raises_Offline`.
- [ ] **Step 2:** Run `gradle.bat :shared:testDebugUnitTest` → FAIL (sinif yoxdur).
- [ ] **Step 3:** Yaz. Cookie üçün Ktor `HttpCookies` + yaddaş saxlaması; CSRF dəyəri URL-decode olunur (kassadakı kimi). Timeout-lar kassanın `Api.kt`-sindəki dəyərlər.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit "Shared: Ktor API client with the kassa protocol".

### Task 3: Ortaq saxlama

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/store/KeyValueStore.kt`
- Create: `shared/src/androidMain/kotlin/app/alfapos/shared/store/KeyValueStore.android.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/store/Connection.kt`
- Test: `shared/src/commonTest/kotlin/app/alfapos/shared/store/ConnectionTest.kt`

**Interfaces:**
- Produces:
  - `interface KeyValueStore { fun get(key: String): String?; fun set(key: String, value: String?) }`; `class MemoryStore : KeyValueStore` (testlər üçün); Android: `class PrefsStore(context: Context, name: String) : KeyValueStore` (həssas açar üçün `EncryptedSharedPreferences` yox — kassa kimi adi prefs, cihaz açarı tək dəyərdir).
  - `data class Connection(val server: String, val deviceKey: String, val shop: String, val viaHub: Boolean)`; `class ConnectionStore(store: KeyValueStore) { fun load(): Connection?; fun save(c: Connection); fun clear() }`.

- [ ] **Step 1:** `ConnectionTest.saves_and_loads_connection` və `clear_forgets_connection` (`MemoryStore` ilə).
- [ ] **Step 2:** Run → FAIL. **Step 3:** Yaz. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit "Shared: connection storage".

### Task 4: Qoşulma və PIN girişi (ofisiant)

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/WaiterAuth.kt`
- Test: `shared/src/commonTest/kotlin/app/alfapos/shared/waiter/WaiterAuthTest.kt`

**Interfaces:**
- Consumes: `ApiClient`, `ConnectionStore`.
- Produces:
  - `class WaiterAuth(store: ConnectionStore, client: (String) -> ApiClient)`:
    - `suspend fun pair(server: String, code: String, deviceName: String): Connection` — `POST native/pair {code, name}` → `{key, shop}`; `viaHub = server` `alfapos.app` deyilsə.
    - `suspend fun login(pin: String): Staff` — `POST native/login {key, pin, app_version}`, sonra `GET native/bootstrap`.
    - `suspend fun logout()`.
  - `data class Staff(val id: Long, val name: String, val scopes: Set<String>)`.
  - Server ünvanı: bulud üçün `https://alfapos.app`, Windows kassa üçün istifadəçinin yazdığı `IP[:port]` → `http://IP:8090` (port yoxdursa 8090).

- [ ] **Step 1:** Testlər (`MockEngine`):
  - `pair_saves_connection_with_hub_flag` — `192.168.1.5` → server `http://192.168.1.5:8090`, `viaHub == true`.
  - `pair_shows_server_validation_message` — 422 `code` xətası → `ApiError.message == "Bu restoranda Windows kassa var: planşeti ona şəbəkədən qoşun."`.
  - `login_refuses_user_without_order_scope` — bootstrap `scopes = ["KITCHEN"]` → `ApiError` "Bu tətbiq ofisiantlar üçündür: sifariş icazəniz yoxdur." və sessiya `native/logout` ilə bağlanır.
  - `login_returns_staff_with_scopes` — `["ORDERS","POS"]`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Yaz; `native/pair`, `native/login`, `native/bootstrap` cavab formaları kassanın `Kassa.kt` (sətir ~495–630) kodundan götürülür. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit "Shared: waiter pairing and PIN login".

### Task 5: `:waiter` tətbiqi — qoşulma, PIN, boş ana ekran

**Files:**
- Create: `waiter/build.gradle.kts` (`applicationId = "app.alfapos.waiter"`, `versionName = "1.0.0"`, `versionCode = 1`, kassanın `signingConfigs` bloku eyni `keystore.properties` ilə)
- Create: `waiter/src/main/AndroidManifest.xml` (INTERNET, ACCESS_NETWORK_STATE, REQUEST_INSTALL_PACKAGES, `networkSecurityConfig`)
- Create: `waiter/src/main/res/xml/network_security_config.xml` (kassanınkı ilə eyni)
- Create: `waiter/src/main/res/mipmap-*/ic_launcher*` (kassa ikonu + "Ofisiant" fərqi: yaşıl fon)
- Create: `waiter/src/main/java/app/alfapos/waiter/MainActivity.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/ui/WaiterApp.kt` (ekranlar: `PairScreen`, `PinScreen`, `HomeScreen` boş)
- Test: `waiter/src/test/java/app/alfapos/waiter/WaiterScreensTest.kt` (Robolectric 4.14.1 + Roborazzi 1.32.2 — yalnız `:waiter` testImplementation)

**Interfaces:**
- Consumes: `WaiterAuth`, `PrefsStore`.
- Produces: `@Composable fun WaiterApp(state: WaiterState)`; `class WaiterState(auth: WaiterAuth, ...)` — ekranlar arası vəziyyət (`screen: Pair | Pin | Home`), `SessionExpired` gələndə `Pin`.

- [ ] **Step 1:** Testlər: `waiter_manifest_allows_cleartext` (manifest `networkSecurityConfig` mövcuddur və `cleartextTrafficPermitted=true`), `first_launch_shows_pair_screen`, `paired_device_shows_pin_screen`, `session_expired_returns_to_pin` — screenshot `waiter/src/test/screenshots/*.png`.
- [ ] **Step 2:** Run `gradle.bat :waiter:testDebugUnitTest` → FAIL. **Step 3:** Yaz. **Step 4:** Run → PASS; screenshotlara bax.
- [ ] **Step 5:** `gradle.bat :waiter:assembleRelease` → APK. Commit "Waiter app: pairing and PIN login".

### Task 6: Ofisiant — masalar, sifariş, mətbəxə göndərmə

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/Orders.kt` (məlumat qatı)
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/ui/TablesScreen.kt`, `OrderScreen.kt`, `MenuScreen.kt`
- Test: `shared/src/commonTest/kotlin/app/alfapos/shared/waiter/OrdersTest.kt`, `waiter/src/test/.../WaiterScreensTest.kt` (əlavə)

**Interfaces:**
- Consumes: `ApiClient`, `Staff`, bootstrap menyusu.
- Produces: `class WaiterOrders(api: ApiClient)`:
  - `suspend fun board(): List<TableCard>` — `GET dashboard/orders/board`.
  - `suspend fun order(orderId: Long): OrderDetail` — `GET dashboard/orders/{id}`.
  - `suspend fun send(tableId: Long, lines: List<CartLine>, notes: String, clientUuid: String): Long` — `POST dashboard/pos/orders` (kassanın `PhonePos.kt`/`Kassa.kt` sətir ~949 göndərdiyi gövdə ilə eyni).
  - `data class TableCard(id, name, zone, orderId?, total, waiter?)`, `data class CartLine(menuItemId, name, quantity, price, notes)`.

- [ ] **Step 1:** Testlər: `board_parses_tables_and_open_orders`, `send_posts_lines_to_the_table`, `send_reuses_client_uuid_on_retry` (ilk sorğu `Offline`, təkrar eyni `client_uuid`), ekran: `tables_screen_shows_busy_tables`, `order_screen_shows_lines_and_total`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Yaz; telefon görünüşü kassanın `ui/PhonePos.kt` və `ui/Orders.kt` axını ilə (bir sütun, düymələr altda). Göndər düyməsi sorğu bitənə qədər bağlıdır. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit "Waiter app: tables, order and send to kitchen".

### Task 7: Ofisiant — köçürmələr, çağırışlar, rezervasiyalar

**Files:**
- Modify: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/Orders.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/ui/CallsScreen.kt`, `ReservationsScreen.kt`
- Test: `OrdersTest.kt`, `WaiterScreensTest.kt` (əlavə)

**Interfaces:**
- Produces (`WaiterOrders`-ə):
  - `suspend fun moveItem(itemId: Long, toTableId: Long, quantity: Int)` — `POST dashboard/orders/items/{id}/move {to_table_id, quantity}`.
  - `suspend fun transfer(fromTableId: Long, toTableId: Long)` — `POST dashboard/orders/transfer`.
  - `suspend fun calls(): List<WaiterCall>` — `GET dashboard/waiter-calls`; `suspend fun ack(ids: List<Long>)` — `POST dashboard/waiter-calls/ack`.
  - `suspend fun reservations(date: String): List<Reservation>` — `GET dashboard/reservations`; yaratma kassanın `ReservationForm.kt` gövdəsi ilə. Rezervasiya bölməsi yalnız `RESERVATIONS` icazəsi olanda görünür.
- [ ] **Step 1:** Testlər: `move_item_posts_target_and_quantity`, `transfer_posts_both_tables`, `ack_posts_call_ids`, `reservations_hidden_without_scope`.
- [ ] **Step 2–4:** FAIL → yaz → PASS.
- [ ] **Step 5:** Commit "Waiter app: move items, transfers, calls and reservations".

### Task 8: Ofisiant — çap

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/print/Printer.kt`
- Create: `shared/src/androidMain/kotlin/app/alfapos/shared/print/Printer.android.kt` (kassanın `print/` kodundan raster + TCP 9100)
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/waiter/ui/PrinterSettings.kt`
- Test: `shared/src/androidUnitTest/kotlin/app/alfapos/shared/print/PrinterTest.kt`

**Interfaces:**
- Produces: `expect class ReceiptPrinter { suspend fun print(address: String, doc: PrintDoc) }`; `sealed class PrintDoc { Kitchen(...), Check(...) }` — sənədin məzmunu serverin `native/orders/{id}/kitchen` və `native/invoices/{id}` cavablarından; printer ünvanları `KeyValueStore`-da (`printer.receipt`, `printer.kitchen.<department>`).
- `send()` uğurlu olanda `autoPrintKot` (bootstrap) açıqdırsa mətbəx çekləri cavabdakı `print_departments` üzrə çap olunur — kassanın `printKitchen` qaydası.
- [ ] **Step 1:** Testlər: `kitchen_doc_renders_azerbaijani_letters` (raster eni 576 px, boş deyil), `prints_to_local_socket` (test `ServerSocket`-ə bayt gəlir), `no_kitchen_print_when_auto_print_off`.
- [ ] **Step 2–4:** FAIL → yaz → PASS.
- [ ] **Step 5:** Commit "Waiter app: kitchen and check printing".

### Task 9: Server — sahib girişi və tətbiqə görə yeniləmə

**Files:**
- Modify: `routes/web.php` (native qrupuna `Route::post('/owner-login', [NativeController::class, 'ownerLogin'])->middleware('throttle:login')->name('owner-login');`)
- Modify: `app/Http/Controllers/NativeController.php` (`ownerLogin(Request $request): JsonResponse`)
- Modify: `app/Models/HubRelease.php` (`ANDROID_WAITER = 'android_waiter'`, `ANDROID_OWNER = 'android_owner'`, `PLATFORMS`-a "Ofisiant tətbiqi", "Sahib tətbiqi")
- Modify: `app/Http/Controllers/Api/AndroidUpdateController.php` (`app` sahəsi: `kassa|waiter|owner`, default `kassa`)
- Modify: superadmin buraxılış forması (platforma seçimi `PLATFORMS`-dan gəlirsə dəyişiklik lazım deyil — yoxla)
- Test: `tests/Feature/OwnerLoginTest.php`, `tests/Feature/AndroidUpdateTest.php` (varsa əlavə, yoxsa yarat)

**Interfaces:**
- Produces: `POST native/owner-login {email, password, app_version}` → `{"user": {"id","name","role","scopes"}, "shop": "<restoran adı>"}`, sessiya cookie-si. Yalnız `role = admin` və aktiv; sahibin restoranı `deployment` nə olursa olsun buludda işləyir (oxumaq). Xəta: 422 `email` "Email və ya parol yanlışdır." / "Bu tətbiq restoran sahibi üçündür.".
- `POST api/android/update {version, key?, app}` → `app=waiter` olanda `HubRelease::ANDROID_WAITER` platformasının versiyası.

- [ ] **Step 1:** Testlər:
  - `test_admin_logs_in_and_gets_json_session` — `X-AlfaPOS-Native` ilə, sonra `GET dashboard/reports` 200.
  - `test_non_admin_cannot_use_owner_login` — kassir → 422 "Bu tətbiq restoran sahibi üçündür.".
  - `test_wrong_password_is_rejected_and_throttled` — 10 səhv → "Çox giriş cəhdi" mesajı.
  - `test_owner_of_hub_restaurant_can_read_but_not_write` — hub tenant: GET 200, POST bloklanır (`BlockHubCloudWrites`).
  - `test_update_check_offers_the_waiter_release_only_to_waiter_app`.
- [ ] **Step 2:** `php artisan test --compact tests/Feature/OwnerLoginTest.php tests/Feature/AndroidUpdateTest.php` → FAIL.
- [ ] **Step 3:** Yaz (`AuthController::login`-in yoxlamaları ilə eyni: `is_active`, tenant statusu). **Step 4:** Run → PASS; `vendor/bin/pint --dirty --format agent`.
- [ ] **Step 5:** Commit "Native owner login and per-app Android update channel".

### Task 9a: Server — ofisiant telefonları kassa sayına düşmür

İstifadəçinin qərarı (2026-11-27): ofisiant telefonları nə Windows lisenziyasının kassa sayına (`max_terminals`), nə də bulud planının cihaz limitinə (`plans.max_devices`) düşmür. Bunun qarşılığında ofisiant cihazının sessiyası ödəniş qəbul edə bilmir — yoxsa planşet kassanı "ofisiant" kimi qoşub limiti keçmək olardı.

**Files:**
- Modify: `app/Services/Hub/LanDevices.php` (`pair(string $code, string $name, string $kind = 'kassa')`, cihaz qeydində `kind`; `hasRoom()` yalnız `kind !== 'waiter'` cihazları sayır; `verify()` cihazın `kind`-ini qaytara bilsin: `deviceKind(string $key): ?string`)
- Modify: `app/Models/PosDevice.php` + miqrasiya `pos_devices.kind` (string, default `'kassa'`) — `hasRoomFor()` yalnız kassaları sayır
- Modify: `app/Http/Controllers/NativeController.php` (`pair` `kind` qəbul edir: `in:kassa,waiter`; `login` cihazın `kind`-ini sessiyaya yazır: `session(['native_device_kind' => ...])`)
- Create: `app/Http/Middleware/BlockWaiterDevicePayments.php` — sessiyada `native_device_kind = waiter` olanda ödəniş marşrutları 403 "Ödəniş kassada qəbul olunur."; `bootstrap/app.php`-da web qrupuna əlavə
- Ödəniş marşrutları: `dashboard/orders/pay` və POS-da ödənişi bağlayan marşrutlar (`routes/web.php`-da `pay`, `checkout`, `invoices.*.pay` adlarını yoxla və siyahını middleware-də adla saxla)
- Modify: Ayarlar → Əlavə kassalar / Android kassalar siyahısında ofisiant telefonları ayrıca "Ofisiant telefonu" nişanı ilə
- Modify (Task 4-ə): `WaiterAuth.pair` `kind = "waiter"` göndərir
- Test: `tests/Feature/WaiterDeviceTest.php`

**Interfaces:**
- Produces: `POST native/pair {code, name, kind}` — `kind` default `kassa` (köhnə kassalar dəyişmədən işləyir).

- [ ] **Step 1:** Testlər:
  - `test_waiter_phones_do_not_use_a_hub_terminal_slot` — `max_terminals = 1` lisenziya, 3 ofisiant telefonu qoşulur; sonra kassa planşeti "Lisenziya 1 kassa üçündür…" ilə rədd edilir.
  - `test_waiter_phones_do_not_count_against_the_cloud_device_limit` — `max_devices = 1`, bir kassa + 2 ofisiant qoşulur.
  - `test_waiter_device_session_cannot_take_payment` — ofisiant cihazı ilə PIN girişi, ödəniş marşrutu 403; sifariş göndərmək 200.
  - `test_old_kassa_pairing_without_kind_still_counts` — `kind` göndərməyən cütləşmə kassa sayılır.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Yaz; miqrasiya həm mərkəzi bazada. **Step 4:** Run → PASS; pint.
- [ ] **Step 5:** Commit "Waiter phones don't use kassa slots and can't take payments".

### Task 10: `:owner` tətbiqi — giriş və "Bu gün"

**Files:**
- Create: `owner/build.gradle.kts` (`applicationId = "app.alfapos.owner"`, `versionName = "1.0.0"`, `versionCode = 1`, eyni imza)
- Create: `owner/src/main/AndroidManifest.xml`, `res/mipmap-*` (kassa ikonu + göy fon)
- Create: `owner/src/main/java/app/alfapos/owner/MainActivity.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/owner/OwnerAuth.kt`, `owner/ui/OwnerApp.kt`, `owner/ui/TodayScreen.kt`
- Test: `shared/src/commonTest/.../owner/OwnerAuthTest.kt`, `owner/src/test/.../OwnerScreensTest.kt`

**Interfaces:**
- Consumes: `ApiClient` (server həmişə `https://alfapos.app`), Task 9 endpoint-i.
- Produces: `class OwnerAuth(store: KeyValueStore, api: ApiClient)` — `suspend fun login(email: String, password: String): Owner`, `suspend fun logout()`, `fun savedEmail(): String?`; `@Composable fun OwnerApp(state: OwnerState)` — alt naviqasiya: Bu gün, Hesabatlar, Anbar, Ləğvlər, Fakturalar.
- "Bu gün" kassanın `DashboardPage` istifadə etdiyi endpoint-dən (`ui/admin/DashboardPages.kt:126`).
- [ ] **Step 1:** Testlər: `login_posts_email_and_password`, `wrong_password_shows_server_message`, ekran: `login_screen`, `today_screen_shows_sales`, `session_expired_returns_to_login`.
- [ ] **Step 2–4:** FAIL → yaz → PASS.
- [ ] **Step 5:** `gradle.bat :owner:assembleRelease` → APK. Commit "Owner app: login and today".

### Task 11: Sahib — hesabatlar, anbar, ləğvlər, fakturalar

**Files:**
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/owner/ui/ReportsScreen.kt`, `StockScreen.kt`, `ReturnsScreen.kt`, `InvoicesScreen.kt`
- Create: `shared/src/commonMain/kotlin/app/alfapos/shared/owner/OwnerData.kt`
- Test: `OwnerDataTest.kt`, `OwnerScreensTest.kt` (əlavə)

**Interfaces:**
- Produces: `class OwnerData(api: ApiClient)`:
  - `suspend fun reports(): List<ReportLink>` — `GET dashboard/reports`; `suspend fun report(slug: String, from: String, to: String, branchId: Long?): ReportTable` — `GET dashboard/reports/{slug}` (kassanın `ReportsPage` formatı: sütunlar, sətirlər, cəm).
  - `suspend fun stock(): List<StockRow>` — `GET dashboard/inventory`; az qalanlar (`quantity <= min`) yuxarıda.
  - `suspend fun returns(page: Int)`, `suspend fun invoices(page: Int)`, `suspend fun invoice(id: Long)`.
- Heç bir ekranda dəyişdirmə düyməsi yoxdur.
- [ ] **Step 1:** Testlər: `report_table_parses_columns_rows_and_total`, `stock_puts_low_items_first`, `owner_data_only_uses_get` (MockEngine bütün sorğuların `GET` olduğunu yoxlayır), ekran screenshotları.
- [ ] **Step 2–4:** FAIL → yaz → PASS.
- [ ] **Step 5:** Commit "Owner app: reports, stock, returns and invoices".

### Task 12: Yeniləmə və buraxılış

**Files:**
- Create: `shared/src/androidMain/kotlin/app/alfapos/shared/update/Updater.kt` (kassanın `data/Updater.kt` + `InstallReceiver.kt` axını, `app` parametri ilə)
- Modify: `waiter/...MainActivity.kt`, `owner/...MainActivity.kt` (açılışda yoxlama)
- Create: `README.md` (iki tətbiqin yığılması, imza, yeniləmə)
- Test: `shared/src/androidUnitTest/.../UpdaterTest.kt`

**Interfaces:**
- Produces: `class Updater(context: Context, app: String, api: ApiClient)` — `suspend fun check(version: String, key: String?): Release?`, `fun install(release: Release)`.
- [ ] **Step 1:** Test `update_check_sends_app_name` (`app=waiter`).
- [ ] **Step 2–4:** FAIL → yaz → PASS.
- [ ] **Step 5:** Tam yığma: `gradle.bat :waiter:assembleRelease :owner:assembleRelease :shared:testDebugUnitTest :waiter:testDebugUnitTest :owner:testDebugUnitTest` → BUILD SUCCESSFUL. APK-lar `dist/AlfaPOS-Ofisiant-1.0.0.apk`, `dist/AlfaPOS-Sahib-1.0.0.apk` (gitignored).
- [ ] **Step 6:** Commit "Waiter and owner apps: self-update and release build".

### Task 13 (Apple hesabından sonra): iOS

**Files:**
- Create: `iosApp/` (Xcode layihəsi: `Waiter` və `Owner` target-ləri, `ComposeUIViewController { WaiterApp(...) }` / `OwnerApp(...)`)
- Create: `shared/src/iosMain/kotlin/app/alfapos/shared/...` (`defaultEngine()` = Darwin, `KeyValueStore` = `NSUserDefaults`, `ReceiptPrinter` = Ktor raw socket, `platformName() = "ios"`)
- Create: `.github/workflows/ios.yml` (macos-14, `-Palfapos.ios=true`, simulator build; imza və TestFlight yalnız `APPLE_*` secret-ləri olanda)
- Info.plist: `NSLocalNetworkUsageDescription`, `NSAppTransportSecurity.NSAllowsLocalNetworking = true`.

- [ ] **Step 1:** `gradle.bat :shared:compileKotlinMetadata` Windows-da keçir; iOS kodu CI-də `:shared:iosSimulatorArm64Test` ilə yoxlanır.
- [ ] **Step 2:** CI-də simulator yığması yaşıl.
- [ ] **Step 3:** Apple hesabı açılanda: sertifikat, profil, App Store Connect API açarı secret-lərə; TestFlight yükləməsi.
- [ ] **Step 4:** Commit "iOS: waiter and owner apps from the shared module".
