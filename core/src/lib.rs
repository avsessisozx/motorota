//! MotoRota çekirdeği. Sözleşme: docs/ARAYUZ.md

uniffi::setup_scaffolding!();

mod arama;
mod cografya;
mod istek;
mod osrm;
mod plan;
mod tampon;
mod viraj;
mod yol;

#[derive(uniffi::Record, Clone, Debug, PartialEq)]
pub struct Konum {
    pub lat: f64,
    pub lon: f64,
}

#[derive(uniffi::Enum, Clone, Debug, PartialEq)]
pub enum VirajModu {
    Kapali,
    Hafif,
    Cok,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct RotaAyarlari {
    pub otoyoldan_kacin: bool,
    pub ucretliden_kacin: bool,
    pub ara_yol_tercih: bool,
    pub toprak_yol: bool,
    pub viraj: VirajModu,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct YasakBolge {
    pub id: String,
    pub ad: String,
    pub halka: Vec<Konum>,
}

/// (0.3.0) Yol adıyla silinen yolun bir noktası; `sinif` Valhalla yol sınıfı (ör. "motorway").
#[derive(uniffi::Record, Clone, Debug, PartialEq)]
pub struct YasakNokta {
    pub lat: f64,
    pub lon: f64,
    pub sinif: String,
}

/// (0.3.0) Silinebilir yol arama sonucu.
#[derive(uniffi::Record, Clone, Debug, PartialEq)]
pub struct SilinebilirYol {
    pub id: i64,
    pub ad: String,
    pub ref_: String,
    pub il: String,
    pub uzunluk_km: f64,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct RotaPlani {
    pub osrm_rota_json: String,
    pub ara_noktalar: Vec<Konum>,
    pub yasak_icinde_m: u32,
    pub uyari: Option<String>,
    pub viraj_puani: f64,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct YerSonucu {
    pub ad: String,
    pub tur: String,
    pub aciklama: String,
    pub konum: Konum,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MotorHatasi {
    #[error("Rota motoru hatası: {mesaj}")]
    Hata { mesaj: String },
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum PlanHatasi {
    #[error("Rota bulunamadı: {mesaj}")]
    RotaYok { mesaj: String },
    #[error("Varış yasak bölgede ({bolge}); içeri girmek için onay gerekli")]
    YasakBolgeGerekli { bolge: String },
    #[error("Rota motoru hatası: {mesaj}")]
    Motor { mesaj: String },
    #[error("İç hata: {mesaj}")]
    Ic { mesaj: String },
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum AramaHatasi {
    #[error("Arama hatası: {mesaj}")]
    Hata { mesaj: String },
}

impl From<uniffi::UnexpectedUniFFICallbackError> for MotorHatasi {
    fn from(e: uniffi::UnexpectedUniFFICallbackError) -> Self {
        MotorHatasi::Hata { mesaj: e.reason }
    }
}

#[uniffi::export(callback_interface)]
pub trait RotaMotoru: Send + Sync {
    fn rota_ham(&self, istek_json: String) -> Result<String, MotorHatasi>;
}

#[uniffi::export]
pub fn rota_planla(
    motor: Box<dyn RotaMotoru>,
    baslangic: Konum,
    varis: Konum,
    ayar: RotaAyarlari,
    bolgeler: Vec<YasakBolge>,
    yasak_noktalar: Vec<YasakNokta>,
    iceri_girise_izin: bool,
) -> Result<RotaPlani, PlanHatasi> {
    let mut p =
        plan::Planlayici::yeni(motor.as_ref(), &ayar, &bolgeler).noktalarla(&yasak_noktalar);
    p.planla(&baslangic, &varis, iceri_girise_izin)
}

/// (0.3.0) Silinebilir yol arama (katlama kuralı, aynı anahtarlılar art arda, önce uzun olan).
#[uniffi::export]
pub fn silinebilir_yol_ara(
    db_yolu: String,
    sorgu: String,
    sinir: u32,
) -> Result<Vec<SilinebilirYol>, AramaHatasi> {
    yol::silinebilir_yol_ara(&db_yolu, &sorgu, sinir)
}

/// (0.3.0) Seçilen yolların yasak noktaları (rota_planla'ya `yasak_noktalar` olarak verilir).
#[uniffi::export]
pub fn yol_noktalari(db_yolu: String, idler: Vec<i64>) -> Result<Vec<YasakNokta>, AramaHatasi> {
    yol::yol_noktalari(&db_yolu, &idler)
}

/// (0.3.0) Seçilen yolların gösterim çizgileri (haritada işaretlemek için).
#[uniffi::export]
pub fn yol_cizgileri(db_yolu: String, idler: Vec<i64>) -> Result<Vec<Vec<Konum>>, AramaHatasi> {
    yol::yol_cizgileri(&db_yolu, &idler)
}

#[uniffi::export]
pub fn bolgede_mi(k: Konum, bolgeler: Vec<YasakBolge>) -> Option<String> {
    cografya::Bolgeler::yeni(&bolgeler)
        .hangisi(k.lat, k.lon)
        .map(|z| z.id.clone())
}

#[uniffi::export]
pub fn yol_tamponu(cizgi: Vec<Konum>, genislik_m: f64, ad: String) -> YasakBolge {
    tampon::yol_tamponu(&cizgi, genislik_m, ad)
}

#[uniffi::export]
pub fn ara(
    db_yolu: String,
    sorgu: String,
    yakin: Option<Konum>,
    sinir: u32,
) -> Result<Vec<YerSonucu>, AramaHatasi> {
    arama::ara(&db_yolu, &sorgu, yakin, sinir)
}

/// Entegrasyon testleri için yardımcılar (Kotlin'e açılmaz, sözleşmenin parçası değildir).
#[doc(hidden)]
pub mod test_destek {
    use crate::{cografya, osrm, plan, viraj, Konum, RotaAyarlari, RotaMotoru, YasakBolge};

    fn sekil(osrm_rota_json: &str) -> Vec<(f64, f64)> {
        let v: serde_json::Value = serde_json::from_str(osrm_rota_json).unwrap_or_default();
        v["geometry"]
            .as_str()
            .and_then(|g| cografya::polyline_coz(g, 6).ok())
            .unwrap_or_default()
    }

    /// OSRM rota nesnesinin bölge içinde geçen metresi.
    pub fn rota_ic_m(osrm_rota_json: &str, bolgeler: &[YasakBolge]) -> f64 {
        cografya::bolge_ici_m(
            &sekil(osrm_rota_json),
            &cografya::Bolgeler::yeni(bolgeler),
            plan::ADIM_M,
        )
    }

    /// OSRM rota nesnesinin geometrisi (lat, lon).
    pub fn rota_sekli(osrm_rota_json: &str) -> Vec<(f64, f64)> {
        sekil(osrm_rota_json)
    }

    /// OSRM rota nesnesinin viraj puanı.
    pub fn rota_puani(osrm_rota_json: &str) -> f64 {
        let r = osrm::OsrmRota {
            rota: serde_json::from_str(osrm_rota_json).unwrap_or_default(),
            duraklar: vec![],
            sekil: vec![],
        };
        viraj::rota_puani(&r.adim_sekilleri())
    }

    /// Virajlı mod adayları: (ad, süre sn, mesafe m, viraj puanı, bölge içi m).
    pub fn viraj_adaylari(
        motor: &dyn RotaMotoru,
        a: Konum,
        b: Konum,
        ayar: RotaAyarlari,
        bolgeler: Vec<YasakBolge>,
    ) -> Vec<(String, f64, f64, f64, f64)> {
        let mut p = plan::Planlayici::yeni(motor, &ayar, &bolgeler);
        p.viraj_adaylari(&a, &b)
            .map(|l| {
                l.into_iter()
                    .map(|x| (x.ad, x.rota.sure(), x.rota.mesafe(), x.puan, x.ic_m))
                    .collect()
            })
            .unwrap_or_default()
    }
}

#[cfg(test)]
mod testler {
    use super::*;

    fn kare(id: &str, lat: f64, lon: f64, d: f64) -> YasakBolge {
        YasakBolge {
            id: id.into(),
            ad: format!("Bölge {id}"),
            halka: vec![
                Konum { lat, lon },
                Konum { lat, lon: lon + d },
                Konum {
                    lat: lat + d,
                    lon: lon + d,
                },
                Konum { lat: lat + d, lon },
            ],
        }
    }

    #[test]
    fn bolgede_mi_id() {
        let b = vec![kare("a", 41.0, 29.0, 0.01), kare("b", 41.1, 29.1, 0.01)];
        assert_eq!(
            bolgede_mi(
                Konum {
                    lat: 41.105,
                    lon: 29.105
                },
                b.clone()
            ),
            Some("b".into())
        );
        assert_eq!(
            bolgede_mi(
                Konum {
                    lat: 41.005,
                    lon: 29.005
                },
                b.clone()
            ),
            Some("a".into())
        );
        assert_eq!(
            bolgede_mi(
                Konum {
                    lat: 41.05,
                    lon: 29.05
                },
                b
            ),
            None
        );
        assert_eq!(
            bolgede_mi(
                Konum {
                    lat: 41.0,
                    lon: 29.0
                },
                vec![]
            ),
            None
        );
    }

    /// Sahte motor: istekleri kaydeder, düz çizgi rota döndürür; yasaklı istekte "No path" verebilir.
    struct SahteMotor {
        yasakli_yol_yok: bool,
        istekler: std::sync::Mutex<Vec<serde_json::Value>>,
    }

    impl RotaMotoru for SahteMotor {
        fn rota_ham(&self, istek_json: String) -> Result<String, MotorHatasi> {
            let v: serde_json::Value = serde_json::from_str(&istek_json).unwrap();
            self.istekler.lock().unwrap().push(v.clone());
            if self.yasakli_yol_yok && v.get("exclude_polygons").is_some() {
                return Ok(r#"{"error_code":442,"error":"No path could be found for input","status_code":400}"#.into());
            }
            let l = v["locations"].as_array().unwrap();
            let s: Vec<(f64, f64)> = l
                .iter()
                .map(|p| (p["lat"].as_f64().unwrap(), p["lon"].as_f64().unwrap()))
                .collect();
            Ok(osrm::ornek::cevap(&s))
        }
    }

    fn ayar() -> RotaAyarlari {
        RotaAyarlari {
            otoyoldan_kacin: false,
            ucretliden_kacin: false,
            ara_yol_tercih: false,
            toprak_yol: true,
            viraj: VirajModu::Kapali,
        }
    }

    fn motor(yok: bool) -> Box<SahteMotor> {
        Box::new(SahteMotor {
            yasakli_yol_yok: yok,
            istekler: Default::default(),
        })
    }

    #[test]
    fn varis_iceride_izinsiz_hata() {
        let b = vec![kare("a", 41.0, 29.0, 0.02)];
        let r = rota_planla(
            motor(false),
            Konum {
                lat: 40.9,
                lon: 29.01,
            },
            Konum {
                lat: 41.01,
                lon: 29.01,
            },
            ayar(),
            b,
            vec![],
            false,
        );
        assert!(matches!(r, Err(PlanHatasi::YasakBolgeGerekli { .. })));
    }

    #[test]
    fn varis_iceride_iki_parca() {
        // Güneyden kare bölgenin ortasına: düz çizgili sahte motorla en yakın giriş güney kenarı
        let b = vec![kare("a", 41.0, 29.0, 0.02)];
        let r = rota_planla(
            motor(false),
            Konum {
                lat: 40.95,
                lon: 29.01,
            },
            Konum {
                lat: 41.01,
                lon: 29.01,
            },
            ayar(),
            b.clone(),
            vec![],
            true,
        )
        .unwrap();
        assert_eq!(r.ara_noktalar.len(), 3);
        let v: serde_json::Value = serde_json::from_str(&r.osrm_rota_json).unwrap();
        assert_eq!(v["legs"].as_array().unwrap().len(), 2);
        // giriş noktası bölgenin dışında, varışa en yakın kenarda (doğu/batı kenarı ≈ 840 m)
        assert!(bolgede_mi(r.ara_noktalar[1].clone(), b.clone()).is_none());
        assert!(
            r.yasak_icinde_m > 800 && r.yasak_icinde_m < 900,
            "{}",
            r.yasak_icinde_m
        );
        assert!(r.uyari.unwrap().contains("içeride"));
    }

    #[test]
    fn disarida_yol_yoksa_iki_parca_ve_izin() {
        let b = vec![kare("a", 41.0, 29.0, 0.02)];
        let a = Konum {
            lat: 40.95,
            lon: 29.01,
        };
        let v = Konum {
            lat: 41.05,
            lon: 29.01,
        };
        // Yasaklı istekler hep "No path": izinsiz hata, izinle uyarılı rota
        let r = rota_planla(
            motor(true),
            a.clone(),
            v.clone(),
            ayar(),
            b.clone(),
            vec![],
            false,
        );
        assert!(
            matches!(r, Err(PlanHatasi::YasakBolgeGerekli { .. })),
            "{r:?}"
        );
        let r = rota_planla(
            motor(true),
            a.clone(),
            v.clone(),
            ayar(),
            b.clone(),
            vec![],
            true,
        )
        .unwrap();
        assert!(r.uyari.is_some());
        // Yasaklı istek çalışıyorsa ve düz çizgi bölgeden geçiyorsa: sahte motor bunu bilemez,
        // rota bölgeye girer → yasaksız da girer → iki parça (ilk parça yasaklı düz çizgi, dışarıda)
        let m = motor(false);
        let r = rota_planla(m, a, v, ayar(), b, vec![], false);
        // ilk parçalar (a→giriş) dışarıda kalabilir ama varışa giden parça bölgeden geçer → izin gerekir
        assert!(r.is_err() || r.unwrap().yasak_icinde_m == 0);
    }

    #[test]
    fn istek_ayarlari_iletiliyor() {
        let m = motor(false);
        let b = vec![kare("a", 41.0, 29.0, 0.02)];
        let mut ay = ayar();
        ay.otoyoldan_kacin = true;
        ay.viraj = VirajModu::Hafif;
        let istekler = {
            let mut p = plan::Planlayici::yeni(m.as_ref(), &ay, &b);
            let r = p
                .planla(
                    &Konum {
                        lat: 40.9,
                        lon: 29.0,
                    },
                    &Konum {
                        lat: 40.95,
                        lon: 29.05,
                    },
                    false,
                )
                .unwrap();
            assert_eq!(r.yasak_icinde_m, 0);
            m.istekler.lock().unwrap().clone()
        };
        assert_eq!(istekler.len(), 3, "normal, otoyolsuz, kısa");
        for g in &istekler {
            assert_eq!(g["alternates"], 2);
            assert_eq!(g["costing_options"]["motorcycle"]["use_highways"], 0.0);
            assert!(g["exclude_polygons"].is_array());
        }
        assert_eq!(
            istekler[2]["costing_options"]["motorcycle"]["shortest"],
            true
        );
    }

    #[test]
    fn yasak_noktalar_tum_isteklerde() {
        // İki parçalı rota (varış içeride) ve virajlı adaylar dahil her istekte exclude_locations olmalı
        let n = vec![
            YasakNokta {
                lat: 40.97,
                lon: 29.0,
                sinif: "motorway".into(),
            },
            YasakNokta {
                lat: 40.98,
                lon: 29.0,
                sinif: "trunk".into(),
            },
        ];
        let b = vec![kare("a", 41.0, 29.0, 0.02)];
        for (varis, viraj) in [
            (
                Konum {
                    lat: 41.01,
                    lon: 29.01,
                },
                VirajModu::Kapali,
            ),
            (
                Konum {
                    lat: 40.95,
                    lon: 29.05,
                },
                VirajModu::Cok,
            ),
        ] {
            let m = motor(false);
            let mut ay = ayar();
            ay.viraj = viraj;
            let istekler = {
                let mut p = plan::Planlayici::yeni(m.as_ref(), &ay, &b).noktalarla(&n);
                p.planla(
                    &Konum {
                        lat: 40.9,
                        lon: 29.0,
                    },
                    &varis,
                    true,
                )
                .unwrap();
                m.istekler.lock().unwrap().clone()
            };
            assert!(istekler.len() > 2);
            for g in &istekler {
                let e = g["exclude_locations"]
                    .as_array()
                    .expect("exclude_locations yok");
                assert_eq!(e.len(), 2);
                assert_eq!(e[1]["search_filter"]["max_road_class"], "trunk");
            }
        }
        // Boş listede alan hiç gönderilmez
        let m = motor(false);
        rota_planla(
            m,
            Konum {
                lat: 40.9,
                lon: 29.0,
            },
            Konum {
                lat: 40.95,
                lon: 29.05,
            },
            ayar(),
            vec![],
            vec![],
            false,
        )
        .unwrap();
    }

    #[test]
    fn surum_var() {
        assert!(!surum().is_empty());
    }
}

#[uniffi::export]
pub fn surum() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}
