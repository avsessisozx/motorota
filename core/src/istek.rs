//! Valhalla `route` isteği üretimi (Ferrostar'ın Valhalla isteğiyle aynı alanlar + MotoRota ayarları).

use serde_json::{json, Map, Value};

use crate::{Konum, RotaAyarlari, YasakBolge, YasakNokta};

/// Virajlı modda denenen ek costing ayarları.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Varyant {
    Normal,
    Otoyolsuz,
    Kisa,
}

impl Varyant {
    pub fn ad(&self) -> &'static str {
        match self {
            Varyant::Normal => "normal",
            Varyant::Otoyolsuz => "otoyolsuz",
            Varyant::Kisa => "kısa",
        }
    }
}

/// Motosiklet costing ayarları (ARAYUZ.md kural 1).
pub fn motosiklet_ayarlari(ayar: &RotaAyarlari, varyant: Varyant) -> Map<String, Value> {
    let mut m = Map::new();
    if ayar.otoyoldan_kacin {
        m.insert("use_highways".into(), json!(0.0));
    }
    if ayar.ucretliden_kacin {
        m.insert("use_tolls".into(), json!(0.0));
        m.insert("exclude_tolls".into(), json!(true));
    }
    if ayar.ara_yol_tercih {
        m.insert("use_highways".into(), json!(0.0));
        m.insert("use_trails".into(), json!(1.0));
    }
    if !ayar.toprak_yol {
        m.insert("use_trails".into(), json!(0.0));
    }
    match varyant {
        Varyant::Normal => {}
        Varyant::Otoyolsuz => {
            m.insert("use_highways".into(), json!(0.0));
        }
        Varyant::Kisa => {
            m.insert("shortest".into(), json!(true));
        }
    }
    m
}

/// Halkayı Valhalla'nın beklediği [lon, lat] dizisine çevirir (kapalı halka).
pub fn halka_json(h: &[Konum]) -> Value {
    let mut v: Vec<Value> = h.iter().map(|p| json!([p.lon, p.lat])).collect();
    if let (Some(a), Some(b)) = (h.first(), h.last()) {
        if a != b {
            v.push(json!([a.lon, a.lat]));
        }
    }
    Value::Array(v)
}

pub struct IstekSecenek<'a> {
    pub yasak: Option<&'a [YasakBolge]>,
    /// (0.3.0) Yol adıyla silinen yolların noktaları; her istekte exclude_locations olarak gider.
    pub noktalar: &'a [YasakNokta],
    pub varyant: Varyant,
    pub alternatif: u32,
}

pub fn istek(noktalar: &[Konum], ayar: &RotaAyarlari, s: &IstekSecenek) -> Value {
    let locations: Vec<Value> = noktalar
        .iter()
        .map(|k| json!({"lat": k.lat, "lon": k.lon, "type": "break"}))
        .collect();
    let mut g = json!({
        "format": "osrm",
        "filters": {
            "action": "include",
            "attributes": [
                "shape_attributes.speed",
                "shape_attributes.speed_limit",
                "shape_attributes.time",
                "shape_attributes.length"
            ]
        },
        "banner_instructions": true,
        "voice_instructions": true,
        "language": "tr-TR",
        "units": "kilometers",
        "costing": "motorcycle",
        "locations": locations,
        "costing_options": {"motorcycle": Value::Object(motosiklet_ayarlari(ayar, s.varyant))},
    });
    if let Some(b) = s.yasak {
        let halkalar: Vec<Value> = b
            .iter()
            .filter(|z| z.halka.len() >= 3)
            .map(|z| halka_json(&z.halka))
            .collect();
        if !halkalar.is_empty() {
            g["exclude_polygons"] = Value::Array(halkalar);
        }
    }
    if !s.noktalar.is_empty() {
        let n: Vec<Value> = s
            .noktalar
            .iter()
            .filter(|p| p.lat.is_finite() && p.lon.is_finite())
            .map(|p| {
                let mut v = json!({"lat": p.lat, "lon": p.lon});
                if !p.sinif.is_empty() {
                    v["search_filter"] =
                        json!({"min_road_class": p.sinif, "max_road_class": p.sinif});
                }
                v
            })
            .collect();
        g["exclude_locations"] = Value::Array(n);
    }
    if s.alternatif > 0 {
        g["alternates"] = json!(s.alternatif);
    }
    g
}

#[cfg(test)]
mod testler {
    use super::*;
    use crate::VirajModu;

    fn ayar() -> RotaAyarlari {
        RotaAyarlari {
            otoyoldan_kacin: false,
            ucretliden_kacin: true,
            ara_yol_tercih: false,
            toprak_yol: false,
            viraj: VirajModu::Kapali,
        }
    }

    #[test]
    fn istek_alanlari() {
        let b = vec![YasakBolge {
            id: "a".into(),
            ad: "A".into(),
            halka: vec![
                Konum { lat: 1.0, lon: 2.0 },
                Konum { lat: 1.0, lon: 3.0 },
                Konum { lat: 2.0, lon: 3.0 },
            ],
        }];
        let g = istek(
            &[
                Konum {
                    lat: 41.0,
                    lon: 29.0,
                },
                Konum {
                    lat: 41.1,
                    lon: 29.1,
                },
            ],
            &ayar(),
            &IstekSecenek {
                yasak: Some(&b),
                noktalar: &[YasakNokta {
                    lat: 41.0,
                    lon: 28.7,
                    sinif: "motorway".into(),
                }],
                varyant: Varyant::Kisa,
                alternatif: 2,
            },
        );
        assert_eq!(g["format"], "osrm");
        assert_eq!(g["language"], "tr-TR");
        assert_eq!(g["banner_instructions"], true);
        assert_eq!(g["voice_instructions"], true);
        assert_eq!(g["filters"]["action"], "include");
        assert_eq!(g["costing"], "motorcycle");
        assert_eq!(g["alternates"], 2);
        let m = &g["costing_options"]["motorcycle"];
        assert_eq!(m["use_tolls"], 0.0);
        assert_eq!(m["exclude_tolls"], true);
        assert_eq!(m["use_trails"], 0.0);
        assert_eq!(m["shortest"], true);
        // [lon, lat] ve kapalı halka
        assert_eq!(g["exclude_polygons"][0][0], json!([2.0, 1.0]));
        assert_eq!(g["exclude_polygons"][0].as_array().unwrap().len(), 4);
        assert_eq!(g["locations"][1]["lat"], 41.1);
        let n = &g["exclude_locations"][0];
        assert_eq!(n["lat"], 41.0);
        assert_eq!(n["lon"], 28.7);
        assert_eq!(n["search_filter"]["min_road_class"], "motorway");
        assert_eq!(n["search_filter"]["max_road_class"], "motorway");
    }

    #[test]
    fn ara_yol_ve_toprak() {
        let mut a = ayar();
        a.ara_yol_tercih = true;
        a.toprak_yol = true;
        let m = motosiklet_ayarlari(&a, Varyant::Normal);
        assert_eq!(m["use_highways"], 0.0);
        assert_eq!(m["use_trails"], 1.0);
        a.toprak_yol = false;
        let m = motosiklet_ayarlari(&a, Varyant::Normal);
        assert_eq!(m["use_trails"], 0.0);
    }
}
