//! Yer arama (arama.sqlite, FTS5). Şema: docs/ARAYUZ.md.

use rusqlite::{Connection, OpenFlags};

use crate::cografya::mesafe_m;
use crate::{AramaHatasi, Konum, YerSonucu};

/// Türkçe küçük harf: İ→i, I→ı, sonra genel küçük harf.
pub fn tr_kucuk(s: &str) -> String {
    s.chars()
        .map(|c| match c {
            'İ' => "i".to_string(),
            'I' => "ı".to_string(),
            c => c.to_lowercase().collect(),
        })
        .collect()
}

/// Sorguyu güvenli FTS5 ifadesine çevirir: her kelime önek araması, hepsi VE.
pub fn fts_ifadesi(sorgu: &str) -> Option<String> {
    let k = tr_kucuk(sorgu);
    let kelimeler: Vec<String> = k
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(|w| format!("\"{w}\"*"))
        .collect();
    if kelimeler.is_empty() {
        None
    } else {
        Some(kelimeler.join(" "))
    }
}

fn hata(e: impl std::fmt::Display) -> AramaHatasi {
    AramaHatasi::Hata {
        mesaj: e.to_string(),
    }
}

pub fn ara(
    db_yolu: &str,
    sorgu: &str,
    yakin: Option<Konum>,
    sinir: u32,
) -> Result<Vec<YerSonucu>, AramaHatasi> {
    let Some(ifade) = fts_ifadesi(sorgu) else {
        return Ok(vec![]);
    };
    if sinir == 0 {
        return Ok(vec![]);
    }
    let db = Connection::open_with_flags(
        db_yolu,
        OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
    )
    .map_err(hata)?;
    // Yakınlık sıralaması için daha geniş aday kümesi al
    let aday_sayisi: i64 = if yakin.is_some() {
        (sinir as i64 * 20).clamp(200, 2000)
    } else {
        sinir as i64
    };
    let mut st = db
        .prepare(
            "SELECT y.ad, y.tur, y.il, y.ilce, y.mahalle, y.lat, y.lon, y.onem \
             FROM yer_fts JOIN yer y ON y.id = yer_fts.rowid \
             WHERE yer_fts MATCH ?1 \
             ORDER BY bm25(yer_fts) - COALESCE(y.onem, 0) * 0.01 LIMIT ?2",
        )
        .map_err(hata)?;
    let satirlar = st
        .query_map(rusqlite::params![ifade, aday_sayisi], |r| {
            Ok((
                r.get::<_, Option<String>>(0)?.unwrap_or_default(),
                r.get::<_, Option<String>>(1)?.unwrap_or_default(),
                r.get::<_, Option<String>>(2)?.unwrap_or_default(),
                r.get::<_, Option<String>>(3)?.unwrap_or_default(),
                r.get::<_, Option<String>>(4)?.unwrap_or_default(),
                r.get::<_, Option<f64>>(5)?.unwrap_or(0.0),
                r.get::<_, Option<f64>>(6)?.unwrap_or(0.0),
            ))
        })
        .map_err(hata)?;
    let mut out: Vec<(f64, YerSonucu)> = Vec::new();
    for (sira, s) in satirlar.enumerate() {
        let (ad, tur, il, ilce, mahalle, lat, lon) = s.map_err(hata)?;
        let parcalar: Vec<&str> = [mahalle.as_str(), ilce.as_str(), il.as_str()]
            .into_iter()
            .filter(|p| !p.is_empty() && tr_kucuk(p) != tr_kucuk(&ad))
            .collect();
        let mut tekil: Vec<&str> = Vec::new();
        for p in parcalar {
            if !tekil.iter().any(|t| tr_kucuk(t) == tr_kucuk(p)) {
                tekil.push(p);
            }
        }
        let anahtar = match &yakin {
            Some(k) => mesafe_m(k.lat, k.lon, lat, lon),
            None => sira as f64,
        };
        out.push((
            anahtar,
            YerSonucu {
                ad,
                tur,
                aciklama: tekil.join(", "),
                konum: Konum { lat, lon },
            },
        ));
    }
    out.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
    Ok(out.into_iter().take(sinir as usize).map(|x| x.1).collect())
}

#[cfg(test)]
mod testler {
    use super::*;

    fn gecici_db() -> String {
        let yol = std::env::temp_dir().join(format!(
            "motorota-arama-{}-{}.sqlite",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let yol = yol.to_string_lossy().to_string();
        let db = Connection::open(&yol).unwrap();
        db.execute_batch(
            "CREATE TABLE yer(id INTEGER PRIMARY KEY, ad TEXT, tur TEXT, il TEXT, ilce TEXT, mahalle TEXT,
                              lat REAL, lon REAL, onem INTEGER);
             CREATE VIRTUAL TABLE yer_fts USING fts5(ad, il, ilce, mahalle, content='yer', content_rowid='id',
                              tokenize=\"unicode61 remove_diacritics 2\");",
        )
        .unwrap();
        // Veri işçisi metni Türkçe küçük harfle yazar (ARAYUZ.md); burada da öyle.
        let yerler = [
            (
                "ışıklar caddesi",
                "sokak",
                "istanbul",
                "şişli",
                "mecidiyeköy",
                41.067,
                28.99,
                1,
            ),
            (
                "ışıklar caddesi",
                "sokak",
                "ankara",
                "çankaya",
                "kızılay",
                39.92,
                32.85,
                1,
            ),
            (
                "ıhlamur yolu",
                "sokak",
                "istanbul",
                "beşiktaş",
                "yıldız",
                41.05,
                29.01,
                1,
            ),
            (
                "istiklal caddesi",
                "sokak",
                "istanbul",
                "beyoğlu",
                "",
                41.034,
                28.978,
                5,
            ),
            (
                "shell benzinlik",
                "benzinlik",
                "istanbul",
                "kadıköy",
                "moda",
                40.98,
                29.03,
                2,
            ),
            (
                "çiçek tamircisi",
                "tamirci",
                "bursa",
                "osmangazi",
                "",
                40.19,
                29.06,
                1,
            ),
        ];
        for (i, y) in yerler.iter().enumerate() {
            db.execute(
                "INSERT INTO yer VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9)",
                rusqlite::params![i as i64 + 1, y.0, y.1, y.2, y.3, y.4, y.5, y.6, y.7],
            )
            .unwrap();
        }
        db.execute("INSERT INTO yer_fts(yer_fts) VALUES('rebuild')", [])
            .unwrap();
        yol
    }

    #[test]
    fn turkce_kucuk() {
        assert_eq!(tr_kucuk("IŞIKLAR İSTİKLAL"), "ışıklar istiklal");
        assert_eq!(
            fts_ifadesi("Işık-lar  \"x"),
            Some("\"ışık\"* \"lar\"* \"x\"*".into())
        );
        assert_eq!(fts_ifadesi("  ,. "), None);
    }

    #[test]
    fn arama_sonuclari() {
        let db = gecici_db();
        // Büyük harfli Türkçe sorgu, önek, aksansız eşleşme
        let r = ara(&db, "IŞIKLAR", None, 10).unwrap();
        assert_eq!(r.len(), 2);
        assert!(r.iter().all(|x| x.ad == "ışıklar caddesi"));
        let r = ara(&db, "İstik", None, 10).unwrap();
        assert_eq!(r.len(), 1);
        assert_eq!(r[0].ad, "istiklal caddesi");
        assert_eq!(r[0].aciklama, "beyoğlu, istanbul");
        // I → ı: "IHLAMUR" "ıhlamur" bulmalı, "ihlamur" yazımı bulmamalı (Türkçe kural)
        assert_eq!(ara(&db, "IHLAMUR", None, 10).unwrap().len(), 1);
        // remove_diacritics: "cicek" → "çiçek"
        assert_eq!(ara(&db, "cicek", None, 10).unwrap().len(), 1);
        // il ile birlikte arama
        let r = ara(&db, "ışıklar ankara", None, 10).unwrap();
        assert_eq!(r.len(), 1);
        assert_eq!(r[0].konum.lat, 39.92);
        // sinir
        assert_eq!(ara(&db, "caddesi", None, 1).unwrap().len(), 1);
        assert_eq!(ara(&db, "", None, 10).unwrap().len(), 0);
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn yakina_gore_sirala() {
        let db = gecici_db();
        let ankara = Konum {
            lat: 39.93,
            lon: 32.86,
        };
        let r = ara(&db, "ışıklar", Some(ankara), 10).unwrap();
        assert_eq!(r[0].konum.lat, 39.92);
        let ist = Konum {
            lat: 41.06,
            lon: 28.99,
        };
        let r = ara(&db, "ışıklar", Some(ist.clone()), 10).unwrap();
        assert_eq!(r[0].konum.lat, 41.067);
        let r = ara(&db, "caddesi", Some(ist), 2).unwrap();
        assert_eq!(r.len(), 2);
        assert!(r.iter().all(|x| x.konum.lat > 41.0));
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn olmayan_db_hata() {
        assert!(ara("/yok/yok.sqlite", "x", None, 5).is_err());
    }
}
