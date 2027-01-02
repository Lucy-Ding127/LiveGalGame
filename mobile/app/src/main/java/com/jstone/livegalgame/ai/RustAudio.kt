package com.jstone.livegalgame.ai

import android.util.Log

/**
 * Rust 音频前处理管道（rust-audio crate，JNI）：直流阻断、慢速 AGC、
 * 软限幅、重采样到 16kHz、固定容量环形缓冲攒整句采样。
 * 库加载或调用失败一律回退纯 Kotlin 转换，识别不中断。
 */
object RustAudio {
    val available: Boolean = runCatching {
        System.loadLibrary("livegal_audio")
        true
    }.onFailure {
        Log.e("RustAudio", "load failed, fallback to Kotlin", it)
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeReset()

    @JvmStatic
    private external fun nativeProcess(
        input: ShortArray, inputLen: Int, inputRate: Int, out: FloatArray
    ): Int

    @JvmStatic
    private external fun nativeTakeUtterance(out: FloatArray): Int

    fun reset() {
        if (!available) return
        runCatching { nativeReset() }
    }

    /**
     * 处理一块 PCM16，结果写进 out（调用方复用同一数组，零分配），
     * 返回有效采样数；Rust 不可用/失败返回 -1，调用方走 Kotlin 回退。
     */
    fun process(input: ShortArray, inputLen: Int, inputRate: Int, out: FloatArray): Int {
        if (!available) return -1
        return runCatching { nativeProcess(input, inputLen, inputRate, out) }
            .getOrDefault(-1)
    }

    /** 取走环形缓冲里的整句采样写进 out 并清空，返回个数；失败 -1。 */
    fun takeUtterance(out: FloatArray): Int {
        if (!available) return -1
        return runCatching { nativeTakeUtterance(out) }.getOrDefault(-1)
    }
}
