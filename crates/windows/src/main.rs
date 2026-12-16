//! Registration-free TSF experiment. The document belongs to this process only.
#[cfg(windows)]
mod tsf;

#[cfg(windows)]
fn main() -> Result<(), Box<dyn std::error::Error>> {
    let demo =
        eaime::favorites::Favorites::parse(include_str!("../../../fixtures/favorites.json"))?;
    let mut cases = vec![eaime::Pinyin::default().candidates("nihao")[0].clone()];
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
