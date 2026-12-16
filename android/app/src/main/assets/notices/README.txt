EaIme Android third-party notices

The Pinyin dictionary and query implementation come from inputx-pinyin,
inputx-pinyin-data-core and inputx-fsa 1.4.0 by GOLIA K.K.
https://github.com/goliajp/inputx/tree/461b1b723cbd015053b7f6504f9b1ca3747954fa/core/crates/inputx-pinyin
The original dictionary is included without optional bigram or trigram files.
EaIme adds a compiled index for initials, prefix completion and phone keypad
codes, and adjusts ranking with a separate, hand-written conversation list.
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

Android dependencies (Apache License 2.0)

Kotlin stdlib 2.2.21 and JetBrains annotations 13.0 — JetBrains
OkHttp 5.4.0 and Okio 3.17.0 — Square
Gson 2.14.0 and Error Prone annotations 2.48.0 — Google
AndroidX annotation 1.10.0, startup 1.2.0 and tracing 1.0.0 — Android Open Source Project
AndroidX Core 1.19.0, core-viewtree 1.0.0, collection 1.4.2, lifecycle 2.6.2,
concurrent-futures 1.1.0, versionedparcelable 1.1.1, annotation-experimental
1.4.1 and interpolator 1.0.0 — Android Open Source Project
Kotlinx Coroutines 1.9.0 — JetBrains
Guava ListenableFuture 1.0 — Google

See LICENSE-APACHE-2.0.txt for the Apache license and RUST-NOTICES.txt for
Rust dependency versions and additional notices. LICENSE-UNICODE.txt also
applies to unicode-ident. The Rust standard library notices are included
in COPYRIGHT-library.html.
