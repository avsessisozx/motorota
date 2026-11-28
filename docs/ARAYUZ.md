# MotoRota – Parçalar arası sözleşme

Bu dosya üç parçanın (veri, Rust çekirdek, Android kabuk) birbirine nasıl bağlandığını tanımlar.
Değiştirmek sadece yöneticinin işidir. İşçiler buna uyar.

## Klasör sahipliği

| Parça | Klasörler | Workflow |
|---|---|---|
| Veri | `veri/`, `scripts/` | `.github/workflows/veri-*.yml` |
| Rust çekirdek | `core/` | `.github/workflows/core.yml` |
| Android kabuk | `android/` | `.github/workflows/android.yml` |
| Yönetici | `docs/`, `README.md`, `DURUM.md` (durum dalı) | – |

Her işçi sadece kendi klasörüne yazar. Her işçi kendi dalında çalışır
(`isci/veri`, `isci/core`, `isci/android`); main'e sadece yönetici birleştirir.

## Veri paketleri (GitHub Releases)

Etiket `veri-AAAA-AA-GG` (tam Türkiye) ve `veri-test` (sadece İstanbul, emülatör testi için).
Her etikette aynı dosya adları:

| Dosya | İçerik |
|---|---|
| `rota.tar` | Valhalla rota dosyaları (`valhalla_build_extract` ile tek tar). Yollar silinmiş. |
| `harita.pmtiles` | Vektör harita (OpenMapTiles şeması). |
| `arama.sqlite` | Adres/yer arama veritabanı (şema aşağıda). |
| `paket.json` | `{"surum": "...", "tarih": "...", "dosyalar": {"rota.tar": {"boyut": n, "sha256": "..."}, ...}}` |
| `istanbul-rota.tar`, `istanbul-harita.pmtiles`, `istanbul-arama.sqlite` | (0.2.0) Aynı veriden İstanbul kutusu (27.95,40.80,29.95,41.60). Her `veri-AAAA-AA-GG` release'inde Türkiye dosyalarının yanında bulunur; `paket.json` hepsini listeler. |

(0.2.0) `veri-AAAA-AA-GG` her ayın 1'inde GitHub'da kendiliğinden üretilir (cron). Veri release'leri
"prerelease" olarak işaretlenir ki GitHub'ın "latest" sürümü her zaman uygulama sürümü (`v*`) olsun.
Uygulama veri ararken prerelease'leri de listeler; uygulama güncellemesi ararken sadece `v*` etiketlerine bakar
ve APK dosyası `MotoRota.apk` adını taşır.

Uygulama içindeki sabit dosyalar (APK `assets/`): harita stili `stil.json` (açık) ve (0.2.0) `stil-koyu.json` (koyu, turuncu vurgulu, aynı yer tutucular), yazı tipleri (glyph pbf),
simgeler (sprite), varsayılan yasak bölgeler `yasak-bolgeler.geojson` (`veri/` klasöründen kopyalanır).

### arama.sqlite şeması
```sql
CREATE TABLE yer(id INTEGER PRIMARY KEY, ad TEXT, tur TEXT, il TEXT, ilce TEXT, mahalle TEXT,
                 lat REAL, lon REAL, onem INTEGER);
CREATE VIRTUAL TABLE yer_fts USING fts5(ad, il, ilce, mahalle, content='yer', content_rowid='id',
                 tokenize="unicode61 remove_diacritics 2");
```
`tur`: `il`, `ilce`, `mahalle`, `sokak`, `adres`, `benzinlik`, `tamirci`, `yer`.
Arama metni ve veritabanı Türkçe küçük harfe çevrilerek eşleşir (İ→i, I→ı).

(0.2.0) **Katlama kuralı (veri ve çekirdek birebir aynı uygular):** önce Türkçe küçük harf (İ→i, I→ı),
sonra ı→i, ş→s, ç→c, ğ→g, ö→o, ü→u, â→a, î→i, û→u. `yer_fts` dizinine katlanmış metin yazılır, sorgu da
katlanıp her kelime önek (`"kelime"*`) olarak aranır. Böylece "nisantasi" ve "Nişantaşı" aynı sonucu verir.
Sıralama: önce FTS eşleşme kalitesi ve `onem` (il/ilçe sokağın önünde), `yakin` verilmişse eşit önemdekiler
arasında yakın olan önce.

## Rust çekirdek (crate `motorota_core`, UniFFI ile Kotlin'e açılır)

Kotlin paketi: `com.avsessisozx.motorota.core`.

```rust
#[derive(uniffi::Record, Clone)] pub struct Konum { pub lat: f64, pub lon: f64 }

#[derive(uniffi::Enum, Clone)] pub enum VirajModu { Kapali, Hafif, Cok }   // Hafif: +%30 süre, Çok: +%100

#[derive(uniffi::Record, Clone)] pub struct RotaAyarlari {
    pub otoyoldan_kacin: bool, pub ucretliden_kacin: bool,
    pub ara_yol_tercih: bool, pub toprak_yol: bool, pub viraj: VirajModu,
}

#[derive(uniffi::Record, Clone)] pub struct YasakBolge { pub id: String, pub ad: String, pub halka: Vec<Konum> }

#[derive(uniffi::Record)] pub struct RotaPlani {
    pub osrm_rota_json: String,       // Ferrostar createRouteFromOsrmRoute'a verilecek tek OSRM rota nesnesi
    pub ara_noktalar: Vec<Konum>,     // rotadaki duraklar (başlangıç, gerekirse giriş noktası, varış)
    pub yasak_icinde_m: u32,          // yasak bölge içinde geçen metre
    pub uyari: Option<String>,        // Türkçe kullanıcı uyarısı (ör. "Varış yasak bölgede, 1,4 km içeride")
    pub viraj_puani: f64,
}

#[uniffi::export(callback_interface)]
pub trait RotaMotoru: Send + Sync {
    /// Valhalla `route` çağrısı: istek JSON → cevap JSON (Kotlin'de valhalla.routeRaw).
    fn rota_ham(&self, istek_json: String) -> Result<String, MotorHatasi>;
}

#[uniffi::export] pub fn rota_planla(motor: Box<dyn RotaMotoru>, baslangic: Konum, varis: Konum,
    ayar: RotaAyarlari, bolgeler: Vec<YasakBolge>, iceri_girise_izin: bool) -> Result<RotaPlani, PlanHatasi>;
#[uniffi::export] pub fn bolgede_mi(k: Konum, bolgeler: Vec<YasakBolge>) -> Option<String>; // bölge id
#[uniffi::export] pub fn yol_tamponu(cizgi: Vec<Konum>, genislik_m: f64, ad: String) -> YasakBolge;
#[uniffi::export] pub fn ara(db_yolu: String, sorgu: String, yakin: Option<Konum>, sinir: u32) -> Result<Vec<YerSonucu>, AramaHatasi>;
#[uniffi::export] pub fn surum() -> String;
```

### rota_planla kuralları (CI testleriyle doğrulandı, `scripts/test_yasak_viraj.py`)
1. İstek: `format: "osrm"`, `banner_instructions`, `voice_instructions`, `language: "tr-TR"`,
   `units: "kilometers"`, `costing: "motorcycle"`, Ferrostar'ın `filters` alanı,
   `exclude_polygons` = tüm bölgelerin halkaları ([lon, lat] sırası).
   `otoyoldan_kacin` → `use_highways: 0`, `ucretliden_kacin` → `exclude_tolls`/`use_tolls: 0`,
   `ara_yol_tercih` → `use_highways: 0` + `use_trails: 1`, `toprak_yol=false` → `use_trails: 0`.
2. Varış (veya başlangıç) bölgede değilse ve rota bulunursa: bölge içinde 0 m olmalı (her zaman kontrol et).
3. Rota bulunamazsa veya varış bölgedeyse: `iceri_girise_izin=false` ise `PlanHatasi::YasakBolgeGerekli`
   (Kotlin uyarı gösterir). `true` ise iki parçalı rota: bölge sınırının 250 m dışında, her 400 m'de
   bir aday giriş noktası; varışa bölge içinde en az metreyle ulaşan aday seçilir; ilk parça yasaklı,
   ikinci parça yasaksız; iki cevap tek OSRM rotada (iki bacak) birleştirilir.
   Adaylar, varış parçasının bölge içi metresine göre sıralanır; ilk parçası (yasaklı) da bulunan
   ilk aday seçilir (CI'da bazı adaylarda ilk parça "No path" verdi). Varış bölgede olmasa da yasaklı
   rota "No path" verirse (sınırdaki noktalar, tek yönlü yollar) aynı iki parçalı yöntem uygulanır.
   Hiçbir aday çalışmazsa yasaksız tek rota + uyarı.
4. Virajlı mod: aday istekler (normal, otoyolsuz, kısa) × `alternates: 2`; süresi en hızlının
   (1 + tolerans) katını geçmeyenler arasından **kavşak dönüşleri hariç** viraj puanı en yüksek olan.
   Puan: her manevranın şekli, baştan/sondan 40 m kırpılmış, 300 m'den kısa olanlar hariç,
   10 m'den kısa parçalar atlanır, 120°'den büyük yön değişimleri sayılmaz; °/km.
5. Yolda yeniden hesaplamada da aynı fonksiyon çağrılır; `iceri_girise_izin` sadece kullanıcı rota
   oluştururken uyarıyı onayladıysa `true` olur.

## Hata raporu
Android tarafı her hatayı "Hata raporu" ekranında kopyalanabilir metin olarak tutar:
sürüm, cihaz, Android sürümü, paket sürümleri, son 200 log satırı, son rota isteği (konumlar yuvarlanmış).
