use eaime::Pinyin;

fn main() {
    let engine = Pinyin::default();
    for input in [
        "nihao",
        "zhongguo",
        "shurufa",
        "shouji",
        "jian tie ban",
        "shoucang",
        "changyongyu",
        "nihaoshijie",
        "woaini",
        "xiexie",
        "jintiantianqihenhao",
    ] {
        let words = engine.candidates(&input.replace(' ', ""));
        println!(
            "{input:<20} {}",
            words.into_iter().take(5).collect::<Vec<_>>().join(" / ")
        );
    }
}
