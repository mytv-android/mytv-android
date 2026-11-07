//! JNI bridge: `com.github.mytv.core.data.rust.RustCore`.
//!
//! Only `JNI_OnLoad` is exported (see `export.map`); native methods are
//! registered by name at load time.

use std::any::Any;
use std::ffi::c_void;
use std::fmt;
use std::path::Path;

use jni::errors::ErrorPolicy;
use jni::objects::{JByteBuffer, JClass, JLongArray, JString};
use jni::strings::JNIString;
use jni::{jni_str, Env, EnvUnowned, JavaVM, NativeMethod};

const ABI_VERSION: jni::sys::jint = 1;

#[derive(Debug)]
struct CoreError(String);

impl fmt::Display for CoreError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for CoreError {}

impl From<jni::errors::Error> for CoreError {
    fn from(value: jni::errors::Error) -> Self {
        CoreError(value.to_string())
    }
}

/// Throws `java.lang.IllegalStateException` for both application errors and panics.
struct ThrowIllegalStateAndDefault;

impl<T: Default, E: std::error::Error> ErrorPolicy<T, E> for ThrowIllegalStateAndDefault {
    type Captures<'unowned_env_local: 'native_method, 'native_method> = ();

    fn on_error<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        err: E,
    ) -> jni::errors::Result<T> {
        if env.exception_check() {
            return Ok(T::default());
        }
        let _ = env.throw_new(
            jni_str!("java/lang/IllegalStateException"),
            JNIString::from(err.to_string()),
        );
        Ok(T::default())
    }

    fn on_panic<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        _payload: Box<dyn Any + Send + 'static>,
    ) -> jni::errors::Result<T> {
        if env.exception_check() {
            return Ok(T::default());
        }
        let _ = env.throw_new(
            jni_str!("java/lang/IllegalStateException"),
            jni_str!("mytv_core panic"),
        );
        Ok(T::default())
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(
    vm_ptr: *mut jni::sys::JavaVM,
    _reserved: *mut c_void,
) -> jni::sys::jint {
    // Safety: the JVM passes a valid JavaVM pointer to JNI_OnLoad.
    let vm = unsafe { JavaVM::from_raw(vm_ptr) };
    let registered = vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        let class = env.find_class(jni_str!("com/github/mytv/core/data/rust/RustCore"))?;
        let methods = [
            unsafe {
                NativeMethod::from_raw_parts(
                    jni_str!("nativeAbiVersion"),
                    jni_str!("()I"),
                    native_abi_version as *const () as *mut c_void,
                )
            },
            unsafe {
                NativeMethod::from_raw_parts(
                    jni_str!("xmltvToEpgb"),
                    jni_str!(
                        "(Ljava/lang/String;Ljava/lang/String;[JLjava/lang/String;ILjava/nio/ByteBuffer;)[J"
                    ),
                    xmltv_to_epgb as *const () as *mut c_void,
                )
            },
        ];
        unsafe { env.register_native_methods(class, &methods) }
    });

    match registered {
        Ok(()) => jni::sys::JNI_VERSION_1_6,
        Err(_) => jni::sys::JNI_ERR,
    }
}

extern "system" fn native_abi_version<'local>(
    mut unowned_env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jni::sys::jint {
    unowned_env
        .with_env(|_env| -> jni::errors::Result<jni::sys::jint> { Ok(ABI_VERSION) })
        .resolve::<ThrowIllegalStateAndDefault>()
}

extern "system" fn xmltv_to_epgb<'local>(
    mut unowned_env: EnvUnowned<'local>,
    _class: JClass<'local>,
    xml_path: JString<'local>,
    out_path: JString<'local>,
    tz_table: JLongArray<'local>,
    preferred_language: JString<'local>,
    time_zone_offset_hours: jni::sys::jint,
    cancel_flag: JByteBuffer<'local>,
) -> JLongArray<'local> {
    unowned_env
        .with_env(|env| -> Result<JLongArray<'local>, CoreError> {
            if xml_path.is_null() || out_path.is_null() || preferred_language.is_null() {
                return Err(CoreError("null argument".to_string()));
            }

            let xml_path = xml_path.try_to_string(env)?;
            let out_path = out_path.try_to_string(env)?;
            let language = preferred_language.try_to_string(env)?;

            let tz_len = tz_table.len(env)?;
            let mut tz_values = vec![0i64; tz_len];
            if tz_len > 0 {
                tz_table.get_region(env, 0, &mut tz_values)?;
            }

            let (cancel_ptr, cancel_capacity) = if cancel_flag.is_null() {
                (std::ptr::null_mut::<u8>(), 0usize)
            } else {
                (
                    env.get_direct_buffer_address(&cancel_flag)
                        .unwrap_or(std::ptr::null_mut()),
                    env.get_direct_buffer_capacity(&cancel_flag).unwrap_or(0),
                )
            };
            let cancel = move || -> bool {
                if cancel_ptr.is_null() || cancel_capacity == 0 {
                    return false;
                }
                // Safety: caller guarantees a direct buffer of at least one byte.
                unsafe { std::ptr::read_volatile(cancel_ptr) != 0 }
            };

            let options = mytv_core::Options {
                tz_table: &tz_values,
                preferred_language: &language,
                time_zone_offset_hours: time_zone_offset_hours as i32,
            };

            let (channels, programmes) = mytv_core::xmltv_to_epgb(
                Path::new(&xml_path),
                Path::new(&out_path),
                &options,
                &cancel,
            )
            .map_err(|e| CoreError(e.to_string()))?;

            let result = JLongArray::new(env, 2)?;
            result.set_region(env, 0, &[channels as i64, programmes as i64])?;
            Ok(result)
        })
        .resolve::<ThrowIllegalStateAndDefault>()
}
