//! yol_tamponu: bir çizgiyi verilen genişlikte (toplam genişlik, her yana yarısı) tampon çokgene çevirir.

use geo::{Buffer, Coord, LineString, Point};

use crate::cografya::DERECE_M;
use crate::{Konum, YasakBolge};

fn ozet(cizgi: &[Konum], genislik_m: f64) -> u64 {
    // FNV-1a: aynı çizgi + genişlik → aynı id
    let mut h: u64 = 0xcbf29ce484222325;
    let mut ekle = |x: f64| {
        for b in ((x * 1e6).round() as i64).to_le_bytes() {
            h ^= b as u64;
            h = h.wrapping_mul(0x100000001b3);
        }
    };
    for k in cizgi {
        ekle(k.lat);
        ekle(k.lon);
    }
    ekle(genislik_m);
    h
}

pub fn yol_tamponu(cizgi: &[Konum], genislik_m: f64, ad: String) -> YasakBolge {
    let gecerli: Vec<&Konum> = cizgi
        .iter()
        .filter(|k| k.lat.is_finite() && k.lon.is_finite())
        .collect();
    let id = format!("yol-{:016x}", ozet(cizgi, genislik_m));
    if gecerli.is_empty() || !(genislik_m.is_finite() && genislik_m > 0.0) {
        return YasakBolge {
            id,
            ad,
            halka: vec![],
        };
    }
    // Yerel metre düzlemi (ilk noktanın etrafında)
    let lat0 = gecerli.iter().map(|k| k.lat).sum::<f64>() / gecerli.len() as f64;
    let lon0 = gecerli.iter().map(|k| k.lon).sum::<f64>() / gecerli.len() as f64;
    let cos = lat0.to_radians().cos();
    let ileri = |k: &Konum| Coord {
        x: (k.lon - lon0) * DERECE_M * cos,
        y: (k.lat - lat0) * DERECE_M,
    };
    let geri = |c: &Coord<f64>| Konum {
        lat: lat0 + c.y / DERECE_M,
        lon: lon0 + c.x / (DERECE_M * cos),
    };
    let mut koordlar: Vec<Coord<f64>> = gecerli.iter().map(|k| ileri(k)).collect();
    koordlar.dedup();
    let yaricap = genislik_m / 2.0;
    let mp = if koordlar.len() == 1 {
        Point(koordlar[0]).buffer(yaricap)
    } else {
        LineString(koordlar).buffer(yaricap)
    };
    // En büyük parçanın dış halkası (tek çizgi için tek parça çıkar)
    let en_buyuk = mp.0.iter().max_by(|a, b| {
        use geo::Area;
        a.unsigned_area()
            .partial_cmp(&b.unsigned_area())
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    let halka = en_buyuk
        .map(|p| p.exterior().0.iter().map(geri).collect())
        .unwrap_or_default();
    YasakBolge { id, ad, halka }
}

#[cfg(test)]
mod testler {
    use super::*;
    use crate::cografya::{halkada, mesafe_m};

    #[test]
    fn duz_cizgi_tamponu() {
        let c = vec![
            Konum {
                lat: 41.0,
                lon: 29.0,
            },
            Konum {
                lat: 41.0,
                lon: 29.01,
            },
        ];
        let z = yol_tamponu(&c, 40.0, "Deneme".into());
        assert_eq!(z.ad, "Deneme");
        assert!(z.id.starts_with("yol-"));
        assert!(z.halka.len() >= 4);
        assert_eq!(z.halka.first(), z.halka.last(), "kapalı halka");
        // Çizginin üstü içeride, 15 m yanı içeride, 30 m yanı dışarıda
        let d = |m: f64| m / DERECE_M;
        assert!(halkada(41.0, 29.005, &z.halka));
        assert!(halkada(41.0 + d(15.0), 29.005, &z.halka));
        assert!(!halkada(41.0 + d(30.0), 29.005, &z.halka));
        assert!(!halkada(41.0 - d(30.0), 29.005, &z.halka));
        // Uçların 15 m ötesi içeride (yuvarlak uç), 30 m ötesi dışarıda
        let lon_d = |m: f64| m / (DERECE_M * 41f64.to_radians().cos());
        assert!(halkada(41.0, 29.01 + lon_d(15.0), &z.halka));
        assert!(!halkada(41.0, 29.01 + lon_d(30.0), &z.halka));
        // Tüm halka noktaları çizgiden ~20 m uzakta
        for p in &z.halka {
            let x = p.lon.clamp(29.0, 29.01);
            let dist = mesafe_m(p.lat, p.lon, 41.0, x);
            assert!((dist - 20.0).abs() < 1.5, "dist={dist}");
        }
        // Aynı girdi → aynı id
        assert_eq!(yol_tamponu(&c, 40.0, "x".into()).id, z.id);
    }

    #[test]
    fn keskin_donus_tek_halka() {
        // Kısa parçalı U dönüşü: kendini kesen halka üretmemeli
        let mut c = Vec::new();
        for i in 0..20 {
            c.push(Konum {
                lat: 41.0,
                lon: 29.0 + i as f64 * 0.0001,
            });
        }
        for i in (0..20).rev() {
            c.push(Konum {
                lat: 41.0002,
                lon: 29.0 + i as f64 * 0.0001,
            });
        }
        let z = yol_tamponu(&c, 30.0, "U".into());
        // iki kol arası (~22 m) tampona dahil
        assert!(halkada(41.0001, 29.001, &z.halka));
        assert!(!halkada(41.001, 29.001, &z.halka));
    }

    #[test]
    fn bos_girdi() {
        assert!(yol_tamponu(&[], 30.0, "b".into()).halka.is_empty());
        let c = vec![Konum {
            lat: 41.0,
            lon: 29.0,
        }];
        let z = yol_tamponu(&c, 30.0, "nokta".into());
        assert!(halkada(41.0, 29.0, &z.halka));
    }
}
