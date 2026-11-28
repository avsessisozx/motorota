//! Yer arama (arama.sqlite, FTS5). Şema ve katlama kuralı: docs/ARAYUZ.md (0.2.0).

use std::collections::HashMap;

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

/// Katlama (ARAYUZ 0.2.0): Türkçe küçük harf, sonra ı→i, ş→s, ç→c, ğ→g, ö→o, ü→u, â→a, î→i, û→u.
pub fn katla(s: &str) -> String {
    tr_kucuk(s)
        .chars()
        .map(|c| match c {
            'ı' | 'î' => 'i',
            'ş' => 's',
            'ç' => 'c',
            'ğ' => 'g',
            'ö' => 'o',
            'ü' | 'û' => 'u',
            'â' => 'a',
            c => c,
        })
        .collect()
}

fn kelimeler(s: &str) -> Vec<String> {
    s.split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(str::to_string)
        .collect()
}

/// Kelime listesini güvenli FTS5 ifadesine çevirir: her kelime önek araması, hepsi VE.
fn fts(k: &[String]) -> Option<String> {
    if k.is_empty() {
        None
    } else {
        Some(
            k.iter()
                .map(|w| format!("\"{w}\"*"))
                .collect::<Vec<_>>()
                .join(" "),
        )
    }
}

/// Katlanmış sorgunun FTS5 ifadesi.
#[cfg(test)]
pub fn fts_ifadesi(sorgu: &str) -> Option<String> {
    fts(&kelimeler(&katla(sorgu)))
}

fn hata(e: impl std::fmt::Display) -> AramaHatasi {
    AramaHatasi::Hata {
        mesaj: e.to_string(),
    }
}

struct Satir {
    ad: String,
    tur: String,
    il: String,
    ilce: String,
    mahalle: String,
    lat: f64,
    lon: f64,
    onem: i64,
    bm25: f64,
}

/// Adın sorguya ne kadar iyi uyduğu (katlanmış metinler üzerinde).
/// Tam eşleşme 60, ad sorguyla başlıyor 40, tüm kelimeler adda önek olarak 20, sadece il/ilçe/mahallede 0.
fn kalite(ad: &str, sorgu_k: &[String]) -> i64 {
    let ad_k = kelimeler(&katla(ad));
    if ad_k == sorgu_k {
        return 60;
    }
    if ad_k.len() >= sorgu_k.len()
        && sorgu_k
            .iter()
            .zip(ad_k.iter())
            .all(|(s, a)| a.starts_with(s.as_str()))
    {
        return 40;
    }
    if sorgu_k
        .iter()
        .all(|s| ad_k.iter().any(|a| a.starts_with(s.as_str())))
    {
        return 20;
    }
    0
}

const SECIM: &str = "SELECT y.id, y.ad, y.tur, y.il, y.ilce, y.mahalle, y.lat, y.lon, y.onem, \
     bm25(yer_fts, 10.0, 2.0, 2.0, 1.0) FROM yer_fts JOIN yer y ON y.id = yer_fts.rowid \
     WHERE yer_fts MATCH ?1";

type Uzaklik = Option<(f64, f64, f64)>;

/// Aday kümesi: en iyi bm25, en yüksek önem ve (verildiyse) en yakın olanlar.
fn adaylar(
    db: &Connection,
    ifade: &str,
    yakin: Option<&Konum>,
    k: i64,
) -> Result<HashMap<i64, Satir>, AramaHatasi> {
    let mut sorgular: Vec<(String, Uzaklik)> = vec![
        (format!("{SECIM} ORDER BY 10 LIMIT ?2"), None),
        (format!("{SECIM} ORDER BY y.onem DESC, 10 LIMIT ?2"), None),
    ];
    if let Some(p) = yakin {
        let c = p.lat.to_radians().cos();
        sorgular.push((
            format!("{SECIM} ORDER BY (y.lat - ?3) * (y.lat - ?3) + (y.lon - ?4) * (y.lon - ?4) * ?5 LIMIT ?2"),
            Some((p.lat, p.lon, c * c)),
        ));
    }
    let mut out = HashMap::new();
    for (sql, yer) in sorgular {
        let mut st = db.prepare_cached(&sql).map_err(hata)?;
        let esle = |r: &rusqlite::Row| -> rusqlite::Result<(i64, Satir)> {
            Ok((
                r.get(0)?,
                Satir {
                    ad: r.get::<_, Option<String>>(1)?.unwrap_or_default(),
                    tur: r.get::<_, Option<String>>(2)?.unwrap_or_default(),
                    il: r.get::<_, Option<String>>(3)?.unwrap_or_default(),
                    ilce: r.get::<_, Option<String>>(4)?.unwrap_or_default(),
                    mahalle: r.get::<_, Option<String>>(5)?.unwrap_or_default(),
                    lat: r.get::<_, Option<f64>>(6)?.unwrap_or(0.0),
                    lon: r.get::<_, Option<f64>>(7)?.unwrap_or(0.0),
                    onem: r.get::<_, Option<i64>>(8)?.unwrap_or(0),
                    bm25: r.get::<_, Option<f64>>(9)?.unwrap_or(0.0),
                },
            ))
        };
        let satirlar: Vec<(i64, Satir)> = match yer {
            None => st.query_map(rusqlite::params![ifade, k], esle),
            Some((la, lo, c2)) => st.query_map(rusqlite::params![ifade, k, la, lo, c2], esle),
        }
        .map_err(hata)?
        .collect::<Result<_, _>>()
        .map_err(hata)?;
        for (id, s) in satirlar {
            out.entry(id).or_insert(s);
        }
    }
    Ok(out)
}

fn aciklama(s: &Satir) -> String {
    let ad_k = katla(&s.ad);
    let mut tekil: Vec<&str> = Vec::new();
    for p in [s.mahalle.as_str(), s.ilce.as_str(), s.il.as_str()] {
        if !p.is_empty() && katla(p) != ad_k && !tekil.iter().any(|t| katla(t) == katla(p)) {
            tekil.push(p);
        }
    }
    tekil.join(", ")
}

pub fn ara(
    db_yolu: &str,
    sorgu: &str,
    yakin: Option<Konum>,
    sinir: u32,
) -> Result<Vec<YerSonucu>, AramaHatasi> {
    let sorgu_k = kelimeler(&katla(sorgu));
    let Some(ifade) = fts(&sorgu_k) else {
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
    let k = (sinir as i64 * 50).clamp(500, 3000);
    let mut bulunan = adaylar(&db, &ifade, yakin.as_ref(), k)?;
    // Eski (0.1.0, sadece Türkçe küçük harfli) dizinle geriye uyum: sorgu farklıysa onunla da ara ve birleştir.
    // Katlanmış dizinde bu ek sorgu ı içeren kelimelerde hiçbir şey bulmaz; zararsızdır.
    if let Some(eski) = fts(&kelimeler(&tr_kucuk(sorgu))) {
        if eski != ifade {
            for (id, s) in adaylar(&db, &eski, yakin.as_ref(), k)? {
                bulunan.entry(id).or_insert(s);
            }
        }
    }
    let mut liste: Vec<(i64, f64, f64, Satir)> = bulunan
        .into_values()
        .map(|s| {
            let puan = kalite(&s.ad, &sorgu_k) + s.onem;
            let uzak = yakin
                .as_ref()
                .map(|p| mesafe_m(p.lat, p.lon, s.lat, s.lon))
                .unwrap_or(0.0);
            (puan, uzak, s.bm25, s)
        })
        .collect();
    liste.sort_by(|a, b| {
        b.0.cmp(&a.0)
            .then(a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
            .then(a.2.partial_cmp(&b.2).unwrap_or(std::cmp::Ordering::Equal))
    });
    Ok(liste
        .into_iter()
        .take(sinir as usize)
        .map(|(_, _, _, s)| YerSonucu {
            aciklama: aciklama(&s),
            ad: s.ad,
            tur: s.tur,
            konum: Konum {
                lat: s.lat,
                lon: s.lon,
            },
        })
        .collect())
}

#[cfg(test)]
pub mod testler {
    use super::*;

    /// Test veritabanı: yer'de görüntü yazımı, yer_fts'te `dizin` fonksiyonuyla işlenmiş metin.
    pub fn gecici_db(dizin: fn(&str) -> String) -> String {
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
        let yerler = [
            (
                "Işıklar Caddesi",
                "sokak",
                "İstanbul",
                "Şişli",
                "Mecidiyeköy",
                41.067,
                28.99,
                30,
            ),
            (
                "Işıklar Caddesi",
                "sokak",
                "Ankara",
                "Çankaya",
                "Kızılay",
                39.92,
                32.85,
                30,
            ),
            (
                "Ihlamur Yolu",
                "sokak",
                "İstanbul",
                "Beşiktaş",
                "Yıldız",
                41.05,
                29.01,
                30,
            ),
            (
                "İstiklal Caddesi",
                "sokak",
                "İstanbul",
                "Beyoğlu",
                "",
                41.034,
                28.978,
                55,
            ),
            (
                "İstiklal",
                "mahalle",
                "Ankara",
                "Altındağ",
                "",
                39.95,
                32.87,
                60,
            ),
            (
                "Shell Benzinlik",
                "benzinlik",
                "İstanbul",
                "Kadıköy",
                "Moda",
                40.98,
                29.03,
                20,
            ),
            (
                "Çiçek Tamircisi",
                "tamirci",
                "Bursa",
                "Osmangazi",
                "",
                40.19,
                29.06,
                38,
            ),
            (
                "Kadıköy İskele Caddesi",
                "sokak",
                "İstanbul",
                "Kadıköy",
                "Rasimpaşa",
                40.992,
                29.024,
                45,
            ),
            (
                "Kadıköy Sokağı",
                "sokak",
                "İzmir",
                "Konak",
                "",
                38.42,
                27.14,
                30,
            ),
            ("Kadıköy", "ilce", "İstanbul", "", "", 40.99, 29.03, 85),
            (
                "Nişantaşı",
                "mahalle",
                "İstanbul",
                "Şişli",
                "",
                41.05,
                28.994,
                60,
            ),
            (
                "Nişantaşı Sokağı",
                "sokak",
                "Bursa",
                "Nilüfer",
                "",
                40.2,
                28.95,
                30,
            ),
        ];
        for (i, y) in yerler.iter().enumerate() {
            db.execute(
                "INSERT INTO yer VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9)",
                rusqlite::params![i as i64 + 1, y.0, y.1, y.2, y.3, y.4, y.5, y.6, y.7],
            )
            .unwrap();
            db.execute(
                "INSERT INTO yer_fts(rowid, ad, il, ilce, mahalle) VALUES (?1,?2,?3,?4,?5)",
                rusqlite::params![i as i64 + 1, dizin(y.0), dizin(y.2), dizin(y.3), dizin(y.4)],
            )
            .unwrap();
        }
        yol
    }

    #[test]
    fn katlama_kurali() {
        assert_eq!(tr_kucuk("IŞIKLAR İSTİKLAL"), "ışıklar istiklal");
        assert_eq!(
            katla("NİŞANTAŞI Çağlayan Gölü Âşık Îmân Ûmit"),
            "nisantasi caglayan golu asik iman umit"
        );
        assert_eq!(katla("IŞIK"), "isik");
        assert_eq!(
            fts_ifadesi("Işık-lar  \"x"),
            Some("\"isik\"* \"lar\"* \"x\"*".into())
        );
        assert_eq!(fts_ifadesi("  ,. "), None);
    }

    #[test]
    fn katlanmis_dizinle_arama() {
        let db = gecici_db(katla);
        let r = ara(&db, "nisantasi", None, 10).unwrap();
        assert_eq!(r[0].ad, "Nişantaşı");
        assert_eq!(r[0].tur, "mahalle");
        assert_eq!(r.len(), 2);
        assert_eq!(ara(&db, "NİŞANTAŞI", None, 10).unwrap()[0].ad, "Nişantaşı");
        // "kadıköy": önce ilçe, sonra sokaklar
        let r = ara(&db, "kadıköy", None, 10).unwrap();
        assert_eq!(r[0].ad, "Kadıköy");
        assert_eq!(r[0].tur, "ilce");
        assert_eq!(r[1].ad, "Kadıköy İskele Caddesi");
        let r2 = ara(&db, "kadikoy", None, 10).unwrap();
        assert_eq!(r2[0].ad, "Kadıköy");
        assert_eq!(r.len(), r2.len());
        // Büyük harf İ
        let r = ara(&db, "İSTİKLAL", None, 10).unwrap();
        assert_eq!(r.len(), 2);
        assert_eq!(r[0].ad, "İstiklal", "tam eşleşen mahalle önce");
        assert_eq!(r[1].ad, "İstiklal Caddesi");
        assert_eq!(r[1].aciklama, "Beyoğlu, İstanbul");
        assert_eq!(ara(&db, "istik", None, 10).unwrap().len(), 2);
        // ı/i ayrımı katlamayla kalkar
        assert_eq!(ara(&db, "isiklar", None, 10).unwrap().len(), 2);
        assert_eq!(ara(&db, "IHLAMUR", None, 10).unwrap().len(), 1);
        assert_eq!(ara(&db, "ihlamur", None, 10).unwrap().len(), 1);
        assert_eq!(ara(&db, "cicek", None, 10).unwrap().len(), 1);
        // il ile birlikte arama
        let r = ara(&db, "ışıklar ankara", None, 10).unwrap();
        assert_eq!(r.len(), 1);
        assert_eq!(r[0].konum.lat, 39.92);
        assert_eq!(ara(&db, "caddesi", None, 1).unwrap().len(), 1);
        assert_eq!(ara(&db, "", None, 10).unwrap().len(), 0);
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn yakina_gore_sirala() {
        let db = gecici_db(katla);
        // Eşit önemli iki "Işıklar Caddesi": yakın olan önce
        let ankara = Konum {
            lat: 39.93,
            lon: 32.86,
        };
        assert_eq!(
            ara(&db, "ışıklar", Some(ankara.clone()), 10).unwrap()[0]
                .konum
                .lat,
            39.92
        );
        let ist = Konum {
            lat: 41.06,
            lon: 28.99,
        };
        assert_eq!(
            ara(&db, "ışıklar", Some(ist), 10).unwrap()[0].konum.lat,
            41.067
        );
        // Önem yakınlığın önünde: Ankara'dayken bile Kadıköy ilçesi İzmir'deki sokaktan önce
        let r = ara(&db, "kadıköy", Some(ankara), 10).unwrap();
        assert_eq!(r[0].tur, "ilce");
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn eski_dizinle_geriye_uyum() {
        // 0.1.0 dizini: sadece Türkçe küçük harf
        let db = gecici_db(tr_kucuk);
        let r = ara(&db, "Nişantaşı", None, 10).unwrap();
        assert_eq!(r[0].ad, "Nişantaşı");
        assert_eq!(ara(&db, "IŞIKLAR", None, 10).unwrap().len(), 2);
        assert_eq!(ara(&db, "kadıköy", None, 10).unwrap()[0].tur, "ilce");
        std::fs::remove_file(&db).ok();
    }

    #[test]
    fn olmayan_db_hata() {
        assert!(ara("/yok/yok.sqlite", "x", None, 5).is_err());
    }
}
