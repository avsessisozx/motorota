# DURUM – MotoRota

## Sürüm
- v0.3.0 – 2026-11-29 – Android run 46283252419, emülatör 19/19. Yol adıyla silme (exclude_locations + yol sınıfı filtresi, silinebilir_yol tabloları), Boğaz uyarısı, uzunluk_km tek yön düzeltmesi. Doğrulanmayan: telefonda hız (tam Türkiye çok noktalı silmeler), gerçek sürüş. Not: motosiklet profili Boğaz köprülerini kullanmıyor gibi (vapur kullanıyor), doğrulanmadı.
- v0.2.0 – 2026-11-28 – Android run 46165291948, emülatör 17/17. Paket seçimi (İstanbul/Türkiye), temalar, uygulama içi güncelleme, yeni harita kartı, yol adı, arama katlama. Veri aylık cron (her ayın 1i). Doğrulanmayan: gerçek telefonda güncelleme kurulumu, ikon/açılış ekranı görseli, tam Türkiye indirmesi.
- v0.1.0 – 2026-11-28 – APK release (Android CI run 46139683429, emülatör testleri 11/11). Veri: veri-2026-11-28 (Türkiye), veri-test (İstanbul).

## Kararlar
- Android, motosiklet odaklı, internetsiz.
- Temel: Valhalla (rota) + Ferrostar (Rust navigasyon çekirdeği) + MapLibre (harita). GraphHopper elendi (telefonda resmi destek yok, Java).
- Dil: Rust; Android'in zorunlu kısmı ince Kotlin kabuk.
- Yol silme: rota ayarıyla değil, harita verisinden (veri/yol-silme.txt).
- Paketler: Türkiye ana yolları (katman 0+1) hep telefonda; megakentler ayrı, diğer iller bölge bölge; rotaya göre eksik paket iner. Paketler GitHub Releases'ta.
- Motosiklet davranışları: otoyol/ücretli yoldan kaçınma, virajlı/manzaralı seçenek, ara yol tercihi, toprak yol aç/kapa.
- Yolda: Rahatsız Etmeyin (sadece arama), ekran açık, bildirim sesli okuma/gizleme.
- Kodlama aşaması: yönetici ajan (kod yazmaz, yayını o yapar) + 3 işçi (veri, Rust beyin, Kotlin kabuk).

## Yapılanlar
- 1. aşama test altyapısı: .github/workflows/veri-testi.yml (Türkiye OSM indir, yol sil, şerit ölç, Valhalla tile, katmanlı paket, rota testleri).

## Doğrulanan / doğrulanmayan (2026-11-28, CI testi)
- Doğrulandı: Avrasya Tüneli (3), YSS Köprüsü (2), Osmangazi (2) parçası silindi; hiçbir test rotası bunları kullanmıyor. Nevşehir'deki aynı adlı küçük köprü yanlış eşleşmesi ana yol filtresiyle giderildi.
- Doğrulandı: İstanbul ana yollarında turn:lanes oranı %1.6 (lanes %38.6) -> şerit gösterimi çoğu kavşakta çıkmaz.
- Doğrulandı: motorcycle use_highways=0 çalışıyor; use_trails 0.7/1.0 test rotalarında hiçbir fark yaratmadı.
- Doğrulandı: boyutlar: katman0 52 MB, katman1 218 MB, katman2 tüm Türkiye 830 MB (İstanbul 95 MB). Tüm Türkiye ~1.1 GB.
- Doğrulandı: "ana yollar + sadece başlangıç/varış sokakları" ÇALIŞMIYOR (unconnected regions). "ana yollar + rota koridoru (±1 parça, 74 parça, 135 MB)" çalışıyor; koridor dışına çıkınca (Kastamonu) rota yok.
- Doğrulanmadı: ayrı "sadece ana yollar" haritasıyla koridor bulma fikri.

## Ek doğrulamalar (2026-11-28)
- Yasak bölge (veri/yasak-bolgeler.geojson, Mecidiyeköy-Şişli-Zincirlikuyu, kullanıcının çizdiği daireden ~300 m hassasiyetle): exclude_polygons hiç sızdırmadı.
- Varış içerideyse: sınır dışı aday giriş noktaları ile iki parçalı rota; Kadıköy→Nişantaşı bölge içi 4635 m → 1380 m. Bazı adaylarda ilk parça "No path" → sıralı deneme kuralı ARAYUZ.md'de.
- Sınıra yakın/tek yönlü noktalarda (Levent→Okmeydanı) yasaklı rota "No path" verebiliyor → iki parçalı yönteme düşülecek.
- Virajlı yol: aday rotalar (normal/otoyolsuz/kısa × alternates) + kavşaksız viraj puanı çalışıyor.
- Valhalla tr-TR yönlendirme dili var. MapLibre Android 11.8+ PMTiles destekliyor (yerel dosya doğrulanmadı).
- Sürümler: Ferrostar 0.59.0, valhalla-mobile 0.6.6 (Valhalla 3.9.2), valhalla-models 0.6.0, UniFFI 0.31.

## Kullanıcı kararları (2026-11-28)
- Tüm Türkiye tek paket.
- Mecidiyeköy bölgesi: yolda asla girilmez; varış içerideyse sadece rota oluştururken uyarı, onaylarsa girer.
- İlk sürüm eksiksiz: motosiklet ayarları, virajlı mod, kalıcı silme + yasak bölge + uygulamadan anında silme, şerit oku (veri olan yerde), adres arama, Türkçe sesli yönlendirme, Rahatsız Etmeyin, ekran açık, bildirim okuma/gizleme, tüm Türkiye internetsiz, hata raporu.
- OsmAnd ekstraları (hız sınırı, kamera, GPX, benzinlik, gece teması, favoriler) kullanıcı istemedikçe yok.

## v0.1.0 doğrulanan (CI/emülatör API 31)
- Yerel PMTiles harita çizimi, Taksim→Levent bölgeye 0 m, Nişantaşı onay diyaloğu, 60 sn simüle navigasyon + Türkçe TTS + DND aç/kapa, arama, hata raporu, bölge çizme/yol silme, ayar kalıcılığı, veri sha256.
- Rust çekirdek: core.yml gerçek Valhalla entegrasyon testi (isci/core run 46111129755).

## v0.1.0 doğrulanmayan
- Gerçek telefonda: 1.9 GB indirme/devam, GPS sürüş, Realme 7 Pro performansı, DND sırasında gelen arama, "Sesli oku" bildirim akışı, şerit gösterimi.
- Valhalla tile 3.9.3 (docker latest) vs telefon kütüphanesi 3.9.2: emülatörde veri-test ile çalıştı.

## Bilinen eksikler
- İstanbul ana yollarında turn:lanes %1.6 → şerit oku nadiren çıkar (veri eksiği).
- APK ~98 MB (Valhalla kütüphanesi).
- Çekirdek kararları (onaylandı): başlangıç bölgedeyse onaysız çıkış + uyarı; iki parçalı rotada virajlı mod yok; aday giriş 24 ile sınırlı.
- Android'de Valhalla exclude polygon sınırları 5000 km / 200k köşeye yükseltildi.
- İlk commit mesajında oturum linki kaldı (force push izni yok).
- Release oluşturma oturumdan yasak: yayın android.yml workflow_dispatch (surum girdisi) ile yapılır; notlar docs/surum-notlari/<etiket>.md.

## Devam noktası
- v0.3.0 yayında; kullanıcı uygulama içinden güncelleyebilir (0.2.0+). Gerçek yol testi ve hata raporu bekleniyor. Veri her ayın 1inde otomatik.
