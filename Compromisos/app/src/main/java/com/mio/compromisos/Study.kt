package com.mio.compromisos

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.*

class Phase(val kind: Int, val min: Int, val num: Int)

object Study {
    val NAMES = arrayOf("Estudio", "Descanso", "Repaso", "Descanso largo")
    val EMO = arrayOf("📚", "☕", "🧠", "🌿")
    fun p(c: Context) = c.getSharedPreferences("study", 0)
    fun active(c: Context) = p(c).getBoolean("on", false)
    fun phases(s: Int, b: Int, r: Int, n: Int): List<Phase> {
        val l = mutableListOf<Phase>()
        for (i in 1..n) {
            l.add(Phase(0, s, i))
            if (i < n) { val long = i % 4 == 0; l.add(Phase(if (long) 3 else 1, if (long) b * 3 else b, i)) }
            l.add(Phase(2, r, i))
        }
        return l
    }
    fun current(c: Context): List<Phase> { val q = p(c); return phases(q.getInt("s", 25), q.getInt("b", 5), q.getInt("r", 5), q.getInt("n", 4)) }
    fun say(ph: Phase, total: Int): String = when (ph.kind) {
        0 -> "Bloque de estudio ${ph.num} de $total. Son ${ph.min} minutos. Enfócate en una sola tarea y deja el celular lejos."
        1 -> "Descanso de ${ph.min} minutos. Levántate, toma agua, estírate y mira a lo lejos. Evita redes sociales."
        3 -> "Descanso largo de ${ph.min} minutos. Camina un poco, respira profundo y desconecta la mente."
        else -> "Hora del repaso, ${ph.min} minutos. Sin mirar tus apuntes, recuerda lo que estudiaste y dilo en voz alta o escríbelo. Después revisa lo que olvidaste."
    }
    private fun pi(c: Context): PendingIntent = PendingIntent.getBroadcast(c, 880, Intent(c, StudyReceiver::class.java).setAction("study_next"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(c: Context, t: Long) {
        try { c.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(t, Sched.showPi(c)), pi(c)) } catch (e: SecurityException) {}
    }
    fun stop(c: Context) { c.getSystemService(AlarmManager::class.java).cancel(pi(c)); p(c).edit().putBoolean("on", false).apply() }
}

class StudyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { c.startForegroundService(Intent(c, StudyService::class.java).setAction("NEXT")) }
}

class StudyService : Service(), TextToSpeech.OnInitListener {
    private val h = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var mp: MediaPlayer? = null
    private var ready = false; private var chime = false; private var spoken = false; private var msg = ""

    override fun onBind(i: Intent?): IBinder? = null

    private fun note(t: String, x: String, end: Long, on: Boolean): Notification {
        val b = Notification.Builder(this, "st").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(t).setContentText(x)
            .setContentIntent(Sched.showPi(this)).setOngoing(on).setAutoCancel(!on)
        if (on && end > 0) b.setWhen(end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        if (on) b.addAction(0, "Detener sesión", PendingIntent.getService(this, 88, Intent(this, StudyService::class.java).setAction("STOP"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        return b.build()
    }

    override fun onStartCommand(i: Intent?, f: Int, sid: Int): Int {
        i ?: return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("st", "Sesión de estudio", NotificationManager.IMPORTANCE_LOW))
        if (i.action == "STOP") { Study.stop(this); cleanup(); nm.cancel(88); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val first = note("Sesión de estudio", "", 0, false)
        if (Build.VERSION.SDK_INT >= 29) startForeground(88, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(88, first)
        val pr = Study.p(this)
        if (i.action == "NEXT" && !pr.getBoolean("on", false)) { shutdown(true); return START_NOT_STICKY }
        val l = Study.current(this)
        val idx = if (i.action == "START") 0 else pr.getInt("idx", 0) + 1
        cleanup()
        if (idx >= l.size) {
            Study.stop(this)
            msg = "Sesión de estudio terminada. Buen trabajo. Descansa y duerme bien: el sueño ayuda a consolidar lo que aprendiste."
            nm.notify(88, note("✅ Sesión terminada", "Buen trabajo", 0, false))
        } else {
            val ph = l[idx]; val total = l.count { it.kind == 0 }
            val end = System.currentTimeMillis() + ph.min * 60000L
            pr.edit().putBoolean("on", true).putInt("idx", idx).putLong("end", end).apply()
            Study.schedule(this, end)
            msg = Study.say(ph, total)
            nm.notify(88, note(Study.EMO[ph.kind] + " " + Study.NAMES[ph.kind] + (if (ph.kind == 0) " ${ph.num}/$total" else ""), "Te avisaré con voz al terminar", end, true))
        }
        tts = TextToSpeech(this, this)
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@StudyService, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                setOnCompletionListener { chime = true; speak() }
                prepare(); start()
            }
        } catch (e: Exception) { chime = true }
        h.postDelayed({ shutdown(false) }, 90000)
        return START_NOT_STICKY
    }

    override fun onInit(st: Int) {
        if (st != TextToSpeech.SUCCESS) { h.postDelayed({ shutdown(false) }, 3000); return }
        tts?.setLanguage(Locale("es", "MX")); ready = true; speak()
    }

    private fun speak() {
        if (!ready || !chime || spoken) return
        spoken = true
        tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String?) {}
            override fun onError(u: String?) { h.post { shutdown(false) } }
            override fun onDone(u: String?) { h.post { shutdown(false) } }
        })
        tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "s")
    }

    private fun cleanup() {
        h.removeCallbacksAndMessages(null)
        try { mp?.release() } catch (e: Exception) {}; mp = null
        tts?.stop(); tts?.shutdown(); tts = null
        ready = false; chime = false; spoken = false
    }

    private fun shutdown(remove: Boolean) {
        cleanup(); stopForeground(if (remove) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH); stopSelf()
    }

    override fun onDestroy() { cleanup(); super.onDestroy() }
}
