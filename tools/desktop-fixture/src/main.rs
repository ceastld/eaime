//! Independent test process. Never opens the user's BetterClip data root.
use cliphost_core::{AppPaths, AppStore, ClipRecord, FavorRecord, webdav_favorites::*};
use serde_json::{Value, json};

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let temp = tempfile::tempdir()?;
    let paths = AppPaths::from_data_root(temp.path().join("isolated"));
    paths.ensure()?;
    let store = AppStore::open(&paths.db)?;
    let limits = Limits::account();
    match std::env::args().nth(1).as_deref() {
        Some("seed") => {
            let mut item = FavorRecord::from_clip(
                &ClipRecord::new_text("电脑原文\r\n第二行 🌱  ", "fixture"),
                None,
            );
            item.id = "d".repeat(32);
            item.name = "电脑收藏".into();
            store.insert_favor(&item)?;
            let data = export_favorites(&store, &paths, &limits)?;
            assert!(data.issues.is_empty());
            println!("{}", json!({"entries":data.entries,"roots":data.roots}));
        }
        Some("verify") => {
            let input: Value = serde_json::from_reader(std::io::stdin().lock())?;
            let before = export_favorites(&store, &paths, &limits)?;
            let plan = ApplyPlan {
                expected_revision: before.revision,
                entries: serde_json::from_value(input["entries"].clone())?,
                roots: serde_json::from_value(input["roots"].clone())?,
                blobs: before.blobs,
                receipt: None,
            };
            apply_favorites(&store, &paths, &plan, &limits)?;
            drop(store);
            let reopened = AppStore::open(&paths.db)?;
            let id = input["phone"].as_str().ok_or("no phone id")?;
            let row = reopened.get_favor(id)?;
            if row.body_text.as_deref() != Some("  手机收藏 🌿\n第二行  ") {
                return Err("desktop text mismatch".into());
            }
            let after = export_favorites(&reopened, &paths, &limits)?;
            assert_eq!(after.roots, plan.roots);
            assert!(after.issues.is_empty());
            println!("desktop verified");
        }
        _ => return Err("expected seed or verify".into()),
    }
    Ok(())
}
