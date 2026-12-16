package com.alfred.camx

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Vị trí của máy, lấy thẳng từ hệ thống và không gửi đi đâu. */
class LocationSource(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun isAllowed(): Boolean = PERMISSIONS.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Null nếu chưa được phép, định vị đang tắt hoặc chờ quá lâu. */
    @SuppressLint("MissingPermission")
    suspend fun current(): Location? {
        if (!isAllowed()) return null
        val enabled = manager.getProviders(true)
        val provider = PROVIDERS.firstOrNull { it in enabled } ?: return null
        return try {
            withTimeoutOrNull(TIMEOUT_MILLIS) { request(provider) } ?: manager.getLastKnownLocation(provider)
        } catch (e: SecurityException) {
            // Người dùng chỉ cho vị trí gần đúng thì GPS bị từ chối.
            Log.w("CamX", "Location provider refused", e)
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun request(provider: String): Location? = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        LocationManagerCompat.getCurrentLocation(
            manager,
            provider,
            signal,
            ContextCompat.getMainExecutor(context),
        ) { location: Location? -> if (continuation.isActive) continuation.resume(location) }
    }

    companion object {
        val PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        private const val TIMEOUT_MILLIS = 8_000L
        private val PROVIDERS = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        )
    }
}
