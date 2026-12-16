use inputx_fsa::Dict;
use inputx_pinyin::PinyinEngine;
use serde::Serialize;
pub mod composition;
pub mod favorites;
pub mod release;
pub mod sync;

pub struct Pinyin {
    engine: PinyinEngine,
    mobile: Dict<&'static [u8]>,
}

impl Default for Pinyin {
    fn default() -> Self {
        Self {
            engine: PinyinEngine::default(),
            mobile: Dict::new(include_bytes!(concat!(env!("OUT_DIR"), "/mobile.dict")).as_slice())
                .expect("compiled keyboard dictionary"),
        }
    }
}

#[derive(Serialize, Debug)]
pub struct Candidate {
    pub text: String,
    /// ASCII keys consumed. A first-syllable choice leaves the rest in the keyboard.
    pub consume: usize,
}

impl Pinyin {
    pub fn candidates(&self, letters: &str) -> Vec<String> {
        self.compose(letters)
            .into_iter()
            .filter(|w| w.consume == letters.len())
            .map(|w| w.text)
            .collect()
    }

    fn entries(&self, code: &str, limit: usize) -> Vec<String> {
        let mut items = Vec::new();
        self.mobile.get_for_each(code.as_bytes(), |item, _| {
            if items.len() < limit
                && let Ok(s) = std::str::from_utf8(item)
            {
                items.push(s.to_owned())
            }
        });
        items
    }

    fn exact(&self, code: &str, limit: usize) -> Vec<String> {
        let mut items = self.entries(code, limit);
        if code.as_bytes()[0].is_ascii_alphabetic() {
            items.extend(self.engine.dict().lookup(code).into_iter().take(limit));
        }
        items
    }

    /// Propose a single plausible slip only when no exact spelling was found.
    fn corrections(&self, code: &str) -> Vec<String> {
        if !(4..=14).contains(&code.len()) {
            return vec![];
        }
        const KEYS: &[&str] = &["qwertyuiop", "asdfghjkl", "zxcvbnm"];
        let mut buffer = code.as_bytes().to_vec();
        let mut found = Vec::new();
        let mut scores = Vec::new();
        let mut check = |bytes: &[u8], penalty: u64| {
            let word = std::str::from_utf8(bytes).unwrap();
            self.mobile.get_for_each(bytes, |s, rank| {
                found.push((rank - penalty, String::from_utf8_lossy(s).into_owned()));
            });
            scores.clear();
            self.engine.dict().lookup_with_freq_into(word, &mut scores);
            if let Some((s, rank)) = scores.first()
                && *rank > 25000
            {
                found.push((rank - penalty, s.clone()));
            }
        };
        for i in 0..buffer.len() {
            let old = buffer[i];
            if i > 0 {
                if buffer[i - 1] == old {
                    let mut shorter = buffer.clone();
                    shorter.remove(i);
                    check(&shorter, 0)
                } else {
                    buffer.swap(i - 1, i);
                    check(&buffer, 0);
                    buffer.swap(i - 1, i);
                }
            }
            for row in KEYS {
                if let Some(col) = row.as_bytes().iter().position(|&b| b == old) {
                    for j in [col.wrapping_sub(1), col + 1] {
                        if let Some(&near) = row.as_bytes().get(j) {
                            buffer[i] = near;
                            check(&buffer, 9000);
                        }
                    }
                    buffer[i] = old;
                }
            }
        }
        found.sort_unstable_by(|a, b| b.cmp(a));
        found.into_iter().take(4).map(|(_, s)| s).collect()
    }

    /// Only built-in offline words are searched. Neither the clipboard nor
    /// account favorites are used for completion.
    pub fn compose(&self, letters: &str) -> Vec<Candidate> {
        let numeric = letters.bytes().all(|c| matches!(c, b'2'..=b'9'));
        if letters.is_empty()
            || letters.len() > composition::MAX_KEYS
            || (!numeric && !letters.bytes().all(|c| c.is_ascii_alphabetic()))
        {
            return vec![];
        }
        let code = letters.to_ascii_lowercase();
        let n = code.len();
        let mut out = Vec::<Candidate>::new();
        let mut add = |text: String, consume: usize| {
            if out.len() < 60 && !out.iter().any(|c| c.text == text) {
                out.push(Candidate { text, consume });
            }
        };
        let exact = self.exact(&code, 42);
        let short = if !numeric && (2..=6).contains(&n) {
            self.entries(&format!("~{code}"), 16)
        } else {
            vec![]
        };
        let complete = self.entries(&format!("+{code}"), 6);
        let mut exacts = exact.into_iter();
        let suggest = exacts.len() == 0 && !numeric;
        for text in exacts.by_ref().take(5) {
            add(text, n);
        }
        if suggest && short.is_empty() && complete.is_empty() {
            for text in self.corrections(&code) {
                add(text, n);
            }
        }
        for text in short.into_iter().take(8).chain(complete) {
            add(text, n);
        }
        if suggest && let Some((_, text)) = self.engine.dict().best_composition(&code) {
            add(text, n);
        }
        for stop in (1..n).rev() {
            for text in self.exact(&code[..stop], 3).into_iter().take(3) {
                add(text, stop);
            }
        }
        for text in exacts {
            add(text, n);
        }
        out
    }
}
