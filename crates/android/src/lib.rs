use eaime::sync::{Addition, plan};
use eaime::{Pinyin, favorites::Favorites};
use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::jstring,
};
use serde_json::json;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;

thread_local! {
    static ENGINE: Pinyin = Pinyin::default();
    // The collection activity owns a dedicated worker. The snapshot dies with
    // that thread and is never stored on the keyboard or network thread.
    static LIBRARY: std::cell::RefCell<Option<Favorites>> = const { std::cell::RefCell::new(None) };
}

// No raw native handles. Return null on invalid snapshots or a failed conversion.
fn reply(env: &mut JNIEnv<'_>, compute: impl FnOnce(&mut JNIEnv<'_>) -> Option<String>) -> jstring {
    catch_unwind(AssertUnwindSafe(|| {
        let output = compute(env)?;
        Some(env.new_string(output).ok()?.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_cc_alinko_eaime_Native_checkUpdate(
    mut env: JNIEnv,
    _: JClass,
    metadata: JString,
    version: JString,
) -> jstring {
    reply(&mut env, |env| {
        let raw: String = env.get_string(&metadata).ok()?.into();
        let installed: String = env.get_string(&version).ok()?.into();
        serde_json::to_string(&eaime::release::check(&raw, &installed).ok()?).ok()
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_cc_alinko_eaime_Native_plan(
    mut env: JNIEnv,
    _: JClass,
    base: JString,
    pending: JString,
) -> jstring {
    reply(&mut env, |env| {
        let raw: String = env.get_string(&base).ok()?.into();
        let pending: String = env.get_string(&pending).ok()?.into();
        let additions: Vec<Addition> = serde_json::from_str(&pending).ok()?;
        serde_json::to_string(&plan(&raw, &additions).ok()?).ok()
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_cc_alinko_eaime_Native_lookup(
    mut env: JNIEnv,
    _: JClass,
    letters: JString,
    pinned: JString,
) -> jstring {
    reply(&mut env, |env| {
        let input: String = env.get_string(&letters).ok()?.into();
        let pin: String = env.get_string(&pinned).ok()?.into();
        ENGINE.with(|p| serde_json::to_string(&p.composition(&input, Some(&pin))).ok())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_cc_alinko_eaime_Native_browse(
    mut env: JNIEnv,
    _: JClass,
    source: JString,
    group: JString,
    query: JString,
    kind: JString,
    offset: jni::sys::jint,
) -> jstring {
    reply(&mut env, |env| {
        LIBRARY.with(|slot| {
            if !source.is_null() {
                slot.replace(None);
                let raw: String = env.get_string(&source).ok()?.into();
                slot.replace(Some(Favorites::parse(&raw).ok()?));
            }
            let group: String = env.get_string(&group).ok()?.into();
            let query: String = env.get_string(&query).ok()?.into();
            let kind: String = env.get_string(&kind).ok()?.into();
            let library = slot.borrow();
            let page = library
                .as_ref()?
                .page(&group, &query, &kind, usize::try_from(offset).ok()?);
            serde_json::to_string(&page).ok()
        })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_cc_alinko_eaime_Native_project(
    mut env: JNIEnv,
    _: JClass,
    snapshot: JString,
    group: JString,
) -> jstring {
    reply(&mut env, |env| {
        let source: String = env.get_string(&snapshot).ok()?.into();
        let group: String = env.get_string(&group).ok()?.into();
        let model = Favorites::parse(&source).ok()?;
        Some(
            json!({
                "tabs": model.tabs(model.default_source()),
                "rows": model.rows(&group, ""),
            })
            .to_string(),
        )
    })
}
