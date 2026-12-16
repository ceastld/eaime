//! A snapshot can cross JNI in a single call. Editors apply a choice only
//! after commit succeeds. No input text, session handle or pins are retained.
use crate::Pinyin;
use serde::Serialize;

pub(crate) const MAX_KEYS: usize = 30;

#[derive(Debug, Serialize)]
pub struct Selection {
    pub text: String,
    pub remaining: String,
    pub pinned: bool,
}

#[derive(Default, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Composition {
    pub choices: Vec<Selection>,
    /// None delegates deletion to the editor. Some("") clears the last key.
    pub backspace: Option<String>,
    /// Text to commit before punctuation or a layout change.
    pub finalized: String,
    pub full: bool,
}

impl Pinyin {
    pub fn composition(&self, keys: &str, pin: Option<&str>) -> Composition {
        if keys.is_empty() || keys.len() > MAX_KEYS || !keys.is_ascii() {
            return Composition::default();
        }
        let mut choices: Vec<_> = self
            .compose(keys)
            .into_iter()
            .map(|candidate| {
                let remaining = keys[candidate.consume..].to_owned();
                Selection {
                    pinned: remaining.is_empty() && pin == Some(candidate.text.as_str()),
                    text: candidate.text,
                    remaining,
                }
            })
            .collect();
        // Never inject a stale pin. Preserve the dictionary order for every
        // other item, including the former first candidate.
        if let Some(index) = choices.iter().position(|item| item.pinned) {
            choices[..=index].rotate_right(1);
        }
        let finalized = match choices.first() {
            Some(item) => format!("{}{}", item.text, item.remaining),
            None => keys.to_owned(),
        };
        Composition {
            backspace: Some(keys[..keys.len() - 1].to_owned()),
            full: keys.len() == MAX_KEYS,
            finalized,
            choices,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn partial_commit_and_backspace_are_separate_from_editor_deletion() {
        let p = Pinyin::default();
        let initial = p.composition("nihao", Some("你"));
        assert_eq!(initial.finalized, "你好");
        let first = initial.choices.iter().find(|v| v.text == "你").unwrap();
        assert_eq!(first.remaining, "hao");
        assert!(!first.pinned);
        let tail = p.composition(&first.remaining, None);
        assert_eq!(tail.finalized, "好");
        assert_eq!(tail.backspace.as_deref(), Some("ha"));
        assert_eq!(p.composition("6", None).backspace.as_deref(), Some(""));
        assert_eq!(p.composition("", None).backspace, None);
        assert!(p.composition(&"q".repeat(30), None).full);
    }

    #[test]
    fn pins_use_only_existing_whole_choices_and_keep_other_ranks() {
        let p = Pinyin::default();
        for keys in ["ni", "64426"] {
            let plain = p.composition(keys, None);
            let word = &plain.choices[1].text;
            let pinned = p.composition(keys, Some(word));
            assert_eq!(pinned.finalized, *word);
            assert!(pinned.choices[0].pinned);
            assert_eq!(pinned.choices[1].text, plain.choices[0].text);
            assert_eq!(
                p.composition(keys, Some("missing")).finalized,
                plain.finalized
            );
        }
    }
}
