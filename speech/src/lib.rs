//! JNI for `voice/TinyAsr.kt`: TinyASR, speech recognition on the phone. A handle is a `Box<Models>` owned by Kotlin.

use jni::JNIEnv;
use jni::objects::{JClass, JShortArray, JString};
use jni::sys::{jint, jlong, jstring};
use std::error::Error;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr::null_mut;
use tinyasr::{DEFAULT_BEAM, Files, Models, Transcription};

/// Runs `body`; an error or a panic becomes an IOException, since a panic that left Rust would kill the keyboard.
fn or_throw<T>(env: &mut JNIEnv, failed: T, body: impl FnOnce(&mut JNIEnv) -> Result<T, Box<dyn Error>>) -> T {
    let message = match catch_unwind(AssertUnwindSafe(|| body(env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(e)) => e.to_string(),
        Err(_) => "speech engine error".to_string(),
    };
    if !env.exception_check().unwrap_or(true) {
        let _ = env.throw_new("java/io/IOException", message);
    }
    failed
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_yazin_keyboard_voice_TinyAsr_load(mut env: JNIEnv, _: JClass, asr: JString, vad: JString, threads: jint) -> jlong {
    or_throw(&mut env, 0, |env| {
        let asr = std::fs::read(String::from(env.get_string(&asr)?))?;
        let vad = std::fs::read(String::from(env.get_string(&vad)?))?;
        let mut models = Models::load(Files { asr: &asr, vad: &vad })?;
        models.set_threads(threads as usize);
        Ok(Box::into_raw(Box::new(models)) as jlong)
    })
}

/// The words heard, one per line: start and end in seconds, then the text, separated by tabs.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_yazin_keyboard_voice_TinyAsr_transcribe(mut env: JNIEnv, _: JClass, handle: jlong, lang: JString, pcm: JShortArray) -> jstring {
    or_throw(&mut env, null_mut(), |env| {
        let lang = String::from(env.get_string(&lang)?);
        let mut samples = vec![0i16; env.get_array_length(&pcm)? as usize];
        env.get_short_array_region(&pcm, 0, &mut samples)?;
        // Safe: Kotlin passes only handles from `load`, and never one it has freed.
        let models = unsafe { &*(handle as *const Models) };
        Ok(env.new_string(words(models, &lang, &samples))?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_yazin_keyboard_voice_TinyAsr_free(_: JNIEnv, _: JClass, handle: jlong) {
    drop(unsafe { Box::from_raw(handle as *mut Models) });
}

fn words(models: &Models, lang: &str, pcm: &[i16]) -> String {
    let audio: Vec<f32> = pcm.iter().map(|&s| s as f32 / 32768.0).collect();
    Transcription::new(models, &audio, &[lang], DEFAULT_BEAM)
        .flatten()
        .map(|w| format!("{}\t{}\t{}\n", w.start, w.end, w.text.trim()))
        .collect()
}
