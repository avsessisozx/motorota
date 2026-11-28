# DURUM – MotoRota

## Sürüm
- Henüz sürüm yok. Tarih: 2026-11-28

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

## Açık sorular
- Virajlı yol motor seviyesinde değil, aday seçimiyle (bilinen sınır).
- İlk commit mesajında oturum linki kaldı (force push izni yoktu).

## Devam noktası
- main'de Rust çekirdek iskeleti (core/) ve sözleşme (docs/ARAYUZ.md) var.
- 3 işçi: isci/veri, isci/core, isci/android dalları. Yönetici birleştirir.
