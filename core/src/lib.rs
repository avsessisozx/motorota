//! MotoRota çekirdeği. Sözleşme: docs/ARAYUZ.md
//! Bu dosya iskelettir; gövdeler çekirdek işçisi tarafından doldurulacak.

uniffi::setup_scaffolding!();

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
    iceri_girise_izin: bool,
) -> Result<RotaPlani, PlanHatasi> {
    let _ = (motor, baslangic, varis, ayar, bolgeler, iceri_girise_izin);
    Err(PlanHatasi::Ic { mesaj: "henüz yazılmadı".into() })
}

#[uniffi::export]
pub fn bolgede_mi(k: Konum, bolgeler: Vec<YasakBolge>) -> Option<String> {
    let _ = (k, bolgeler);
    None
}

#[uniffi::export]
pub fn yol_tamponu(cizgi: Vec<Konum>, genislik_m: f64, ad: String) -> YasakBolge {
    let _ = (cizgi, genislik_m);
    YasakBolge { id: String::new(), ad, halka: vec![] }
}

#[uniffi::export]
pub fn ara(
    db_yolu: String,
    sorgu: String,
    yakin: Option<Konum>,
    sinir: u32,
) -> Result<Vec<YerSonucu>, AramaHatasi> {
    let _ = (db_yolu, sorgu, yakin, sinir);
    Ok(vec![])
}

#[uniffi::export]
pub fn surum() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}
