//! Gerçek Valhalla ile entegrasyon testi. Sadece VALHALLA_URL varken çalışır.
//! Rapor: RAPOR_DOSYASI ortam değişkeni verilirse markdown tablo oraya yazılır.

use std::fmt::Write as _;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;

use ferrostar::routing_adapters::osrm::OsrmResponseParser;
use ferrostar::routing_adapters::RouteResponseParser;
use motorota_core::*;

struct HttpMotor {
    url: String,
    sayac: Arc<AtomicUsize>,
}

impl RotaMotoru for HttpMotor {
    fn rota_ham(&self, istek_json: String) -> Result<String, MotorHatasi> {
        self.sayac.fetch_add(1, Ordering::Relaxed);
        match ureq::post(&format!("{}/route", self.url))
            .set("Content-Type", "application/json")
            .send_string(&istek_json)
        {
            Ok(r) => r.into_string().map_err(|e| MotorHatasi::Hata {
                mesaj: e.to_string(),
            }),
            // Valhalla rota hatalarını 400 + JSON gövde ile verir; gövdeyi aynen döndür
            Err(ureq::Error::Status(_, r)) => r.into_string().map_err(|e| MotorHatasi::Hata {
                mesaj: e.to_string(),
            }),
            Err(e) => Err(MotorHatasi::Hata {
                mesaj: e.to_string(),
            }),
        }
    }
}

fn motor(url: &str) -> Box<HttpMotor> {
    sayacli(url, &Arc::new(AtomicUsize::new(0)))
}

fn sayacli(url: &str, sayac: &Arc<AtomicUsize>) -> Box<HttpMotor> {
    Box::new(HttpMotor {
        url: url.to_string(),
        sayac: sayac.clone(),
    })
}

fn bolgeler() -> Vec<YasakBolge> {
    let yol = concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../veri/yasak-bolgeler.geojson"
    );
    let v: serde_json::Value =
        serde_json::from_str(&std::fs::read_to_string(yol).unwrap()).unwrap();
    v["features"]
        .as_array()
        .unwrap()
        .iter()
        .enumerate()
        .map(|(i, f)| YasakBolge {
            id: format!("b{i}"),
            ad: f["properties"]["ad"]
                .as_str()
                .unwrap_or("bölge")
                .to_string(),
            halka: f["geometry"]["coordinates"][0]
                .as_array()
                .unwrap()
                .iter()
                .map(|p| Konum {
                    lat: p[1].as_f64().unwrap(),
                    lon: p[0].as_f64().unwrap(),
                })
                .collect(),
        })
        .collect()
}

fn n(ad: &str) -> Konum {
    let (lat, lon) = match ad {
        "Okmeydanı" => (41.0650, 28.9550),
        "Ortaköy" => (41.0475, 29.0260),
        "Bebek" => (41.0770, 29.0430),
        "Kabataş" => (41.0365, 28.9930),
        "Taksim" => (41.0370, 28.9850),
        "Levent" => (41.0820, 29.0100),
        "Kağıthane" => (41.0800, 28.9700),
        "Beşiktaş iskele" => (41.0420, 29.0070),
        "Nişantaşı" => (41.0500, 28.9940),
        "Kadıköy" => (40.9903, 29.0290),
        "Şile" => (41.1760, 29.6120),
        "Bursa" => (40.1950, 29.0600),
        "Uludağ" => (40.1000, 29.1300),
        _ => panic!("bilinmeyen nokta {ad}"),
    };
    Konum { lat, lon }
}

fn ayar(viraj: VirajModu) -> RotaAyarlari {
    RotaAyarlari {
        otoyoldan_kacin: false,
        ucretliden_kacin: false,
        ara_yol_tercih: false,
        toprak_yol: true,
        viraj,
    }
}

/// Ferrostar'ın OSRM ayrıştırıcısı ile Route'a çevir; (adım sayısı, örnek talimat) döndür.
fn ferrostar_ile(plan: &RotaPlani) -> Result<(usize, String), String> {
    let rota: serde_json::Value =
        serde_json::from_str(&plan.osrm_rota_json).map_err(|e| e.to_string())?;
    let duraklar: Vec<serde_json::Value> = plan
        .ara_noktalar
        .iter()
        .map(|k| serde_json::json!({"location": [k.lon, k.lat], "name": ""}))
        .collect();
    let tam = serde_json::json!({"code": "Ok", "routes": [rota], "waypoints": duraklar});
    let r = OsrmResponseParser::new(6)
        .parse_response(tam.to_string().into_bytes())
        .map_err(|e| format!("{e:?}"))?;
    let r = r.first().ok_or("rota yok")?;
    if r.steps.is_empty() || r.geometry.len() < 2 {
        return Err("boş rota".into());
    }
    if r.waypoints.len() != plan.ara_noktalar.len() {
        return Err("durak sayısı tutmuyor".into());
    }
    let metin: String = r
        .steps
        .iter()
        .flat_map(|s| {
            std::iter::once(s.instruction.clone())
                .chain(s.spoken_instructions.iter().map(|v| v.text.clone()))
        })
        .collect::<Vec<_>>()
        .join(" | ")
        .to_lowercase();
    let turkce = [
        "dön", "devam", "ilerle", "sağ", "sol", "varış", "hedef", "çık",
    ];
    if !turkce.iter().any(|k| metin.contains(k)) {
        return Err(format!(
            "Türkçe talimat yok: {}",
            metin.chars().take(200).collect::<String>()
        ));
    }
    if r.steps.iter().all(|s| s.spoken_instructions.is_empty())
        || r.steps.iter().all(|s| s.visual_instructions.is_empty())
    {
        return Err("sesli/görsel talimat yok".into());
    }
    let ornek = r
        .steps
        .get(1)
        .or(r.steps.first())
        .map(|s| s.instruction.clone())
        .unwrap_or_default();
    Ok((r.steps.len(), ornek))
}

fn km(p: &RotaPlani) -> f64 {
    let v: serde_json::Value = serde_json::from_str(&p.osrm_rota_json).unwrap();
    v["distance"].as_f64().unwrap_or(0.0) / 1000.0
}

#[test]
fn gercek_valhalla_senaryolari() {
    let Ok(url) = std::env::var("VALHALLA_URL") else {
        eprintln!("VALHALLA_URL yok; entegrasyon testi atlandı");
        return;
    };
    let b = bolgeler();
    let mut rapor = String::new();
    let mut hatalar: Vec<String> = Vec::new();

    // 1) Yasak bölge senaryoları
    let senaryolar = [
        ("Taksim", "Levent"),
        ("Okmeydanı", "Bebek"),
        ("Levent", "Kadıköy"),
        ("Kağıthane", "Kabataş"),
        ("Bebek", "Okmeydanı"),
        ("Levent", "Okmeydanı"),
        ("Taksim", "Nişantaşı"),
        ("Kadıköy", "Nişantaşı"),
        ("Okmeydanı", "Ortaköy"),
        ("Levent", "Beşiktaş iskele"),
        ("Nişantaşı", "Levent"),
    ];
    writeln!(
        rapor,
        "## Yasak bölge (Rust çekirdek, gerçek Valhalla)\n\n\
         Başlangıç içerideyse (Nişantaşı → Levent) çıkış rotası onaysız verilir.\n\n\
         | Rota | Varış içeride | Yasaksız: içeride m / km | İzinsiz | İzinli: içeride m / km / durak | Uyarı | Ferrostar adım | Çağrı |\n\
         |---|---|---|---|---|---|---|---|"
    )
    .unwrap();
    for (a, v) in senaryolar {
        let (ka, kv) = (n(a), n(v));
        let iceride = bolgede_mi(kv.clone(), b.clone()).is_some();
        let bas_iceride = bolgede_mi(ka.clone(), b.clone()).is_some();
        // yasaksız referans: bölge listesi boş
        let serbest = rota_planla(
            motor(&url),
            ka.clone(),
            kv.clone(),
            ayar(VirajModu::Kapali),
            vec![],
            vec![],
            false,
        );
        let (s_ic, s_km) = match &serbest {
            Ok(p) => (test_destek::rota_ic_m(&p.osrm_rota_json, &b), km(p)),
            Err(e) => {
                hatalar.push(format!("{a}→{v} yasaksız: {e}"));
                (f64::NAN, f64::NAN)
            }
        };
        // izinsiz
        let m1 = motor(&url);
        let izinsiz = match rota_planla(
            m1,
            ka.clone(),
            kv.clone(),
            ayar(VirajModu::Kapali),
            b.clone(),
            vec![],
            false,
        ) {
            Ok(p) => {
                let ic = test_destek::rota_ic_m(&p.osrm_rota_json, &b);
                if bas_iceride {
                    // Başlangıç içerideyse çıkış için onay gerekmez; ama yasaksızdan uzun kalmamalı ve uyarı olmalı
                    if p.uyari.is_none() || (s_ic.is_finite() && ic > s_ic + 15.0) {
                        hatalar.push(format!(
                            "{a}→{v} başlangıç içeride: uyarı yok ya da çıkış uzun ({ic:.0} m)"
                        ));
                    }
                } else if ic > 1.0 || p.yasak_icinde_m > 0 {
                    hatalar.push(format!("{a}→{v} izinsiz rota bölgeye girdi: {ic:.0} m"));
                }
                if let Err(e) = ferrostar_ile(&p) {
                    hatalar.push(format!("{a}→{v} izinsiz ferrostar: {e}"));
                }
                format!("{ic:.0} m, {:.1} km", km(&p))
            }
            Err(PlanHatasi::YasakBolgeGerekli { .. }) => "onay gerekli".to_string(),
            Err(e) => {
                hatalar.push(format!("{a}→{v} izinsiz beklenmeyen hata: {e}"));
                format!("HATA {e}")
            }
        };
        // izinli
        let sayac = Arc::new(AtomicUsize::new(0));
        let izinli = rota_planla(
            sayacli(&url, &sayac),
            ka.clone(),
            kv.clone(),
            ayar(VirajModu::Kapali),
            b.clone(),
            vec![],
            true,
        );
        let cagri = sayac.load(Ordering::Relaxed);
        let satir = match izinli {
            Ok(p) => {
                let ic = test_destek::rota_ic_m(&p.osrm_rota_json, &b);
                if (ic - p.yasak_icinde_m as f64).abs() > 2.0 {
                    hatalar.push(format!(
                        "{a}→{v} yasak_icinde_m {} ≠ ölçülen {ic:.0}",
                        p.yasak_icinde_m
                    ));
                }
                if s_ic.is_finite() && ic > s_ic + 15.0 {
                    hatalar.push(format!(
                        "{a}→{v} izinli içeride {ic:.0} m > yasaksız {s_ic:.0} m"
                    ));
                }
                if iceride && p.ara_noktalar.len() != 3 {
                    hatalar.push(format!(
                        "{a}→{v} varış içeride ama iki parçalı değil ({} durak)",
                        p.ara_noktalar.len()
                    ));
                }
                if !iceride && ic > 1.0 && p.uyari.is_none() {
                    hatalar.push(format!(
                        "{a}→{v} varış dışarıda, rota içeri giriyor ama uyarı yok"
                    ));
                }
                let fs = match ferrostar_ile(&p) {
                    Ok((adim, ornek)) => format!("{adim} ({})", ornek.replace('|', "/")),
                    Err(e) => {
                        hatalar.push(format!("{a}→{v} izinli ferrostar: {e}"));
                        format!("HATA {e}")
                    }
                };
                format!(
                    "{ic:.0} m / {:.1} km / {} | {} | {fs} | {cagri}",
                    km(&p),
                    p.ara_noktalar.len(),
                    p.uyari.clone().unwrap_or_default()
                )
            }
            Err(e) => {
                hatalar.push(format!("{a}→{v} izinli hata: {e}"));
                format!("HATA {e} | | | {cagri}")
            }
        };
        writeln!(
            rapor,
            "| {a} → {v} | {} | {s_ic:.0} m / {s_km:.1} km | {izinsiz} | {satir} |",
            if iceride { "evet" } else { "hayır" }
        )
        .unwrap();
    }

    // 2) Ayar seçenekleri istek hatası vermemeli
    for (ad, ay) in [
        (
            "otoyolsuz",
            RotaAyarlari {
                otoyoldan_kacin: true,
                ..ayar(VirajModu::Kapali)
            },
        ),
        (
            "ücretsiz",
            RotaAyarlari {
                ucretliden_kacin: true,
                ..ayar(VirajModu::Kapali)
            },
        ),
        (
            "ara yol",
            RotaAyarlari {
                ara_yol_tercih: true,
                ..ayar(VirajModu::Kapali)
            },
        ),
        (
            "toprak yok",
            RotaAyarlari {
                toprak_yol: false,
                ..ayar(VirajModu::Kapali)
            },
        ),
    ] {
        match rota_planla(
            motor(&url),
            n("Kadıköy"),
            n("Şile"),
            ay,
            b.clone(),
            vec![],
            false,
        ) {
            Ok(p) => writeln!(rapor, "\n- Ayar {ad}: Kadıköy → Şile {:.1} km", km(&p)).unwrap(),
            Err(e) => hatalar.push(format!("ayar {ad}: {e}")),
        }
    }

    // 3) Virajlı mod
    writeln!(
        rapor,
        "\n## Virajlı mod\n\n| Rota | Mod | Aday | km | dk | Puan °/km | Seçilen |\n|---|---|---|---|---|---|---|"
    )
    .unwrap();
    for (a, v) in [
        ("Kadıköy", "Şile"),
        ("Bursa", "Uludağ"),
        ("Taksim", "Levent"),
    ] {
        let adaylar = test_destek::viraj_adaylari(
            motor(&url).as_ref(),
            n(a),
            n(v),
            ayar(VirajModu::Hafif),
            b.clone(),
        );
        if adaylar.is_empty() {
            hatalar.push(format!("viraj {a}→{v}: aday yok"));
            continue;
        }
        for (mod_, tol) in [(VirajModu::Hafif, 0.3), (VirajModu::Cok, 1.0)] {
            let p = match rota_planla(
                motor(&url),
                n(a),
                n(v),
                ayar(mod_.clone()),
                b.clone(),
                vec![],
                false,
            ) {
                Ok(p) => p,
                Err(e) => {
                    hatalar.push(format!("viraj {a}→{v} {mod_:?}: {e}"));
                    continue;
                }
            };
            if let Err(e) = ferrostar_ile(&p) {
                hatalar.push(format!("viraj {a}→{v} ferrostar: {e}"));
            }
            let temiz: Vec<_> = adaylar.iter().filter(|x| x.4 < 1.0).collect();
            let en_hizli = temiz.iter().map(|x| x.1).fold(f64::INFINITY, f64::min);
            let en_iyi = temiz
                .iter()
                .filter(|x| x.1 <= en_hizli * (1.0 + tol) + 1e-9)
                .map(|x| x.3)
                .fold(f64::NEG_INFINITY, f64::max);
            let v_json: serde_json::Value = serde_json::from_str(&p.osrm_rota_json).unwrap();
            let sure = v_json["duration"].as_f64().unwrap();
            if (p.viraj_puani - en_iyi).abs() > 0.01 {
                hatalar.push(format!(
                    "viraj {a}→{v} {mod_:?}: seçilen puan {:.1}, beklenen en yüksek {en_iyi:.1}",
                    p.viraj_puani
                ));
            }
            if sure > en_hizli * (1.0 + tol) + 1.0 {
                hatalar.push(format!("viraj {a}→{v} {mod_:?}: süre toleransı aşıldı"));
            }
            if p.yasak_icinde_m > 0 {
                hatalar.push(format!("viraj {a}→{v}: bölgeye girdi"));
            }
            for x in &adaylar {
                let secildi = (x.3 - p.viraj_puani).abs() < 0.01 && (x.1 - sure).abs() < 1.0;
                writeln!(
                    rapor,
                    "| {a} → {v} | {mod_:?} | {} | {:.1} | {:.0} | {:.0} | {} |",
                    x.0,
                    x.2 / 1000.0,
                    x.1 / 60.0,
                    x.3,
                    if secildi { "✔" } else { "" }
                )
                .unwrap();
            }
        }
    }

    writeln!(rapor, "\n## Sonuç\n\nHata sayısı: {}\n", hatalar.len()).unwrap();
    for h in &hatalar {
        writeln!(rapor, "- {h}").unwrap();
    }
    println!("{rapor}");
    if let Ok(dosya) = std::env::var("RAPOR_DOSYASI") {
        std::fs::write(dosya, &rapor).ok();
    }
    assert!(
        hatalar.is_empty(),
        "{} hata:\n{}",
        hatalar.len(),
        hatalar.join("\n")
    );
}
