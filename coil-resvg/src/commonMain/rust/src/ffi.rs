//! The owned C boundary. Borrowed buffers stay valid until result_free; all
//! allocations crossing the boundary must be released by the matching Rust API.
use crate::{SvgRenderResultWithCache, SvgRenderer};
use std::ffi::{c_char, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;

fn fallible<T>(error: *mut *mut c_char, operation: impl FnOnce() -> Result<T, String>) -> *mut T {
    // Each call has its own error slot, so simultaneous decodes cannot overwrite it.
    if !error.is_null() {
        unsafe { *error = ptr::null_mut() };
    }
    let result = catch_unwind(AssertUnwindSafe(operation)).unwrap_or_else(|panic| {
        let message = panic
            .downcast_ref::<String>()
            .map(String::as_str)
            .or_else(|| panic.downcast_ref::<&str>().copied())
            .unwrap_or("Rust renderer panicked");
        Err(message.to_owned())
    });
    match result {
        Ok(value) => Box::into_raw(Box::new(value)),
        Err(message) => {
            if !error.is_null() {
                let message = CString::new(message.replace('\0', "\\0")).unwrap();
                unsafe { *error = message.into_raw() };
            }
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_renderer_new(
    data: *const u8,
    len: u64,
    error: *mut *mut c_char,
) -> *mut SvgRenderer {
    fallible(error, || {
        let len = usize::try_from(len).map_err(|_| "SVG is too large")?;
        if data.is_null() || len == 0 || len > isize::MAX as usize {
            return Err("SVG input is empty or too large".into());
        }
        SvgRenderer::from_data(std::slice::from_raw_parts(data, len).to_vec())
            .map_err(|error| error.to_string())
    })
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_renderer_size(
    renderer: *const SvgRenderer,
    width: *mut f32,
    height: *mut f32,
) {
    if let (Some(renderer), Some(width), Some(height)) =
        (renderer.as_ref(), width.as_mut(), height.as_mut())
    {
        let size = renderer.get_size();
        *width = size.width;
        *height = size.height;
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_renderer_render(
    renderer: *const SvgRenderer,
    width: u32,
    height: u32,
    encode_png: u8,
    error: *mut *mut c_char,
) -> *mut SvgRenderResultWithCache {
    fallible(error, || {
        let renderer = renderer.as_ref().ok_or("Renderer is closed")?;
        renderer
            .render_with_cache(width, height, encode_png != 0)
            .map_err(|error| error.to_string())
    })
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_result_size(
    result: *const SvgRenderResultWithCache,
    width: *mut u32,
    height: *mut u32,
) {
    if let (Some(result), Some(width), Some(height)) =
        (result.as_ref(), width.as_mut(), height.as_mut())
    {
        *width = result.image.width;
        *height = result.image.height;
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_result_data(
    result: *const SvgRenderResultWithCache,
    kind: u8,
    len: *mut u64,
) -> *const u8 {
    let Some(len) = len.as_mut() else {
        return ptr::null();
    };
    *len = 0;
    let Some(result) = result.as_ref() else {
        return ptr::null();
    };
    let bytes = match kind {
        0 => Some(result.image.pixels.as_slice()),
        1 => result.png.as_deref(),
        _ => None,
    };
    match bytes {
        Some(bytes) => {
            *len = bytes.len() as u64;
            bytes.as_ptr()
        }
        None => ptr::null(),
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_renderer_free(renderer: *mut SvgRenderer) {
    if !renderer.is_null() {
        drop(Box::from_raw(renderer));
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_result_free(result: *mut SvgRenderResultWithCache) {
    if !result.is_null() {
        drop(Box::from_raw(result));
    }
}

#[no_mangle]
pub unsafe extern "C" fn coil_resvg_error_free(error: *mut c_char) {
    if !error.is_null() {
        drop(CString::from_raw(error));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ffi_preserves_pixels_and_optional_png() {
        unsafe {
            let svg = br##"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1"><rect width="1" height="1" fill="#ff0000" fill-opacity="0.5"/></svg>"##;
            let mut error = ptr::null_mut();
            let renderer = coil_resvg_renderer_new(svg.as_ptr(), svg.len() as u64, &mut error);
            assert!(!renderer.is_null());
            assert!(error.is_null());
            let (mut width, mut height) = (0.0, 0.0);
            coil_resvg_renderer_size(renderer, &mut width, &mut height);
            assert_eq!((width, height), (2.0, 1.0));
            for encode in [0, 1] {
                let result = coil_resvg_renderer_render(renderer, 0, 0, encode, &mut error);
                assert!(!result.is_null());
                assert!(error.is_null());
                let mut len = 0;
                let pixels = coil_resvg_result_data(result, 0, &mut len);
                assert_eq!(
                    std::slice::from_raw_parts(pixels, len as usize),
                    &[128, 0, 0, 128, 0, 0, 0, 0]
                );
                let png = coil_resvg_result_data(result, 1, &mut len);
                if encode == 0 {
                    assert!(png.is_null());
                    assert_eq!(len, 0);
                } else {
                    let decoded = tiny_skia::Pixmap::decode_png(std::slice::from_raw_parts(
                        png,
                        len as usize,
                    ))
                    .unwrap();
                    assert_eq!(decoded.data(), std::slice::from_raw_parts(pixels, 8));
                }
                coil_resvg_result_free(result);
            }
            coil_resvg_renderer_free(renderer);
        }
    }

    #[test]
    fn ffi_errors_are_owned_and_panics_do_not_cross_the_boundary() {
        unsafe {
            let mut error = ptr::null_mut();
            assert!(coil_resvg_renderer_new(ptr::null(), 0, &mut error).is_null());
            assert!(!error.is_null());
            coil_resvg_error_free(error);
            let result = fallible::<u8>(&mut error, || panic!("test panic"));
            assert!(result.is_null());
            assert_eq!(
                std::ffi::CStr::from_ptr(error).to_str().unwrap(),
                "test panic"
            );
            coil_resvg_error_free(error);
            assert!(coil_resvg_renderer_render(ptr::null(), 1, 1, 0, &mut error).is_null());
            coil_resvg_error_free(error);
        }
    }
}
