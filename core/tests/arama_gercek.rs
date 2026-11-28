//! Gerçek arama.sqlite ile test. Sadece ARAMA_DB ortam değişkeni varken çalışır.
//! Dizin katlanmışsa (ARAYUZ 0.2.0) tam kontrol, eskiyse geriye uyum kontrolü yapılır.

use std::fmt::Write as _;

use motorota_core::*;

#[test]
fn gercek_arama_veritabani() {
    let Ok(db) = std::env::var("ARAMA_DB") else {
        eprintln!("ARAMA_DB yok; gerçek arama testi atlandı");
        return;
    };
    // Dizin katlanmış mı? Katlanmış dizinde "nisantasi" ile Nişantaşı bulunur; eski dizinde sadece "nişantaşı" ile.
    let katlanmis = ara(db.clone(), "nisantasi".into(), None, 5)
        .unwrap()
        .iter()
        .any(|y| y.ad.starts_with("Nişantaşı"));
    let mut rapor = format!(
        "## Gerçek arama.sqlite\n\nDizin: {}\n\n| Sorgu | Yakın | 1. | 2. | 3. |\n|---|---|---|---|---|\n",
        if katlanmis { "katlanmış (0.2.0)" } else { "eski (Türkçe küçük harf)" }
    );
    let taksim = Konum {
        lat: 41.037,
        lon: 28.985,
    };
    let mut hatalar = Vec::new();
    for (sorgu, yakin) in [
        ("kadıköy", None),
        ("kadikoy", None),
        ("nisantasi", None),
        ("Nişantaşı", None),
        ("İSTİKLAL", None),
        ("istiklal caddesi", Some(taksim.clone())),
        ("bağdat caddesi", None),
        ("besiktas", None),
        ("shell", Some(taksim.clone())),
    ] {
        let t = std::time::Instant::now();
        let r = match ara(db.clone(), sorgu.into(), yakin.clone(), 10) {
            Ok(r) => r,
            Err(e) => {
                hatalar.push(format!("{sorgu}: {e}"));
                continue;
            }
        };
        let sure = t.elapsed().as_millis();
        let h = |i: usize| {
            r.get(i)
                .map(|y| format!("{} ({}; {})", y.ad, y.tur, y.aciklama))
                .unwrap_or_default()
        };
        writeln!(
            rapor,
            "| {sorgu} ({sure} ms) | {} | {} | {} | {} |",
            if yakin.is_some() { "Taksim" } else { "" },
            h(0),
            h(1),
            h(2)
        )
        .unwrap();
        let ilk = r.first();
        let kontrol = |kosul: bool, m: &str, hatalar: &mut Vec<String>| {
            if !kosul {
                hatalar.push(format!(
                    "{sorgu}: {m}; ilk sonuç {:?}",
                    ilk.map(|y| (&y.ad, &y.tur))
                ));
            }
        };
        match sorgu {
            "kadıköy" => kontrol(
                ilk.is_some_and(|y| y.ad == "Kadıköy" && y.tur == "ilce"),
                "ilk sonuç Kadıköy ilçesi değil",
                &mut hatalar,
            ),
            "Nişantaşı" => kontrol(
                ilk.is_some_and(|y| y.ad.starts_with("Nişantaşı")),
                "Nişantaşı yok",
                &mut hatalar,
            ),
            "İSTİKLAL" => kontrol(
                ilk.is_some_and(|y| y.ad.starts_with("İstiklal")),
                "İstiklal yok",
                &mut hatalar,
            ),
            "kadikoy" if katlanmis => kontrol(
                ilk.is_some_and(|y| y.ad == "Kadıköy" && y.tur == "ilce"),
                "ilk sonuç Kadıköy ilçesi değil",
                &mut hatalar,
            ),
            "nisantasi" if katlanmis => kontrol(
                ilk.is_some_and(|y| y.ad.starts_with("Nişantaşı")),
                "Nişantaşı değil",
                &mut hatalar,
            ),
            _ => {}
        }
        if sure > 2000 {
            hatalar.push(format!("{sorgu}: {sure} ms, çok yavaş"));
        }
    }
    // (0.3.0) Silinebilir yol arama: takma ad/numara birebir eşleşenler önce
    if silinebilir_yol_ara(db.clone(), "e5".into(), 1).is_ok() {
        writeln!(
            rapor,
            "\n### Silinebilir yol arama\n\n| Sorgu | İlk 5 |\n|---|---|"
        )
        .unwrap();
        for (sorgu, beklenen) in [
            (
                "tem",
                &["O-1 (TEM)", "O-2 (TEM)", "O-3 (TEM)", "O-4 (TEM)"][..],
            ),
            ("e5", &["D-100 (E5)"][..]),
            ("kuzey marmara", &["Kuzey Marmara Otoyolu (O-7)"][..]),
            ("D-100", &["D-100 (E5)"][..]),
            ("o7", &["Kuzey Marmara Otoyolu (O-7)"][..]),
        ] {
            let r = silinebilir_yol_ara(db.clone(), sorgu.into(), 10).unwrap();
            let ilk: Vec<String> = r
                .iter()
                .take(5)
                .map(|y| format!("{} {} {:.0} km", y.ad, y.il, y.uzunluk_km))
                .collect();
            writeln!(rapor, "| {sorgu} | {} |", ilk.join("; ")).unwrap();
            if !r.first().is_some_and(|y| beklenen.contains(&y.ad.as_str())) {
                hatalar.push(format!(
                    "silinebilir {sorgu}: ilk sonuç {:?}",
                    r.first().map(|y| &y.ad)
                ));
            }
            // Beklenen satırların hepsi, başka satırlardan önce (art arda) gelmeli
            let n = r
                .iter()
                .take_while(|y| beklenen.contains(&y.ad.as_str()))
                .count();
            if r.iter().skip(n).any(|y| beklenen.contains(&y.ad.as_str())) {
                hatalar.push(format!(
                    "silinebilir {sorgu}: beklenen satırlar art arda değil"
                ));
            }
        }
    } else if std::env::var("YOL_GEREKLI").is_ok() {
        hatalar.push("silinebilir_yol tablosu yok".into());
    }
    writeln!(rapor, "\nHata sayısı: {}", hatalar.len()).unwrap();
    for h in &hatalar {
        writeln!(rapor, "- {h}").unwrap();
    }
    println!("{rapor}");
    if let Ok(d) = std::env::var("RAPOR_DOSYASI") {
        std::fs::write(d, &rapor).ok();
    }
    if std::env::var("KATLANMIS_GEREKLI").is_ok() {
        assert!(katlanmis, "arama.sqlite dizini katlanmamış");
    }
    assert!(hatalar.is_empty(), "{}", hatalar.join("\n"));
}
