//! Android/JVM bridge. JNI only passes primitives and arrays; Kotlin owns the copied bytes.
use crate::{SvgError, SvgRenderResultWithCache, SvgRenderer};
use jni::objects::{JByteArray, JClass, JObject};
use jni::sys::{
    jboolean, jbyteArray, jfloatArray, jint, jintArray, jlong, JavaVM, JNI_VERSION_1_6,
};
use jni::JNIEnv;
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;

#[derive(Debug, thiserror::Error)]
enum BridgeError {
    #[error(transparent)]
    Svg(#[from] SvgError),
    #[error(transparent)]
    Jni(#[from] jni::errors::Error),
    #[error("{0}")]
    State(String),
}

fn guarded<T>(
    mut env: JNIEnv<'_>,
    fallback: T,
    operation: impl FnOnce(&mut JNIEnv<'_>) -> Result<T, BridgeError>,
) -> T {
    let outcome = catch_unwind(AssertUnwindSafe(|| operation(&mut env))).unwrap_or_else(|panic| {
        let message = panic
            .downcast_ref::<String>()
            .map(String::as_str)
            .or_else(|| panic.downcast_ref::<&str>().copied())
            .unwrap_or("Rust renderer panicked");
        Err(BridgeError::State(message.to_owned()))
    });
    match outcome {
        Ok(value) => value,
        Err(error) => {
            // Preserve pending VM exceptions, including OutOfMemoryError.
            if !env.exception_check().unwrap_or(true) {
                let (class, message) = match error {
                    BridgeError::Svg(
                        SvgError::ParseError { msg } | SvgError::RenderError { msg },
                    ) => ("java/lang/IllegalArgumentException", msg),
                    other => ("java/lang/IllegalStateException", other.to_string()),
                };
                let _ = env.throw_new(class, message);
            }
            fallback
        }
    }
}

// Handles stay live for the duration of each call under the Kotlin resource lock.
unsafe fn renderer<'a>(handle: jlong) -> Result<&'a SvgRenderer, BridgeError> {
    (handle as usize as *const SvgRenderer)
        .as_ref()
        .ok_or_else(|| BridgeError::State("Renderer is closed".into()))
}

unsafe fn result<'a>(handle: jlong) -> Result<&'a SvgRenderResultWithCache, BridgeError> {
    (handle as usize as *const SvgRenderResultWithCache)
        .as_ref()
        .ok_or_else(|| BridgeError::State("Render result is closed".into()))
}

#[no_mangle]
pub extern "system" fn JNI_OnLoad(_vm: *mut JavaVM, _reserved: *mut c_void) -> jint {
    JNI_VERSION_1_6
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_rendererNew(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    data: JByteArray<'_>,
) -> jlong {
    guarded(env, 0, |env| {
        let renderer = SvgRenderer::from_data(env.convert_byte_array(data)?)?;
        Ok(Box::into_raw(Box::new(renderer)) as usize as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_rendererSize(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    _owner: JObject<'_>,
    handle: jlong,
) -> jfloatArray {
    guarded(env, ptr::null_mut(), |env| {
        let size = unsafe { renderer(handle)? }.get_size();
        let array = env.new_float_array(2)?;
        env.set_float_array_region(&array, 0, &[size.width, size.height])?;
        Ok(array.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_rendererRender(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    _owner: JObject<'_>,
    handle: jlong,
    width: jint,
    height: jint,
    encode_png: jboolean,
) -> jlong {
    guarded(env, 0, |_env| {
        let result = unsafe { renderer(handle)? }.render_with_cache(
            width as u32,
            height as u32,
            encode_png != 0,
        )?;
        Ok(Box::into_raw(Box::new(result)) as usize as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_rendererFree(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
) {
    guarded(env, (), |_env| {
        if handle != 0 {
            unsafe { drop(Box::from_raw(handle as usize as *mut SvgRenderer)) };
        }
        Ok(())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_resultSize(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
) -> jintArray {
    guarded(env, ptr::null_mut(), |env| {
        let result = unsafe { result(handle)? };
        let array = env.new_int_array(2)?;
        env.set_int_array_region(
            &array,
            0,
            &[result.image.width as jint, result.image.height as jint],
        )?;
        Ok(array.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_resultData(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
    kind: jint,
) -> jbyteArray {
    guarded(env, ptr::null_mut(), |env| {
        let result = unsafe { result(handle)? };
        let bytes = match kind {
            0 => Some(result.image.pixels.as_slice()),
            1 => result.png.as_deref(),
            _ => None,
        };
        match bytes {
            Some(bytes) => {
                if bytes.len() > i32::MAX as usize {
                    return Err(BridgeError::State("Rendered buffer is too large".into()));
                }
                Ok(env.byte_array_from_slice(bytes)?.into_raw())
            }
            None => Ok(ptr::null_mut()),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_com_hashsequence_coilresvg_ResvgNative_resultFree(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    handle: jlong,
) {
    guarded(env, (), |_env| {
        if handle != 0 {
            unsafe {
                drop(Box::from_raw(
                    handle as usize as *mut SvgRenderResultWithCache,
                ))
            };
        }
        Ok(())
    })
}
