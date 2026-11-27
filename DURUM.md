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

## Doğrulanan / doğrulanmayan
- Doğrulandı (yerel): yol silme betiği küçük sahte haritada doğru çalışıyor.
- Doğrulanmadı: gerçek Türkiye verisinde eşleşmeler, şerit oranı, katmanlı paket rotası.

## Açık sorular
- Mecidiyeköy / 1. köprü öncesi silinecek yolun tam yeri kullanıcıdan alınacak.
- Valhalla'da doğrudan "virajlı yol" ayarı yok; sonra özel çözüm gerekecek.

## Devam noktası
- 1. aşama workflow'u ilk kez çalışıyor; sonucunu oku, hataları düzelt, raporu kullanıcıya ver.
