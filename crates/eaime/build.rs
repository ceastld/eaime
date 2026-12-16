use inputx_fsa::DictBuilder;
use std::collections::HashMap;
use std::{env, fs, path::PathBuf};

// Resolve polyphonic characters against the dictionary's complete spelling,
// never by splitting arbitrary text received from an editor.
fn initials(chars: &[char], py: &str, readings: &HashMap<char, Vec<String>>) -> Option<String> {
    let Some((head, tail)) = chars.split_first() else {
        return py.is_empty().then(String::new);
    };
    for syllable in readings.get(head)? {
        if let Some(rest) = py.strip_prefix(syllable)
            && let Some(suffix) = initials(tail, rest, readings)
        {
            return Some(format!("{}{}", &syllable[..1], suffix));
        }
    }
    None
}

fn main() {
    println!("cargo:rerun-if-changed=conversation.txt");
    println!("cargo:rerun-if-changed=build.rs");
    let dict = inputx_pinyin::PinyinDict::embedded();
    let mut readings: HashMap<char, Vec<String>> = HashMap::new();
    dict.prefix_for_each("", |py, word, _| {
        let mut chars = word.chars();
        if let Some(first) = chars.next()
            && chars.next().is_none()
            && !py.is_empty()
            && py.is_ascii()
        {
            readings.entry(first).or_default().push(py.to_owned());
        }
    });
    let mut builder = DictBuilder::new();
    let mut prefixes: HashMap<String, Vec<(u64, String)>> = HashMap::new();
    let mut record = |py: &str, short: &str, word: &str, score: u64| {
        if !py.bytes().all(|c| c.is_ascii_lowercase()) {
            return;
        }
        let digits: String = py
            .bytes()
            .map(|b| b"22233344455566677778889999"[(b - b'a') as usize] as char)
            .collect();
        builder.insert(digits.as_bytes(), word.as_bytes(), score);
        if short.len() >= 2 && short != py {
            builder.insert(format!("~{short}").as_bytes(), word.as_bytes(), score);
        }
        if score >= 70000 {
            builder.insert(py.as_bytes(), word.as_bytes(), score);
        }
        if score < 17000 {
            return;
        }
        for code in [py, digits.as_str()] {
            for end in 1..code.len().min(9) {
                let top = prefixes.entry(code[..end].to_owned()).or_default();
                let rank = score.saturating_sub((code.len() - end) as u64 * 4000);
                if top.len() == 6 && rank <= top[5].0 {
                    continue;
                }
                top.push((rank, word.to_owned()));
                top.sort_unstable_by(|a, b| b.cmp(a));
                top.truncate(6);
            }
        }
    };
    dict.prefix_for_each("", |py, word, score| {
        let chars: Vec<char> = word.chars().collect();
        let short = if (2..=6).contains(&chars.len()) {
            initials(&chars, py, &readings).unwrap_or_default()
        } else {
            String::new()
        };
        record(py, &short, word, score);
    });
    for (i, line) in include_str!("conversation.txt").lines().enumerate() {
        let (syllables, word) = line.rsplit_once(' ').unwrap();
        let short: String = syllables
            .split_whitespace()
            .map(|s| s.chars().next().unwrap())
            .collect();
        assert_eq!(word.chars().count(), short.len());
        record(&syllables.replace(' ', ""), &short, word, 75000 - i as u64);
    }
    for (prefix, top) in prefixes {
        for (rank, word) in top {
            builder.insert(format!("+{prefix}").as_bytes(), word.as_bytes(), rank);
        }
    }
    fs::write(
        PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("mobile.dict"),
        builder.finish(),
    )
    .unwrap();
}
