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

## Açık sorular
- Paket yapısı kararı: tüm Türkiye (~1.1 GB) mi, ana yol haritası + koridor mu (test gerekli)?
- Mecidiyeköy / 1. köprü öncesi silinecek yolun tam yeri kullanıcıdan alınacak.
- Virajlı yol tercihi Valhalla'da yok; use_trails etkisiz. Sonra özel çözüm.
- İlk commit mesajında oturum linki kaldı (force push izni yoktu).

## Devam noktası
- Kullanıcıdan paket yapısı kararı bekleniyor. Sonra 2. aşama (ajanlarla kodlama) planı.
