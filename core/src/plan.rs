//! rota_planla: yasak bölge kuralları, iki parçalı rota ve virajlı mod (docs/ARAYUZ.md).

use crate::cografya::{bolge_ici_m, konum_mesafe, mesafe_m, Bolgeler, DERECE_M};
use crate::istek::{istek, IstekSecenek, Varyant};
use crate::osrm::{birlestir, cevap_oku, OsrmRota};
use crate::viraj;
use crate::{
    Konum, PlanHatasi, RotaAyarlari, RotaMotoru, RotaPlani, VirajModu, YasakBolge, YasakNokta,
};

/// Aday giriş noktası sınırın bu kadar dışında.
pub const DISARI_M: f64 = 250.0;
/// Sınır boyunca aday aralığı.
pub const ADAY_ARALIK_M: f64 = 400.0;
/// En çok bu kadar aday (hedefe en yakın olanlar) denenir; telefonda süreyi sınırlar.
pub const MAKS_ADAY: usize = 24;
/// Bölge içi metre ölçüm adımı.
pub const ADIM_M: f64 = 15.0;
/// Yasaklı rotada ölçüm hatası payı (sınıra değen tek parça).
const SIFIR_PAYI_M: f64 = 1.0;

/// Motor çağrısı hatası.
#[derive(Debug, Clone)]
pub enum CagriHatasi {
    /// Valhalla rota bulamadı ya da cevap bozuk.
    Rota(String),
    /// Motorun kendisi hata verdi (Kotlin tarafı).
    Motor(String),
}

impl CagriHatasi {
    fn mesaj(&self) -> &str {
        match self {
            CagriHatasi::Rota(m) | CagriHatasi::Motor(m) => m,
        }
    }
}

/// Ölçülmüş aday rota.
#[derive(Clone, Debug)]
pub struct Aday {
    pub ad: String,
    pub rota: OsrmRota,
    pub ic_m: f64,
    pub puan: f64,
}

pub struct Planlayici<'a> {
    pub motor: &'a dyn RotaMotoru,
    pub ayar: &'a RotaAyarlari,
    pub bolgeler: &'a [YasakBolge],
    pub b: Bolgeler<'a>,
    /// (0.3.0) Silinen yolların noktaları (tüm isteklere eklenir).
    pub noktalar: &'a [YasakNokta],
    pub cagri_sayisi: usize,
}

fn km_metni(m: f64) -> String {
    format!("{:.1}", m / 1000.0).replace('.', ",")
}

impl<'a> Planlayici<'a> {
    pub fn yeni(
        motor: &'a dyn RotaMotoru,
        ayar: &'a RotaAyarlari,
        bolgeler: &'a [YasakBolge],
    ) -> Self {
        Planlayici {
            motor,
            ayar,
            bolgeler,
            b: Bolgeler::yeni(bolgeler),
            noktalar: &[],
            cagri_sayisi: 0,
        }
    }

    /// Silinen yol noktalarını ekler (her istekte exclude_locations).
    pub fn noktalarla(mut self, noktalar: &'a [YasakNokta]) -> Self {
        self.noktalar = noktalar;
        self
    }

    /// Tek istek; tüm rotaları (ana + alternatif) ölçerek döndürür.
    pub fn cagir(
        &mut self,
        noktalar: &[Konum],
        yasakli: bool,
        varyant: Varyant,
        alternatif: u32,
    ) -> Result<Vec<Aday>, CagriHatasi> {
        let g = istek(
            noktalar,
            self.ayar,
            &IstekSecenek {
                yasak: if yasakli { Some(self.bolgeler) } else { None },
                noktalar: self.noktalar,
                varyant,
                alternatif,
            },
        );
        self.cagri_sayisi += 1;
        let metin = match self.motor.rota_ham(g.to_string()) {
            Ok(m) => m,
            Err(e) => {
                let m = e.to_string();
                // valhalla-mobile Valhalla hatasını istisna olarak da verebilir
                return Err(
                    if m.contains("error_code") || m.contains("No path") || m.contains("442") {
                        CagriHatasi::Rota(m)
                    } else {
                        CagriHatasi::Motor(m)
                    },
                );
            }
        };
        let rotalar = cevap_oku(&metin).map_err(|e| CagriHatasi::Rota(e.0))?;
        Ok(rotalar
            .into_iter()
            .enumerate()
            .map(|(i, r)| {
                let ic_m = bolge_ici_m(&r.sekil, &self.b, ADIM_M);
                let puan = viraj::rota_puani(&r.adim_sekilleri());
                let ad = if i == 0 {
                    varyant.ad().to_string()
                } else {
                    format!("{} alt{}", varyant.ad(), i)
                };
                Aday {
                    ad,
                    rota: r,
                    ic_m,
                    puan,
                }
            })
            .collect())
    }

    /// Virajlı mod adayları: (normal, otoyolsuz, kısa) × alternates 2. Hepsi yasaklı.
    pub fn viraj_adaylari(&mut self, a: &Konum, b: &Konum) -> Result<Vec<Aday>, CagriHatasi> {
        let mut liste = Vec::new();
        let mut son_hata = None;
        for v in [Varyant::Normal, Varyant::Otoyolsuz, Varyant::Kisa] {
            match self.cagir(&[a.clone(), b.clone()], true, v, 2) {
                Ok(mut r) => liste.append(&mut r),
                Err(e) => son_hata = Some(e),
            }
        }
        if liste.is_empty() {
            return Err(son_hata.unwrap_or(CagriHatasi::Rota("aday yok".into())));
        }
        Ok(liste)
    }

    /// Yasaklı normal plan: bölgeye hiç girmeyen en iyi rota (virajlı moda göre).
    fn yasakli_plan(&mut self, a: &Konum, b: &Konum) -> Result<Option<Aday>, CagriHatasi> {
        let adaylar = match viraj::tolerans(&self.ayar.viraj) {
            None => self.cagir(&[a.clone(), b.clone()], true, Varyant::Normal, 0)?,
            Some(_) => self.viraj_adaylari(a, b)?,
        };
        let temiz: Vec<Aday> = adaylar
            .into_iter()
            .filter(|x| x.ic_m < SIFIR_PAYI_M)
            .collect();
        Ok(viraj_sec(temiz, &self.ayar.viraj))
    }

    /// Bölge sınırının `DISARI_M` dışında, `ADAY_ARALIK_M` aralıklı aday noktalar (hiçbir bölgede değil).
    pub fn aday_noktalari(&self, z: &YasakBolge) -> Vec<Konum> {
        let h = &z.halka;
        let n = h.len() as f64;
        let m_lat = h.iter().map(|p| p.lat).sum::<f64>() / n;
        let m_lon = h.iter().map(|p| p.lon).sum::<f64>() / n;
        let cos = m_lat.to_radians().cos();
        let mut out = Vec::new();
        let mut halka: Vec<&Konum> = h.iter().collect();
        if h.first() != h.last() {
            halka.push(&h[0]);
        }
        for w in halka.windows(2) {
            let (p1, p2) = (w[0], w[1]);
            let l = konum_mesafe(p1, p2);
            let k_say = ((l / ADAY_ARALIK_M).floor() as usize).max(1);
            for k in 0..k_say {
                let t = k as f64 / k_say as f64;
                let la = p1.lat + (p2.lat - p1.lat) * t;
                let lo = p1.lon + (p2.lon - p1.lon) * t;
                // merkezden dışa doğru (metre düzleminde) DISARI_M it
                let dy = (la - m_lat) * DERECE_M;
                let dx = (lo - m_lon) * DERECE_M * cos;
                let d = dx.hypot(dy);
                let d = if d > 0.0 { d } else { 1.0 };
                let yeni = Konum {
                    lat: la + dy / d * DISARI_M / DERECE_M,
                    lon: lo + dx / d * DISARI_M / (DERECE_M * cos),
                };
                if !self.b.icinde(yeni.lat, yeni.lon) {
                    out.push(yeni);
                }
            }
        }
        out
    }

    /// İki parçalı rota. `giris=true`: a → aday (yasaklı), aday → b (yasaksız).
    /// `giris=false` (başlangıç bölgede): a → aday (yasaksız), aday → b (yasaklı).
    pub fn iki_parca(
        &mut self,
        a: &Konum,
        b: &Konum,
        z: &YasakBolge,
        giris: bool,
    ) -> Option<(Aday, Konum)> {
        let hedef = if giris { b } else { a };
        let mut noktalar = self.aday_noktalari(z);
        noktalar.sort_by(|p, q| {
            konum_mesafe(p, hedef)
                .partial_cmp(&konum_mesafe(q, hedef))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        noktalar.truncate(MAKS_ADAY);
        // Yasaksız parça (bölgeye giren parça) her aday için
        let mut serbest: Vec<(Aday, Konum)> = Vec::new();
        for p in noktalar {
            let ist = if giris {
                [p.clone(), b.clone()]
            } else {
                [a.clone(), p.clone()]
            };
            if let Ok(mut r) = self.cagir(&ist, false, Varyant::Normal, 0) {
                serbest.push((r.remove(0), p));
            }
        }
        serbest.sort_by(|x, y| {
            (x.0.ic_m, x.0.rota.sure())
                .partial_cmp(&(y.0.ic_m, y.0.rota.sure()))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        for (s, p) in serbest {
            let ist = if giris {
                [a.clone(), p.clone()]
            } else {
                [p.clone(), b.clone()]
            };
            let Ok(r) = self.cagir(&ist, true, Varyant::Normal, 0) else {
                continue;
            };
            let Some(y) = r.into_iter().find(|x| x.ic_m < SIFIR_PAYI_M) else {
                continue;
            };
            let (ilk, ikinci, metin) = if giris {
                (
                    &y,
                    &s,
                    "Yasak bölge giriş noktası. Bölge içinde dikkatli sürün.",
                )
            } else {
                (&s, &y, "Yasak bölgeden çıktınız. Rota devam ediyor.")
            };
            let m = birlestir(&ilk.rota, &ikinci.rota, Some(metin));
            let ic_m = bolge_ici_m(&m.sekil, &self.b, ADIM_M);
            let puan = viraj::rota_puani(&m.adim_sekilleri());
            return Some((
                Aday {
                    ad: "iki parça".into(),
                    rota: m,
                    ic_m,
                    puan,
                },
                p,
            ));
        }
        None
    }

    fn en_yakin_bolge(&self, k: &Konum) -> Option<(&'a YasakBolge, f64)> {
        self.b
            .liste
            .iter()
            .map(|(z, _)| {
                let d = z
                    .halka
                    .iter()
                    .map(|p| mesafe_m(p.lat, p.lon, k.lat, k.lon))
                    .fold(f64::INFINITY, f64::min);
                (*z, d)
            })
            .min_by(|x, y| x.1.partial_cmp(&y.1).unwrap_or(std::cmp::Ordering::Equal))
    }

    pub fn planla(&mut self, a: &Konum, b: &Konum, izin: bool) -> Result<RotaPlani, PlanHatasi> {
        for k in [a, b] {
            if !(k.lat.is_finite() && k.lon.is_finite())
                || k.lat.abs() > 90.0
                || k.lon.abs() > 180.0
            {
                return Err(PlanHatasi::Ic {
                    mesaj: format!("geçersiz konum {:?}", k),
                });
            }
        }
        let bas_z = self.b.hangisi(a.lat, a.lon);
        let var_z = self.b.hangisi(b.lat, b.lon);

        // Varış bölgede
        if let Some(z) = var_z {
            if !izin {
                return Err(PlanHatasi::YasakBolgeGerekli {
                    bolge: z.ad.clone(),
                });
            }
            if bas_z.is_some() {
                let r = self.serbest_tek(a, b)?;
                let uyari = format!(
                    "Başlangıç ve varış yasak bölgede ({}); rota {} km bölge içinden geçiyor",
                    z.ad,
                    km_metni(r.ic_m)
                );
                return Ok(plan(r, Some(uyari)));
            }
            return match self.iki_parca(a, b, z, true) {
                Some((r, _)) => {
                    let uyari = format!(
                        "Varış yasak bölgede ({}), {} km içeride",
                        z.ad,
                        km_metni(r.ic_m)
                    );
                    Ok(plan(r, Some(uyari)))
                }
                None => self.son_care(a, b, z),
            };
        }
        // Başlangıç bölgede: en az içeride kalarak çık (onay gerekmez: sürücü zaten içeride)
        if let Some(z) = bas_z {
            return match self.iki_parca(a, b, z, false) {
                Some((r, _)) => {
                    let uyari = format!(
                        "Başlangıç yasak bölgede ({}); bölgeden çıkış {} km",
                        z.ad,
                        km_metni(r.ic_m)
                    );
                    Ok(plan(r, Some(uyari)))
                }
                None => self.son_care(a, b, z),
            };
        }
        // İkisi de dışarıda
        let ilk_hata = match self.yasakli_plan(a, b) {
            Ok(Some(r)) => return Ok(plan(r, None)),
            Ok(None) => CagriHatasi::Rota("yasaklı rota bölgeye giriyor".into()),
            Err(e) => e,
        };
        // Yasaksız rota bölgeye hiç girmiyorsa onu kullan (yasaklı istek başka sebeple düştü)
        let serbest = match self.cagir(&[a.clone(), b.clone()], false, Varyant::Normal, 0) {
            Ok(mut r) => r.remove(0),
            Err(e) => return Err(hata_cevir(e, Some(&ilk_hata))),
        };
        if serbest.ic_m < SIFIR_PAYI_M {
            return Ok(plan(serbest, None));
        }
        // Yasaklı rota yok (sınırdaki nokta, tek yön): sıkışan uca yakın bölge etrafında iki parça
        let (za, da) = self.en_yakin_bolge(a).ok_or_else(|| PlanHatasi::Ic {
            mesaj: "bölge yok".into(),
        })?;
        let (zb, db) = self.en_yakin_bolge(b).ok_or_else(|| PlanHatasi::Ic {
            mesaj: "bölge yok".into(),
        })?;
        let (z, giris) = if db <= da { (zb, true) } else { (za, false) };
        let sonuc = self
            .iki_parca(a, b, z, giris)
            .or_else(|| self.iki_parca(a, b, z, !giris));
        match sonuc {
            Some((r, _)) if r.ic_m < SIFIR_PAYI_M => Ok(plan(r, None)),
            Some((r, _)) => {
                if !izin {
                    return Err(PlanHatasi::YasakBolgeGerekli {
                        bolge: z.ad.clone(),
                    });
                }
                let uyari = format!(
                    "Yasak bölgeye ({}) girmeden rota bulunamadı; {} km bölge içinden geçiyor",
                    z.ad,
                    km_metni(r.ic_m)
                );
                Ok(plan(r, Some(uyari)))
            }
            None => {
                if !izin {
                    return Err(PlanHatasi::YasakBolgeGerekli {
                        bolge: z.ad.clone(),
                    });
                }
                let uyari = format!(
                    "Yasak bölgeye ({}) girmeden rota bulunamadı; rota {} km bölge içinden geçiyor",
                    z.ad,
                    km_metni(serbest.ic_m)
                );
                Ok(plan(serbest, Some(uyari)))
            }
        }
    }

    fn serbest_tek(&mut self, a: &Konum, b: &Konum) -> Result<Aday, PlanHatasi> {
        self.cagir(&[a.clone(), b.clone()], false, Varyant::Normal, 0)
            .map(|mut r| r.remove(0))
            .map_err(|e| hata_cevir(e, None))
    }

    /// Hiçbir aday çalışmadı: yasaksız tek rota + uyarı.
    fn son_care(&mut self, a: &Konum, b: &Konum, z: &YasakBolge) -> Result<RotaPlani, PlanHatasi> {
        let r = self.serbest_tek(a, b)?;
        let uyari = format!(
            "Yasak bölge ({}) için uygun giriş/çıkış noktası bulunamadı; rota {} km bölge içinden geçiyor",
            z.ad,
            km_metni(r.ic_m)
        );
        Ok(plan(r, Some(uyari)))
    }
}

fn hata_cevir(e: CagriHatasi, onceki: Option<&CagriHatasi>) -> PlanHatasi {
    let ek = onceki
        .map(|o| format!(" (yasaklı istek: {})", o.mesaj()))
        .unwrap_or_default();
    match e {
        CagriHatasi::Rota(m) => PlanHatasi::RotaYok {
            mesaj: format!("{m}{ek}"),
        },
        CagriHatasi::Motor(m) => PlanHatasi::Motor {
            mesaj: format!("{m}{ek}"),
        },
    }
}

/// Virajlı moda göre seçim (Kapalı: en hızlı).
pub fn viraj_sec(adaylar: Vec<Aday>, mod_: &VirajModu) -> Option<Aday> {
    let tol = viraj::tolerans(mod_).unwrap_or(0.0);
    let puanlar: Vec<(f64, f64)> = adaylar
        .iter()
        .map(|x| {
            (
                x.rota.sure(),
                if viraj::tolerans(mod_).is_some() {
                    x.puan
                } else {
                    -x.rota.sure()
                },
            )
        })
        .collect();
    let i = viraj::sec(&puanlar, tol)?;
    adaylar.into_iter().nth(i)
}

fn plan(r: Aday, uyari: Option<String>) -> RotaPlani {
    RotaPlani {
        osrm_rota_json: r.rota.rota.to_string(),
        ara_noktalar: r.rota.durak_konumlari(),
        yasak_icinde_m: r.ic_m.round().max(0.0) as u32,
        uyari,
        viraj_puani: r.puan,
    }
}
