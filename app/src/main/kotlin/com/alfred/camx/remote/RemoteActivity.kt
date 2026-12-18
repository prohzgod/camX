package com.alfred.camx.remote

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alfred.camx.CamXTheme
import com.alfred.camx.CameraSettingsStore
import com.alfred.camx.LocalAppTheme
import com.alfred.camx.LocalizedActivity
import com.alfred.camx.R

/** Biến máy này thành remote cho một máy CamX khác. */
class RemoteActivity : LocalizedActivity() {
    private val client = RemoteClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val theme = CameraSettingsStore(this).load().theme
        setContent { CamXTheme(theme) { RemoteScreen(client, onClose = ::finish) } }
    }

    override fun onDestroy() {
        client.disconnect()
        super.onDestroy()
    }
}

/** Quyền cần để tìm và nối với máy khác. Android 11 trở xuống phải có quyền vị trí mới dò được máy quanh đây. */
internal fun nearbyPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
} else {
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
}

/** Quyền để máy chụp chờ remote nối vào. */
internal fun hostPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
} else {
    emptyArray()
}

internal fun Context.granted(permissions: Array<String>) =
    permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@SuppressLint("MissingPermission")
@Composable
private fun RemoteScreen(client: RemoteClient, onClose: () -> Unit) {
    val context = LocalContext.current
    val theme = LocalAppTheme.current
    val adapter = remember { context.getSystemService(BluetoothManager::class.java)?.adapter }
    var allowed by remember { mutableStateOf(context.granted(nearbyPermissions())) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { allowed = context.granted(nearbyPermissions()) }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(nearbyPermissions()) }
    val link by client.link.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().background(theme.body).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.remote_title), style = MaterialTheme.typography.titleLarge, color = theme.onBody, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        when {
            adapter == null -> Hint(stringResource(R.string.remote_no_bluetooth))
            !adapter.isEnabled -> Hint(stringResource(R.string.remote_bluetooth_off))
            !allowed -> {
                Hint(stringResource(R.string.remote_permission))
                Button(onClick = { ask.launch(nearbyPermissions()) }) { Text(stringResource(R.string.remote_allow)) }
            }
            link is RemoteClient.Link.Connected -> Controller(client)
            else -> DevicePicker(adapter, client, link)
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = LocalAppTheme.current.onBody.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)

@SuppressLint("MissingPermission")
@Composable
private fun DevicePicker(adapter: BluetoothAdapter, client: RemoteClient, link: RemoteClient.Link) {
    val context = LocalContext.current
    val theme = LocalAppTheme.current
    val found = remember { mutableStateListOf<BluetoothDevice>().apply { addAll(runCatching { adapter.bondedDevices }.getOrDefault(emptySet())) } }
    DisposableEffect(adapter) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                if (device != null && found.none { it.address == device.address }) found += device
            }
        }
        // Tin "tìm thấy máy" do Bluetooth của hệ thống gửi, không phải từ app nào trong máy.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
        runCatching { adapter.startDiscovery() }
        onDispose {
            runCatching { adapter.cancelDiscovery() }
            context.unregisterReceiver(receiver)
        }
    }
    Hint(stringResource(R.string.remote_pick))
    when (link) {
        is RemoteClient.Link.Connecting -> Hint(stringResource(R.string.remote_connecting, link.name))
        RemoteClient.Link.Failed -> Hint(stringResource(R.string.remote_failed))
        else -> Unit
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(found, key = { it.address }) { device ->
            val name = runCatching { device.name }.getOrNull() ?: device.address
            Text(
                text = name,
                color = theme.onBody,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.chip)
                    .clickable(role = Role.Button) {
                        runCatching { adapter.cancelDiscovery() }
                        client.connect(device)
                    }
                    .padding(16.dp),
            )
        }
    }
}

@Composable
private fun Controller(client: RemoteClient) {
    val theme = LocalAppTheme.current
    val frame by client.frame.collectAsStateWithLifecycle()
    val status by client.status.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
        frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (status.countdown > 0) {
            Text(status.countdown.toString(), color = Color.White, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { client.send(RemoteProtocol.TIMER) }, enabled = !status.busy && !status.recording) {
            Text(stringResource(R.string.remote_timer))
        }
        val label = stringResource(
            when {
                status.recording -> R.string.recording_stop
                status.films -> R.string.recording_start
                else -> R.string.take_photo
            },
        )
        Box(
            Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(if (status.films || status.recording) Color(0xFFE5342B) else theme.action)
                .clickable(role = Role.Button) { client.send(RemoteProtocol.SHUTTER) }
                .semantics { contentDescription = label },
        )
        OutlinedButton(onClick = client::disconnect) { Text(stringResource(R.string.remote_disconnect)) }
    }
}
