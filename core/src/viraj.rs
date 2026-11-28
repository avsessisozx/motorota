//! Viraj puanı: yol boyunca kıvrılma (°/km), kavşak dönüşleri hariç.
//! `scripts/test_yasak_viraj.py` içindeki `yol_viraj_puani` ile aynı kurallar.

use crate::cografya::mesafe_m;

/// Şeklin km başına toplam yön değişimi. 10 m'den kısa parçalar atlanır (uzunluğa sayılır),
/// 120°'den büyük yön değişimleri sayılmaz.
pub fn sekil_puani(sekil: &[(f64, f64)]) -> f64 {
    let mut toplam = 0.0;
    let mut uz = 0.0;
    let mut onceki: Option<f64> = None;
    for w in sekil.windows(2) {
        let (a, b) = (w[0], w[1]);
        let orta = ((a.0 + b.0) / 2.0).to_radians().cos();
        let dx = (b.1 - a.1) * orta;
        let dy = b.0 - a.0;
        let l = mesafe_m(a.0, a.1, b.0, b.1);
        uz += l;
        if l < 10.0 {
            continue;
        }
        let yon = dy.atan2(dx).to_degrees();
        if let Some(o) = onceki {
            let fark = ((yon - o + 180.0).rem_euclid(360.0) - 180.0).abs();
            if fark < 120.0 {
                toplam += fark;
            }
        }
        onceki = Some(yon);
    }
    if uz > 0.0 {
        toplam / (uz / 1000.0)
    } else {
        0.0
    }
}

/// Baştan `m` metre kırpar (en az 2 nokta kalır).
fn bastan_kirp(p: &[(f64, f64)], m: f64) -> &[(f64, f64)] {
    let mut kalan = m;
    let mut i = 0;
    while p.len() - i > 2 {
        let l = mesafe_m(p[i].0, p[i].1, p[i + 1].0, p[i + 1].1);
        if l > kalan {
            break;
        }
        kalan -= l;
        i += 1;
    }
    &p[i..]
}

/// Manevra şekillerinden rota puanı: her manevra 300 m'den kısa ise hariç,
/// baştan/sondan 40 m kırpılır; puanlar manevra uzunluğuyla ağırlıklandırılır.
pub fn rota_puani(adimlar: &[Vec<(f64, f64)>]) -> f64 {
    let mut derece = 0.0;
    let mut km_t = 0.0;
    for parca in adimlar {
        if parca.len() < 3 {
            continue;
        }
        let uz = crate::cografya::sekil_uzunlugu(parca);
        if uz < 300.0 {
            continue;
        }
        let bas = bastan_kirp(parca, 40.0).to_vec();
        let mut ters: Vec<_> = bas.into_iter().rev().collect();
        ters = bastan_kirp(&ters, 40.0).to_vec();
        let ic: Vec<_> = ters.into_iter().rev().collect();
        if ic.len() < 3 {
            continue;
        }
        let km = uz / 1000.0;
        derece += sekil_puani(&ic) * km;
        km_t += km;
    }
    if km_t > 0.0 {
        derece / km_t
    } else {
        0.0
    }
}

/// Tolerans: Hafif %30, Çok %100.
pub fn tolerans(m: &crate::VirajModu) -> Option<f64> {
    match m {
        crate::VirajModu::Kapali => None,
        crate::VirajModu::Hafif => Some(0.3),
        crate::VirajModu::Cok => Some(1.0),
    }
}

/// (süre, puan) listesinden: süresi en hızlının (1+tol) katını geçmeyenler arasında en yüksek puanlının indeksi.
pub fn sec(adaylar: &[(f64, f64)], tol: f64) -> Option<usize> {
    let en_hizli = adaylar.iter().map(|a| a.0).fold(f64::INFINITY, f64::min);
    if !en_hizli.is_finite() {
        return None;
    }
    let mut en: Option<usize> = None;
    for (i, a) in adaylar.iter().enumerate() {
        if a.0 <= en_hizli * (1.0 + tol) + 1e-9 {
            match en {
                Some(j) if adaylar[j].1 >= a.1 => {}
                _ => en = Some(i),
            }
        }
    }
    en
}

#[cfg(test)]
mod testler {
    use super::*;

    /// Doğu yönünde, `adim_m` aralıklı, her noktada `don` derece sola kıvrılan çizgi.
    fn kivrik(n: usize, adim_m: f64, don: f64) -> Vec<(f64, f64)> {
        let mut p = vec![(41.0, 29.0)];
        let mut yon: f64 = 0.0;
        for _ in 0..n {
            let (la, lo) = *p.last().unwrap();
            let dy = adim_m * yon.to_radians().sin() / crate::cografya::DERECE_M;
            let dx = adim_m * yon.to_radians().cos()
                / (crate::cografya::DERECE_M * f64::to_radians(la).cos());
            p.push((la + dy, lo + dx));
            yon += don;
        }
        p
    }

    #[test]
    fn duz_yol_sifir() {
        let s = kivrik(50, 20.0, 0.0);
        assert!(sekil_puani(&s) < 1.0);
        assert!(rota_puani(&[s]) < 1.0);
    }

    #[test]
    fn kivrik_yol_puan() {
        // 20 m'de bir 5° → km'de ~250°
        let s = kivrik(100, 20.0, 5.0);
        let p = sekil_puani(&s);
        assert!((p - 247.5).abs() < 10.0, "p={p}");
        assert!((rota_puani(&[s]) - 250.0).abs() < 15.0);
    }

    #[test]
    fn kavsak_donusu_sayilmaz() {
        // İki düz manevra, aralarında 90° kavşak dönüşü: her biri ayrı manevra → puan ~0
        let a = kivrik(30, 20.0, 0.0);
        let son = *a.last().unwrap();
        let mut b = vec![son];
        for i in 1..=30 {
            b.push((son.0 + i as f64 * 20.0 / crate::cografya::DERECE_M, son.1));
        }
        assert!(rota_puani(&[a.clone(), b.clone()]) < 1.0);
        // Aynı şekil tek manevra olsaydı dönüş sayılırdı
        let mut tek = a.clone();
        tek.extend_from_slice(&b[1..]);
        assert!(sekil_puani(&tek) > 50.0);
        // 300 m'den kısa manevra hariç
        assert_eq!(rota_puani(&[kivrik(10, 20.0, 10.0)]), 0.0);
        // 120°'den büyük kırılma sayılmaz
        assert!(sekil_puani(&[(41.0, 29.0), (41.0, 29.001), (41.0, 29.0)]) < 1.0);
    }

    #[test]
    fn secim_toleransi() {
        let a = [(100.0, 50.0), (125.0, 90.0), (140.0, 300.0), (200.0, 400.0)];
        assert_eq!(sec(&a, 0.3), Some(1));
        assert_eq!(sec(&a, 1.0), Some(3));
        assert_eq!(sec(&a, 0.0), Some(0));
        assert_eq!(sec(&[], 0.3), None);
    }
}
