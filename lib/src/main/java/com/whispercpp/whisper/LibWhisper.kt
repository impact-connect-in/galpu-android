package com.whispercpp.whisper

import android.content.res.AssetManager
import android.os.Build
import android.util.Log
import java.io.File

private const val LOG_TAG = "LibWhisper"

/** Thin wrapper around whisper.cpp. Call transcribe() from ONE background thread at a time. */
class WhisperContext private constructor(private var ptr: Long) {

    @Synchronized
    fun transcribe(data: FloatArray, lang: String): String {
        require(ptr != 0L)
        val threads = WhisperCpuConfig.preferredThreadCount
        WhisperLib.fullTranscribe(ptr, threads, data, lang)
        val n = WhisperLib.getTextSegmentCount(ptr)
        val sb = StringBuilder()
        for (i in 0 until n) sb.append(WhisperLib.getTextSegment(ptr, i))
        return sb.toString().trim()
    }

    @Synchronized
    fun release() {
        if (ptr != 0L) {
            WhisperLib.freeContext(ptr)
            ptr = 0
        }
    }

    companion object {
        fun fromFile(filePath: String): WhisperContext {
            val ptr = WhisperLib.initContext(filePath)
            if (ptr == 0L) throw RuntimeException("Could not load model $filePath")
            return WhisperContext(ptr)
        }

        fun fromAsset(assets: AssetManager, assetPath: String): WhisperContext {
            val ptr = WhisperLib.initContextFromAsset(assets, assetPath)
            if (ptr == 0L) throw RuntimeException("Could not load model asset $assetPath")
            return WhisperContext(ptr)
        }
    }
}

private class WhisperLib {
    companion object {
        init {
            var loadVfpv4 = false
            var loadV8fp16 = false
            val abi = Build.SUPPORTED_ABIS[0]
            if (abi == "armeabi-v7a") {
                cpuInfo()?.let { if (it.contains("vfpv4")) loadVfpv4 = true }
            } else if (abi == "arm64-v8a") {
                cpuInfo()?.let { if (it.contains("fphp")) loadV8fp16 = true }
            }
            when {
                loadVfpv4 -> System.loadLibrary("whisper_vfpv4")
                loadV8fp16 -> System.loadLibrary("whisper_v8fp16_va")
                else -> System.loadLibrary("whisper")
            }
        }

        external fun initContextFromAsset(assetManager: AssetManager, assetPath: String): Long
        external fun initContext(modelPath: String): Long
        external fun freeContext(contextPtr: Long)
        external fun fullTranscribe(contextPtr: Long, numThreads: Int, audioData: FloatArray, lang: String)
        external fun getTextSegmentCount(contextPtr: Long): Int
        external fun getTextSegment(contextPtr: Long, index: Int): String
    }
}

private fun cpuInfo(): String? = try {
    File("/proc/cpuinfo").readText()
} catch (e: Exception) {
    Log.w(LOG_TAG, "Couldn't read /proc/cpuinfo", e)
    null
}
