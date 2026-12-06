use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring, JNI_TRUE};
use jni::JNIEnv;

use tyzb_core::{cache, envelope_err, envelope_ok};

fn jstr(env: &mut JNIEnv, s: String) -> jstring {
    match env.new_string(s) {
        Ok(out) => out.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn read_string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s)
        .map(|v| v.into())
        .unwrap_or_else(|_| String::new())
}

#[no_mangle]
pub extern "system" fn Java_com_tyzb_player_NativeCore_init(
    mut env: JNIEnv,
    _class: JClass,
    cache_dir: JString,
) {
    let dir = read_string(&mut env, &cache_dir);
    cache::set_dir(&dir);
}

/// Returns `{"ok":true,"data":HomePayload,"cached":true|false,"stale":bool}`.
///
/// With `max_age_secs > 0` a fresh on-disk snapshot is returned without any
/// network call, so relaunching the app paints instantly. A stale snapshot is
/// still used when the network request fails.
#[no_mangle]
pub extern "system" fn Java_com_tyzb_player_NativeCore_home(
    mut env: JNIEnv,
    _class: JClass,
    max_age_secs: jlong,
    allow_cache: jboolean,
    kind: JString,
) -> jstring {
    let kind = read_string(&mut env, &kind);
    let kind = if kind.is_empty() { "all".to_string() } else { kind };
    let cache_key = format!("gz-{kind}");
    let cached = if allow_cache == JNI_TRUE {
        cache::load_home_age(&cache_key)
    } else {
        None
    };

    if let Some((raw, age)) = &cached {
        if max_age_secs > 0 && *age <= max_age_secs as u64 {
            return jstr(
                &mut env,
                format!("{{\"ok\":true,\"cached\":true,\"data\":{raw}}}"),
            );
        }
    }

    match tyzb_core::gua::home(&kind) {
        Ok(payload) => {
            if let Ok(raw) = serde_json::to_string(&payload) {
                cache::save_home(&cache_key, &raw);
            }
            jstr(&mut env, envelope_ok(&payload))
        }
        Err(e) => match cached.map(|(raw, _)| raw) {
            Some(raw) => jstr(
                &mut env,
                format!("{{\"ok\":true,\"stale\":true,\"data\":{raw}}}"),
            ),
            None => jstr(&mut env, envelope_err(&e.to_string())),
        },
    }
}

/// Returns `{"ok":true,"data":{"lines":[...]}}` for one GuaZi match.
#[no_mangle]
pub extern "system" fn Java_com_tyzb_player_NativeCore_detail(
    mut env: JNIEnv,
    _class: JClass,
    match_id: jlong,
) -> jstring {
    match tyzb_core::gua::detail_lines(match_id) {
        Ok(lines) => {
            let out = serde_json::json!({ "ok": true, "data": { "lines": lines } }).to_string();
            jstr(&mut env, out)
        }
        Err(e) => jstr(&mut env, envelope_err(&e.to_string())),
    }
}

