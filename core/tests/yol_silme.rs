//! (0.3.0) Yol adıyla silme: gerçek Valhalla + gerçek arama.sqlite. VALHALLA_URL ve ARAMA_DB varken çalışır.
//! Sızıntı ölçümü: rota şekli trace_attributes ile eşleştirilir; silinen yolun sınıfında olup
//! orta noktası silinen yolun çizgisine 15 m'den yakın kenarlar "sızıntı" sayılır.

use std::fmt::Write as _;

use motorota_core::*;

struct HttpMotor(String);

fn post(url: &str, govde: &str) -> Result<String, String> {
    match ureq::post(url)
        .set("Content-Type", "application/json")
        .send_string(govde)
    {
        Ok(r) => r.into_string().map_err(|e| e.to_string()),
        Err(ureq::Error::Status(_, r)) => r.into_string().map_err(|e| e.to_string()),
        Err(e) => Err(e.to_string()),
    }
}

impl RotaMotoru for HttpMotor {
    fn rota_ham(&self, istek_json: String) -> Result<String, MotorHatasi> {
        post(&format!("{}/route", self.0), &istek_json).map_err(|mesaj| MotorHatasi::Hata { mesaj })
    }
}

fn mesafe(a: (f64, f64), b: (f64, f64)) -> f64 {
    let c = ((a.0 + b.0) / 2.0).to_radians().cos();
    ((b.1 - a.1) * 111_195.0 * c).hypot((b.0 - a.0) * 111_195.0)
}

/// Noktanın parçaya uzaklığı (yerel düzlem).
fn parca_uzaklik(p: (f64, f64), a: (f64, f64), b: (f64, f64)) -> f64 {
    let c = p.0.to_radians().cos();
    let xy = |q: (f64, f64)| ((q.1 - p.1) * 111_195.0 * c, (q.0 - p.0) * 111_195.0);
    let (ax, ay) = xy(a);
    let (bx, by) = xy(b);
    let (dx, dy) = (bx - ax, by - ay);
    let l2 = dx * dx + dy * dy;
    let t = if l2 > 0.0 {
        (-(ax * dx + ay * dy) / l2).clamp(0.0, 1.0)
    } else {
        0.0
    };
    (ax + t * dx).hypot(ay + t * dy)
}

struct Cizgiler {
    parcalar: Vec<((f64, f64), (f64, f64))>,
}

impl Cizgiler {
    fn yeni(c: &[Vec<Konum>]) -> Self {
        let mut parcalar = Vec::new();
        for l in c {
            for w in l.windows(2) {
                parcalar.push(((w[0].lat, w[0].lon), (w[1].lat, w[1].lon)));
            }
        }
        Cizgiler { parcalar }
    }
    fn yakin(&self, p: (f64, f64), m: f64) -> bool {
        let d = m / 111_195.0 * 2.0;
        self.parcalar.iter().any(|&(a, b)| {
            p.0 >= a.0.min(b.0) - d
                && p.0 <= a.0.max(b.0) + d
                && p.1 >= a.1.min(b.1) - d * 1.4
                && p.1 <= a.1.max(b.1) + d * 1.4
                && parca_uzaklik(p, a, b) < m
        })
    }
}

/// (sızıntı metresi, silinen yolun sınıfındaki toplam metre). Hata olursa Err.
fn sizinti(
    url: &str,
    sekil: &[(f64, f64)],
    siniflar: &[String],
    c: &Cizgiler,
) -> Result<(f64, Vec<String>), String> {
    let g = serde_json::json!({
        "shape": sekil.iter().map(|p| serde_json::json!({"lat": p.0, "lon": p.1})).collect::<Vec<_>>(),
        "costing": "motorcycle",
        "shape_match": "edge_walk",
        "filters": {"attributes": ["edge.length", "edge.road_class", "edge.names",
                                    "edge.begin_shape_index", "edge.end_shape_index", "shape"],
                    "action": "include"}
    });
    let metin = post(&format!("{url}/trace_attributes"), &g.to_string())?;
    let v: serde_json::Value = serde_json::from_str(&metin).map_err(|e| e.to_string())?;
    if v.get("error").is_some() {
        return Err(metin.chars().take(200).collect());
    }
    let ss = v["shape"].as_str().ok_or("shape yok")?;
    let s = cozum(ss);
    let mut toplam = 0.0;
    let mut adlar = Vec::new();
    for e in v["edges"].as_array().ok_or("edges yok")? {
        let sinif = e["road_class"].as_str().unwrap_or("");
        if !siniflar.iter().any(|x| x == sinif) {
            continue;
        }
        let (b, son) = (
            e["begin_shape_index"].as_u64().unwrap_or(0) as usize,
            e["end_shape_index"].as_u64().unwrap_or(0) as usize,
        );
        if b >= s.len() || son >= s.len() || son < b {
            continue;
        }
        // Kenarın orta noktası (şekil boyunca)
        let parca = &s[b..=son];
        let uz: f64 = parca.windows(2).map(|w| mesafe(w[0], w[1])).sum();
        let mut kalan = uz / 2.0;
        let mut orta = parca[0];
        for w in parca.windows(2) {
            let l = mesafe(w[0], w[1]);
            if l >= kalan && l > 0.0 {
                let t = kalan / l;
                orta = (
                    w[0].0 + (w[1].0 - w[0].0) * t,
                    w[0].1 + (w[1].1 - w[0].1) * t,
                );
                break;
            }
            kalan -= l;
        }
        if c.yakin(orta, 15.0) {
            toplam += e["length"].as_f64().unwrap_or(0.0) * 1000.0;
            let ad = e["names"]
                .as_array()
                .map(|a| {
                    a.iter()
                        .filter_map(|x| x.as_str())
                        .collect::<Vec<_>>()
                        .join("/")
                })
                .unwrap_or_default();
            if !ad.is_empty() && !adlar.contains(&ad) {
                adlar.push(ad);
            }
        }
    }
    Ok((toplam, adlar))
}

fn cozum(s: &str) -> Vec<(f64, f64)> {
    let b = s.as_bytes();
    let (mut i, mut lat, mut lon) = (0usize, 0i64, 0i64);
    let mut out = Vec::new();
    while i < b.len() {
        let mut d = [0i64; 2];
        for x in d.iter_mut() {
            let (mut shift, mut res) = (0, 0i64);
            loop {
                let c = b[i] as i64 - 63;
                i += 1;
                res |= (c & 0x1f) << shift;
                shift += 5;
                if c < 0x20 {
                    break;
                }
            }
            *x = if res & 1 != 0 { !(res >> 1) } else { res >> 1 };
        }
        lat += d[0];
        lon += d[1];
        out.push((lat as f64 / 1e6, lon as f64 / 1e6));
    }
    out
}

#[test]
fn yol_adiyla_silme() {
    let (Ok(url), Ok(db)) = (std::env::var("VALHALLA_URL"), std::env::var("ARAMA_DB")) else {
        eprintln!("VALHALLA_URL/ARAMA_DB yok; yol silme testi atlandı");
        return;
    };
    let gerekli = std::env::var("YOL_GEREKLI").is_ok();
    if let Err(e) = silinebilir_yol_ara(db.clone(), "e5".into(), 1) {
        assert!(!gerekli, "arama.sqlite'ta silinebilir_yol yok: {e}");
        eprintln!("silinebilir_yol tablosu yok ({e}); test atlandı");
        return;
    }
    let ayar = RotaAyarlari {
        otoyoldan_kacin: false,
        ucretliden_kacin: false,
        ara_yol_tercih: false,
        toprak_yol: true,
        viraj: VirajModu::Kapali,
    };
    let k = |lat, lon| Konum { lat, lon };
    let senaryolar = [
        (
            "tem",
            "TEM",
            k(40.91, 29.30),
            k(40.975, 29.10),
            "Kurtköy → Kozyatağı",
        ),
        (
            "e5",
            "E5",
            k(40.98, 28.72),
            k(40.98, 28.87),
            "Avcılar → Bakırköy",
        ),
        (
            "kuzey marmara",
            "Kuzey Marmara",
            k(41.10, 28.62),
            k(41.18, 28.88),
            "Hadımköy → Göktürk",
        ),
    ];
    let mut rapor = String::from(
        "## Yol adıyla silme (gerçek Valhalla + veri-test arama.sqlite)\n\n\
         | Sorgu | Seçilen satırlar | Nokta | Rota | Normal km / silinen yolda m | Silinmiş km / silinen yolda m | Süre sn |\n\
         |---|---|---|---|---|---|---|\n",
    );
    let mut hatalar = Vec::new();
    let mut tum_idler = Vec::new();
    for (sorgu, takma, a, b, ad) in &senaryolar {
        let yollar = silinebilir_yol_ara(db.clone(), sorgu.to_string(), 50).unwrap();
        let secilen: Vec<&SilinebilirYol> =
            yollar.iter().filter(|y| y.ad.contains(takma)).collect();
        if secilen.is_empty() {
            hatalar.push(format!(
                "{sorgu}: satır yok ({:?})",
                yollar.iter().map(|y| &y.ad).collect::<Vec<_>>()
            ));
            continue;
        }
        let idler: Vec<i64> = secilen.iter().map(|y| y.id).collect();
        tum_idler.extend(idler.iter().copied());
        let noktalar = yol_noktalari(db.clone(), idler.clone()).unwrap();
        let cizgi = Cizgiler::yeni(&yol_cizgileri(db.clone(), idler.clone()).unwrap());
        let mut siniflar: Vec<String> = noktalar.iter().map(|n| n.sinif.clone()).collect();
        siniflar.sort();
        siniflar.dedup();
        let satirlar = secilen
            .iter()
            .map(|y| format!("{} {} {:.0} km", y.ad, y.il, y.uzunluk_km))
            .collect::<Vec<_>>()
            .join("; ");
        let normal = rota_planla(
            Box::new(HttpMotor(url.clone())),
            a.clone(),
            b.clone(),
            ayar.clone(),
            vec![],
            vec![],
            false,
        );
        let t = std::time::Instant::now();
        let silinmis = rota_planla(
            Box::new(HttpMotor(url.clone())),
            a.clone(),
            b.clone(),
            ayar.clone(),
            vec![],
            noktalar.clone(),
            false,
        );
        let sure = t.elapsed().as_secs_f64();
        let olc = |p: &Result<RotaPlani, PlanHatasi>| -> Result<(f64, f64, Vec<String>), String> {
            let p = p.as_ref().map_err(|e| e.to_string())?;
            let v: serde_json::Value = serde_json::from_str(&p.osrm_rota_json).unwrap();
            let sekil = test_destek::rota_sekli(&p.osrm_rota_json);
            let (m, adl) = sizinti(&url, &sekil, &siniflar, &cizgi)?;
            Ok((v["distance"].as_f64().unwrap_or(0.0) / 1000.0, m, adl))
        };
        let (n, s) = (olc(&normal), olc(&silinmis));
        let yaz = |r: &Result<(f64, f64, Vec<String>), String>| match r {
            Ok((km, m, adl)) => format!(
                "{km:.1} / {m:.0} m {}",
                if adl.is_empty() {
                    String::new()
                } else {
                    format!("({})", adl.join(", "))
                }
            ),
            Err(e) => format!("HATA {e}"),
        };
        writeln!(
            rapor,
            "| {sorgu} | {satirlar} | {} | {ad} | {} | {} | {sure:.1} |",
            noktalar.len(),
            yaz(&n),
            yaz(&s)
        )
        .unwrap();
        match (&n, &s) {
            (Ok(n), Ok(s)) => {
                if n.1 < 1000.0 {
                    hatalar.push(format!("{sorgu} {ad}: normal rota silinecek yolu kullanmıyor ({:.0} m), test anlamsız", n.1));
                }
                if s.1 > 100.0 {
                    hatalar.push(format!(
                        "{sorgu} {ad}: silinmiş rota silinen yolda {:.0} m ({})",
                        s.1,
                        s.2.join(", ")
                    ));
                }
            }
            _ => hatalar.push(format!("{sorgu} {ad}: hata {} / {}", yaz(&n), yaz(&s))),
        }
    }
    // Üçü birden: Avcılar → Kozyatağı, tüm noktalar (iki parçalı/virajlı değil; nokta sayısı ve süre ölçümü)
    let hepsi = yol_noktalari(db.clone(), tum_idler.clone()).unwrap();
    let t = std::time::Instant::now();
    let r = rota_planla(
        Box::new(HttpMotor(url.clone())),
        k(40.98, 28.72),
        k(40.975, 29.10),
        ayar.clone(),
        vec![],
        hepsi.clone(),
        false,
    );
    let sure = t.elapsed().as_secs_f64();
    match &r {
        Ok(p) => {
            let v: serde_json::Value = serde_json::from_str(&p.osrm_rota_json).unwrap();
            writeln!(
                rapor,
                "\nÜçü birden ({} nokta) Avcılar → Kozyatağı: {:.1} km, {sure:.1} sn",
                hepsi.len(),
                v["distance"].as_f64().unwrap_or(0.0) / 1000.0
            )
            .unwrap();
        }
        Err(e) => hatalar.push(format!("üçü birden: {e}")),
    }
    writeln!(rapor, "\nHata sayısı: {}", hatalar.len()).unwrap();
    for h in &hatalar {
        writeln!(rapor, "- {h}").unwrap();
    }
    println!("{rapor}");
    if let Ok(d) = std::env::var("RAPOR_DOSYASI") {
        std::fs::write(d, &rapor).ok();
    }
    assert!(hatalar.is_empty(), "{}", hatalar.join("\n"));
}
