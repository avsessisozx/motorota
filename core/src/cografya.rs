//! Coğrafi yardımcılar: mesafe, nokta-çokgen, polyline6, bölge içi metre.

use crate::{Konum, YasakBolge};

/// Ekvatorda bir derecenin metre karşılığı (R * pi / 180).
pub const DERECE_M: f64 = 111_195.0;

/// Kısa mesafeler için düzlem yaklaşımı (Türkiye ölçeğinde birkaç metre hata).
pub fn mesafe_m(a_lat: f64, a_lon: f64, b_lat: f64, b_lon: f64) -> f64 {
    let orta = ((a_lat + b_lat) / 2.0).to_radians().cos();
    let dx = (b_lon - a_lon) * DERECE_M * orta;
    let dy = (b_lat - a_lat) * DERECE_M;
    dx.hypot(dy)
}

pub fn konum_mesafe(a: &Konum, b: &Konum) -> f64 {
    mesafe_m(a.lat, a.lon, b.lat, b.lon)
}

/// Işın atma ile nokta-çokgen testi (halka [lat, lon] Konum listesi).
pub fn halkada(lat: f64, lon: f64, halka: &[Konum]) -> bool {
    let n = halka.len();
    if n < 3 {
        return false;
    }
    let mut ic = false;
    let mut j = n - 1;
    for i in 0..n {
        let (xi, yi) = (halka[i].lon, halka[i].lat);
        let (xj, yj) = (halka[j].lon, halka[j].lat);
        if (yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi {
            ic = !ic;
        }
        j = i;
    }
    ic
}

/// Bir bölgenin sınır kutusu (lat_min, lat_max, lon_min, lon_max).
#[derive(Clone, Copy, Debug)]
pub struct Kutu {
    pub lat0: f64,
    pub lat1: f64,
    pub lon0: f64,
    pub lon1: f64,
}

impl Kutu {
    pub fn halka(h: &[Konum]) -> Kutu {
        let mut k = Kutu {
            lat0: f64::INFINITY,
            lat1: f64::NEG_INFINITY,
            lon0: f64::INFINITY,
            lon1: f64::NEG_INFINITY,
        };
        for p in h {
            k.lat0 = k.lat0.min(p.lat);
            k.lat1 = k.lat1.max(p.lat);
            k.lon0 = k.lon0.min(p.lon);
            k.lon1 = k.lon1.max(p.lon);
        }
        k
    }
    pub fn icinde(&self, lat: f64, lon: f64) -> bool {
        lat >= self.lat0 && lat <= self.lat1 && lon >= self.lon0 && lon <= self.lon1
    }
}

/// Hızlı arama için bölgeler + kutuları.
pub struct Bolgeler<'a> {
    pub liste: Vec<(&'a YasakBolge, Kutu)>,
}

impl<'a> Bolgeler<'a> {
    pub fn yeni(b: &'a [YasakBolge]) -> Self {
        Bolgeler {
            liste: b
                .iter()
                .filter(|z| z.halka.len() >= 3)
                .map(|z| (z, Kutu::halka(&z.halka)))
                .collect(),
        }
    }
    pub fn hangisi(&self, lat: f64, lon: f64) -> Option<&'a YasakBolge> {
        self.liste
            .iter()
            .find(|(z, k)| k.icinde(lat, lon) && halkada(lat, lon, &z.halka))
            .map(|(z, _)| *z)
    }
    pub fn icinde(&self, lat: f64, lon: f64) -> bool {
        self.hangisi(lat, lon).is_some()
    }
    pub fn bos(&self) -> bool {
        self.liste.is_empty()
    }
}

/// Şekli (lat, lon) `adim_m` metrede bir sıklaştırarak bölge içinde geçen metreyi ölçer.
/// Her küçük parçanın orta noktası bölgedeyse parçanın uzunluğu eklenir.
pub fn bolge_ici_m(sekil: &[(f64, f64)], bolgeler: &Bolgeler, adim_m: f64) -> f64 {
    if bolgeler.bos() {
        return 0.0;
    }
    let mut toplam = 0.0;
    for w in sekil.windows(2) {
        let (a, b) = (w[0], w[1]);
        let l = mesafe_m(a.0, a.1, b.0, b.1);
        if l <= 0.0 {
            continue;
        }
        let n = ((l / adim_m).floor() as usize).max(1);
        let parca = l / n as f64;
        for k in 0..n {
            let t = (k as f64 + 0.5) / n as f64;
            let lat = a.0 + (b.0 - a.0) * t;
            let lon = a.1 + (b.1 - a.1) * t;
            if bolgeler.icinde(lat, lon) {
                toplam += parca;
            }
        }
    }
    toplam
}

pub fn sekil_uzunlugu(sekil: &[(f64, f64)]) -> f64 {
    sekil
        .windows(2)
        .map(|w| mesafe_m(w[0].0, w[0].1, w[1].0, w[1].1))
        .sum()
}

/// Google polyline çözümü; `hassasiyet` 6 → 1e6. Sonuç (lat, lon).
pub fn polyline_coz(s: &str, hassasiyet: u32) -> Result<Vec<(f64, f64)>, String> {
    let carpan = 10f64.powi(hassasiyet as i32);
    let b = s.as_bytes();
    let mut i = 0usize;
    let (mut lat, mut lon) = (0i64, 0i64);
    let mut out = Vec::new();
    while i < b.len() {
        let mut deger = [0i64; 2];
        for d in deger.iter_mut() {
            let mut shift = 0u32;
            let mut res = 0i64;
            loop {
                if i >= b.len() {
                    return Err("polyline yarım kaldı".into());
                }
                let c = b[i] as i64 - 63;
                i += 1;
                if !(0..64).contains(&c) || shift > 60 {
                    return Err("polyline geçersiz karakter".into());
                }
                res |= (c & 0x1f) << shift;
                shift += 5;
                if c < 0x20 {
                    break;
                }
            }
            *d = if res & 1 != 0 { !(res >> 1) } else { res >> 1 };
        }
        lat += deger[0];
        lon += deger[1];
        out.push((lat as f64 / carpan, lon as f64 / carpan));
    }
    Ok(out)
}

pub fn polyline_kodla(noktalar: &[(f64, f64)], hassasiyet: u32) -> String {
    let carpan = 10f64.powi(hassasiyet as i32);
    let mut out = String::new();
    let (mut plat, mut plon) = (0i64, 0i64);
    for &(la, lo) in noktalar {
        let lat = (la * carpan).round() as i64;
        let lon = (lo * carpan).round() as i64;
        for d in [lat - plat, lon - plon] {
            let mut v = if d < 0 { !(d << 1) } else { d << 1 };
            while v >= 0x20 {
                out.push((((v & 0x1f) | 0x20) as u8 + 63) as char);
                v >>= 5;
            }
            out.push((v as u8 + 63) as char);
        }
        plat = lat;
        plon = lon;
    }
    out
}

#[cfg(test)]
mod testler {
    use super::*;

    fn kare() -> YasakBolge {
        // ~1.1 km x ~0.84 km kare (İstanbul enleminde)
        YasakBolge {
            id: "k".into(),
            ad: "Kare".into(),
            halka: vec![
                Konum {
                    lat: 41.0,
                    lon: 29.0,
                },
                Konum {
                    lat: 41.0,
                    lon: 29.01,
                },
                Konum {
                    lat: 41.01,
                    lon: 29.01,
                },
                Konum {
                    lat: 41.01,
                    lon: 29.0,
                },
                Konum {
                    lat: 41.0,
                    lon: 29.0,
                },
            ],
        }
    }

    #[test]
    fn nokta_cokgen() {
        let z = kare();
        assert!(halkada(41.005, 29.005, &z.halka));
        assert!(!halkada(41.02, 29.005, &z.halka));
        assert!(!halkada(41.005, 28.999, &z.halka));
    }

    #[test]
    fn bolge_ici_metre() {
        let z = [kare()];
        let b = Bolgeler::yeni(&z);
        // Kareyi batıdan doğuya, ortasından kesen 3 km'lik çizgi: içeride ~ 0.01° boylam
        let sekil = vec![(41.005, 28.99), (41.005, 29.02)];
        let ic = bolge_ici_m(&sekil, &b, 15.0);
        let beklenen = mesafe_m(41.005, 29.0, 41.005, 29.01);
        assert!((ic - beklenen).abs() < 20.0, "ic={ic} beklenen={beklenen}");
        let dis = vec![(41.02, 28.99), (41.02, 29.02)];
        assert_eq!(bolge_ici_m(&dis, &b, 15.0), 0.0);
    }

    #[test]
    fn polyline_gidis_donus() {
        let n = vec![(41.0123456, 29.0001), (41.02, 28.95), (40.5, 30.123456)];
        let s = polyline_kodla(&n, 6);
        let c = polyline_coz(&s, 6).unwrap();
        for (a, b) in n.iter().zip(c.iter()) {
            assert!((a.0 - b.0).abs() < 1e-6 && (a.1 - b.1).abs() < 1e-6);
        }
        // Bilinen örnek (Google, hassasiyet 5)
        let g = polyline_coz("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5).unwrap();
        assert!((g[0].0 - 38.5).abs() < 1e-9 && (g[0].1 + 120.2).abs() < 1e-9);
        assert!((g[2].0 - 43.252).abs() < 1e-9 && (g[2].1 + 126.453).abs() < 1e-9);
    }
}
