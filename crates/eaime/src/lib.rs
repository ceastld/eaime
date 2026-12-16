use inputx_pinyin::PinyinEngine;
pub mod favorites;
pub mod sync;

#[derive(Default)]
pub struct Pinyin(PinyinEngine);

impl Pinyin {
    /// Search only the offline dictionary. Never feed clipboard or favorite text into it.
    pub fn candidates(&self, letters: &str) -> Vec<String> {
        if letters.is_empty()
            || letters.len() > 30
            || !letters.bytes().all(|c| c.is_ascii_alphabetic())
        {
            return vec![];
        }
        let input = letters.to_ascii_lowercase();
        let dict = self.0.dict();
        let mut choices = dict.lookup(&input);
        // The small dictionary segments "changyongyu" as "长用于".
        // Keep product terminology separate from users' private phrases.
        if input == "changyongyu" {
            choices.insert(0, "常用语".to_owned());
        }
        choices.truncate(12);
        if choices.is_empty()
            && let Some((_, sentence)) = dict.best_composition(&input)
        {
            choices.push(sentence);
        }
        choices
    }
}
