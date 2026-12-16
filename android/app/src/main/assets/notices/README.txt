EaIme local engineering build

The Pinyin dictionary and query implementation come from inputx-pinyin,
inputx-pinyin-data-core and inputx-fsa 1.4.0 by GOLIA K.K.
https://github.com/goliajp/inputx/tree/461b1b723cbd015053b7f6504f9b1ca3747954fa/core/crates/inputx-pinyin
The dictionaries are used unmodified, without the optional bigram or trigram files.
This build uses the MIT option. See the included MIT and data license notices.

Upstream identifies Unihan for character readings, jieba for phrases, pypinyin for
phrase pronunciations and the Leipzig Corpora Collection (Chinese Wikipedia 2018
1M and news 2020 100K) and SUBTLEX-CH-WF for derived frequency weights.
https://www.unicode.org/ucd/
https://github.com/fxsjy/jieba
https://github.com/mozillazg/python-pinyin
https://wortschatz.uni-leipzig.de/
https://doi.org/10.1371/journal.pone.0010729
Upstream lists CC BY 4.0 for the last two frequency sources.
https://creativecommons.org/licenses/by/4.0/

Other Rust dependencies and versions are recorded in the workspace Cargo.lock.
This local prototype is not a public distribution package.
