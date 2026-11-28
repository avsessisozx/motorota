//! (0.3.0) Yol adıyla silme: arama.sqlite içindeki `silinebilir_yol` tablosu. Şema: docs/ARAYUZ.md.

use std::collections::HashMap;

use rusqlite::{Connection, OpenFlags};

use crate::arama::katla;
use crate::{AramaHatasi, Konum, SilinebilirYol, YasakNokta};

fn hata(e: impl std::fmt::Display) -> AramaHatasi {
    AramaHatasi::Hata {
        mesaj: e.to_string(),
    }
}

fn ac(db_yolu: &str) -> Result<Connection, AramaHatasi> {
    Connection::open_with_flags(
        db_yolu,
        OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
    )
    .map_err(hata)
}

/// Sorgu → FTS5 ifadesi: kelimeler önek olarak VE; ayrıca tire/boşluksuz bitişik yazım ("d-100" → "d100"*).
pub fn fts_ifadesi(sorgu: &str) -> Option<String> {
    let k = katla(sorgu);
    let kelimeler: Vec<&str> = k
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .collect();
    if kelimeler.is_empty() {
        return None;
    }
    let ve = kelimeler
        .iter()
        .map(|w| format!("\"{w}\"*"))
        .collect::<Vec<_>>()
        .join(" ");
    let bitisik: String = kelimeler.concat();
    if kelimeler.len() > 1 {
        Some(format!("({ve}) OR \"{bitisik}\"*"))
    } else {
        Some(ve)
    }
}

/// Katlanmış, harf/rakam dışı karakterleri atılmış biçim ("D-100" → "d100").
fn bitisik(s: &str) -> String {
    katla(s).chars().filter(|c| c.is_alphanumeric()).collect()
}

fn kelime_listesi(s: &str) -> Vec<String> {
    katla(s)
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(str::to_string)
        .collect()
}

/// Eşleşme kademesi (küçük olan önce):
/// 0 = sorgu numaraya/anahtara, ref'e, parantezli takma ada ya da adın kendisine birebir eşit;
/// 1 = sorgu kelimeleri tam kelime olarak eşleşiyor (ör. "kuzey marmara" → "Kuzey Marmara Otoyolu");
/// 2 = sadece önek eşleşmesi (ör. "tem" → "Temmuz").
fn kademe(sorgu: &str, anahtar: &str, y: &SilinebilirYol) -> u8 {
    let q = bitisik(sorgu);
    let (govde, takmalar) = match y.ad.find('(') {
        Some(i) => (&y.ad[..i], &y.ad[i..]),
        None => (y.ad.as_str(), ""),
    };
    let takma: Vec<String> = takmalar
        .split(['(', ')', ',', '/', ';'])
        .map(bitisik)
        .filter(|t| !t.is_empty())
        .collect();
    if q == bitisik(anahtar) || q == bitisik(&y.ref_) || q == bitisik(govde) || takma.contains(&q) {
        return 0;
    }
    let qk = kelime_listesi(sorgu);
    let mut kelimeler = kelime_listesi(&y.ad);
    kelimeler.extend(kelime_listesi(&y.ref_));
    if !qk.is_empty() && qk.iter().all(|w| kelimeler.contains(w)) {
        return 1;
    }
    2
}

pub fn silinebilir_yol_ara(
    db_yolu: &str,
    sorgu: &str,
    sinir: u32,
) -> Result<Vec<SilinebilirYol>, AramaHatasi> {
    let Some(ifade) = fts_ifadesi(sorgu) else {
        return Ok(vec![]);
    };
    if sinir == 0 {
        return Ok(vec![]);
    }
    let db = ac(db_yolu)?;
    let mut st = db
        .prepare(
            "SELECT y.id, COALESCE(y.anahtar,''), COALESCE(y.ad,''), COALESCE(y.ref,''), COALESCE(y.il,''), \
             COALESCE(y.uzunluk_km, 0), bm25(silinebilir_yol_fts, 5.0, 3.0, 2.0) \
             FROM silinebilir_yol_fts JOIN silinebilir_yol y ON y.id = silinebilir_yol_fts.rowid \
             WHERE silinebilir_yol_fts MATCH ?1 ORDER BY 7 LIMIT 2000",
        )
        .map_err(hata)?;
    let satirlar: Vec<(String, f64, SilinebilirYol)> = st
        .query_map([&ifade], |r| {
            Ok((
                r.get::<_, String>(1)?,
                r.get::<_, f64>(6)?,
                SilinebilirYol {
                    id: r.get(0)?,
                    ad: r.get(2)?,
                    ref_: r.get(3)?,
                    il: r.get(4)?,
                    uzunluk_km: r.get(5)?,
                },
            ))
        })
        .map_err(hata)?
        .collect::<Result<_, _>>()
        .map_err(hata)?;
    // Gruplar (aynı anahtar art arda): kademe = en iyi satırın eşleşme kademesi; sonra en uzun satır.
    let mut gruplar: HashMap<String, (u8, f64, f64, Vec<SilinebilirYol>)> = HashMap::new();
    for (anahtar, bm, y) in satirlar {
        let kd = kademe(sorgu, &anahtar, &y);
        let g = gruplar
            .entry(anahtar)
            .or_insert((u8::MAX, 0.0, f64::INFINITY, Vec::new()));
        g.0 = g.0.min(kd);
        g.1 = g.1.max(y.uzunluk_km);
        g.2 = g.2.min(bm);
        g.3.push(y);
    }
    let mut liste: Vec<(u8, f64, f64, Vec<SilinebilirYol>)> = gruplar.into_values().collect();
    liste.sort_by(|a, b| {
        a.0.cmp(&b.0)
            .then(b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal))
            .then(a.2.partial_cmp(&b.2).unwrap_or(std::cmp::Ordering::Equal))
    });
    let mut out = Vec::new();
    for (_, _, _, mut satir) in liste {
        satir.sort_by(|a, b| {
            b.uzunluk_km
                .partial_cmp(&a.uzunluk_km)
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        out.extend(satir);
    }
    out.truncate(sinir as usize);
    Ok(out)
}

fn sutunlar(db_yolu: &str, sutun: &str, idler: &[i64]) -> Result<Vec<String>, AramaHatasi> {
    if idler.is_empty() {
        return Ok(vec![]);
    }
    let db = ac(db_yolu)?;
    let mut st = db
        .prepare(&format!(
            "SELECT COALESCE({sutun}, '') FROM silinebilir_yol WHERE id = ?1"
        ))
        .map_err(hata)?;
    let mut out = Vec::new();
    let mut gorulen = std::collections::HashSet::new();
    for id in idler {
        if !gorulen.insert(*id) {
            continue;
        }
        let mut r = st.query([id]).map_err(hata)?;
        if let Some(satir) = r.next().map_err(hata)? {
            out.push(satir.get::<_, String>(0).map_err(hata)?);
        }
    }
    Ok(out)
}

pub fn yol_noktalari(db_yolu: &str, idler: &[i64]) -> Result<Vec<YasakNokta>, AramaHatasi> {
    let mut out = Vec::new();
    for metin in sutunlar(db_yolu, "noktalar", idler)? {
        if metin.is_empty() {
            continue;
        }
        let v: serde_json::Value =
            serde_json::from_str(&metin).map_err(|e| hata(format!("noktalar JSON: {e}")))?;
        for p in v.as_array().into_iter().flatten() {
            let (Some(lat), Some(lon)) = (p[0].as_f64(), p[1].as_f64()) else {
                continue;
            };
            out.push(YasakNokta {
                lat,
                lon,
                sinif: p[2].as_str().unwrap_or("").to_string(),
            });
        }
    }
    Ok(out)
}

pub fn yol_cizgileri(db_yolu: &str, idler: &[i64]) -> Result<Vec<Vec<Konum>>, AramaHatasi> {
    let mut out = Vec::new();
    for metin in sutunlar(db_yolu, "cizgi", idler)? {
        if metin.is_empty() {
            continue;
        }
        let v: serde_json::Value =
            serde_json::from_str(&metin).map_err(|e| hata(format!("cizgi GeoJSON: {e}")))?;
        let koordlar = &v["coordinates"];
        let cizgiler: Vec<&serde_json::Value> = match v["type"].as_str() {
            Some("LineString") => vec![koordlar],
            _ => koordlar
                .as_array()
                .map(|a| a.iter().collect())
                .unwrap_or_default(),
        };
        for c in cizgiler {
            let k: Vec<Konum> = c
                .as_array()
                .into_iter()
                .flatten()
                .filter_map(|p| {
                    Some(Konum {
                        lat: p[1].as_f64()?,
                        lon: p[0].as_f64()?,
                    })
                })
                .collect();
            if k.len() >= 2 {
                out.push(k);
            }
        }
    }
    Ok(out)
}

#[cfg(test)]
mod testler {
    use super::*;

    const BOS: &str = r#"{"type":"MultiLineString","coordinates":[]}"#;

    fn gecici_db() -> String {
        let yol = std::env::temp_dir().join(format!(
            "motorota-yol-{}-{}.sqlite",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let yol = yol.to_string_lossy().to_string();
        let db = Connection::open(&yol).unwrap();
        db.execute_batch(
            "CREATE TABLE silinebilir_yol(id INTEGER PRIMARY KEY, anahtar TEXT, ad TEXT, ref TEXT, il TEXT,
                uzunluk_km REAL, cizgi TEXT, noktalar TEXT);
             CREATE VIRTUAL TABLE silinebilir_yol_fts USING fts5(anahtar, ad, ref, content='silinebilir_yol',
                content_rowid='id', tokenize=\"unicode61 remove_diacritics 2\");",
        )
        .unwrap();
        let satirlar = [
            (
                1,
                "d100",
                "D-100 (E5)",
                "D 100",
                "İstanbul",
                60.0,
                r#"{"type":"MultiLineString","coordinates":[[[28.70,40.98],[28.80,40.99]],[[28.80,40.99],[28.87,40.98]]]}"#,
                r#"[[40.98,28.70,"trunk"],[40.985,28.75,"trunk"]]"#,
            ),
            (
                2,
                "d100",
                "D-100 (E5)",
                "D-100",
                "Kocaeli",
                90.0,
                r#"{"type":"MultiLineString","coordinates":[]}"#,
                r#"[[40.76,29.9,"trunk"]]"#,
            ),
            (
                3,
                "o3",
                "O-3 (TEM)",
                "O-3",
                "İstanbul",
                30.0,
                r#"{"type":"LineString","coordinates":[[28.6,41.1],[28.7,41.1]]}"#,
                r#"[[41.1,28.6,"motorway"]]"#,
            ),
            (
                4,
                "o4",
                "O-4 (TEM)",
                "O-4",
                "İstanbul",
                70.0,
                r#"{"type":"MultiLineString","coordinates":[]}"#,
                r#"[[41.0,29.2,"motorway"]]"#,
            ),
            (
                5,
                "o7",
                "Kuzey Marmara Otoyolu (O-7)",
                "O-7",
                "İstanbul",
                120.0,
                r#"{"type":"MultiLineString","coordinates":[]}"#,
                r#"[[41.2,28.8,"motorway"]]"#,
            ),
            (
                6,
                "bagdat caddesi",
                "Bağdat Caddesi",
                "",
                "İstanbul",
                14.0,
                r#"{"type":"MultiLineString","coordinates":[]}"#,
                "[]",
            ),
            (
                7,
                "15 temmuz sehitler caddesi",
                "15 Temmuz Şehitler Caddesi",
                "",
                "İstanbul",
                4.2,
                BOS,
                "[]",
            ),
            (
                8,
                "20 temmuz caddesi",
                "20 Temmuz Caddesi",
                "",
                "İstanbul",
                1.6,
                BOS,
                "[]",
            ),
            (
                9,
                "atisalani tem baglanti yolu",
                "Atışalanı TEM Bağlantı Yolu",
                "",
                "İstanbul",
                1.5,
                BOS,
                "[]",
            ),
            (
                10,
                "kuzey marmara otoyolu ispartakule baglanti yolu",
                "Kuzey Marmara Otoyolu Ispartakule Bağlantı Yolu",
                "",
                "İstanbul",
                0.45,
                BOS,
                "[]",
            ),
            (
                11,
                "o7",
                "Kuzey Marmara Otoyolu (O-7)",
                "O-7",
                "Kocaeli",
                114.0,
                BOS,
                "[]",
            ),
        ];
        for s in satirlar {
            db.execute(
                "INSERT INTO silinebilir_yol VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
                rusqlite::params![s.0, s.1, s.2, s.3, s.4, s.5, s.6, s.7],
            )
            .unwrap();
            db.execute(
                "INSERT INTO silinebilir_yol_fts(rowid, anahtar, ad, ref) VALUES (?1,?2,?3,?4)",
                rusqlite::params![s.0, katla(s.1), katla(s.2), katla(s.3)],
            )
            .unwrap();
        }
        yol
    }

    fn adlar(r: &[SilinebilirYol]) -> Vec<(i64, &str)> {
        r.iter().map(|y| (y.id, y.il.as_str())).collect()
    }

    #[test]
    fn yol_arama() {
        let db = gecici_db();
        // E5: aynı anahtar (d100) art arda, önce uzun olan (Kocaeli 90 km)
        let r = silinebilir_yol_ara(&db, "e5", 10).unwrap();
        assert_eq!(adlar(&r), vec![(2, "Kocaeli"), (1, "İstanbul")]);
        assert_eq!(r[1].ref_, "D 100");
        for q in ["D-100", "d100", "D 100"] {
            assert_eq!(silinebilir_yol_ara(&db, q, 10).unwrap().len(), 2, "{q}");
        }
        // TEM: önce takma adı birebir "TEM" olan O-4 (70 km), O-3 (30 km); sonra tam kelime "TEM" geçen
        // bağlantı yolu; en son önek eşleşmesi "Temmuz" caddeleri
        let r = silinebilir_yol_ara(&db, "tem", 10).unwrap();
        assert_eq!(
            r.iter().map(|y| y.id).collect::<Vec<_>>(),
            vec![4, 3, 9, 7, 8]
        );
        // "O-3" tam anahtar: O-3 en önde
        assert_eq!(silinebilir_yol_ara(&db, "O-3", 10).unwrap()[0].id, 3);
        // Kuzey Marmara: O-7 grubu (İstanbul 120, Kocaeli 114) art arda, sonra kısa bağlantı yolu
        let r = silinebilir_yol_ara(&db, "KUZEY MARMARA", 10).unwrap();
        assert_eq!(r.iter().map(|y| y.id).collect::<Vec<_>>(), vec![5, 11, 10]);
        assert_eq!(silinebilir_yol_ara(&db, "o7", 10).unwrap()[0].id, 5);
        assert_eq!(silinebilir_yol_ara(&db, "bagdat", 10).unwrap()[0].id, 6);
        assert_eq!(silinebilir_yol_ara(&db, "e5", 1).unwrap().len(), 1);
        assert!(silinebilir_yol_ara(&db, " - ", 10).unwrap().is_empty());
        assert!(silinebilir_yol_ara(&db, "yokyol", 10).unwrap().is_empty());
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn noktalar_ve_cizgiler() {
        let db = gecici_db();
        let n = yol_noktalari(&db, &[1, 3, 1, 999]).unwrap();
        assert_eq!(n.len(), 3, "tekrar eden ve olmayan id atlanır");
        assert_eq!(
            n[0],
            YasakNokta {
                lat: 40.98,
                lon: 28.70,
                sinif: "trunk".into()
            }
        );
        assert_eq!(n[2].sinif, "motorway");
        assert!(yol_noktalari(&db, &[]).unwrap().is_empty());
        let c = yol_cizgileri(&db, &[1, 3, 2]).unwrap();
        assert_eq!(
            c.len(),
            3,
            "MultiLineString 2 parça + LineString 1, boş atlanır"
        );
        assert_eq!(
            c[0][0],
            Konum {
                lat: 40.98,
                lon: 28.70
            }
        );
        assert_eq!(
            c[2][1],
            Konum {
                lat: 41.1,
                lon: 28.7
            }
        );
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn tablo_yoksa_hata() {
        let db = std::env::temp_dir().join(format!("motorota-bos-{}.sqlite", std::process::id()));
        let d = db.to_string_lossy().to_string();
        Connection::open(&d).unwrap();
        assert!(silinebilir_yol_ara(&d, "e5", 5).is_err());
        assert!(yol_noktalari(&d, &[1]).is_err());
        std::fs::remove_file(&d).ok();
    }
}
