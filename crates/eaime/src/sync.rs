//! Account favorites are a read-only mirror plus explicit user additions.
//! Never send the compact mirror, legacy documents or edits to existing rows.
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use time::{OffsetDateTime, format_description::well_known::Rfc3339};

#[derive(Deserialize)]
pub struct Addition {
    pub id: String,
    pub text: String,
    pub created: String,
    #[serde(default)]
    pub image: Option<Image>,
}

#[derive(Debug, Deserialize, Serialize)]
pub struct Image {
    pub sha256: String,
    pub size: u64,
    pub extension: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Plan {
    pub base_version: u64,
    /// A compact view including offline additions. It becomes the new base only after ACK.
    pub view: String,
    pub commit: Option<String>,
}

fn portable(add: &Addition) -> Result<Value, &'static str> {
    if add.id.len() != 32
        || !add
            .id
            .bytes()
            .all(|b| b.is_ascii_hexdigit() && !b.is_ascii_uppercase())
        || add.text.trim().is_empty()
        || add.text.contains('\0')
        || add.text.encode_utf16().count() > 16384
        || OffsetDateTime::parse(&add.created, &Rfc3339).is_err()
    {
        return Err("invalid phone favorite");
    }
    let title: String = add
        .text
        .trim()
        .lines()
        .next()
        .unwrap_or_default()
        .chars()
        .take(48)
        .collect();
    // The desktop resolves the same logical path in record.imagePath and
    // resources. Never send a phone path, original filename or content URI.
    if let Some(image) = &add.image {
        if image.sha256.len() != 64
            || !image
                .sha256
                .bytes()
                .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase())
            || !(1..=16 * 1024 * 1024).contains(&image.size)
            || !matches!(image.extension.as_str(), "png" | "jpg" | "webp")
        {
            return Err("invalid image attachment");
        }
        let path = format!("{}.{}", add.id, image.extension);
        return Ok(json!({
            "format": 1, "document": null,
            "resources": { (path.clone()): {
                "sha256": image.sha256, "byte_len": image.size, "extension": image.extension
            }},
            "record": {
                "id": add.id, "parentId": null, "isFolder": false, "name": title,
                "kind": "ImageClipItem", "imagePath": path, "filePaths": [], "children": [],
                "sourceClipId": null, "createTime": add.created, "updateTime": add.created
            }
        }));
    }
    let link = ["https://", "http://"].iter().any(|p| {
        add.text.strip_prefix(p).is_some_and(|s| {
            !s.is_empty() && !s.starts_with('/') && !s.contains(char::is_whitespace)
        })
    });
    Ok(json!({
        "format": 1, "document": null, "resources": {},
        "record": {
            "id": add.id, "parentId": null, "isFolder": false, "name": title,
            "kind": if link { "LinkClipItem" } else { "TextClipItem" },
            "bodyText": add.text, "filePaths": [], "children": [], "imagePath": null,
            "sourceClipId": null, "createTime": add.created, "updateTime": add.created
        }
    }))
}

/// Remove fields the IME must never execute, display or send back to the service.
fn compact(entry: &mut Value) -> Result<(), &'static str> {
    // A compacted replica is fed back to plan() on subsequent syncs.
    let photo = if entry["record"]["kind"] == "ImageClipItem" {
        let record = &entry["record"];
        if let Some(path) = record["imagePath"].as_str() {
            let resource = &entry["resources"][path];
            Some(
                json!({"sha256":resource["sha256"], "size":resource["byte_len"], "extension":resource["extension"]}),
            )
        } else {
            record.get("photo").cloned()
        }
    } else {
        None
    };
    let e = entry.as_object_mut().ok_or("invalid entry")?;
    e.retain(|k, _| matches!(k.as_str(), "format" | "record"));
    let r = e
        .get_mut("record")
        .and_then(Value::as_object_mut)
        .ok_or("invalid record")?;
    let text = matches!(
        r.get("kind").and_then(Value::as_str),
        Some("TextClipItem" | "LinkClipItem" | "HtmlClipItem" | "QQRichTextItem")
    );
    r.retain(|k, _| {
        matches!(
            k.as_str(),
            "id" | "kind"
                | "name"
                | "description"
                | "isFolder"
                | "children"
                | "parentId"
                | "subIndex"
                | "createTime"
                | "updateTime"
        ) || (text && k == "bodyText")
    });
    if let Some(image) = photo.and_then(|p| serde_json::from_value::<Image>(p).ok())
        && (1..=16 * 1024 * 1024).contains(&image.size)
        && image.sha256.len() == 64
        && image.sha256.bytes().all(|b| b.is_ascii_hexdigit())
    {
        r.insert("photo".into(), json!(image));
    }
    Ok(())
}

pub fn plan(base: &str, additions: &[Addition]) -> Result<Plan, &'static str> {
    let mut snapshot: Value = serde_json::from_str(base).map_err(|_| "invalid snapshot")?;
    let version = snapshot["version"].as_u64().ok_or("invalid version")?;
    let roots = snapshot["roots"].as_array().ok_or("no roots")?.clone();
    let entries = snapshot["entries"].as_object_mut().ok_or("no entries")?;
    let mut unique = std::collections::HashSet::new();
    for root in &roots {
        let id = root.as_str().ok_or("invalid root")?;
        if !unique.insert(id)
            || entries
                .get(&format!("favor/{id}"))
                .is_none_or(|v| v["record"]["isFolder"] != true)
        {
            return Err("invalid root membership");
        }
    }
    let mut upserts = serde_json::Map::new();
    for add in additions {
        let key = format!("favor/{}", add.id);
        let value = portable(add)?;
        // A retry can encounter its own already accepted row. Keep the server's current value.
        if !entries.contains_key(&key) {
            upserts.insert(key.clone(), value.clone());
            entries.insert(key, value);
        }
    }
    for entry in entries.values_mut() {
        compact(entry)?;
    }
    let commit = if upserts.is_empty() {
        None
    } else {
        let mut request =
            json!({"baseVersion":version,"roots":roots,"upserts":upserts,"removes":[]});
        // Identical payloads replay with the same receipt even after a client restart.
        let digest = Sha256::digest(request.to_string().as_bytes());
        request["requestId"] = json!(format!("{digest:x}")[..32]);
        snapshot["version"] = json!(version.checked_add(1).ok_or("invalid version")?);
        Some(request.to_string())
    };
    let view = snapshot.to_string();
    crate::favorites::Favorites::parse(&view)?;
    Ok(Plan {
        base_version: version,
        view,
        commit,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    const BASE: &str = include_str!("../../../fixtures/favorites.json");
    fn row() -> Addition {
        Addition {
            id: "a".repeat(32),
            text: "  你好 🌱\r\n第二行  ".into(),
            created: "2026-12-16T00:00:00Z".into(),
            image: None,
        }
    }
    #[test]
    fn screenshot_uses_a_single_portable_resource() {
        let mut item = row();
        item.image = Some(Image {
            sha256: "a".repeat(64),
            size: 128,
            extension: "png".into(),
        });
        let value = portable(&item).unwrap();
        let path = value["record"]["imagePath"].as_str().unwrap();
        assert_eq!(value["record"]["kind"], "ImageClipItem");
        assert_eq!(value["resources"][path]["byte_len"], 128);
        item.image.as_mut().unwrap().extension = "../photo.jpg".into();
        assert!(portable(&item).is_err());
    }
    #[test]
    fn only_upsert_the_new_row_and_preserve_exact_text() {
        let p = plan(BASE, &[row()]).unwrap();
        let operation: Value = serde_json::from_str(p.commit.as_ref().unwrap()).unwrap();
        assert_eq!(operation["roots"], json!(["phrases"]));
        assert_eq!(operation["upserts"].as_object().unwrap().len(), 1);
        let entry = &operation["upserts"][format!("favor/{}", row().id)];
        assert_eq!(entry["record"]["bodyText"], row().text);
        assert_eq!(entry["record"]["filePaths"], json!([]));
        assert_eq!(entry["resources"], json!({}));
        assert_eq!(operation["removes"], json!([]));
        assert_eq!(operation["baseVersion"], 8);
        assert_eq!(p.commit, plan(BASE, &[row()]).unwrap().commit);
        assert!(plan(&p.view, &[row()]).unwrap().commit.is_none());
        let changed = BASE.replace("\"version\": 8", "\"version\": 9");
        assert_ne!(p.commit, plan(&changed, &[row()]).unwrap().commit);
    }
    #[test]
    fn strip_private_fields_and_fail_closed_on_invalid_roots() {
        let mut base: Value = serde_json::from_str(BASE).unwrap();
        base["entries"]["favor/link"]["record"]["kind"] = json!("CmdClipItem");
        base["entries"]["favor/link"]["document"] = json!({"token":"do-not-retain"});
        let p = plan(&base.to_string(), &[]).unwrap();
        assert!(!p.view.contains("example.org") && !p.view.contains("do-not-retain"));
        assert!(p.commit.is_none());
        base["roots"] = json!(["reply"]);
        assert!(plan(&base.to_string(), &[row()]).is_err());
    }
}
