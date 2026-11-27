# MotoRota

Motosiklet için yapılmış, internetsiz çalışan navigasyon uygulaması (Android).

**Durum:** Geliştirme aşamasında, henüz kullanılabilir sürüm yok.

## Ne yapacak

- Motosiklete göre rota: otoyol ve ücretli yoldan kaçınma, ara yol tercihi, toprak yol aç/kapa
- İstenmeyen yolları haritadan tamamen silme (`veri/yol-silme.txt`)
- Şerit gösterme
- İnternetsiz harita: büyük şehirler ve bölgeler ayrı paketler, rotaya göre gerekli olanlar iner
- Yoldayken Rahatsız Etmeyin modu, ekranın açık kalması, bildirim ayarları

## Kullanılan açık kaynak parçalar

- [Valhalla](https://github.com/valhalla/valhalla) – rota hesabı (MIT)
- [Ferrostar](https://github.com/stadiamaps/ferrostar) – navigasyon çekirdeği, Rust (BSD-3)
- [MapLibre](https://maplibre.org) – harita çizimi (BSD)

Harita verisi: © OpenStreetMap katkıcıları, [ODbL](https://www.openstreetmap.org/copyright) lisansıyla.
