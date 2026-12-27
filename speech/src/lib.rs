//! JNI for `voice/TinyAsr.kt`: TinyASR, speech recognition on the phone. A handle is a `Box<Models>` owned by Kotlin.

use jni::JNIEnv;
use jni::objects::{JClass, JShortArray, JString};
use jni::sys::{jint, jlong, jstring};
use std::ptr::null_mut;
use tinyasr::{DEFAULT_BEAM, Files, Models, Transcription};

fn fail(env: &mut JNIEnv, message: &str) {
    let _ = env.throw_new("java/io/IOException", message);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_yazin_keyboard_voice_TinyAsr_load(mut env: JNIEnv, _: JClass, asr: JString, vad: JString, threads: jint) -> jlong {
    let (Ok(asr), Ok(vad)) = (env.get_string(&asr).map(String::from), env.get_string(&vad).map(String::from)) else { return 0 };
    let (Ok(asr), Ok(vad)) = (std::fs::read(asr), std::fs::read(vad)) else {
        fail(&mut env, "speech model missing");
        return 0;
    };
    match Models::load(Files { asr: &asr, vad: &vad }) {
        Ok(mut models) => {
            models.set_threads(threads as usize);
            Box::into_raw(Box::new(models)) as jlong
        }
        Err(e) => {
            fail(&mut env, e);
            0
        }
    }
}

/// The words heard, one per line: start and end in seconds, then the text, separated by tabs.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_yazin_keyboard_voice_TinyAsr_transcribe(mut env: JNIEnv, _: JClass, handle: jlong, lang: JString, pcm: JShortArray) -> jstring {
    let Ok(lang) = env.get_string(&lang).map(String::from) else { return null_mut() };
    let mut samples = vec![0i16; env.get_array_length(&pcm).unwrap_or(0) as usize];
    if env.get_short_array_region(&pcm, 0, &mut samples).is_err() {
        return null_mut();
    }
    // Safe: Kotlin passes only handles from `load`, and never one it has freed.
    let models = unsafe { &*(handle as *const Models) };
    let lines = words(models, &lang, &samples);
    env.new_string(lines).map_or(null_mut(), |s| s.into_raw())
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
