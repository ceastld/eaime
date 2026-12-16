//! Restrict Android updates to stable, versioned APKs in the official project.
use serde::Serialize;
use serde_json::Value;

#[derive(Serialize, Debug)]
pub struct Update {
    pub version: String,
    pub url: String,
    pub bytes: u64,
    pub sha256: String,
}

fn version(raw: &str) -> Option<[u32; 3]> {
    let parts: Vec<_> = raw.split('.').collect();
    if parts.len() != 3
        || parts.iter().any(|s| {
            s.is_empty()
                || !s.bytes().all(|c| c.is_ascii_digit())
                || s.len() > 1 && s.starts_with('0')
        })
    {
        return None;
    }
    Some([
        parts[0].parse().ok()?,
        parts[1].parse().ok()?,
        parts[2].parse().ok()?,
    ])
}

pub fn check(raw: &str, installed: &str) -> Result<Option<Update>, &'static str> {
    let info: Value = serde_json::from_str(raw).map_err(|_| "invalid release")?;
    if info["draft"] != false || info["prerelease"] != false {
        return Err("unexpected channel");
    }
    let name = info["tag_name"]
        .as_str()
        .and_then(|s| s.strip_prefix('v'))
        .ok_or("missing tag")?;
    if version(name).ok_or("invalid tag")? <= version(installed).ok_or("invalid version")? {
        return Ok(None);
    }
    let url = format!("https://github.com/ceastld/eaime/releases/download/v{name}/EaIme.apk");
    let apk = info["assets"]
        .as_array()
        .and_then(|a| {
            a.iter()
                .find(|a| a["name"] == "EaIme.apk" && a["browser_download_url"] == url)
        })
        .ok_or("missing APK")?;
    let bytes = apk["size"]
        .as_u64()
        .filter(|s| (1..=128 * 1024 * 1024).contains(s))
        .ok_or("invalid size")?;
    let hash = apk["digest"]
        .as_str()
        .and_then(|h| h.strip_prefix("sha256:"))
        .filter(|s| s.len() == 64 && s.bytes().all(|b| b.is_ascii_hexdigit()))
        .ok_or("invalid digest")?;
    Ok(Some(Update {
        version: name.to_owned(),
        url,
        bytes,
        sha256: hash.to_ascii_lowercase(),
    }))
}

#[test]
fn stable_releases_only() {
    let release=serde_json::json!({"tag_name":"v0.10.0","draft":false,"prerelease":false,
       "assets":[{"name":"EaIme.apk","size":4096,"digest":format!("sha256:{}","f".repeat(64)),
       "browser_download_url":"https://github.com/ceastld/eaime/releases/download/v0.10.0/EaIme.apk"}]}).to_string();
    assert!(check(&release, "0.9.0").unwrap().is_some());
    assert!(check(&release, "0.10.0").unwrap().is_none());
    assert!(check(&release, "1.0.0").unwrap().is_none());
    for invalid in [
        release.replace("github.com", "example.com"),
        release.replace("0.10.0", "../file"),
        release.replace("sha256:", "md5:"),
        release.replace("false", "true"),
    ] {
        assert!(check(&invalid, "0.9.0").is_err());
    }
}
