//! Valhalla OSRM biçimli cevapların okunması ve iki cevabın tek rotada birleştirilmesi.

use serde_json::{json, Value};

use crate::cografya::{polyline_coz, polyline_kodla};
use crate::Konum;

/// Bir OSRM rotası ve ona ait duraklar.
#[derive(Clone, Debug)]
pub struct OsrmRota {
    /// Tek OSRM rota nesnesi (routes[i]).
    pub rota: Value,
    /// Cevaptaki waypoints listesi ([lon, lat] location alanlı).
    pub duraklar: Vec<Value>,
    /// Çözülmüş geometri (lat, lon).
    pub sekil: Vec<(f64, f64)>,
}

impl OsrmRota {
    pub fn sure(&self) -> f64 {
        self.rota["duration"].as_f64().unwrap_or(f64::INFINITY)
    }
    pub fn mesafe(&self) -> f64 {
        self.rota["distance"].as_f64().unwrap_or(0.0)
    }
    /// Durakların (yola oturtulmuş) konumları.
    pub fn durak_konumlari(&self) -> Vec<Konum> {
        self.duraklar
            .iter()
            .filter_map(|w| {
                let l = w["location"].as_array()?;
                Some(Konum {
                    lat: l.get(1)?.as_f64()?,
                    lon: l.first()?.as_f64()?,
                })
            })
            .collect()
    }
    /// Her adımın (manevranın) şekli.
    pub fn adim_sekilleri(&self) -> Vec<Vec<(f64, f64)>> {
        let mut out = Vec::new();
        if let Some(legs) = self.rota["legs"].as_array() {
            for leg in legs {
                if let Some(steps) = leg["steps"].as_array() {
                    for st in steps {
                        if let Some(g) = st["geometry"].as_str() {
                            if let Ok(s) = polyline_coz(g, 6) {
                                out.push(s);
                            }
                        }
                    }
                }
            }
        }
        out
    }
}

/// Cevap ayrıştırma hatası: Valhalla'nın rota hatası (yol yok vb.) ya da bozuk cevap.
#[derive(Debug, Clone)]
pub struct CevapHatasi(pub String);

/// OSRM biçimli cevaptaki tüm rotaları (ana + alternatifler) döndürür.
pub fn cevap_oku(metin: &str) -> Result<Vec<OsrmRota>, CevapHatasi> {
    let v: Value =
        serde_json::from_str(metin).map_err(|e| CevapHatasi(format!("cevap JSON değil: {e}")))?;
    if v.get("error_code").is_some() || v.get("error").is_some() {
        let kod = v["error_code"].as_i64().unwrap_or(0);
        let msg = v["error"].as_str().unwrap_or("bilinmeyen hata");
        return Err(CevapHatasi(format!("{kod}: {msg}")));
    }
    if let Some(c) = v["code"].as_str() {
        if c != "Ok" {
            let msg = v["message"].as_str().unwrap_or("");
            return Err(CevapHatasi(format!("{c}: {msg}")));
        }
    }
    let duraklar = v["waypoints"].as_array().cloned().unwrap_or_default();
    let routes = v["routes"]
        .as_array()
        .ok_or_else(|| CevapHatasi("cevapta routes yok".into()))?;
    let mut out = Vec::new();
    for r in routes {
        let g = r["geometry"]
            .as_str()
            .ok_or_else(|| CevapHatasi("rotada geometry yok".into()))?;
        let sekil = polyline_coz(g, 6).map_err(CevapHatasi)?;
        out.push(OsrmRota {
            rota: r.clone(),
            duraklar: duraklar.clone(),
            sekil,
        });
    }
    if out.is_empty() {
        return Err(CevapHatasi("cevapta rota yok".into()));
    }
    Ok(out)
}

/// İlk bacağın son (varış) adımının talimatlarını verilen metinle değiştirir.
fn ara_varis_metni(leg: &mut Value, metin: &str) {
    let Some(steps) = leg["steps"].as_array_mut() else {
        return;
    };
    let Some(son) = steps.last_mut() else { return };
    if son["maneuver"].get("instruction").is_some() {
        son["maneuver"]["instruction"] = json!(metin);
    }
    for anahtar in ["bannerInstructions", "banner_instructions"] {
        let Some(bi) = son[anahtar].as_array_mut() else {
            continue;
        };
        for b in bi {
            if b["primary"].get("text").is_some() {
                b["primary"]["text"] = json!(metin);
                if let Some(c) = b["primary"]["components"].as_array_mut() {
                    *c = vec![json!({"type": "text", "text": metin})];
                }
            }
        }
    }
    for anahtar in ["voiceInstructions", "voice_instructions"] {
        let Some(vi) = son[anahtar].as_array_mut() else {
            continue;
        };
        for v in vi {
            v["announcement"] = json!(metin);
            if v.get("ssmlAnnouncement").is_some() {
                v["ssmlAnnouncement"] =
                    json!(format!("<speak><amazon:effect name=\"drc\"><prosody rate=\"1.08\">{metin}</prosody></amazon:effect></speak>"));
            }
        }
    }
}

/// İki rotayı (birincinin varışı = ikincinin başlangıcı) tek OSRM rotasında iki bacak olarak birleştirir.
/// `ara_metin`: birinci bacağın varış talimatı yerine söylenecek metin.
pub fn birlestir(a: &OsrmRota, b: &OsrmRota, ara_metin: Option<&str>) -> OsrmRota {
    let mut sekil = a.sekil.clone();
    for (i, p) in b.sekil.iter().enumerate() {
        if i == 0 && sekil.last() == Some(p) {
            continue;
        }
        sekil.push(*p);
    }
    let mut legs: Vec<Value> = Vec::new();
    for (k, r) in [a, b].iter().enumerate() {
        if let Some(l) = r.rota["legs"].as_array() {
            for (j, leg) in l.iter().enumerate() {
                let mut leg = leg.clone();
                if k == 0 && j + 1 == l.len() {
                    if let Some(m) = ara_metin {
                        ara_varis_metni(&mut leg, m);
                    }
                }
                legs.push(leg);
            }
        }
    }
    let topla = |alan: &str| -> f64 {
        a.rota[alan].as_f64().unwrap_or(0.0) + b.rota[alan].as_f64().unwrap_or(0.0)
    };
    let mut rota = a.rota.clone();
    rota["geometry"] = json!(polyline_kodla(&sekil, 6));
    rota["legs"] = Value::Array(legs);
    rota["distance"] = json!(topla("distance"));
    rota["duration"] = json!(topla("duration"));
    if rota.get("weight").is_some() {
        rota["weight"] = json!(topla("weight"));
    }
    let mut duraklar = Vec::new();
    if let Some(w) = a.duraklar.first() {
        duraklar.push(w.clone());
    }
    if let Some(w) = a.duraklar.last() {
        duraklar.push(w.clone());
    }
    if let Some(w) = b.duraklar.last() {
        duraklar.push(w.clone());
    }
    OsrmRota {
        rota,
        duraklar,
        sekil,
    }
}

#[cfg(test)]
pub mod ornek {
    //! Testler için sentetik Valhalla-benzeri OSRM cevabı.
    use super::*;

    pub fn adim(sekil: &[(f64, f64)], tur: &str, metin: &str) -> Value {
        let uz = crate::cografya::sekil_uzunlugu(sekil);
        json!({
            "distance": uz, "duration": uz / 10.0, "weight": uz / 10.0,
            "geometry": polyline_kodla(sekil, 6),
            "name": "Deneme Caddesi", "mode": "driving", "driving_side": "right",
            "maneuver": {"type": tur, "modifier": "straight", "bearing_before": 0, "bearing_after": 90,
                          "location": [sekil[0].1, sekil[0].0], "instruction": metin},
            "intersections": [{"location": [sekil[0].1, sekil[0].0], "bearings": [90], "entry": [true], "out": 0}],
            "bannerInstructions": [{"distanceAlongGeometry": uz,
                "primary": {"text": metin, "type": tur, "modifier": "straight",
                            "components": [{"type": "text", "text": metin}]}}],
            "voiceInstructions": [{"distanceAlongGeometry": uz, "announcement": metin,
                "ssmlAnnouncement": format!("<speak>{metin}</speak>")}]
        })
    }

    /// İki adımlı (depart + arrive) bir rota cevabı.
    pub fn cevap(sekil: &[(f64, f64)]) -> String {
        let uz = crate::cografya::sekil_uzunlugu(sekil);
        let son = *sekil.last().unwrap();
        let ann_n = sekil.len() - 1;
        let r = json!({
            "code": "Ok",
            "waypoints": [{"location": [sekil[0].1, sekil[0].0], "name": "a", "distance": 1.0},
                           {"location": [son.1, son.0], "name": "b", "distance": 1.0}],
            "routes": [{
                "distance": uz, "duration": uz / 10.0, "weight": uz / 10.0, "weight_name": "auto",
                "geometry": polyline_kodla(sekil, 6),
                "legs": [{
                    "distance": uz, "duration": uz / 10.0, "weight": uz / 10.0, "summary": "",
                    "via_waypoints": [], "admins": [{"iso_3166_1": "TR", "iso_3166_1_alpha3": "TUR"}],
                    "annotation": {"speed": vec![10.0; ann_n], "distance": vec![1.0; ann_n],
                                   "duration": vec![0.1; ann_n]},
                    "steps": [adim(sekil, "depart", "Doğuya doğru ilerleyin."),
                              adim(&[son, son], "arrive", "Varış noktanıza ulaştınız.")]
                }]
            }]
        });
        r.to_string()
    }
}

#[cfg(test)]
mod testler {
    use super::*;
    use ferrostar::routing_adapters::osrm::OsrmResponseParser;
    use ferrostar::routing_adapters::RouteResponseParser;

    #[test]
    fn hata_cevabi() {
        let e = cevap_oku(
            r#"{"error_code":442,"error":"No path could be found for input","status_code":400}"#,
        )
        .unwrap_err();
        assert!(e.0.contains("442"));
        assert!(cevap_oku(r#"{"code":"NoRoute","message":"x"}"#).is_err());
        assert!(cevap_oku("bozuk").is_err());
    }

    #[test]
    fn iki_bacak_birlestirme_ferrostar() {
        let s1 = vec![(41.0, 29.0), (41.0, 29.01), (41.005, 29.02)];
        let s2 = vec![(41.005, 29.02), (41.01, 29.02), (41.02, 29.03)];
        let a = cevap_oku(&ornek::cevap(&s1)).unwrap().remove(0);
        let b = cevap_oku(&ornek::cevap(&s2)).unwrap().remove(0);
        let m = birlestir(&a, &b, Some("Giriş noktası. Yasak bölgeye giriyorsunuz."));
        assert_eq!(m.sekil.len(), 5, "ortak nokta bir kez");
        assert!((m.mesafe() - (a.mesafe() + b.mesafe())).abs() < 1e-6);
        assert!((m.sure() - (a.sure() + b.sure())).abs() < 1e-6);
        assert_eq!(m.rota["legs"].as_array().unwrap().len(), 2);
        assert_eq!(m.durak_konumlari().len(), 3);
        // Ferrostar'ın kendi OSRM ayrıştırıcısı ile
        let tam = json!({"code": "Ok", "routes": [m.rota], "waypoints": m.duraklar});
        let r = OsrmResponseParser::new(6)
            .parse_response(tam.to_string().into_bytes())
            .expect("ferrostar ayrıştıramadı");
        assert_eq!(r.len(), 1);
        let r = &r[0];
        assert_eq!(r.steps.len(), 4);
        assert_eq!(r.waypoints.len(), 3);
        assert_eq!(r.geometry.len(), 5);
        assert!(r.steps[1].instruction.contains("Giriş noktası"));
        assert!(r.steps[1].spoken_instructions[0]
            .text
            .contains("Yasak bölge"));
        // her adımın annotation sayısı = geometri - 1 (son adım hariç)
        let ann = r.steps[0].annotations.as_ref().unwrap();
        assert_eq!(ann.len(), r.steps[0].geometry.len() - 1);
        let ann = r.steps[2].annotations.as_ref().unwrap();
        assert_eq!(ann.len(), r.steps[2].geometry.len() - 1);
    }
}
