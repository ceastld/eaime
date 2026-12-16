use eaime::Pinyin;

#[test]
fn everyday_mobile_spellings() {
    let p = Pinyin::default();
    for (code, expected) in [
        ("nh", "你好"),
        ("nih", "你好"),
        ("niha", "你好"),
        ("shuruf", "输入法"),
        ("nihoa", "你好"),
        ("nihso", "你好"),
        ("nnihao", "你好"),
        ("nihaoma", "你好吗"),
        ("wode", "我的"),
        ("wozhidao", "我知道"),
        ("wx", "微信"),
        ("srf", "输入法"),
        ("jtb", "剪贴板"),
        ("cyy", "常用语"),
        ("64426", "你好"),
        ("94664486", "中国"),
        ("woshizhongguoren", "我是中国人"),
    ] {
        let list = p.compose(code);
        assert_eq!(list[0].text, expected, "{code}: {list:?}");
        assert_eq!(list[0].consume, code.len());
    }
}
#[test]
fn selecting_a_syllable_leaves_the_suffix() {
    let p = Pinyin::default();
    let list = p.compose("nihao");
    let first = list.iter().find(|v| v.text == "你").unwrap();
    assert_eq!(first.consume, 2);
    assert_eq!(p.compose(&"nihao"[first.consume..])[0].text, "好");
    for bad in ["", "n1", "1", "0", "ni好", "🔑"] {
        assert!(p.compose(bad).is_empty())
    }
}
