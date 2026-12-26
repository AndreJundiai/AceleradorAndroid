package com.acelerador.android.diag

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.acelerador.android.model.Guided
import com.acelerador.android.model.NOT_AVAILABLE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.sin

/** Acesso aos componentes usados nos testes guiados. */
class Hardware(private val ctx: Context) {

    private val sensors = ctx.getSystemService(SensorManager::class.java)
    private fun feature(name: String) = ctx.packageManager.hasSystemFeature(name)

    fun sensor(test: Guided): Sensor? = when (test) {
        Guided.ACCEL -> Sensor.TYPE_ACCELEROMETER
        Guided.GYRO -> Sensor.TYPE_GYROSCOPE
        Guided.MAGNET -> Sensor.TYPE_MAGNETIC_FIELD
        Guided.LIGHT -> Sensor.TYPE_LIGHT
        Guided.PROX -> Sensor.TYPE_PROXIMITY
        else -> null
    }?.let { sensors?.getDefaultSensor(it) }

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else ctx.getSystemService(Vibrator::class.java)

    fun has(test: Guided): Boolean = when (test) {
        Guided.ACCEL, Guided.GYRO, Guided.MAGNET, Guided.LIGHT, Guided.PROX -> sensor(test) != null
        Guided.SCREEN, Guided.TOUCH -> true
        Guided.SOUND -> feature(PackageManager.FEATURE_AUDIO_OUTPUT)
        Guided.MIC -> feature(PackageManager.FEATURE_MICROPHONE)
        Guided.CAMERA -> feature(PackageManager.FEATURE_CAMERA_ANY)
        Guided.VIBRATION -> vibrator?.hasVibrator() == true
        Guided.WIFI -> feature(PackageManager.FEATURE_WIFI)
        Guided.BLUETOOTH -> ctx.getSystemService(BluetoothManager::class.java)?.adapter != null
    }

    fun vibrate() {
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500), -1))
    }

    fun wifiStatus(): String {
        val on = ctx.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled ?: return NOT_AVAILABLE
        if (!on) return "Wi-Fi desligado"
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi ligado, sem conexão por ele"
        val net = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "internet confirmada pelo Android" else "sem acesso à internet"
        val signal = if (Build.VERSION.SDK_INT >= 29 && caps.signalStrength in -126..0) "${caps.signalStrength} dBm" else NOT_AVAILABLE.lowercase()
        return "Conectado, $net\nSinal: $signal"
    }

    fun bluetoothStatus(): String = try {
        when (ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled) {
            null -> NOT_AVAILABLE
            true -> "Bluetooth ligado"
            false -> "Bluetooth desligado"
        }
    } catch (_: SecurityException) { NOT_AVAILABLE }

    // ------------------------------------------------------------------ som

    /** Um tom no canal esquerdo e depois outro no direito. */
    suspend fun playTones() = withContext(Dispatchers.IO) {
        val n = RATE
        val pcm = ShortArray(n * 2 * 2)
        for (i in 0 until n * 2) {
            val left = i < n
            val fade = minOf(1.0, (i % n) / 800.0, (n - i % n) / 800.0)
            val v = (sin(2 * PI * (if (left) 440 else 660) * i / RATE) * 0.6 * fade * Short.MAX_VALUE).toInt().toShort()
            pcm[i * 2 + if (left) 0 else 1] = v
        }
        play(pcm, AudioFormat.CHANNEL_OUT_STEREO, 2000L)
    }

    suspend fun playRecording(pcm: ShortArray) = withContext(Dispatchers.IO) {
        play(pcm, AudioFormat.CHANNEL_OUT_MONO, pcm.size * 1000L / RATE)
    }

    private suspend fun play(pcm: ShortArray, channels: Int, ms: Long) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(channels).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        try {
            check(track.write(pcm, 0, pcm.size) == pcm.size) { "áudio recusado" }
            track.play()
            delay(ms + 200)
        } finally { track.release() }
    }

    /** Grava 3 segundos só na memória. Quem chama já conferiu a permissão. */
    @Suppress("MissingPermission")
    suspend fun record(): ShortArray = withContext(Dispatchers.IO) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0) { "formato recusado" }
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2)
        try {
            check(rec.state == AudioRecord.STATE_INITIALIZED) { "microfone ocupado" }
            rec.startRecording()
            val pcm = ShortArray(RATE * 3)
            var pos = 0
            while (pos < pcm.size) {
                coroutineContext.ensureActive()
                val n = rec.read(pcm, pos, minOf(RATE / 10, pcm.size - pos))
                check(n > 0) { "o microfone parou" }
                pos += n
            }
            pcm
        } finally { rec.release() }
    }

    private companion object { const val RATE = 44_100 }
}
