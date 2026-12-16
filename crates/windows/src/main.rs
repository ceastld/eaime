//! Registration-free TSF experiment. The document belongs to this process only.
#[cfg(windows)]
mod tsf;

#[cfg(windows)]
fn main() -> Result<(), Box<dyn std::error::Error>> {
    let demo =
        eaime::favorites::Favorites::parse(include_str!("../../../fixtures/favorites.json"))?;
    let pinyin = eaime::Pinyin::default();
    let phrase = pinyin.composition("nihao", None);
    let first = phrase
        .choices
        .iter()
        .find(|item| item.text == "你")
        .ok_or("missing 你")?;
    let tail = pinyin.composition(&first.remaining, None);
    let edited = pinyin.composition("nihaox", None);
    let corrected = pinyin.composition(edited.backspace.as_deref().ok_or("cannot edit")?, None);
    let pinned = pinyin.composition("ni", Some("呢"));
    let mut cases = vec![
        phrase.finalized,
        first.text.clone(),
        tail.finalized,
        corrected.finalized,
        pinned.finalized,
        pinyin.composition("64426", None).finalized,
    ];
    assert_eq!(cases, ["你好", "你", "好", "你好", "呢", "你好"]);
    cases.extend(
        demo.rows("", "")
            .iter()
            .filter_map(|r| r.text.map(str::to_owned)),
    );
    tsf::verify(&cases)?;
    println!("TSF verified {} insertions", cases.len());
    Ok(())
}

#[cfg(not(windows))]
fn main() {
    eprintln!("The TSF probe requires Windows.");
}
