use eaime::{Pinyin, favorites::Favorites};
use serde_json::{Value, json};
const DEMO: &str = include_str!("../../../fixtures/favorites.json");

#[test]
fn mobile_library_filters_and_pages_without_losing_folders() {
    let library = Favorites::parse(DEMO).unwrap();
    let links = library.page("work", "ExAmPle", "link", 0);
    assert_eq!(links.total, 4);
    assert_eq!(links.matched, 1);
    assert_eq!(links.rows[0].folder, Some("工作"));
    assert_eq!(links.rows[0].created, Some(1796994000));
    assert_eq!(
        links
            .folders
            .iter()
            .map(|r| (r.depth, r.title))
            .collect::<Vec<_>>(),
        [(0, "常用语"), (1, "工作"), (1, "日常")]
    );
    assert_eq!(library.page("", "项目", "text", 0).matched, 1);
    let tail = library.page("", "", "text", 2);
    assert_eq!(tail.matched, 3);
    assert_eq!(tail.rows.len(), 1);
    assert_eq!(tail.rows[0].row.id, "thanks");
    assert!(library.page("", "", "image", 0).rows.is_empty());
}

#[test]
fn tabs_sharing_and_search() {
    let f = Favorites::parse(DEMO).unwrap();
    assert_eq!(f.version, 8);
    assert_eq!(f.default_source(), "phrases");
    assert_eq!(
        f.tabs(f.default_source())
            .iter()
            .map(|t| t.title)
            .collect::<Vec<_>>(),
        ["工作", "日常"]
    );
    let ids = |group| f.rows(group, "").iter().map(|r| r.id).collect::<Vec<_>>();
    assert_eq!(ids(""), ["reply", "later", "thanks", "link"]);
    assert_eq!(ids("phrases"), ["reply", "link", "later", "thanks"]);
    assert_eq!(ids("life"), ["later", "thanks"]);
    assert!(ids("deleted").is_empty());
    assert_eq!(
        f.rows("", "项目")[0].text,
        Some("收到，我先核对一下。\n有进展就回复你。")
    );
    assert_eq!(f.rows("life", "🌿")[0].text, Some("  谢谢你 🌿\n"));
    assert_eq!(
        f.rows("work", "EXAMPLE")[0].text,
        Some("https://example.org/notes")
    );
}

#[test]
fn cycles_missing_edges_legacy_parent_and_independent_duplicates() {
    let mut s: Value = serde_json::from_str(DEMO).unwrap();
    let entries = &mut s["entries"];
    entries["favor/life"]["record"]["children"] = json!(["phrases", "missing", "later", "later"]);
    entries["favor/other"] = entries["favor/thanks"].clone();
    entries["favor/other"]["record"]["id"] = json!("other");
    entries["favor/other"]["record"]["subIndex"] = json!(-1);
    let f = Favorites::parse(&s.to_string()).unwrap();
    let rows = f.rows("life", "🌿");
    assert_eq!([rows[0].id, rows[1].id], ["other", "thanks"]);
    assert_eq!(rows[0].text, rows[1].text);
    assert_eq!(f.rows("phrases", "").len(), 5);
}

#[test]
fn projection_does_not_turn_commands_or_attachments_into_text() {
    for kind in [
        "ActionClipItem",
        "FileClipItem",
        "CmdClipItem",
        "ImageClipItem",
        "Unknown",
    ] {
        let f = Favorites::parse(&DEMO.replace("LinkClipItem", kind)).unwrap();
        assert_eq!(f.rows("work", "文档")[0].text, None);
        assert!(f.rows("work", "https").is_empty());
    }
    for kind in ["QQRichTextItem", "HtmlClipItem"] {
        let f = Favorites::parse(&DEMO.replace("TextClipItem", kind)).unwrap();
        assert_eq!(f.rows("life", "🌿")[0].text, Some("  谢谢你 🌿\n"));
    }
}

#[test]
fn reject_invalid_entries_and_fall_back_to_roots() {
    assert!(Favorites::parse(&DEMO.replace("favor/link", "favor/wrong")).is_err());
    assert!(Favorites::parse(&DEMO.replace("\"format\":1", "\"format\":2")).is_err());
    let f = Favorites::parse(&DEMO.replace("常用语", "工作资料")).unwrap();
    assert_eq!(f.default_source(), "");
    assert_eq!(f.tabs("")[0].title, "工作资料");
}

#[test]
fn basic_pinyin() {
    let engine = Pinyin::default();
    for (input, word) in [
        ("nihao", "你好"),
        ("JianTieBan", "剪贴板"),
        ("shurufa", "输入法"),
        ("changyongyu", "常用语"),
        ("nihaoshijie", "你好世界"),
    ] {
        assert_eq!(engine.candidates(input)[0], word);
    }
    assert!(engine.candidates("💬").is_empty());
    assert!(engine.candidates(&"a".repeat(31)).is_empty());
}
