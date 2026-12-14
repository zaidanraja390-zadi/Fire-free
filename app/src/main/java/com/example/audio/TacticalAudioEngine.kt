package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.example.data.model.WeaponType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class TacticalAudioEngine {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val sampleRate = 22050

  private var micJob: Job? = null
  private var audioRecord: AudioRecord? = null

  @Volatile
  var micLevel: Float = 0f
    private set

  fun playGunshot(weapon: WeaponType) {
    val freq = when (weapon) {
      WeaponType.AR_APEX -> 165.0
      WeaponType.SMG_VIPER -> 240.0
      WeaponType.SNIPER_FALCON -> 115.0
      WeaponType.SHOTGUN_TITAN -> 92.0
    }
    val durMs = if (weapon == WeaponType.SNIPER_FALCON || weapon == WeaponType.SHOTGUN_TITAN) 140 else 85
    playSynthAsync(durMs) { t, _ ->
      val env = exp(-t * 28.0)
      val noise = (Random.nextDouble() * 2.0 - 1.0) * 0.65
      val punch = sin(2.0 * PI * freq * exp(-t * 10.0) * t) * 0.7
      ((noise + punch) * env * 0.45)
    }
  }

  fun playHitmarker(killed: Boolean) {
    val baseFreq = if (killed) 1180.0 else 860.0
    playSynthAsync(if (killed) 120 else 60) { t, _ ->
      val env = exp(-t * 32.0)
      sin(2.0 * PI * baseFreq * t) * env * 0.45
    }
  }

  fun playLootPickup() {
    playSynthAsync(110) { t, _ ->
      val f = 520.0 + t * 2400.0
      sin(2.0 * PI * f * t) * exp(-t * 16.0) * 0.35
    }
  }

  fun playZoneWarning() {
    playSynthAsync(220) { t, _ ->
      val env = exp(-t * 8.0)
      (sin(2.0 * PI * 440.0 * t) + sin(2.0 * PI * 660.0 * t)) * 0.2 * env
    }
  }

  fun playMatchEnd(victory: Boolean) {
    playSynthAsync(340) { t, _ ->
      val f = if (victory) 523.25 + (t * 420.0) else 280.0 - (t * 140.0)
      sin(2.0 * PI * f * t) * exp(-t * 4.5) * 0.4
    }
  }

  @SuppressLint("MissingPermission")
  fun startVoiceMic() {
    if (micJob != null) return
    val minBuf = AudioRecord.getMinBufferSize(
      16000,
      AudioFormat.CHANNEL_IN_MONO,
      AudioFormat.ENCODING_PCM_16BIT
    ).coerceAtLeast(1024)

    try {
      val rec = AudioRecord(
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        16000,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        minBuf
      )
      if (rec.state != AudioRecord.STATE_INITIALIZED) {
        rec.release()
        return
      }
      audioRecord = rec
      rec.startRecording()
      micJob = scope.launch(Dispatchers.IO) {
        val buf = ShortArray(minBuf / 2)
        while (isActive) {
          val read = rec.read(buf, 0, buf.size)
          if (read > 0) {
            var peak = 0
            for (i in 0 until read) {
              val v = abs(buf[i].toInt())
              if (v > peak) peak = v
            }
            micLevel = (peak / 12000f).coerceIn(0f, 1f)
          }
        }
      }
    } catch (_: Throwable) {
      micLevel = 0f
    }
  }

  fun stopVoiceMic() {
    micJob?.cancel()
    micJob = null
    micLevel = 0f
    try {
      audioRecord?.stop()
    } catch (_: Throwable) {
    }
    try {
      audioRecord?.release()
    } catch (_: Throwable) {
    }
    audioRecord = null
  }

  fun release() {
    stopVoiceMic()
    scope.cancel()
  }

  private fun playSynthAsync(durationMs: Int, generator: (tSec: Double, idx: Int) -> Double) {
    scope.launch(Dispatchers.IO) {
      val count = (sampleRate * durationMs) / 1000
      val pcm = ShortArray(count)
      for (i in 0 until count) {
        val t = i.toDouble() / sampleRate.toDouble()
        val s = generator(t, i).coerceIn(-1.0, 1.0)
        pcm[i] = (s * Short.MAX_VALUE).toInt().toShort()
      }
      try {
        val track = AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_GAME)
              .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(sampleRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setTransferMode(AudioTrack.MODE_STATIC)
          .setBufferSizeInBytes(pcm.size * 2)
          .build()
        track.write(pcm, 0, pcm.size)
        track.play()
        kotlinx.coroutines.delay(durationMs.toLong() + 60L)
        track.stop()
        track.release()
      } catch (_: Throwable) {
      }
    }
  }
}
