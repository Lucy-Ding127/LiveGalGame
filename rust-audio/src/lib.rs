//! LiveGalGame 音频前处理管道（Rust / JNI）。
//!
//! Kotlin 侧 AudioRecord 采到的 PCM16 先过这里：
//! 直流阻断 -> 慢速 AGC（增益钳制，避免忽大忽小）-> 软限幅 ->
//! 写入固定容量环形缓冲（整句采样给声纹用，内存恒定不随监听时长涨）。
//! 输入采样率不是 16kHz 时先线性重采样到 16kHz。
//! 加载失败时 Kotlin 侧自动回退纯 Kotlin 转换，不影响识别。

use jni::objects::{JClass, JFloatArray, JShortArray};
use jni::sys::jint;
use jni::JNIEnv;
use std::sync::Mutex;

const TARGET_RATE: i32 = 16000;
/// 环形缓冲容量：20 秒 @16kHz，固定分配，长开监听内存平。
const RING_CAP: usize = 16000 * 20;

struct Pipeline {
    dc_prev_in: f32,
    dc_prev_out: f32,
    gain: f32,
    ring: Vec<f32>,
    ring_pos: usize,
    ring_len: usize,
}

impl Pipeline {
    fn new() -> Self {
        Pipeline {
            dc_prev_in: 0.0,
            dc_prev_out: 0.0,
            gain: 1.0,
            ring: vec![0.0; RING_CAP],
            ring_pos: 0,
            ring_len: 0,
        }
    }

    fn reset(&mut self) {
        self.dc_prev_in = 0.0;
        self.dc_prev_out = 0.0;
        self.gain = 1.0;
        self.ring_pos = 0;
        self.ring_len = 0;
    }

    fn push_ring(&mut self, sample: f32) {
        self.ring[self.ring_pos] = sample;
        self.ring_pos = (self.ring_pos + 1) % RING_CAP;
        if self.ring_len < RING_CAP {
            self.ring_len += 1;
        }
    }

    /// 处理一块 PCM16，输出 16kHz float 采样，返回输出个数。
    fn process(&mut self, input: &[i16], input_rate: i32, out: &mut [f32]) -> usize {
        // 1) 转 float + 直流阻断（一阶高通，去掉麦克风直流偏置）
        let mut mono: Vec<f32> = Vec::with_capacity(input.len());
        for &s in input {
            let x = s as f32 / 32768.0;
            let y = x - self.dc_prev_in + 0.995 * self.dc_prev_out;
            self.dc_prev_in = x;
            self.dc_prev_out = y;
            mono.push(y);
        }
        // 2) 重采样到 16kHz（线性插值；已是 16k 时原样）
        let resampled: Vec<f32> = if input_rate == TARGET_RATE || input_rate <= 0 {
            mono
        } else {
            let ratio = TARGET_RATE as f64 / input_rate as f64;
            let out_len = ((mono.len() as f64) * ratio).floor() as usize;
            let mut v = Vec::with_capacity(out_len);
            for i in 0..out_len {
                let pos = i as f64 / ratio;
                let idx = pos.floor() as usize;
                let frac = (pos - idx as f64) as f32;
                let a = mono.get(idx).copied().unwrap_or(0.0);
                let b = mono.get(idx + 1).copied().unwrap_or(a);
                v.push(a + (b - a) * frac);
            }
            v
        };
        // 3) 慢速 AGC：按块 RMS 向目标靠，增益变化平滑且钳制在 0.5~2.5，
        //    只纠正整体音量偏小/偏大，不泵动、不改音色，识别模型更稳。
        if !resampled.is_empty() {
            let rms = (resampled.iter().map(|x| x * x).sum::<f32>()
                / resampled.len() as f32)
                .sqrt();
            if rms > 0.004 {
                let desired = (0.09 / rms).clamp(0.5, 2.5);
                self.gain += (desired - self.gain) * 0.08;
            }
        }
        // 4) 增益 + 软限幅 + 写环形缓冲 + 输出
        let n = resampled.len().min(out.len());
        for i in 0..n {
            let mut y = resampled[i] * self.gain;
            // 软限幅：超过 0.95 平滑压住，避免爆音削波
            if y > 0.95 {
                y = 0.95 + (y - 0.95) * 0.2;
            } else if y < -0.95 {
                y = -0.95 + (y + 0.95) * 0.2;
            }
            let y = y.clamp(-1.0, 1.0);
            out[i] = y;
            self.push_ring(y);
        }
        n
    }

    /// 把环形缓冲里的整句采样按时间顺序拷出并清空，返回个数。
    fn take_utterance(&mut self, out: &mut [f32]) -> usize {
        let n = self.ring_len.min(out.len());
        let start = (self.ring_pos + RING_CAP - self.ring_len) % RING_CAP;
        for i in 0..n {
            out[i] = self.ring[(start + i) % RING_CAP];
        }
        self.ring_pos = 0;
        self.ring_len = 0;
        n
    }
}

static PIPELINE: Mutex<Option<Pipeline>> = Mutex::new(None);

fn with_pipeline<R>(f: impl FnOnce(&mut Pipeline) -> R) -> Option<R> {
    let mut guard = PIPELINE.lock().ok()?;
    let pipe = guard.get_or_insert_with(Pipeline::new);
    Some(f(pipe))
}

#[no_mangle]
pub extern "system" fn Java_com_jstone_livegalgame_ai_RustAudio_nativeReset(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = std::panic::catch_unwind(|| {
        with_pipeline(|p| p.reset());
    });
}

/// 返回写入 out 的采样数；失败返回 -1，Kotlin 侧回退。
#[no_mangle]
pub extern "system" fn Java_com_jstone_livegalgame_ai_RustAudio_nativeProcess(
    mut env: JNIEnv,
    _class: JClass,
    input: JShortArray,
    input_len: jint,
    input_rate: jint,
    out: JFloatArray,
) -> jint {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let in_cap = env.get_array_length(&input).unwrap_or(0);
        let out_cap = env.get_array_length(&out).unwrap_or(0);
        let n_in = (input_len as i32).clamp(0, in_cap) as usize;
        if n_in == 0 || out_cap <= 0 {
            return 0;
        }
        let mut shorts = vec![0i16; n_in];
        if env.get_short_array_region(&input, 0, &mut shorts).is_err() {
            return -1;
        }
        let mut floats = vec![0f32; out_cap as usize];
        let written = with_pipeline(|p| p.process(&shorts, input_rate, &mut floats))
            .unwrap_or(0);
        if written == 0 {
            return 0;
        }
        if env
            .set_float_array_region(&out, 0, &floats[..written])
            .is_err()
        {
            return -1;
        }
        written as jint
    }));
    result.unwrap_or(-1)
}

/// 取走整句采样（声纹用）并清空环形缓冲，返回个数；失败返回 -1。
#[no_mangle]
pub extern "system" fn Java_com_jstone_livegalgame_ai_RustAudio_nativeTakeUtterance(
    mut env: JNIEnv,
    _class: JClass,
    out: JFloatArray,
) -> jint {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let out_cap = env.get_array_length(&out).unwrap_or(0);
        if out_cap <= 0 {
            return 0;
        }
        let mut floats = vec![0f32; out_cap as usize];
        let written = with_pipeline(|p| p.take_utterance(&mut floats)).unwrap_or(0);
        if written > 0
            && env
                .set_float_array_region(&out, 0, &floats[..written])
                .is_err()
        {
            return -1;
        }
        written as jint
    }));
    result.unwrap_or(-1)
}
