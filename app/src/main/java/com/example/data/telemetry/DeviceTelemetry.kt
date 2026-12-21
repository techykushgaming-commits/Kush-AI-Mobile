package com.example.data.telemetry

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import java.io.File

data class DeviceHardwareInfo(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long = 0L,
    val totalStorageMb: Long = 0L,
    val cpuCores: Int,
    val arch: String,
    val batteryPercent: Int = -1,
    val batteryTempC: Float = 0f,
    val isCharging: Boolean = false
) {
    val isWarm: Boolean get() = batteryTempC >= 38f && batteryTempC < 41f
    val isHot: Boolean get() = batteryTempC >= 41f
}

enum class CompatibilityLevel {
    GOOD,
    TIGHT,
    INSUFFICIENT
}

data class CompatibilityEstimate(
    val level: CompatibilityLevel,
    val estimatedRamMb: Long,
    val message: String
)

object DeviceTelemetry {
    fun read(context: Context): DeviceHardwareInfo {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)

        var freeStorageMb = 0L
        var totalStorageMb = 0L
        runCatching {
            val path: File = appCtx.filesDir
            val stat = StatFs(path.absolutePath)
            freeStorageMb = (stat.availableBytes / (1024L * 1024L))
            totalStorageMb = (stat.totalBytes / (1024L * 1024L))
        }

        val batteryIntent = runCatching {
            appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else -1
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val cores = Runtime.getRuntime().availableProcessors()
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return DeviceHardwareInfo(
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            freeStorageMb = freeStorageMb,
            totalStorageMb = totalStorageMb,
            cpuCores = cores,
            arch = abi,
            batteryPercent = batteryPct,
            batteryTempC = tempC,
            isCharging = isCharging
        )
    }

    fun estimateDownloadCompatibility(
        sizeEstimateLabel: String,
        freeRamMb: Long,
        freeStorageMb: Long
    ): CompatibilityEstimate {
        val approxMb = parseSizeEstimateMb(sizeEstimateLabel)
        return estimateCompatibility(
            modelBytes = approxMb * 1024L * 1024L,
            contextLength = 2048,
            freeRamMb = freeRamMb,
            freeStorageMb = freeStorageMb,
            includeStorageCheck = true
        )
    }

    fun estimateCompatibility(
        modelBytes: Long,
        contextLength: Int,
        freeRamMb: Long,
        freeStorageMb: Long,
        includeStorageCheck: Boolean = false
    ): CompatibilityEstimate {
        val modelMb = (modelBytes / (1024L * 1024L)).coerceAtLeast(64L)
        // Rough runtime footprint: model weights + KV cache + compute buffer overhead
        val kvOverheadMb = (contextLength / 2048.0 * 160.0).toLong().coerceAtLeast(96L)
        val neededRamMb = modelMb + kvOverheadMb + 180L
        val neededStorageMb = (modelMb * 1.15).toLong() + 128L

        if (includeStorageCheck && freeStorageMb > 0L && freeStorageMb < neededStorageMb) {
            return CompatibilityEstimate(
                level = CompatibilityLevel.INSUFFICIENT,
                estimatedRamMb = neededRamMb,
                message = "Low storage: needs ~${neededStorageMb} MB free (have ${freeStorageMb} MB)"
            )
        }

        return when {
            freeRamMb > 0L && neededRamMb > freeRamMb * 0.92 -> CompatibilityEstimate(
                level = CompatibilityLevel.INSUFFICIENT,
                estimatedRamMb = neededRamMb,
                message = "High OOM risk: needs ~${neededRamMb} MB RAM (${freeRamMb} MB free)"
            )
            freeRamMb > 0L && neededRamMb > freeRamMb * 0.65 -> CompatibilityEstimate(
                level = CompatibilityLevel.TIGHT,
                estimatedRamMb = neededRamMb,
                message = "Tight RAM: ~${neededRamMb} MB est. (${freeRamMb} MB free)"
            )
            else -> CompatibilityEstimate(
                level = CompatibilityLevel.GOOD,
                estimatedRamMb = neededRamMb,
                message = "Fits well (~${neededRamMb} MB RAM)"
            )
        }
    }

    fun parseSizeEstimateMb(label: String): Long {
        val clean = label.uppercase().replace("~", "").trim()
        val num = Regex("(\\d+(?:\\.\\d+)?)").find(clean)?.value?.toDoubleOrNull() ?: return 400L
        return if (clean.contains("GB")) (num * 1024.0).toLong() else num.toLong()
    }

    fun resolveEffectiveThreads(
        configuredThreads: Int,
        lowPowerMode: Boolean,
        autoThrottleThermal: Boolean,
        batteryTempC: Float
    ): Pair<Int, String?> {
        val maxPowerCap = 2
        return when {
            lowPowerMode -> configuredThreads.coerceAtMost(maxPowerCap) to "Low-power cap (${configuredThreads.coerceAtMost(maxPowerCap)} threads)"
            autoThrottleThermal && batteryTempC >= 41f -> configuredThreads.coerceAtMost(maxPowerCap) to "Thermal throttle (${batteryTempC}°C)"
            else -> configuredThreads to null
        }
    }
}
