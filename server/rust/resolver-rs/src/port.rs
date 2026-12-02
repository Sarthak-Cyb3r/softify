//! The Rust port of `resolver.js`.

#![forbid(unsafe_code)]

use serde_json::{Map, Value};

fn is_falsy(val: &Value) -> bool {
    match val {
        Value::Null => true,
        Value::Bool(b) => !b,
        Value::Number(n) => n.as_f64().is_some_and(|f| f == 0.0 || f.is_nan()),
        Value::String(s) => s.is_empty(),
        Value::Array(_) | Value::Object(_) => false,
    }
}

fn get_prop<'a>(obj: &'a Map<String, Value>, key: &str) -> Option<&'a Value> {
    obj.get(key).filter(|v| !is_falsy(v))
}

fn trim_prop(obj: Option<&Map<String, Value>>, key: &str) -> Result<String, String> {
    let Some(map) = obj else {
        return Ok(String::new());
    };
    let Some(val) = get_prop(map, key) else {
        return Ok(String::new());
    };
    match val {
        Value::String(s) => Ok(s.trim().to_string()),
        _ => Err(format!("TypeError: info.{key}.trim is not a function")),
    }
}

fn str_or_empty(obj: Option<&Map<String, Value>>, key: &str) -> String {
    let Some(map) = obj else {
        return String::new();
    };
    let Some(val) = get_prop(map, key) else {
        return String::new();
    };
    match val {
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        Value::Bool(b) => b.to_string(),
        Value::Array(items) => items
            .iter()
            .map(|v| match v {
                Value::Null => String::new(),
                Value::String(s) => s.clone(),
                other => other.to_string(),
            })
            .collect::<Vec<_>>()
            .join(","),
        Value::Object(_) => "[object Object]".to_string(),
        Value::Null => String::new(),
    }
}

fn make_result(commercial_name: &str, model_code: &str, brand: &str) -> Value {
    let mut map = Map::new();
    map.insert(
        "commercialName".to_string(),
        Value::String(commercial_name.to_string()),
    );
    map.insert(
        "modelCode".to_string(),
        Value::String(model_code.to_string()),
    );
    map.insert("brand".to_string(), Value::String(brand.to_string()));
    Value::Object(map)
}

fn strip_localhost_ci(input: &str) -> String {
    let needle = b"localhost";
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut i = 0;
    while i < bytes.len() {
        if i + needle.len() <= bytes.len()
            && bytes[i..i + needle.len()].eq_ignore_ascii_case(needle)
        {
            i += needle.len();
        } else {
            let ch = input[i..].chars().next().unwrap_or_default();
            out.push(ch);
            i += ch.len_utf8();
        }
    }
    out
}

struct ModelRule {
    tokens: &'static [&'static str],
    commercial_name: &'static str,
    model_code: &'static str,
    brand: &'static str,
}

const EXACT_MODEL_RULES: &[ModelRule] = &[
    // 1. Honor
    ModelRule {
        tokens: &["BVL-N49", "BVL-AN00", "BVL-AN16", "BVL-AN20"],
        commercial_name: "Honor Magic6 Pro",
        model_code: "BVL-N49",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["BVG-AN00", "BVG-N49"],
        commercial_name: "Honor Magic6",
        model_code: "BVG-AN00",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["VER-AN00", "VER-N49"],
        commercial_name: "Honor Magic V2",
        model_code: "VER-AN00",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["PGT-AN00", "PGT-N19"],
        commercial_name: "Honor Magic5 Pro",
        model_code: "PGT-N19",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["ALI-NX1"],
        commercial_name: "Honor Magic6 Lite",
        model_code: "ALI-NX1",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["FNE-AN00", "FNE-NX9"],
        commercial_name: "Honor 70",
        model_code: "FNE-NX9",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["REA-AN00", "REA-NX9"],
        commercial_name: "Honor 90",
        model_code: "REA-NX9",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["ELI-AN00", "ELI-NX9"],
        commercial_name: "Honor 200",
        model_code: "ELI-NX9",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["ELP-AN00", "ELP-NX9"],
        commercial_name: "Honor 200 Pro",
        model_code: "ELP-NX9",
        brand: "Honor",
    },
    ModelRule {
        tokens: &["ROD-AN00"],
        commercial_name: "Honor 400",
        model_code: "ROD-AN00",
        brand: "Honor",
    },
    // 2. Vivo & iQOO
    ModelRule {
        tokens: &["V2515"],
        commercial_name: "vivo X300",
        model_code: "V2515",
        brand: "vivo",
    },
    ModelRule {
        tokens: &["V2415", "V2403"],
        commercial_name: "Vivo V40 5G",
        model_code: "V2415",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2418"],
        commercial_name: "Vivo V40e 5G",
        model_code: "V2418",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2318"],
        commercial_name: "Vivo V30 5G",
        model_code: "V2318",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2327"],
        commercial_name: "Vivo V30e 5G",
        model_code: "V2327",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2319"],
        commercial_name: "Vivo V30 Pro",
        model_code: "V2319",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2405A", "V2413A"],
        commercial_name: "Vivo X200 Pro",
        model_code: "V2413A",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["V2303", "V2324A"],
        commercial_name: "Vivo X100 Pro",
        model_code: "V2303",
        brand: "Vivo",
    },
    ModelRule {
        tokens: &["I2208", "I2209"],
        commercial_name: "iQOO Neo 9 Pro",
        model_code: "I2208",
        brand: "iQOO",
    },
    ModelRule {
        tokens: &["I2220"],
        commercial_name: "iQOO 12",
        model_code: "I2220",
        brand: "iQOO",
    },
    ModelRule {
        tokens: &["I2301"],
        commercial_name: "iQOO 13",
        model_code: "I2301",
        brand: "iQOO",
    },
    // 3. Samsung
    ModelRule {
        tokens: &["E076B", "SM-E076B"],
        commercial_name: "Samsung Galaxy F70e 5G",
        model_code: "SM-E076B",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S928", "S928"],
        commercial_name: "Samsung Galaxy S24 Ultra",
        model_code: "SM-S928",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S926", "S926"],
        commercial_name: "Samsung Galaxy S24+",
        model_code: "SM-S926",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S921", "S921"],
        commercial_name: "Samsung Galaxy S24",
        model_code: "SM-S921",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S918", "S918"],
        commercial_name: "Samsung Galaxy S23 Ultra",
        model_code: "SM-S918",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S916"],
        commercial_name: "Samsung Galaxy S23+",
        model_code: "SM-S916",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S911"],
        commercial_name: "Samsung Galaxy S23",
        model_code: "SM-S911",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-S908"],
        commercial_name: "Samsung Galaxy S22 Ultra",
        model_code: "SM-S908",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-A556"],
        commercial_name: "Samsung Galaxy A55 5G",
        model_code: "SM-A556",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-A546"],
        commercial_name: "Samsung Galaxy A54 5G",
        model_code: "SM-A546",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-A356"],
        commercial_name: "Samsung Galaxy A35 5G",
        model_code: "SM-A356",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-A346"],
        commercial_name: "Samsung Galaxy A34 5G",
        model_code: "SM-A346",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-A155", "SM-A156"],
        commercial_name: "Samsung Galaxy A15",
        model_code: "SM-A156",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-M346"],
        commercial_name: "Samsung Galaxy M34 5G",
        model_code: "SM-M346",
        brand: "Samsung",
    },
    ModelRule {
        tokens: &["SM-M146"],
        commercial_name: "Samsung Galaxy M14 5G",
        model_code: "SM-M146",
        brand: "Samsung",
    },
];

const ONEPLUS_XIAOMI_PIXEL_NOTHING_RULES: &[ModelRule] = &[
    // 4. OnePlus
    ModelRule {
        tokens: &["CPH2581", "CPH2583", "PJD110"],
        commercial_name: "OnePlus 12",
        model_code: "CPH2581",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2609", "CPH2611", "PJE110"],
        commercial_name: "OnePlus 12R",
        model_code: "CPH2609",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2449", "CPH2447", "PHB110"],
        commercial_name: "OnePlus 11",
        model_code: "CPH2449",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2551", "PEB10"],
        commercial_name: "OnePlus Open",
        model_code: "CPH2551",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2613"],
        commercial_name: "OnePlus Nord 4",
        model_code: "CPH2613",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2513"],
        commercial_name: "OnePlus Nord 3 5G",
        model_code: "CPH2513",
        brand: "OnePlus",
    },
    ModelRule {
        tokens: &["CPH2493", "CPH2491"],
        commercial_name: "OnePlus Nord CE 3 Lite",
        model_code: "CPH2491",
        brand: "OnePlus",
    },
    // 5. Xiaomi, Redmi, Poco
    ModelRule {
        tokens: &["23124RN87I", "23124RN87"],
        commercial_name: "Redmi 13C 5G",
        model_code: "23124RN87I",
        brand: "Xiaomi",
    },
    ModelRule {
        tokens: &["23116PN5BC", "23117PN64G"],
        commercial_name: "Xiaomi 14",
        model_code: "23117PN64G",
        brand: "Xiaomi",
    },
    ModelRule {
        tokens: &["24030PN60G"],
        commercial_name: "Xiaomi 14 Ultra",
        model_code: "24030PN60G",
        brand: "Xiaomi",
    },
    ModelRule {
        tokens: &["2312DRA50G"],
        commercial_name: "Redmi Note 13 Pro 5G",
        model_code: "2312DRA50G",
        brand: "Redmi",
    },
    ModelRule {
        tokens: &["2312DRAABG"],
        commercial_name: "Redmi Note 13 Pro+ 5G",
        model_code: "2312DRAABG",
        brand: "Redmi",
    },
    ModelRule {
        tokens: &["2311DRK48G"],
        commercial_name: "Poco X6 Pro 5G",
        model_code: "2311DRK48G",
        brand: "Poco",
    },
    ModelRule {
        tokens: &["24053PY09G"],
        commercial_name: "Poco F6",
        model_code: "24053PY09G",
        brand: "Poco",
    },
    // 6. Google Pixel
    ModelRule {
        tokens: &["PIXEL 9 PRO XL"],
        commercial_name: "Google Pixel 9 Pro XL",
        model_code: "Pixel 9 Pro XL",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 9 PRO"],
        commercial_name: "Google Pixel 9 Pro",
        model_code: "Pixel 9 Pro",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 9"],
        commercial_name: "Google Pixel 9",
        model_code: "Pixel 9",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 8 PRO"],
        commercial_name: "Google Pixel 8 Pro",
        model_code: "Pixel 8 Pro",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 8A"],
        commercial_name: "Google Pixel 8a",
        model_code: "Pixel 8a",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 8"],
        commercial_name: "Google Pixel 8",
        model_code: "Pixel 8",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 7 PRO"],
        commercial_name: "Google Pixel 7 Pro",
        model_code: "Pixel 7 Pro",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 7A"],
        commercial_name: "Google Pixel 7a",
        model_code: "Pixel 7a",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 7"],
        commercial_name: "Google Pixel 7",
        model_code: "Pixel 7",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL 6"],
        commercial_name: "Google Pixel 6 Series",
        model_code: "Pixel 6",
        brand: "Google",
    },
    ModelRule {
        tokens: &["PIXEL FOLD"],
        commercial_name: "Google Pixel Fold",
        model_code: "Pixel Fold",
        brand: "Google",
    },
    // 7. Nothing
    ModelRule {
        tokens: &["A063"],
        commercial_name: "Nothing Phone (1)",
        model_code: "A063",
        brand: "Nothing",
    },
    ModelRule {
        tokens: &["A065"],
        commercial_name: "Nothing Phone (2)",
        model_code: "A065",
        brand: "Nothing",
    },
    ModelRule {
        tokens: &["A142P"],
        commercial_name: "Nothing Phone (2a) Plus",
        model_code: "A142P",
        brand: "Nothing",
    },
    ModelRule {
        tokens: &["A142"],
        commercial_name: "Nothing Phone (2a)",
        model_code: "A142",
        brand: "Nothing",
    },
];

const TAIL_MODEL_RULES: &[ModelRule] = &[
    ModelRule {
        tokens: &["XT2401"],
        commercial_name: "Motorola Edge 50 Ultra",
        model_code: "XT2401",
        brand: "Motorola",
    },
    ModelRule {
        tokens: &["XT2403"],
        commercial_name: "Motorola Edge 50 Pro",
        model_code: "XT2403",
        brand: "Motorola",
    },
    ModelRule {
        tokens: &["XT2407"],
        commercial_name: "Motorola Edge 50 Fusion",
        model_code: "XT2407",
        brand: "Motorola",
    },
    ModelRule {
        tokens: &["XT2343"],
        commercial_name: "Moto G84 5G",
        model_code: "XT2343",
        brand: "Motorola",
    },
    // 9. Apple
    ModelRule {
        tokens: &["IPHONE17,2"],
        commercial_name: "iPhone 16 Pro Max",
        model_code: "iPhone17,2",
        brand: "Apple",
    },
    ModelRule {
        tokens: &["IPHONE17,1"],
        commercial_name: "iPhone 16 Pro",
        model_code: "iPhone17,1",
        brand: "Apple",
    },
    ModelRule {
        tokens: &["IPHONE16,2"],
        commercial_name: "iPhone 15 Pro Max",
        model_code: "iPhone16,2",
        brand: "Apple",
    },
    ModelRule {
        tokens: &["IPHONE16,1"],
        commercial_name: "iPhone 15 Pro",
        model_code: "iPhone16,1",
        brand: "Apple",
    },
    ModelRule {
        tokens: &["IPHONE15,4"],
        commercial_name: "iPhone 15",
        model_code: "iPhone15,4",
        brand: "Apple",
    },
    ModelRule {
        tokens: &["IPHONE15,2"],
        commercial_name: "iPhone 14 Pro",
        model_code: "iPhone15,2",
        brand: "Apple",
    },
];

fn find_rule(search_str: &str, rules: &'static [ModelRule]) -> Option<&'static ModelRule> {
    rules
        .iter()
        .find(|rule| rule.tokens.iter().any(|tok| search_str.contains(tok)))
}

fn is_undefined(val: &Value) -> bool {
    matches!(val, Value::Object(map) if map.len() == 1 && map.get("$undefined") == Some(&Value::Bool(true)))
}

/// Port of `resolveExactDeviceModel` (`resolver.js:5`).
pub fn resolve_exact_device_model(info: Value) -> Result<Value, String> {
    let empty_obj = Map::new();
    let obj_ref = if is_undefined(&info) {
        Some(&empty_obj)
    } else {
        match &info {
            Value::Null => {
                return Err(
                    "TypeError: Cannot read properties of null (reading 'deviceModel')".into(),
                );
            }
            Value::Object(map) => Some(map),
            _ => None,
        }
    };

    let raw_model = match obj_ref {
        Some(map) if get_prop(map, "deviceModel").is_some() => trim_prop(obj_ref, "deviceModel")?,
        Some(_) => trim_prop(obj_ref, "modelCode")?,
        None => String::new(),
    };
    let brand = trim_prop(obj_ref, "brand")?;
    let manufacturer = trim_prop(obj_ref, "manufacturer")?;
    let os_ver = trim_prop(obj_ref, "osVersion")?;
    let fingerprint = trim_prop(obj_ref, "fingerprint")?;
    let product = trim_prop(obj_ref, "product")?;
    let hardware = trim_prop(obj_ref, "hardware")?;
    let platform = trim_prop(obj_ref, "platform")?.to_lowercase();
    let raw_model_code = str_or_empty(obj_ref, "modelCode");

    let search_str = format!(
        "{raw_model} {raw_model_code} {brand} {manufacturer} {os_ver} {fingerprint} {product} {hardware}"
    )
    .to_uppercase();

    if let Some(rule) = find_rule(&search_str, EXACT_MODEL_RULES) {
        return Ok(make_result(
            rule.commercial_name,
            rule.model_code,
            rule.brand,
        ));
    }
    if search_str.contains("SM-F946") || search_str.contains("SM-F956") {
        let code = if raw_model.is_empty() {
            "Galaxy Z Fold"
        } else {
            &raw_model
        };
        return Ok(make_result("Samsung Galaxy Z Fold", code, "Samsung"));
    }
    if search_str.contains("SM-F731") || search_str.contains("SM-F741") {
        let code = if raw_model.is_empty() {
            "Galaxy Z Flip"
        } else {
            &raw_model
        };
        return Ok(make_result("Samsung Galaxy Z Flip", code, "Samsung"));
    }

    if let Some(rule) = find_rule(&search_str, ONEPLUS_XIAOMI_PIXEL_NOTHING_RULES) {
        return Ok(make_result(
            rule.commercial_name,
            rule.model_code,
            rule.brand,
        ));
    }

    // 8. Motorola (compound rules before single-token rules)
    if search_str.contains("XT2363") || (search_str.contains("MOTO") && search_str.contains("G34"))
    {
        return Ok(make_result("Moto G34 5G", "XT2363", "Motorola"));
    }
    if search_str.contains("XT2347") || (search_str.contains("MOTO") && search_str.contains("G54"))
    {
        return Ok(make_result("Moto G54 5G", "XT2347", "Motorola"));
    }
    if search_str.contains("XT2431") || (search_str.contains("MOTO") && search_str.contains("G64"))
    {
        return Ok(make_result("Moto G64 5G", "XT2431", "Motorola"));
    }

    if let Some(rule) = find_rule(&search_str, TAIL_MODEL_RULES) {
        return Ok(make_result(
            rule.commercial_name,
            rule.model_code,
            rule.brand,
        ));
    }

    // 10. Linux / Windows / macOS
    if platform == "linux"
        || search_str.contains("LINUX MINT")
        || search_str.contains("UBUNTU")
        || search_str.contains("ARCH")
        || search_str.contains("FEDORA")
        || search_str.contains("DEBIAN")
    {
        let raw_device_model = str_or_empty(obj_ref, "deviceModel");
        let desktop_name = if !raw_device_model.is_empty()
            && raw_device_model != "PC-x86_64"
            && raw_device_model != "localhost"
            && raw_device_model != "Linux Desktop"
        {
            raw_device_model
        } else if search_str.contains("MINT")
            || os_ver == "22.3"
            || os_ver.starts_with("22.")
            || os_ver.starts_with("21.")
        {
            format!("Linux Mint {os_ver}")
        } else if search_str.contains("UBUNTU")
            || os_ver.starts_with("24.04")
            || os_ver.starts_with("22.04")
        {
            format!("Ubuntu {os_ver}")
        } else {
            "Linux Desktop".to_string()
        };
        return Ok(make_result(desktop_name.trim(), "PC-x86_64", "Linux"));
    }
    if platform == "windows" {
        let name = if raw_model.is_empty() {
            "Windows PC"
        } else {
            &raw_model
        };
        return Ok(make_result(name, "PC-Windows", "Microsoft"));
    }
    if platform == "macos" {
        let name = if raw_model.is_empty() {
            "Apple Mac"
        } else {
            &raw_model
        };
        return Ok(make_result(name, "Mac", "Apple"));
    }

    // 11. Generic fallback
    let mut clean = strip_localhost_ci(&raw_model).trim().to_string();
    let c_brand = if !brand.is_empty() {
        brand
    } else {
        manufacturer
    };
    if !clean.is_empty()
        && !c_brand.is_empty()
        && !clean.to_lowercase().contains(&c_brand.to_lowercase())
    {
        clean = format!("{c_brand} {clean}");
    }
    if clean.is_empty() {
        clean = if platform == "android" {
            "Android Device".to_string()
        } else if !platform.is_empty() {
            platform.clone()
        } else {
            "Mobile Device".to_string()
        };
    }

    let final_code = if raw_model.is_empty() {
        clean.clone()
    } else {
        raw_model
    };
    let final_brand = if !c_brand.is_empty() {
        c_brand
    } else if platform == "android" {
        "Android".to_string()
    } else {
        "Unknown".to_string()
    };

    Ok(make_result(&clean, &final_code, &final_brand))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn resolves_known_devices_and_fallbacks() {
        let s24 = resolve_exact_device_model(json!({"modelCode": "SM-S928B"})).unwrap();
        assert_eq!(s24["commercialName"], "Samsung Galaxy S24 Ultra");

        let moto = resolve_exact_device_model(json!({"deviceModel": "Moto G54"})).unwrap();
        assert_eq!(moto["commercialName"], "Moto G54 5G");

        let linux = resolve_exact_device_model(json!({
            "platform": "linux",
            "osVersion": "22.3"
        }))
        .unwrap();
        assert_eq!(linux["commercialName"], "Linux Mint 22.3");

        let fallback = resolve_exact_device_model(json!({
            "deviceModel": "localhost Phone",
            "brand": "Acme"
        }))
        .unwrap();
        assert_eq!(fallback["commercialName"], "Acme Phone");

        assert!(resolve_exact_device_model(Value::Null).is_err());
    }
}
