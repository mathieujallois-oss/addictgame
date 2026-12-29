package com.prisma.game

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class MainActivity : Activity() {
    private lateinit var game: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        game = GameView(this)
        setContentView(game)
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    override fun onPause() {
        super.onPause()
        game.autoPause()
    }

    override fun onResume() {
        super.onResume()
        game.resumeAudio()
    }
}

private enum class Screen { MENU, PLAY, LEVELUP, PAUSE, OVER, HELP, SHOP }

private data class Enemy(
    var x: Float, var y: Float, var hp: Float, var maxHp: Float,
    var type: Int, var r: Float, var speed: Float,
    var vx: Float = 0f, var vy: Float = 0f,
    var flash: Float = 0f, var slowT: Float = 0f, var shootT: Float = 2f,
    var wob: Float = 0f, var boss: Boolean = false, var elite: Boolean = false,
    var touchT: Float = 0f
)

private data class Bullet(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var dmg: Float, var friendly: Boolean, var r: Float,
    var life: Float = 1.6f, var crit: Boolean = false,
    var hitCount: Int = 0, var hitA: Enemy? = null, var hitB: Enemy? = null
)

private data class Gem(var x: Float, var y: Float, var vx: Float, var vy: Float, var value: Int)

private data class Particle(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var life: Float, var maxLife: Float, var color: Int, var size: Float
)

private data class FloatText(
    var x: Float, var y: Float, var text: String,
    var life: Float, var color: Int, var size: Float
)

private data class Shockwave(
    var x: Float, var y: Float, var r: Float, var maxR: Float,
    var life: Float, var maxLife: Float, var color: Int
)

private data class Meteor(var x: Float, var y: Float, var timer: Float, var dmg: Float)

private data class Choice(
    var kind: Int, var id: Int, var title: String, var desc: String,
    var icon: String, var color: Int
)

private data class Btn(var rect: RectF, var action: String, var label: String)

private class CardDef(
    val name: String, val cost: Int, val icon: String,
    val desc: String, val color: Int, val rarity: Int
)

private val CARDS = listOf(
    CardDef("NOVA", 3, "✹", "Explosion autour de toi", 0xFFFF7A2F.toInt(), 1),
    CardDef("FOUDRE", 2, "⚡", "Éclair en chaîne x5", 0xFFFFD23E.toInt(), 0),
    CardDef("GEL", 3, "❄", "Tous les ennemis ralentis", 0xFF54D8FF.toInt(), 1),
    CardDef("MÉTÉORES", 4, "☄", "Pluie de feu ciblée", 0xFFFF4E5E.toInt(), 2),
    CardDef("VORTEX", 3, "◉", "Aspire et broie la horde", 0xFFB46BFF.toInt(), 1),
    CardDef("SOIN", 3, "✚", "Restaure 30% de vie", 0xFF4EE88A.toInt(), 0),
    CardDef("BOUCLIER", 2, "⬡", "Invincible 5 secondes", 0xFF4E9AFF.toInt(), 0),
    CardDef("FURIE", 2, "»", "Tir ultra rapide 6 s", 0xFFFF3E9A.toInt(), 1),
    CardDef("SPECTRE", 1, "➤", "Dash qui traverse tout", 0xFF22E6C8.toInt(), 0),
    CardDef("ÉTOILE", 5, "★", "Dégâts à tout l'écran", 0xFFFFF3B0.toInt(), 2),
    CardDef("MAGNÉTO", 1, "◆", "Ramasse toutes les gemmes", 0xFF7DF2FF.toInt(), 0),
    CardDef("CLONE", 4, "✦", "Orbes gardiennes 12 s", 0xFFC8FF4E.toInt(), 2)
)

private val DECO_CARDS = intArrayOf(1, 0, 2, 9, 4)
private val META_NAMES = listOf("Vitalité", "Puissance", "Vitesse", "Aimant", "Énergie")
private val META_DESCS = listOf(
    "+20 vie max par niveau", "+12% dégâts par niveau",
    "+6% vitesse par niveau", "+25% rayon d'aimant par niveau",
    "+1 énergie max par niveau"
)

private class GameView(context: Context) : View(context) {

    private val prefs = context.getSharedPreferences("prisma", Context.MODE_PRIVATE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()
    private var titleShader: LinearGradient? = null
    private var vibrator: Vibrator? = null
    private var frameCounter = 0
    private var lastToneNs = 0L
    private var lastMoodKey = -1
    private val hsv = FloatArray(3)
    private val cardDescCache = arrayOfNulls<List<String>>(12)
    private var cardDescWidth = 0f
    private val rnd = Random(System.nanoTime())
    private var tone: ToneGenerator? = null
    private var musicTrack: AudioTrack? = null
    @Volatile private var musicRunning = false
    @Volatile private var musicStarting = false
    @Volatile private var musicGeneration = 0
    @Volatile private var musicSamples: ShortArray? = null
    @Volatile private var sfxReady = false
    @Volatile private var sfxStarting = false
    private var musicThread: Thread? = null
    private var musicRate = 0f
    private var musicVolume = -1f
    private val enemyHitTracks = mutableListOf<AudioTrack>()
    private val critHitTracks = mutableListOf<AudioTrack>()
    private val playerHurtTracks = mutableListOf<AudioTrack>()
    private var jingleTrack: AudioTrack? = null
    private var enemyHitTrackIndex = 0
    private var critHitTrackIndex = 0
    private var playerHurtTrackIndex = 0
    private var lastEnemyHitSoundNs = 0L
    private var lastPlayerHurtSoundNs = 0L

    private var screen = Screen.MENU
    private var w = 0f
    private var h = 0f
    private var u = 1f
    private var bgShader: LinearGradient? = null
    private var lastNs = 0L
    private var anim = 0f

    // Méta-progression persistante
    private var best = 0
    private var shards = 0
    private var soundOn = true
    private val meta = IntArray(5)

    // État de partie
    private var runTime = 0f
    private var score = 0f
    private var kills = 0
    private var combo = 0
    private var bestCombo = 0
    private var comboT = 0f
    private var level = 1
    private var xp = 0
    private var xpNext = 8
    private var pendingLevels = 0
    private var energy = 5f
    private var energyMax = 10f
    private var energyRegen = 1.15f
    private var spawnT = 0f
    private var bossT = 75f
    private var banner = ""
    private var bannerT = 0f
    private var shake = 0f
    private var hitstop = 0f
    private var earnedShards = 0
    private var newRecord = false
    private var hintT = 0f

    // Joueur
    private var px = 0f
    private var py = 0f
    private var pvx = 0f
    private var pvy = 0f
    private var faceX = 0f
    private var faceY = -1f
    private var hp = 100f
    private var maxHp = 100f
    private var dmg = 14f
    private var fireRate = 2.6f
    private var fireT = 0f
    private var moveSpeed = 235f
    private var magnet = 95f
    private var multishot = 1
    private var critChance = 0.08f
    private var shieldT = 0f
    private var furyT = 0f
    private var cloneT = 0f
    private var orbitalT = 0f
    private var dashCd = 0f
    private var dashT = 0f
    private var dashDmgT = 0f
    private var dashDirX = 0f
    private var dashDirY = -1f
    private var invulnT = 0f
    private var hurtFlash = 0f

    private val enemies = mutableListOf<Enemy>()
    private val bullets = mutableListOf<Bullet>()
    private val gems = mutableListOf<Gem>()
    private val particles = mutableListOf<Particle>()
    private val texts = mutableListOf<FloatText>()
    private val waves = mutableListOf<Shockwave>()
    private val meteors = mutableListOf<Meteor>()
    private val spawnQueue = mutableListOf<Enemy>()

    private val deck = mutableListOf<Int>()
    private val discard = mutableListOf<Int>()
    private val hand = intArrayOf(-1, -1, -1)
    private val slotDelay = FloatArray(3)
    private val slotPop = FloatArray(3)
    private val choices = mutableListOf<Choice>()
    private val buttons = mutableListOf<Btn>()
    private val choiceRects = mutableListOf<RectF>()

    // Joystick
    private var joyId = -1
    private var joyOx = 0f
    private var joyOy = 0f
    private var joyDx = 0f
    private var joyDy = 0f

    init {
        setKeepScreenOn(true)
        isFocusable = true
        best = safeInt("best", 0)
        shards = safeInt("shards", 0)
        soundOn = try { prefs.getBoolean("sound", true) } catch (e: Exception) { true }
        for (i in meta.indices) meta[i] = safeInt("meta$i", 0).coerceIn(0, 10)
        try {
            tone = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
        } catch (e: Exception) {
            tone = null
        }
        if (soundOn) ensureSfx()
    }

    private fun safeInt(key: String, def: Int): Int =
        try { prefs.getInt(key, def) } catch (e: Exception) { def }

    private fun saveMeta() {
        val ed = prefs.edit()
        ed.putInt("best", best)
        ed.putInt("shards", shards)
        ed.putBoolean("sound", soundOn)
        for (i in meta.indices) ed.putInt("meta$i", meta[i])
        ed.apply()
    }

    fun autoPause() {
        if (screen == Screen.PLAY) screen = Screen.PAUSE
        lastNs = 0L
        if (musicStarting) {
            musicGeneration++
            musicStarting = false
        }
        try {
            musicTrack?.pause()
        } catch (e: Exception) {
            // La musique ne doit jamais bloquer la mise en pause.
        }
        stopSfxPlayback()
    }

    fun resumeAudio() {
        if (soundOn) ensureMusic()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (soundOn) ensureMusic()
    }

    override fun onDetachedFromWindow() {
        stopMusic()
        releaseSfx()
        super.onDetachedFromWindow()
        tone?.release()
        tone = null
    }

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        super.onSizeChanged(nw, nh, ow, oh)
        w = nw.toFloat()
        h = nh.toFloat()
        u = min(w, h) / 400f
        bgShader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF160A38.toInt(), 0xFF0B0620.toInt(), 0xFF1D0A2E.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        titleShader = LinearGradient(
            w / 2f - 150f * u, 0f, w / 2f + 150f * u, 0f,
            intArrayOf(0xFF22E6C8.toInt(), 0xFF54D8FF.toInt(), 0xFFFF3E9A.toInt(), 0xFFFFD23E.toInt()),
            null, Shader.TileMode.CLAMP
        )
        if (px == 0f) {
            px = w / 2f
            py = h * 0.45f
        }
    }

    private fun arenaTop(): Float = 78f * u
    private fun arenaBottom(): Float = h - 168f * u
    private fun multiplier(): Float = 1f + min(combo, 80) / 20f
    private fun fever(): Boolean = combo >= 30

    private fun startRun() {
        runTime = 0f
        score = 0f
        kills = 0
        combo = 0
        bestCombo = 0
        comboT = 0f
        level = 1
        xp = 0
        xpNext = 8
        pendingLevels = 0
        maxHp = 100f + meta[0] * 20f
        hp = maxHp
        dmg = 14f * (1f + meta[1] * 0.12f)
        moveSpeed = 235f * (1f + meta[2] * 0.06f)
        magnet = 95f * (1f + meta[3] * 0.25f)
        energyMax = 10f + meta[4]
        energy = energyMax * 0.6f
        energyRegen = 1.15f
        fireRate = 2.6f
        fireT = 0f
        multishot = 1
        critChance = 0.08f
        shieldT = 0f
        furyT = 0f
        cloneT = 0f
        dashCd = 0f
        dashT = 0f
        dashDmgT = 0f
        invulnT = 0f
        hurtFlash = 0f
        spawnT = 0.4f
        bossT = 75f
        banner = ""
        bannerT = 0f
        shake = 0f
        hitstop = 0f
        lastEnemyHitSoundNs = 0L
        lastPlayerHurtSoundNs = 0L
        hintT = 9f
        px = w / 2f
        py = (arenaTop() + arenaBottom()) / 2f
        pvx = 0f
        pvy = 0f
        enemies.clear()
        bullets.clear()
        gems.clear()
        particles.clear()
        texts.clear()
        waves.clear()
        meteors.clear()
        spawnQueue.clear()
        deck.clear()
        discard.clear()
        deck.addAll(listOf(0, 1, 2, 5, 7, 8, 1, 0, 10, 6, 4, 1))
        deck.shuffle(rnd)
        for (i in 0..2) {
            hand[i] = -1
            slotDelay[i] = 0f
            slotPop[i] = 0f
            drawCard(i)
        }
        screen = Screen.PLAY
        showBanner("SURVIS !")
        if (soundOn) {
            ensureMusic()
            playStartJingle()
        }
    }

    private fun drawCard(slot: Int) {
        if (deck.isEmpty()) {
            if (discard.isEmpty()) return
            deck.addAll(discard)
            discard.clear()
            deck.shuffle(rnd)
        }
        hand[slot] = deck.removeAt(deck.lastIndex)
        slotPop[slot] = 0.28f
    }

    private fun showBanner(text: String) {
        banner = text
        bannerT = 2.0f
    }

    private fun playTone(type: Int, ms: Int) {
        if (!soundOn) return
        val now = System.nanoTime()
        if (now - lastToneNs < 55_000_000L) return
        lastToneNs = now
        try {
            tone?.startTone(type, ms)
        } catch (e: Exception) {
            // Le son ne doit jamais casser la partie.
        }
    }

    /**
     * Impacts synthétisés, volontairement très différents :
     * ennemi touché = petit « tic » clair et descendant ;
     * joueur touché = choc grave, rugueux et plus long.
     * Plusieurs pistes statiques tournent en réserve pour que les impacts
     * rapprochés puissent se chevaucher sans se couper.
     */
    private fun ensureSfx() {
        if (sfxReady || sfxStarting) return
        sfxStarting = true
        // Synthese et creation des pistes hors fil principal : sur certains
        // Samsung, le faire dans onDraw/onTouch gelait l'image (voire ANR).
        Thread {
            try {
                val sampleRate = 22050
                val enemySamples = buildEnemyHitSamples(sampleRate, false)
                val critSamples = buildEnemyHitSamples(sampleRate, true)
                val playerSamples = buildPlayerHurtSamples(sampleRate)
                val jingleSamples = buildJingleSamples(sampleRate)
                repeat(4) {
                    createStaticTrack(enemySamples, sampleRate)?.let { enemyHitTracks.add(it) }
                }
                repeat(2) {
                    createStaticTrack(critSamples, sampleRate)?.let { critHitTracks.add(it) }
                }
                createStaticTrack(playerSamples, sampleRate)?.let { playerHurtTracks.add(it) }
                jingleTrack = createStaticTrack(jingleSamples, sampleRate)
                sfxReady = enemyHitTracks.isNotEmpty()
            } catch (e: Exception) {
                sfxReady = false
            } finally {
                sfxStarting = false
            }
        }.apply { isDaemon = true; name = "prisma-sfx"; start() }
    }

    private fun createStaticTrack(samples: ShortArray, sampleRate: Int): AudioTrack? {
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
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return null
        }
        track.write(samples, 0, samples.size)
        return track
    }

    private fun buildEnemyHitSamples(sampleRate: Int, crit: Boolean): ShortArray {
        val duration = if (crit) 0.150f else 0.115f
        val total = (sampleRate * duration).toInt()
        val startFreq = if (crit) 1460.0 else 920.0
        val endFreq = if (crit) 760.0 else 480.0
        val noise = Random(if (crit) 0x43524954 else 0x48495421)
        var phase = 0.0
        return ShortArray(total) { i ->
            val progress = i.toFloat() / max(1, total - 1)
            val freq = startFreq + (endFreq - startFreq) * progress
            phase += 2.0 * PI * freq / sampleRate
            val attack = min(1f, i / (sampleRate * 0.003f))
            val envelope = attack * (1f - progress).pow(1.10f)
            val body = sin(phase) + 0.34 * sin(phase * 2.0) + if (sin(phase) >= 0.0) 0.24 else -0.24
            val snap = (noise.nextFloat() * 2f - 1f) * 0.30f * (1f - progress)
            val value = ((body * 0.78 + snap) * envelope).coerceIn(-1.0, 1.0)
            (value * 32767.0).toInt().toShort()
        }
    }

    private fun buildPlayerHurtSamples(sampleRate: Int): ShortArray {
        val total = (sampleRate * 0.34f).toInt()
        val noise = Random(0x4F554348)
        var phase = 0.0
        return ShortArray(total) { i ->
            val progress = i.toFloat() / max(1, total - 1)
            val freq = 205.0 + (72.0 - 205.0) * progress
            phase += 2.0 * PI * freq / sampleRate
            val attack = min(1f, i / (sampleRate * 0.005f))
            // Deux impulsions graves : on comprend immédiatement que c'est
            // le joueur, et non un ennemi, qui vient d'encaisser.
            val pulse = if (progress in 0.40f..0.50f) 0.42f else 1f
            val envelope = attack * pulse * (1f - progress).pow(0.62f)
            val square = if (sin(phase) >= 0.0) 0.46 else -0.46
            val body = square + sin(phase) * 0.38 + sin(phase * 0.5) * 0.30
            val grit = (noise.nextFloat() * 2f - 1f) * 0.26f * (1f - progress * 0.55f)
            val value = ((body + grit) * 0.92 * envelope).coerceIn(-1.0, 1.0)
            (value * 32767.0).toInt().toShort()
        }
    }

    /** Petit arpège de départ, impossible à manquer : il confirme que
     *  le son de la v1.4 est bien actif dès qu'on touche JOUER. */
    private fun buildJingleSamples(sampleRate: Int): ShortArray {
        val notes = intArrayOf(69, 72, 76, 81)
        val noteLength = (sampleRate * 0.11f).toInt()
        val total = noteLength * notes.size + (sampleRate * 0.08f).toInt()
        return ShortArray(total) { i ->
            val index = min(notes.lastIndex, i / noteLength)
            val local = i - index * noteLength
            val freq = 440.0 * 2.0.pow((notes[index] - 69) / 12.0)
            val phase = (local.toDouble() / sampleRate * freq) % 1.0
            val square = if (phase < 0.5) 0.62 else -0.62
            val envelope = min(1f, local / (sampleRate * 0.005f)) *
                (1f - local.toFloat() / (noteLength * 1.7f)).coerceIn(0f, 1f)
            ((square + sin(2.0 * PI * freq * local / sampleRate) * 0.30) * envelope)
                .coerceIn(-1.0, 1.0).times(32767.0).toInt().toShort()
        }
    }

    private fun playStartJingle() {
        if (!soundOn) return
        ensureSfx()
        jingleTrack?.let { playStaticTrack(it, 1f) }
    }

    private fun playEnemyHitSound(amount: Float, crit: Boolean, killed: Boolean) {
        if (!soundOn || amount <= 0f) return
        val now = System.nanoTime()
        val minIntervalNs = if (crit) 28_000_000L else 34_000_000L
        if (now - lastEnemyHitSoundNs < minIntervalNs) return
        lastEnemyHitSoundNs = now
        ensureSfx()
        val pool = if (crit) critHitTracks else enemyHitTracks
        if (pool.isEmpty()) return
        val index = if (crit) {
            val current = critHitTrackIndex
            critHitTrackIndex = (critHitTrackIndex + 1) % pool.size
            current
        } else {
            val current = enemyHitTrackIndex
            enemyHitTrackIndex = (enemyHitTrackIndex + 1) % pool.size
            current
        }
        val strength = min(1f, amount / max(1f, dmg * 3f))
        val volume = when {
            crit -> 1f
            killed -> 1f
            else -> 0.68f + strength * 0.32f
        }
        playStaticTrack(pool[index], volume)
    }

    private fun playPlayerHurtSound(amount: Float) {
        if (!soundOn || amount <= 0f) return
        val now = System.nanoTime()
        if (now - lastPlayerHurtSoundNs < 140_000_000L) return
        lastPlayerHurtSoundNs = now
        ensureSfx()
        if (playerHurtTracks.isEmpty()) return
        val track = playerHurtTracks[playerHurtTrackIndex]
        playerHurtTrackIndex = (playerHurtTrackIndex + 1) % playerHurtTracks.size
        val volume = 0.92f + min(1f, amount / 24f) * 0.08f
        playStaticTrack(track, volume)
    }

    private fun playStaticTrack(track: AudioTrack, volume: Float) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.setPlaybackHeadPosition(0)
            track.setVolume(volume.coerceIn(0f, 1f))
            track.play()
        } catch (e: Exception) {
            // Un impact sonore ne doit jamais interrompre la partie.
        }
    }

    private fun stopSfxPlayback() {
        for (track in enemyHitTracks) stopTrack(track)
        for (track in critHitTracks) stopTrack(track)
        for (track in playerHurtTracks) stopTrack(track)
        jingleTrack?.let { stopTrack(it) }
    }

    private fun stopTrack(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.setPlaybackHeadPosition(0)
        } catch (e: Exception) {
            // Piste déjà libérée ou périphérique audio indisponible.
        }
    }

    private fun releaseSfx() {
        stopSfxPlayback()
        try {
            jingleTrack?.release()
        } catch (e: Exception) {
            // Libération déjà effectuée.
        }
        jingleTrack = null
        sfxReady = false
        for (track in enemyHitTracks) try { track.release() } catch (e: Exception) { }
        for (track in critHitTracks) try { track.release() } catch (e: Exception) { }
        for (track in playerHurtTracks) try { track.release() } catch (e: Exception) { }
        enemyHitTracks.clear()
        critHitTracks.clear()
        playerHurtTracks.clear()
        enemyHitTrackIndex = 0
        critHitTrackIndex = 0
        playerHurtTrackIndex = 0
    }

    /**
     * Boucle chiptune originale de PRISMA : motif en la mineur, basse en
     * ostinato, arpèges et batterie synthétisés en mémoire. L'esprit est
     * celui des thèmes de puzzle rétro entêtants, sans reprendre leur mélodie.
     */
    private fun ensureMusic() {
        if (!soundOn) return
        val existing = musicTrack
        if (existing != null && musicRunning) {
            try {
                if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) existing.play()
            } catch (e: Exception) {
                // Piste devenue invalide : on repartira au prochain appel.
                musicRunning = false
                musicTrack = null
            }
            updateMusicMood()
            return
        }
        if (musicStarting) return
        musicStarting = true
        val generation = ++musicGeneration
        // La boucle est synthetisee UNE fois, hors fil principal, puis
        // alimentee en continu (MODE_STREAM) par un fil dedie. Avant, la
        // synthese bloquait l'interface a l'ouverture et a chaque toucher
        // si la piste avait echoue : gros gels, parfois force close.
        Thread {
            try {
                val sampleRate = 32000
                val samples = musicSamples ?: buildMusicLoop(sampleRate).also { musicSamples = it }
                if (generation != musicGeneration || !soundOn) return@Thread
                val minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuffer * 2, 16384))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                if (track.state != AudioTrack.STATE_INITIALIZED ||
                    generation != musicGeneration || !soundOn
                ) {
                    track.release()
                    return@Thread
                }
                musicTrack = track
                musicRate = 0f
                musicVolume = -1f
                lastMoodKey = -1
                musicRunning = true
                updateMusicMood()
                track.play()
                musicThread = Thread {
                    var pos = 0
                    while (musicRunning && musicTrack === track) {
                        val chunk = min(4096, samples.size - pos)
                        val written = try {
                            track.write(samples, pos, chunk)
                        } catch (e: Exception) {
                            -1
                        }
                        if (written <= 0) break
                        pos += written
                        if (pos >= samples.size) pos = 0
                    }
                }.apply {
                    isDaemon = true
                    name = "prisma-music"
                    priority = Thread.NORM_PRIORITY - 1
                    start()
                }
            } catch (e: Exception) {
                musicRunning = false
                musicTrack = null
            } finally {
                if (generation == musicGeneration) musicStarting = false
            }
        }.apply { isDaemon = true; name = "prisma-music-build"; start() }
    }

    private fun stopMusic() {
        musicGeneration++
        musicStarting = false
        musicRunning = false
        try {
            musicTrack?.pause()
            musicTrack?.flush()
            musicTrack?.release()
        } catch (e: Exception) {
            // Rien a faire si le peripherique audio a deja disparu.
        }
        musicTrack = null
        musicThread = null
        musicRate = 0f
        musicVolume = -1f
    }

    private fun updateMusicMood() {
        val track = musicTrack ?: return
        val moodKey = screen.ordinal * 2 + if (fever()) 1 else 0
        if (moodKey == lastMoodKey) return
        lastMoodKey = moodKey
        val targetRate = when (screen) {
            Screen.PLAY -> if (fever()) 1.07f else 1.0f
            Screen.LEVELUP -> 0.96f
            Screen.PAUSE -> 0.92f
            Screen.OVER -> 0.90f
            else -> 0.97f
        }
        val targetVolume = when (screen) {
            Screen.PLAY -> 1f
            Screen.PAUSE -> 0.38f
            Screen.OVER -> 0.55f
            else -> 0.88f
        }
        try {
            if (abs(targetRate - musicRate) > 0.001f) {
                track.setPlaybackRate((32000f * targetRate).toInt())
                musicRate = targetRate
            }
            if (abs(targetVolume - musicVolume) > 0.001f) {
                track.setVolume(targetVolume)
                musicVolume = targetVolume
            }
        } catch (e: Exception) {
            // Le changement d'ambiance est optionnel.
        }
    }

    private fun buildMusicLoop(sampleRate: Int): ShortArray {
        // Petite boucle de 4 mesures, melodie originale tres lisible :
        // un crochet descendant/ascendant repete avec une reponse, dans
        // l'esprit des themes de puzzle retro entetants, sans reprendre
        // la melodie de Tetris. La voix principale domine nettement le
        // mix pour rester identifiable sur le haut-parleur du telephone.
        val bpm = 144f
        val steps = 32 // 4 mesures, 8 croches par mesure.
        val samplesPerStep = (sampleRate * 60f / bpm / 2f).toInt()
        val total = samplesPerStep * steps
        val mix = FloatArray(total)

        // Notes MIDI et durees en croches, total 32.
        val melody = arrayOf(
            intArrayOf(76, 2), intArrayOf(74, 1), intArrayOf(72, 1),
            intArrayOf(69, 2), intArrayOf(72, 2),
            intArrayOf(74, 2), intArrayOf(71, 1), intArrayOf(72, 1),
            intArrayOf(74, 2), intArrayOf(76, 2),
            intArrayOf(79, 2), intArrayOf(76, 1), intArrayOf(74, 1),
            intArrayOf(72, 2), intArrayOf(74, 2),
            intArrayOf(71, 2), intArrayOf(72, 1), intArrayOf(74, 1),
            intArrayOf(69, 4)
        )
        val roots = intArrayOf(45, 43, 48, 40) // La, Sol, Do, Mi
        val noise = Random(0x50524953)

        fun freq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

        fun addTone(start: Int, length: Int, midi: Int, volume: Float, square: Boolean) {
            val f = freq(midi)
            for (i in 0 until length) {
                val pos = start + i
                if (pos !in mix.indices) continue
                val t = i.toDouble() / sampleRate
                val attack = min(1f, i / (sampleRate * 0.004f))
                val release = min(1f, (length - i) / (sampleRate * 0.025f))
                val env = attack * release
                val phase = (t * f) % 1.0
                val wave: Double = if (square) {
                    if (phase < 0.5) 0.85 else -0.85
                } else {
                    1.0 - 4.0 * abs(phase - 0.5)
                }
                mix[pos] += (wave * volume * env).toFloat()
            }
        }

        fun addDrum(start: Int, kick: Boolean, volume: Float) {
            val length = (sampleRate * if (kick) 0.11f else 0.06f).toInt()
            for (i in 0 until length) {
                val pos = start + i
                if (pos !in mix.indices) continue
                val t = i.toDouble() / sampleRate
                val env = (1f - i.toFloat() / length).pow(2)
                val wave: Double = if (kick) {
                    val f = 120.0 - 60.0 * (i.toDouble() / length)
                    sin(2.0 * PI * f * t)
                } else {
                    noise.nextFloat().toDouble() * 2.0 - 1.0
                }
                mix[pos] += (wave * volume * env).toFloat()
            }
        }

        var step = 0
        for ((note, len) in melody) {
            val start = step * samplesPerStep
            val length = (samplesPerStep * len * 0.94f).toInt()
            addTone(start, length, note, 0.72f, true)
            addTone(start, length, note - 12, 0.16f, false)
            step += len
        }

        for (s2 in 0 until steps) {
            val bar = s2 / 8
            val beat = s2 % 8
            val start = s2 * samplesPerStep
            val bassNote = roots[bar] + if (beat % 2 == 0) 0 else 7
            addTone(start, (samplesPerStep * 0.82f).toInt(), bassNote, 0.30f, false)
            addTone(start, (samplesPerStep * 0.60f).toInt(), bassNote + 12, 0.08f, true)
            if (beat == 0 || beat == 4) addDrum(start, true, 0.34f)
            if (beat == 2 || beat == 6) addDrum(start, false, 0.16f)
            if (beat % 2 == 1) addDrum(start, false, 0.045f)
        }

        var peak = 0.001f
        for (v in mix) peak = max(peak, abs(v))
        val gain = 0.96f / peak
        return ShortArray(total) { i ->
            (mix[i] * gain).coerceIn(-1f, 1f).times(32767f).toInt().toShort()
        }
    }

    private fun buzz(ms: Long) {
        try {
            if (vibrator == null) {
                vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            // Vibration optionnelle.
        }
    }

    // ---------------- Boucle de jeu ----------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        var dt = if (lastNs == 0L) 0.016f else (now - lastNs) / 1_000_000_000f
        lastNs = now
        dt = dt.coerceIn(0f, 0.05f)
        anim += dt
        frameCounter++
        if (screen == Screen.PLAY) {
            if (hitstop > 0f) {
                hitstop -= dt
                updateFx(dt * 0.15f)
            } else {
                update(dt)
            }
        } else {
            updateFx(dt)
        }
        updateMusicMood()
        buttons.clear()
        drawBackground(canvas)
        when (screen) {
            Screen.MENU -> drawMenu(canvas)
            Screen.HELP -> drawHelp(canvas)
            Screen.SHOP -> drawShop(canvas)
            Screen.PLAY, Screen.PAUSE, Screen.LEVELUP -> {
                drawGame(canvas)
                if (screen == Screen.PAUSE) drawPause(canvas)
                if (screen == Screen.LEVELUP) drawLevelUp(canvas)
            }
            Screen.OVER -> {
                drawGame(canvas)
                drawOver(canvas)
            }
        }
        postInvalidateDelayed(16)
    }

    private fun updateFx(dt: Float) {
        val pit = particles.iterator()
        while (pit.hasNext()) {
            val p = pit.next()
            p.life -= dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.vx *= 0.92f
            p.vy *= 0.92f
            if (p.life <= 0f) pit.remove()
        }
        val tit = texts.iterator()
        while (tit.hasNext()) {
            val t = tit.next()
            t.life -= dt
            t.y -= 42f * u * dt
            if (t.life <= 0f) tit.remove()
        }
        val wit = waves.iterator()
        while (wit.hasNext()) {
            val s = wit.next()
            s.life -= dt
            val k = 1f - (s.life / s.maxLife).coerceIn(0f, 1f)
            s.r = s.maxR * (1f - (1f - k) * (1f - k))
            if (s.life <= 0f) wit.remove()
        }
        if (bannerT > 0f) bannerT -= dt
        if (shake > 0f) shake = max(0f, shake - dt * 26f)
        if (hurtFlash > 0f) hurtFlash = max(0f, hurtFlash - dt * 2.2f)
    }

    private fun update(dt: Float) {
        runTime += dt
        score += dt * 6f * multiplier()
        if (hintT > 0f) hintT -= dt
        energy = min(energyMax, energy + energyRegen * dt)
        if (comboT > 0f) {
            comboT -= dt
            if (comboT <= 0f) combo = 0
        }
        if (shieldT > 0f) shieldT -= dt
        if (furyT > 0f) furyT -= dt
        if (cloneT > 0f) cloneT -= dt
        if (dashCd > 0f) dashCd -= dt
        if (dashDmgT > 0f) dashDmgT -= dt
        if (invulnT > 0f) invulnT -= dt
        for (i in 0..2) {
            if (slotPop[i] > 0f) slotPop[i] -= dt
            if (hand[i] < 0 && slotDelay[i] > 0f) {
                slotDelay[i] -= dt
                if (slotDelay[i] <= 0f) drawCard(i)
            }
        }
        updatePlayer(dt)
        updateSpawning(dt)
        updateEnemies(dt)
        updateBullets(dt)
        updateMeteors(dt)
        updateGems(dt)
        processDeaths()
        updateFx(dt)
        if (hp <= 0f) gameOver()
        if (screen == Screen.PLAY && pendingLevels > 0) openLevelUp()
    }

    private fun updatePlayer(dt: Float) {
        var mx = 0f
        var my = 0f
        if (joyId >= 0) {
            val len = hypot(joyDx, joyDy)
            if (len > 8f * u) {
                val strength = min(1f, len / (58f * u))
                mx = joyDx / len * strength
                my = joyDy / len * strength
            }
        }
        if (mx != 0f || my != 0f) {
            val l = hypot(mx, my)
            faceX = mx / l
            faceY = my / l
        }
        val feverBoost = if (fever()) 1.14f else 1f
        if (dashT > 0f) {
            dashT -= dt
            pvx = dashDirX * 980f * u
            pvy = dashDirY * 980f * u
            spawnParticle(px, py, -dashDirX * 60f * u, -dashDirY * 60f * u, 0xFF22E6C8.toInt(), 7f * u, 0.35f)
            if (dashDmgT > 0f) {
                for (e in enemies) {
                    if (e.hp > 0f && hypot(e.x - px, e.y - py) < e.r + 30f * u && e.touchT <= 0f) {
                        e.touchT = 0.4f
                        damageEnemy(e, dmg * 2.2f, dashDirX * 260f * u, dashDirY * 260f * u, false)
                    }
                }
            }
        } else {
            val tx = mx * moveSpeed * u * feverBoost
            val ty = my * moveSpeed * u * feverBoost
            val blend = min(1f, dt * 14f)
            pvx += (tx - pvx) * blend
            pvy += (ty - pvy) * blend
        }
        px = (px + pvx * dt).coerceIn(24f * u, w - 24f * u)
        py = (py + pvy * dt).coerceIn(arenaTop() + 24f * u, arenaBottom() - 18f * u)
        if (hypot(pvx, pvy) > 90f * u && rnd.nextFloat() < 0.55f) {
            spawnParticle(
                px - faceX * 16f * u, py - faceY * 16f * u + 8f * u,
                -pvx * 0.12f, -pvy * 0.12f,
                if (fever()) rainbowColor() else 0xFF22E6C8.toInt(), 4.5f * u, 0.4f
            )
        }
        // Tir automatique sur l'ennemi le plus proche.
        fireT -= dt
        val rate = fireRate * (if (furyT > 0f) 2.5f else 1f) * (if (fever()) 1.25f else 1f)
        if (fireT <= 0f) {
            val target = nearestEnemy(px, py, 460f * u)
            if (target != null) {
                fireT = 1f / rate
                val base = atan2(target.y - py, target.x - px)
                for (i in 0 until multishot) {
                    val spread = (i - (multishot - 1) / 2f) * 0.13f
                    val a = base + spread
                    val crit = rnd.nextFloat() < critChance
                    bullets.add(
                        Bullet(
                            px + cos(a) * 20f * u, py + sin(a) * 20f * u,
                            cos(a) * 620f * u, sin(a) * 620f * u,
                            dmg * if (crit) 2.2f else 1f, true, 5.5f * u, 1.1f, crit
                        )
                    )
                }
                playTone(ToneGenerator.TONE_PROP_BEEP, 18)
            } else {
                fireT = 0.06f
            }
        }
        // Orbes du clone.
        if (cloneT > 0f) {
            orbitalT -= dt
            if (orbitalT <= 0f) {
                orbitalT = 0.32f
                for (k in 0..2) {
                    val a = anim * 3.4f + k * (2f * PI.toFloat() / 3f)
                    val ox = px + cos(a) * 62f * u
                    val oy = py + sin(a) * 62f * u
                    for (e in enemies) {
                        if (e.hp > 0f && hypot(e.x - ox, e.y - oy) < e.r + 17f * u) {
                            damageEnemy(e, dmg * 0.9f, (e.x - px) * 2.2f, (e.y - py) * 2.2f, false)
                        }
                    }
                }
            }
        }
    }

    private fun tryDash(spectral: Boolean) {
        if (dashCd > 0f && !spectral) return
        dashDirX = faceX
        dashDirY = faceY
        if (joyId >= 0 && hypot(joyDx, joyDy) > 8f * u) {
            val l = hypot(joyDx, joyDy)
            dashDirX = joyDx / l
            dashDirY = joyDy / l
        }
        dashT = 0.19f
        dashCd = 1.5f
        invulnT = max(invulnT, 0.3f)
        if (spectral) dashDmgT = 0.3f
        waves.add(Shockwave(px, py, 4f, 54f * u, 0.3f, 0.3f, 0xFF22E6C8.toInt()))
        playTone(ToneGenerator.TONE_PROP_ACK, 45)
    }

    private fun updateSpawning(dt: Float) {
        bossT -= dt
        if (bossT <= 0f) {
            bossT = 90f
            spawnBoss()
        }
        spawnT -= dt
        if (spawnT <= 0f && enemies.size < 72) {
            val interval = max(0.32f, 1.12f - runTime * 0.0075f)
            spawnT = interval
            val batch = 1 + (runTime / 42f).toInt().coerceAtMost(4)
            repeat(batch) { spawnEnemy() }
        }
        while (spawnQueue.isNotEmpty() && enemies.size < 76) {
            enemies.add(spawnQueue.removeAt(spawnQueue.lastIndex))
        }
        if (enemies.size >= 76) spawnQueue.clear()
    }

    private fun spawnPos(): Pair<Float, Float> {
        val side = rnd.nextInt(4)
        return when (side) {
            0 -> Pair(rnd.nextFloat() * w, arenaTop() - 24f * u)
            1 -> Pair(rnd.nextFloat() * w, arenaBottom() + 24f * u)
            2 -> Pair(-24f * u, arenaTop() + rnd.nextFloat() * (arenaBottom() - arenaTop()))
            else -> Pair(w + 24f * u, arenaTop() + rnd.nextFloat() * (arenaBottom() - arenaTop()))
        }
    }

    private fun spawnQueuedEnemy() {
        val before = enemies.size
        spawnEnemy()
        if (enemies.size > before) {
            spawnQueue.add(enemies.removeAt(enemies.lastIndex))
        }
    }

    private fun spawnEnemy() {
        val roll = rnd.nextFloat()
        val type = when {
            runTime > 150f && roll < 0.10f -> 4
            runTime > 85f && roll < 0.24f -> 3
            runTime > 45f && roll < 0.40f -> 2
            runTime > 18f && roll < 0.62f -> 1
            else -> 0
        }
        val (sx, sy) = spawnPos()
        val scale = 1f + runTime / 58f
        val elite = runTime > 60f && rnd.nextFloat() < 0.035f
        val baseHp = when (type) {
            1 -> 16f
            2 -> 95f
            3 -> 42f
            4 -> 55f
            else -> 30f
        } * scale * if (elite) 6f else 1f
        val radius = (when (type) {
            1 -> 15f
            2 -> 31f
            3 -> 20f
            4 -> 24f
            else -> 19f
        } * if (elite) 1.45f else 1f) * u
        val speed = (when (type) {
            1 -> 148f
            2 -> 52f
            3 -> 78f
            4 -> 72f
            else -> 88f
        } + min(38f, runTime * 0.16f)) * rnd.nextFloat().let { 0.88f + it * 0.24f }
        enemies.add(
            Enemy(sx, sy, baseHp, baseHp, type, radius, speed, wob = rnd.nextFloat() * 6.28f, elite = elite)
        )
    }

    private fun spawnBoss() {
        val scale = 1f + runTime / 70f
        val hpBoss = 1500f * scale
        enemies.add(
            Enemy(
                w / 2f, arenaTop() - 60f * u, hpBoss, hpBoss, 5, 58f * u, 46f,
                shootT = 2.4f, boss = true
            )
        )
        showBanner("⚠ BOSS ⚠")
        shake = max(shake, 7f)
        buzz(90)
        playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 220)
    }

    private fun updateEnemies(dt: Float) {
        for (e in enemies) {
            if (e.hp <= 0f) continue
            e.wob += dt * 5f
            if (e.flash > 0f) e.flash -= dt
            if (e.slowT > 0f) e.slowT -= dt
            if (e.touchT > 0f) e.touchT -= dt
            val dx = px - e.x
            val dy = py - e.y
            val dist = max(1f, hypot(dx, dy))
            var mx = dx / dist
            var my = dy / dist
            if (e.type == 1) {
                val zig = sin(e.wob * 1.7f) * 0.55f
                val tx = -my
                val ty = mx
                mx += tx * zig
                my += ty * zig
                val l = max(0.01f, hypot(mx, my))
                mx /= l
                my /= l
            }
            if (e.type == 3 && dist < 250f * u) {
                mx *= -0.35f
                my *= -0.35f
            }
            val slowFactor = if (e.slowT > 0f) (if (e.boss) 0.62f else 0.26f) else 1f
            e.x += (mx * e.speed * u * slowFactor + e.vx) * dt
            e.y += (my * e.speed * u * slowFactor + e.vy) * dt
            e.vx *= 0.86f
            e.vy *= 0.86f
            // Tir des cracheurs et du boss.
            if (e.type == 3 || e.boss) {
                e.shootT -= dt
                if (e.shootT <= 0f && dist < 520f * u) {
                    if (e.boss) {
                        e.shootT = 2.7f
                        val n = 14
                        val off = rnd.nextFloat() * 6.28f
                        for (i in 0 until n) {
                            val a = off + i * 6.283f / n
                            bullets.add(
                                Bullet(e.x, e.y, cos(a) * 185f * u, sin(a) * 185f * u, 13f, false, 7f * u, 4f)
                            )
                        }
                        if (enemies.size + spawnQueue.size < 70) repeat(3) { spawnQueuedEnemy() }
                        playTone(ToneGenerator.TONE_CDMA_SOFT_ERROR_LITE, 90)
                    } else {
                        e.shootT = 2.3f + rnd.nextFloat()
                        bullets.add(
                            Bullet(
                                e.x, e.y, dx / dist * 235f * u, dy / dist * 235f * u,
                                10f, false, 6.5f * u, 3.2f
                            )
                        )
                    }
                }
            }
            // Contact avec le joueur.
            if (dist < e.r + 20f * u && invulnT <= 0f && dashT <= 0f) {
                hurtPlayer(if (e.boss) 24f else if (e.elite) 18f else 11f)
                e.vx -= dx / dist * 190f * u
                e.vy -= dy / dist * 190f * u
            }
        }
        // Séparation douce, une image sur deux (poussée doublée) et rejet
        // rapide par axe : c'était le poste O(n²) le plus coûteux.
        if (frameCounter % 2 == 0) {
            for (i in enemies.indices) {
                val a = enemies[i]
                if (a.hp <= 0f) continue
                for (j in i + 1 until enemies.size) {
                    val b = enemies[j]
                    if (b.hp <= 0f) continue
                    val minD = (a.r + b.r) * 0.82f
                    val dx = b.x - a.x
                    if (dx > minD || dx < -minD) continue
                    val dy = b.y - a.y
                    if (dy > minD || dy < -minD) continue
                    val d2 = dx * dx + dy * dy
                    if (d2 > 0.0001f && d2 < minD * minD) {
                        val d = sqrt(d2)
                        val push = (minD - d) / d * 0.64f
                        if (!a.boss) { a.x -= dx * push; a.y -= dy * push }
                        if (!b.boss) { b.x += dx * push; b.y += dy * push }
                    }
                }
            }
        }
    }

    private fun hurtPlayer(amount: Float) {
        if (shieldT > 0f) {
            waves.add(Shockwave(px, py, 6f, 62f * u, 0.3f, 0.3f, 0xFF4E9AFF.toInt()))
            invulnT = 0.45f
            return
        }
        hp -= amount
        invulnT = 0.75f
        hurtFlash = 1f
        shake = max(shake, 8f)
        combo = max(0, combo / 2)
        burst(px, py, 0xFFFF4E5E.toInt(), 16, 190f * u)
        addText(px, py - 36f * u, "-${amount.toInt()}", 0xFFFF6B7A.toInt(), 19f * u)
        buzz(55)
        playPlayerHurtSound(amount)
    }

    private fun updateBullets(dt: Float) {
        // Plafond dur : cadence + multi-tir + furie ne doivent jamais
        // transformer la boucle de collision en goulot.
        while (bullets.size > 220) bullets.removeAt(0)
        val it = bullets.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.life -= dt
            b.x += b.vx * dt
            b.y += b.vy * dt
            var dead = b.life <= 0f || b.x < -40f * u || b.x > w + 40f * u ||
                b.y < arenaTop() - 60f * u || b.y > arenaBottom() + 40f * u
            if (!dead && b.friendly) {
                for (e in enemies) {
                    if (e.hp <= 0f || e === b.hitA || e === b.hitB) continue
                    val dx = e.x - b.x
                    val dy = e.y - b.y
                    val rr = e.r + b.r
                    if (dx * dx + dy * dy < rr * rr) {
                        if (b.hitA == null) b.hitA = e else b.hitB = e
                        b.hitCount++
                        val l = max(1f, hypot(b.vx, b.vy))
                        damageEnemy(e, b.dmg, b.vx / l * 90f * u, b.vy / l * 90f * u, b.crit)
                        if (b.hitCount >= 1 + multishot / 3) {
                            dead = true
                            break
                        }
                    }
                }
            } else if (!dead && !b.friendly) {
                val pdx = px - b.x
                val pdy = py - b.y
                val prr = 20f * u + b.r
                if (pdx * pdx + pdy * pdy < prr * prr && invulnT <= 0f && dashT <= 0f) {
                    hurtPlayer(b.dmg)
                    dead = true
                }
            }
            if (dead) it.remove()
        }
    }

    private fun updateMeteors(dt: Float) {
        val it = meteors.iterator()
        while (it.hasNext()) {
            val m = it.next()
            m.timer -= dt
            if (m.timer <= 0f) {
                waves.add(Shockwave(m.x, m.y, 6f, 92f * u, 0.38f, 0.38f, 0xFFFF7A2F.toInt()))
                burst(m.x, m.y, 0xFFFF7A2F.toInt(), 22, 280f * u)
                burst(m.x, m.y, 0xFFFFD23E.toInt(), 12, 180f * u)
                for (e in enemies) {
                    if (e.hp > 0f && hypot(e.x - m.x, e.y - m.y) < 92f * u + e.r) {
                        damageEnemy(e, m.dmg, (e.x - m.x) * 2.4f, (e.y - m.y) * 2.4f, false)
                    }
                }
                shake = max(shake, 5f)
                it.remove()
            }
        }
    }

    private fun updateGems(dt: Float) {
        val it = gems.iterator()
        while (it.hasNext()) {
            val g = it.next()
            val dx = px - g.x
            val dy = py - g.y
            val dist = max(1f, hypot(dx, dy))
            if (dist < magnet * u) {
                val pull = 900f * u * (1f - dist / (magnet * u)) + 260f * u
                g.vx += dx / dist * pull * dt * 3f
                g.vy += dy / dist * pull * dt * 3f
            }
            g.vx *= 0.90f
            g.vy *= 0.90f
            g.x += g.vx * dt
            g.y += g.vy * dt
            if (dist < 30f * u) {
                gainXp(g.value)
                spawnParticle(px, py - 18f * u, 0f, -70f * u, 0xFF54D8FF.toInt(), 5f * u, 0.3f)
                it.remove()
            }
        }
    }

    private fun gainXp(value: Int) {
        xp += value
        while (xp >= xpNext) {
            xp -= xpNext
            level++
            xpNext = 8 + level * 5
            pendingLevels++
        }
    }

    private fun damageEnemy(e: Enemy, amount: Float, kx: Float, ky: Float, crit: Boolean) {
        if (e.hp <= 0f || amount <= 0f) return
        e.hp -= amount
        e.flash = 0.12f
        playEnemyHitSound(amount, crit, e.hp <= 0f)
        if (!e.boss) {
            e.vx += kx
            e.vy += ky
        }
        if (crit || amount >= dmg * 2f || rnd.nextFloat() < 0.3f) {
            addText(
                e.x + (rnd.nextFloat() - 0.5f) * 24f * u, e.y - e.r - 8f * u,
                amount.toInt().toString(),
                if (crit) 0xFFFFD23E.toInt() else Color.WHITE,
                (if (crit) 21f else 15f) * u
            )
        }
    }

    private fun processDeaths() {
        val it = enemies.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.hp > 0f) continue
            it.remove()
            kills++
            combo++
            comboT = 3.2f
            if (combo > bestCombo) bestCombo = combo
            val gained = (if (e.boss) 2500f else if (e.elite) 450f else 60f + e.type * 18f) * multiplier()
            score += gained
            burst(e.x, e.y, enemyColor(e.type), if (e.boss) 70 else 18, 260f * u)
            burst(e.x, e.y, Color.WHITE, 7, 150f * u)
            waves.add(
                Shockwave(e.x, e.y, 4f, e.r * 2.6f, 0.32f, 0.32f, enemyColor(e.type))
            )
            val gemCount = if (e.boss) 14 else if (e.elite) 6 else if (rnd.nextFloat() < 0.72f) 1 else 0
            repeat(gemCount) {
                if (gems.size < 160) {
                    gems.add(
                        Gem(
                            e.x, e.y,
                            (rnd.nextFloat() - 0.5f) * 220f * u,
                            (rnd.nextFloat() - 0.5f) * 220f * u,
                            if (e.boss) 5 else if (e.elite) 3 else 1
                        )
                    )
                }
            }
            if (e.type == 4 && !e.boss) {
                repeat(2) {
                    val miniHp = 18f * (1f + runTime / 58f)
                    spawnQueue.add(
                        Enemy(
                            e.x + (rnd.nextFloat() - 0.5f) * 40f * u,
                            e.y + (rnd.nextFloat() - 0.5f) * 40f * u,
                            miniHp, miniHp, 0, 14f * u, 122f,
                            wob = rnd.nextFloat() * 6.28f
                        )
                    )
                }
            }
            if (e.boss) {
                showBanner("BOSS VAINCU !")
                hitstop = 0.14f
                shake = max(shake, 13f)
                energy = energyMax
                hp = min(maxHp, hp + maxHp * 0.25f)
                buzz(120)
                playTone(ToneGenerator.TONE_PROP_ACK, 240)
            } else if (combo > 0 && combo % 25 == 0) {
                showBanner("COMBO x${combo} !")
                playTone(ToneGenerator.TONE_PROP_ACK, 130)
            }
        }
    }

    private fun nearestEnemy(x: Float, y: Float, range: Float): Enemy? {
        var bestE: Enemy? = null
        var bestD2 = range * range
        for (e in enemies) {
            if (e.hp <= 0f) continue
            val dx = e.x - x
            val dy = e.y - y
            val d2 = dx * dx + dy * dy
            if (d2 < bestD2) {
                bestD2 = d2
                bestE = e
            }
        }
        return bestE
    }

    private fun gameOver() {
        earnedShards = (score / 450f).toInt() + kills / 12 + level * 2
        shards += earnedShards
        val finalScore = score.toInt()
        newRecord = finalScore > best
        if (newRecord) best = finalScore
        saveMeta()
        screen = Screen.OVER
        burst(px, py, 0xFF22E6C8.toInt(), 60, 340f * u)
        buzz(160)
        playTone(ToneGenerator.TONE_CDMA_SOFT_ERROR_LITE, 320)
    }

    // ---------------- Cartes ----------------

    private fun playCard(slot: Int) {
        if (screen != Screen.PLAY) return
        val id = hand[slot]
        if (id < 0) return
        val def = CARDS[id]
        if (energy < def.cost) {
            slotPop[slot] = 0.22f
            addText(px, py - 48f * u, "ÉNERGIE !", 0xFF54D8FF.toInt(), 17f * u)
            playTone(ToneGenerator.TONE_PROP_NACK, 70)
            buzz(25)
            return
        }
        energy -= def.cost
        hand[slot] = -1
        slotDelay[slot] = 0.45f
        discard.add(id)
        castCard(id)
        buzz(30)
    }

    private fun castCard(id: Int) {
        when (id) {
            0 -> { // Nova
                waves.add(Shockwave(px, py, 8f, 175f * u, 0.42f, 0.42f, 0xFFFF7A2F.toInt()))
                burst(px, py, 0xFFFF7A2F.toInt(), 36, 380f * u)
                for (e in enemies) {
                    val d = hypot(e.x - px, e.y - py)
                    if (e.hp > 0f && d < 175f * u + e.r) {
                        val l = max(1f, d)
                        damageEnemy(e, dmg * 3.4f, (e.x - px) / l * 420f * u, (e.y - py) / l * 420f * u, false)
                    }
                }
                shake = max(shake, 7f)
                playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 120)
            }
            1 -> { // Foudre en chaîne
                var fromX = px
                var fromY = py
                val hitSet = mutableSetOf<Enemy>()
                repeat(5) {
                    var target: Enemy? = null
                    var bestD = 330f * u
                    for (e in enemies) {
                        if (e.hp <= 0f || e in hitSet) continue
                        val d = hypot(e.x - fromX, e.y - fromY)
                        if (d < bestD) { bestD = d; target = e }
                    }
                    val t = target ?: return@repeat
                    hitSet.add(t)
                    lightningFx(fromX, fromY, t.x, t.y)
                    damageEnemy(t, dmg * 2.6f, 0f, 0f, true)
                    fromX = t.x
                    fromY = t.y
                }
                playTone(ToneGenerator.TONE_PROP_BEEP, 90)
            }
            2 -> { // Gel
                waves.add(Shockwave(px, py, 8f, max(w, h) * 0.75f, 0.6f, 0.6f, 0xFF54D8FF.toInt()))
                for (e in enemies) {
                    if (e.hp > 0f) {
                        e.slowT = max(e.slowT, 3.2f)
                        damageEnemy(e, dmg * 0.8f, 0f, 0f, false)
                        burst(e.x, e.y, 0xFFBDF3FF.toInt(), 4, 90f * u)
                    }
                }
                playTone(ToneGenerator.TONE_PROP_ACK, 140)
            }
            3 -> { // Météores
                val targets = enemies.filter { it.hp > 0f }.shuffled(rnd).take(8)
                if (targets.isEmpty()) {
                    repeat(8) {
                        meteors.add(Meteor(rnd.nextFloat() * w, arenaTop() + rnd.nextFloat() * (arenaBottom() - arenaTop()), 0.45f + it * 0.09f, dmg * 4.2f))
                    }
                } else {
                    targets.forEachIndexed { i, e ->
                        meteors.add(Meteor(e.x, e.y, 0.4f + i * 0.1f, dmg * 4.2f))
                    }
                }
                showBanner("MÉTÉORES !")
                playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 160)
            }
            4 -> { // Vortex au centre de l'arène
                val cx = w / 2f
                val cy = (arenaTop() + arenaBottom()) / 2f
                waves.add(Shockwave(cx, cy, 10f, 240f * u, 0.55f, 0.55f, 0xFFB46BFF.toInt()))
                for (e in enemies) {
                    if (e.hp > 0f && !e.boss) {
                        e.vx += (cx - e.x) * 4.2f
                        e.vy += (cy - e.y) * 4.2f
                        damageEnemy(e, dmg * 1.7f, 0f, 0f, false)
                    }
                }
                burst(cx, cy, 0xFFB46BFF.toInt(), 40, 320f * u)
                playTone(ToneGenerator.TONE_PROP_ACK, 150)
            }
            5 -> { // Soin
                hp = min(maxHp, hp + maxHp * 0.30f)
                burst(px, py, 0xFF4EE88A.toInt(), 30, 170f * u)
                addText(px, py - 44f * u, "+${(maxHp * 0.3f).toInt()} PV", 0xFF4EE88A.toInt(), 20f * u)
                playTone(ToneGenerator.TONE_PROP_ACK, 160)
            }
            6 -> { // Bouclier
                shieldT = 5f
                waves.add(Shockwave(px, py, 6f, 74f * u, 0.4f, 0.4f, 0xFF4E9AFF.toInt()))
                playTone(ToneGenerator.TONE_PROP_ACK, 120)
            }
            7 -> { // Furie
                furyT = 6f
                burst(px, py, 0xFFFF3E9A.toInt(), 30, 260f * u)
                showBanner("FURIE !")
                playTone(ToneGenerator.TONE_PROP_ACK, 130)
            }
            8 -> tryDash(true)
            9 -> { // Étoile
                hitstop = 0.1f
                shake = max(shake, 11f)
                waves.add(Shockwave(px, py, 10f, max(w, h), 0.7f, 0.7f, 0xFFFFF3B0.toInt()))
                val bit = bullets.iterator()
                while (bit.hasNext()) {
                    if (!bit.next().friendly) bit.remove()
                }
                for (e in enemies) {
                    if (e.hp > 0f) damageEnemy(e, dmg * 5.5f, (e.x - px) * 1.6f, (e.y - py) * 1.6f, true)
                }
                burst(px, py, 0xFFFFF3B0.toInt(), 60, 460f * u)
                showBanner("★ ÉTOILE ★")
                playTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 240)
            }
            10 -> { // Magnéto
                for (g in gems) {
                    g.vx += (px - g.x) * 5f
                    g.vy += (py - g.y) * 5f
                }
                energy = min(energyMax, energy + 2f)
                waves.add(Shockwave(px, py, 6f, 150f * u, 0.45f, 0.45f, 0xFF7DF2FF.toInt()))
                playTone(ToneGenerator.TONE_PROP_ACK, 110)
            }
            11 -> { // Clone
                cloneT = 12f
                burst(px, py, 0xFFC8FF4E.toInt(), 34, 240f * u)
                showBanner("CLONE !")
                playTone(ToneGenerator.TONE_PROP_ACK, 150)
            }
        }
    }

    private fun lightningFx(x1: Float, y1: Float, x2: Float, y2: Float) {
        val steps = 7
        for (i in 0..steps) {
            val k = i / steps.toFloat()
            val jitter = if (i == 0 || i == steps) 0f else (rnd.nextFloat() - 0.5f) * 34f * u
            spawnParticle(
                x1 + (x2 - x1) * k + jitter, y1 + (y2 - y1) * k + jitter,
                0f, 0f, 0xFFFFD23E.toInt(), 7f * u, 0.28f
            )
        }
    }

    // ---------------- Niveaux et méta ----------------

    private fun openLevelUp() {
        choices.clear()
        val cardIds = CARDS.indices.shuffled(rnd).take(2)
        for (id in cardIds) {
            val d = CARDS[id]
            choices.add(Choice(0, id, d.name, "Ajoute la carte\n${d.desc.lowercase()}", d.icon, d.color))
        }
        val statPool = mutableListOf(0, 1, 2, 3, 4, 6, 7)
        if (multishot < 5) statPool.add(5)
        val stat = statPool[rnd.nextInt(statPool.size)]
        choices.add(
            when (stat) {
                0 -> Choice(1, 0, "PUISSANCE", "+20% de dégâts", "⚔", 0xFFFF7A2F.toInt())
                1 -> Choice(1, 1, "CADENCE", "+16% de tir", "»", 0xFFFF3E9A.toInt())
                2 -> Choice(1, 2, "VITESSE", "+10% vitesse\n+15 PV", "➤", 0xFF22E6C8.toInt())
                3 -> Choice(1, 3, "CŒUR", "+25 vie max\nSoigne 25 PV", "♥", 0xFFFF4E5E.toInt())
                4 -> Choice(1, 4, "AIMANT", "+45% d'aimant", "◆", 0xFF54D8FF.toInt())
                5 -> Choice(1, 5, "MULTI-TIR", "+1 projectile", "✹", 0xFFFFD23E.toInt())
                6 -> Choice(1, 6, "CRITIQUE", "+10% de critiques", "★", 0xFFFFF3B0.toInt())
                else -> Choice(1, 7, "ÉNERGIE", "+2 énergie max\nRégénération +", "⚡", 0xFFB46BFF.toInt())
            }
        )
        choices.shuffle(rnd)
        screen = Screen.LEVELUP
        joyId = -1
        burst(px, py, 0xFFFFD23E.toInt(), 42, 300f * u)
        playTone(ToneGenerator.TONE_PROP_ACK, 200)
        buzz(45)
    }

    private fun applyChoice(c: Choice) {
        if (c.kind == 0) {
            discard.add(c.id)
            addText(px, py - 52f * u, "Carte ${CARDS[c.id].name} ajoutée !", CARDS[c.id].color, 18f * u)
        } else {
            when (c.id) {
                0 -> dmg *= 1.20f
                1 -> fireRate *= 1.16f
                2 -> { moveSpeed *= 1.10f; hp = min(maxHp, hp + 15f) }
                3 -> { maxHp += 25f; hp = min(maxHp, hp + 25f) }
                4 -> magnet *= 1.45f
                5 -> multishot = min(5, multishot + 1)
                6 -> critChance = min(0.65f, critChance + 0.10f)
                7 -> { energyMax += 2f; energyRegen += 0.22f; energy = energyMax }
            }
            addText(px, py - 52f * u, c.title + " !", c.color, 20f * u)
        }
        pendingLevels--
        if (pendingLevels > 0) {
            openLevelUp()
        } else {
            screen = Screen.PLAY
            lastNs = 0L
        }
        playTone(ToneGenerator.TONE_PROP_ACK, 120)
    }

    private fun metaCost(i: Int): Int = 25 + meta[i] * 35

    private fun buyMeta(i: Int) {
        if (meta[i] >= 10) return
        val cost = metaCost(i)
        if (shards < cost) {
            playTone(ToneGenerator.TONE_PROP_NACK, 80)
            buzz(30)
            return
        }
        shards -= cost
        meta[i]++
        saveMeta()
        playTone(ToneGenerator.TONE_PROP_ACK, 140)
        buzz(35)
    }

    // ---------------- Effets ----------------

    private fun spawnParticle(x: Float, y: Float, vx: Float, vy: Float, color: Int, size: Float, life: Float) {
        if (particles.size >= 220) return
        particles.add(Particle(x, y, vx, vy, life, life, color, size))
    }

    private fun burst(x: Float, y: Float, color: Int, count: Int, speed: Float) {
        repeat(count) {
            val a = rnd.nextFloat() * 6.283f
            val s = speed * (0.25f + rnd.nextFloat() * 0.95f)
            spawnParticle(
                x, y, cos(a) * s, sin(a) * s, color,
                (3f + rnd.nextFloat() * 5f) * u, 0.35f + rnd.nextFloat() * 0.5f
            )
        }
    }

    private fun addText(x: Float, y: Float, text: String, color: Int, size: Float) {
        if (texts.size >= 24) texts.removeAt(0)
        texts.add(FloatText(x, y, text, 0.85f, color, size))
    }

    private fun rainbowColor(): Int {
        hsv[0] = (anim * 140f) % 360f
        hsv[1] = 0.85f
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    private fun enemyColor(type: Int): Int = when (type) {
        1 -> 0xFFFF8A2F.toInt()
        2 -> 0xFF8A5CFF.toInt()
        3 -> 0xFF4EE88A.toInt()
        4 -> 0xFF54D8FF.toInt()
        5 -> 0xFFFF2F6B.toInt()
        else -> 0xFFFF3E9A.toInt()
    }

    // ---------------- Tactile ----------------

    private fun cardRect(slot: Int): RectF {
        val margin = 14f * u
        val gap = 10f * u
        val cw = (w - margin * 2 - gap * 2) / 3f
        val ch = 118f * u
        val left = margin + slot * (cw + gap)
        val top = h - ch - 16f * u
        return RectF(left, top, left + cw, top + ch)
    }

    private fun dashRect(): RectF {
        val r = 34f * u
        val cx = w - 52f * u
        val cy = arenaBottom() - 46f * u
        return RectF(cx - r, cy - r, cx + r, cy + r)
    }

    private fun pauseRect(): RectF = RectF(w - 58f * u, 14f * u, w - 12f * u, 60f * u)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (soundOn) ensureMusic()
                val idx = event.actionIndex
                val x = event.getX(idx)
                val y = event.getY(idx)
                val pid = event.getPointerId(idx)
                handleDown(x, y, pid)
            }
            MotionEvent.ACTION_MOVE -> {
                if (joyId >= 0) {
                    val idx = event.findPointerIndex(joyId)
                    if (idx >= 0) {
                        joyDx = event.getX(idx) - joyOx
                        joyDy = event.getY(idx) - joyOy
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val pid = event.getPointerId(event.actionIndex)
                if (pid == joyId) {
                    joyId = -1
                    joyDx = 0f
                    joyDy = 0f
                }
            }
        }
        return true
    }

    private fun handleDown(x: Float, y: Float, pid: Int) {
        when (screen) {
            Screen.PLAY -> {
                if (pauseRect().contains(x, y)) {
                    screen = Screen.PAUSE
                    joyId = -1
                    return
                }
                for (slot in 0..2) {
                    if (cardRect(slot).contains(x, y)) {
                        playCard(slot)
                        return
                    }
                }
                if (dashRect().contains(x, y)) {
                    tryDash(false)
                    return
                }
                if (joyId < 0 && y < arenaBottom() + 10f * u) {
                    joyId = pid
                    joyOx = x
                    joyOy = y
                    joyDx = 0f
                    joyDy = 0f
                }
            }
            Screen.LEVELUP -> {
                for (i in choiceRects.indices) {
                    if (i < choices.size && choiceRects[i].contains(x, y)) {
                        applyChoice(choices[i])
                        return
                    }
                }
            }
            else -> {
                for (b in buttons.asReversed()) {
                    if (b.rect.contains(x, y)) {
                        onButton(b.action)
                        return
                    }
                }
            }
        }
    }

    private fun onButton(action: String) {
        when {
            action == "play" -> startRun()
            action == "help" -> screen = Screen.HELP
            action == "shop" -> screen = Screen.SHOP
            action == "menu" -> screen = Screen.MENU
            action == "resume" -> { screen = Screen.PLAY; lastNs = 0L }
            action == "sound" -> {
                soundOn = !soundOn
                saveMeta()
                if (soundOn) {
                    ensureMusic()
                    playStartJingle()
                } else {
                    stopMusic()
                    stopSfxPlayback()
                }
            }
            action.startsWith("meta") -> {
                val i = action.removePrefix("meta").toIntOrNull()
                if (i != null && i in meta.indices) buyMeta(i)
            }
        }
    }

    // ---------------- Dessin : fond et écrans ----------------

    private fun drawBackground(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.shader = bgShader
        paint.color = Color.WHITE
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        // Étoiles déterministes qui dérivent lentement.
        for (i in 0 until 36) {
            val sx = ((i * 173.3f) % 400f) / 400f * w
            val sy = ((i * 271.7f + anim * (4f + i % 5)) % 800f) / 800f * h
            val tw = 0.35f + 0.65f * abs(sin(anim * 1.6f + i * 1.7f))
            paint.color = Color.argb((90 * tw).toInt(), 190, 220, 255)
            canvas.drawCircle(sx, sy, (1f + i % 3) * u * 0.8f, paint)
        }
        // Grands prismes translucides en rotation lente.
        for (i in 0..2) {
            val cx = w * (0.18f + i * 0.34f)
            val cy = h * (0.22f + (i % 2) * 0.42f)
            val r = (88f + i * 26f) * u
            paint.color = Color.argb(20, 120, 90, 255)
            val path = tmpPath
            path.reset()
            for (k in 0..2) {
                val a = anim * 0.12f * (if (i % 2 == 0) 1f else -1f) + k * 2.094f + i
                val vx = cx + cos(a) * r
                val vy = cy + sin(a) * r
                if (k == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
            }
            path.close()
            canvas.drawPath(path, paint)
        }
        // Anneau d'arène.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * u
        paint.color = Color.argb(70, 84, 216, 255)
        canvas.drawCircle(w / 2f, (arenaTop() + arenaBottom()) / 2f, min(w, arenaBottom() - arenaTop()) * 0.46f, paint)
        paint.color = Color.argb(34, 255, 62, 154)
        canvas.drawCircle(w / 2f, (arenaTop() + arenaBottom()) / 2f, min(w, arenaBottom() - arenaTop()) * 0.36f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun text(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float,
        color: Int, bold: Boolean = true, align: Paint.Align = Paint.Align.CENTER,
        spacing: Float = 0f
    ) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        paint.textSize = size
        paint.textAlign = align
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.letterSpacing = spacing
        canvas.drawText(s, x, y, paint)
        paint.letterSpacing = 0f
    }

    private fun pillButton(
        canvas: Canvas, rect: RectF, action: String, label: String,
        fill: Int, labelColor: Int = Color.WHITE, textSize: Float = 21f
    ) {
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * u
        paint.color = Color.argb(150, 255, 255, 255)
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        paint.style = Paint.Style.FILL
        // Ajustement automatique : le libellé tient toujours dans la pilule,
        // avec une marge intérieure, quelle que soit la largeur d'écran.
        var fittedSize = textSize * u
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.letterSpacing = 0.04f
        paint.textSize = fittedSize
        val maxLabelWidth = max(10f * u, rect.width() - 28f * u)
        val measured = paint.measureText(label)
        if (measured > maxLabelWidth) fittedSize *= maxLabelWidth / measured
        paint.letterSpacing = 0f
        text(canvas, label, rect.centerX(), rect.centerY() + fittedSize * 0.36f, fittedSize, labelColor, true, Paint.Align.CENTER, 0.04f)
        buttons.add(Btn(RectF(rect), action, label))
    }

    private fun drawMenu(canvas: Canvas) {
        val cx = w / 2f
        // Cartes flottantes décoratives.
        val deco = DECO_CARDS
        for (i in deco.indices) {
            val id = deco[i]
            val d = CARDS[id]
            val fx = w * (0.14f + i * 0.18f)
            val fy = h * 0.30f + sin(anim * 1.4f + i * 1.3f) * 12f * u
            canvas.save()
            canvas.rotate(-14f + i * 7f + sin(anim + i) * 3f, fx, fy)
            val r = RectF(fx - 34f * u, fy - 48f * u, fx + 34f * u, fy + 48f * u)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(215, 24, 16, 54)
            canvas.drawRoundRect(r, 12f * u, 12f * u, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * u
            paint.color = d.color
            canvas.drawRoundRect(r, 12f * u, 12f * u, paint)
            paint.style = Paint.Style.FILL
            text(canvas, d.icon, fx, fy + 13f * u, 36f * u, d.color)
            canvas.restore()
        }
        drawSpirit(canvas, cx, h * 0.155f, 34f * u, 0f, -1f)
        // Titre dégradé.
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 64f * u
        paint.letterSpacing = 0.10f
        paint.shader = titleShader
        canvas.drawText("PRISMA", cx, h * 0.255f, paint)
        paint.shader = null
        paint.letterSpacing = 0f
        text(canvas, "L'ARÈNE DES CARTES VIVANTES", cx, h * 0.285f, 14.5f * u, 0xFFCFC4FF.toInt(), true, Paint.Align.CENTER, 0.22f)
        text(canvas, "Survis. Enchaîne. Deviens une légende.", cx, h * 0.445f, 17f * u, Color.WHITE, false)
        if (best > 0) {
            text(canvas, "★ Record  $best      ◆ Éclats  $shards", cx, h * 0.478f, 16f * u, 0xFFFFD23E.toInt())
        } else {
            text(canvas, "◆ Éclats  $shards", cx, h * 0.478f, 16f * u, 0xFF7DF2FF.toInt())
        }
        val bw = min(w * 0.84f, 360f * u)
        val pulse = 1f + sin(anim * 3.2f) * 0.018f
        val playRect = RectF(cx - bw / 2f * pulse, h * 0.52f, cx + bw / 2f * pulse, h * 0.52f + 68f * u)
        pillButton(canvas, playRect, "play", "▶  JOUER", 0xFFFF3E9A.toInt(), Color.WHITE, 27f)
        val half = (bw - 12f * u) / 2f
        pillButton(
            canvas, RectF(cx - bw / 2f, h * 0.52f + 84f * u, cx - bw / 2f + half, h * 0.52f + 140f * u),
            "shop", "◆ AMÉLIORER", 0xFF2A1B5E.toInt(), Color.WHITE, 17f
        )
        pillButton(
            canvas, RectF(cx + 6f * u, h * 0.52f + 84f * u, cx + bw / 2f, h * 0.52f + 140f * u),
            "help", "? COMMENT JOUER", 0xFF2A1B5E.toInt(), Color.WHITE, 17f
        )
        pillButton(
            canvas, RectF(cx - bw / 2f, h * 0.52f + 154f * u, cx + bw / 2f, h * 0.52f + 204f * u),
            "sound", if (soundOn) "♪  SON : OUI" else "♪  SON : NON", 0xFF1B123F.toInt(), 0xFFCFC4FF.toInt(), 16f
        )
        text(canvas, "Une partie dure 2 minutes. La suivante aussi.", cx, h - 56f * u, 14f * u, 0xFF9B8FD6.toInt(), false)
        text(canvas, "v1.5  •  performance et stabilité", cx, h - 30f * u, 13f * u, 0xFF7DF2FF.toInt(), true)
        drawFx(canvas)
    }

    private fun drawHelp(canvas: Canvas) {
        val cx = w / 2f
        text(canvas, "COMMENT JOUER", cx, 92f * u, 32f * u, Color.WHITE, true, Paint.Align.CENTER, 0.06f)
        val lines = listOf(
            "🕹  GLISSE ton doigt pour bouger." to "Ton esprit tire tout seul sur l'ennemi proche.",
            "🃏  TOUCHE une carte pour la jouer." to "L'énergie bleue se recharge toute seule.",
            "➤  DASH pour traverser la horde." to "Tu es invincible pendant le dash.",
            "◆  RAMASSE les gemmes, monte de niveau." to "Choisis une carte ou une amélioration.",
            "🔥  ENCHAÎNE les éliminations." to "Combo x30 = FIÈVRE : plus vite, plus fort.",
            "⚠  SURVIS aux boss." to "Ils lâchent des gemmes et soignent ton esprit.",
            "◆  GAGNE des éclats à chaque partie." to "Améliore ton esprit pour toujours."
        )
        var y = 138f * u
        for ((title, desc) in lines) {
            val r = RectF(24f * u, y - 30f * u, w - 24f * u, y + 34f * u)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(170, 28, 18, 66)
            canvas.drawRoundRect(r, 16f * u, 16f * u, paint)
            text(canvas, title, 42f * u, y, 17.5f * u, Color.WHITE, true, Paint.Align.LEFT)
            text(canvas, desc, 42f * u, y + 24f * u, 14.5f * u, 0xFFCFC4FF.toInt(), false, Paint.Align.LEFT)
            y += 72f * u
        }
        val bw = min(w * 0.7f, 300f * u)
        pillButton(canvas, RectF(cx - bw / 2f, h - 104f * u, cx + bw / 2f, h - 40f * u), "menu", "← RETOUR", 0xFFFF3E9A.toInt(), Color.WHITE, 20f)
        drawFx(canvas)
    }

    private fun drawShop(canvas: Canvas) {
        val cx = w / 2f
        text(canvas, "AMÉLIORATIONS", cx, 84f * u, 31f * u, Color.WHITE, true, Paint.Align.CENTER, 0.06f)
        text(canvas, "◆ $shards éclats", cx, 120f * u, 20f * u, 0xFF7DF2FF.toInt())
        text(canvas, "Permanentes, pour toutes tes parties.", cx, 148f * u, 15f * u, 0xFFCFC4FF.toInt(), false)
        var y = 176f * u
        for (i in meta.indices) {
            val r = RectF(22f * u, y, w - 22f * u, y + 84f * u)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(185, 28, 18, 66)
            canvas.drawRoundRect(r, 18f * u, 18f * u, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.6f * u
            paint.color = Color.argb(120, 140, 110, 255)
            canvas.drawRoundRect(r, 18f * u, 18f * u, paint)
            paint.style = Paint.Style.FILL
            text(canvas, META_NAMES[i], 42f * u, y + 34f * u, 20f * u, Color.WHITE, true, Paint.Align.LEFT)
            text(canvas, META_DESCS[i], 42f * u, y + 60f * u, 14f * u, 0xFFCFC4FF.toInt(), false, Paint.Align.LEFT)
            for (p in 0 until 10) {
                paint.color = if (p < meta[i]) 0xFFFFD23E.toInt() else Color.argb(70, 255, 255, 255)
                canvas.drawCircle(48f * u + p * 17f * u, y + 79f * u, 5.5f * u, paint)
            }
            val label = if (meta[i] >= 10) "MAX" else "◆ ${metaCost(i)}"
            val affordable = meta[i] < 10 && shards >= metaCost(i)
            pillButton(
                canvas, RectF(w - 132f * u, y + 22f * u, w - 38f * u, y + 70f * u),
                "meta$i", label, if (affordable) 0xFFFF3E9A.toInt() else 0xFF3A2B6E.toInt(),
                Color.WHITE, 17f
            )
            y += 98f * u
        }
        val bw = min(w * 0.7f, 300f * u)
        pillButton(canvas, RectF(cx - bw / 2f, h - 104f * u, cx + bw / 2f, h - 40f * u), "menu", "← RETOUR", 0xFF2A1B5E.toInt(), Color.WHITE, 20f)
        drawFx(canvas)
    }

    private fun dim(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(178, 5, 2, 18)
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    private fun drawPause(canvas: Canvas) {
        dim(canvas)
        val cx = w / 2f
        text(canvas, "PAUSE", cx, h * 0.30f, 44f * u, Color.WHITE, true, Paint.Align.CENTER, 0.14f)
        val bw = min(w * 0.74f, 320f * u)
        pillButton(canvas, RectF(cx - bw / 2f, h * 0.38f, cx + bw / 2f, h * 0.38f + 62f * u), "resume", "▶  CONTINUER", 0xFFFF3E9A.toInt(), Color.WHITE, 22f)
        pillButton(canvas, RectF(cx - bw / 2f, h * 0.38f + 78f * u, cx + bw / 2f, h * 0.38f + 138f * u), "play", "↻  RECOMMENCER", 0xFF2A1B5E.toInt(), Color.WHITE, 19f)
        pillButton(
            canvas, RectF(cx - bw / 2f, h * 0.38f + 154f * u, cx + bw / 2f, h * 0.38f + 214f * u),
            "sound", if (soundOn) "♪  SON : OUI" else "♪  SON : NON", 0xFF2A1B5E.toInt(), Color.WHITE, 18f
        )
        pillButton(canvas, RectF(cx - bw / 2f, h * 0.38f + 230f * u, cx + bw / 2f, h * 0.38f + 290f * u), "menu", "⌂  MENU", 0xFF2A1B5E.toInt(), Color.WHITE, 19f)
    }

    private fun drawOver(canvas: Canvas) {
        dim(canvas)
        val cx = w / 2f
        drawSpirit(canvas, cx, h * 0.20f, 30f * u, 0f, 1f)
        text(canvas, "FIN DE PARTIE", cx, h * 0.30f, 38f * u, Color.WHITE, true, Paint.Align.CENTER, 0.08f)
        if (newRecord) {
            val pulse = 20f + sin(anim * 5f) * 2f
            text(canvas, "★ NOUVEAU RECORD ! ★", cx, h * 0.345f, pulse * u, 0xFFFFD23E.toInt())
        }
        text(canvas, score.toInt().toString(), cx, h * 0.43f, 62f * u, 0xFF54D8FF.toInt())
        text(canvas, "points", cx, h * 0.462f, 16f * u, 0xFFCFC4FF.toInt(), false)
        val mins = (runTime / 60f).toInt()
        val secs = (runTime % 60f).toInt()
        val stats = listOf(
            "Temps  ${mins}:${secs.toString().padStart(2, '0')}",
            "Éliminations  $kills",
            "Niveau  $level",
            "Meilleur combo  x$bestCombo",
            "Record  $best"
        )
        var y = h * 0.50f
        for (s in stats) {
            text(canvas, s, cx, y, 18f * u, Color.WHITE, false)
            y += 26f * u
        }
        text(canvas, "◆ +$earnedShards éclats gagnés", cx, y + 8f * u, 20f * u, 0xFF7DF2FF.toInt())
        val bw = min(w * 0.78f, 340f * u)
        pillButton(canvas, RectF(cx - bw / 2f, h - 190f * u, cx + bw / 2f, h - 122f * u), "play", "▶  ENCORE UNE !", 0xFFFF3E9A.toInt(), Color.WHITE, 25f)
        val half = (bw - 14f * u) / 2f
        pillButton(canvas, RectF(cx - bw / 2f, h - 106f * u, cx - bw / 2f + half, h - 48f * u), "shop", "◆ AMÉLIORER", 0xFF2A1B5E.toInt(), Color.WHITE, 17f)
        pillButton(canvas, RectF(cx + 7f * u, h - 106f * u, cx + bw / 2f, h - 48f * u), "menu", "⌂ MENU", 0xFF2A1B5E.toInt(), Color.WHITE, 18f)
    }

    private fun drawLevelUp(canvas: Canvas) {
        dim(canvas)
        val cx = w / 2f
        text(canvas, "NIVEAU $level !", cx, h * 0.20f, 40f * u, 0xFFFFD23E.toInt(), true, Paint.Align.CENTER, 0.06f)
        text(canvas, "Choisis ton pouvoir", cx, h * 0.24f, 18f * u, Color.WHITE, false)
        choiceRects.clear()
        val margin = 16f * u
        val gap = 10f * u
        val cw = (w - margin * 2 - gap * 2) / 3f
        val ch = 252f * u
        val top = h * 0.30f
        for (i in choices.indices) {
            val c = choices[i]
            val left = margin + i * (cw + gap)
            val bob = sin(anim * 2.6f + i * 1.1f) * 5f * u
            val r = RectF(left, top + bob, left + cw, top + bob + ch)
            choiceRects.add(RectF(left, top - 8f * u, left + cw, top + ch + 8f * u))
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(242, 26, 17, 62)
            canvas.drawRoundRect(r, 18f * u, 18f * u, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * u
            paint.color = c.color
            canvas.drawRoundRect(r, 18f * u, 18f * u, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(46, Color.red(c.color), Color.green(c.color), Color.blue(c.color))
            canvas.drawCircle(r.centerX(), r.top + 62f * u, 40f * u, paint)
            text(canvas, c.icon, r.centerX(), r.top + 79f * u, 42f * u, c.color)
            text(canvas, c.title, r.centerX(), r.top + 132f * u, 17f * u, Color.WHITE)
            val lines = c.desc.split("\n")
            var ly = r.top + 162f * u
            for (line in lines) {
                text(canvas, line, r.centerX(), ly, 13.5f * u, 0xFFCFC4FF.toInt(), false)
                ly += 20f * u
            }
            text(canvas, "TOUCHER", r.centerX(), r.bottom - 20f * u, 12f * u, c.color, true, Paint.Align.CENTER, 0.18f)
        }
    }

    // ---------------- Dessin : partie ----------------

    private fun drawGame(canvas: Canvas) {
        canvas.save()
        if (shake > 0f) {
            canvas.translate((rnd.nextFloat() - 0.5f) * shake * u, (rnd.nextFloat() - 0.5f) * shake * u)
        }
        // Gemmes
        for (g in gems) {
            val s = (6f + sin(anim * 6f + g.x * 0.05f) * 1.4f) * u
            paint.style = Paint.Style.FILL
            paint.color = if (g.value >= 5) 0xFFFFD23E.toInt() else if (g.value >= 3) 0xFFFF3E9A.toInt() else 0xFF54D8FF.toInt()
            val path = tmpPath
            path.reset()
            path.moveTo(g.x, g.y - s)
            path.lineTo(g.x + s * 0.72f, g.y)
            path.lineTo(g.x, g.y + s)
            path.lineTo(g.x - s * 0.72f, g.y)
            path.close()
            canvas.drawPath(path, paint)
        }
        // Zones de météores
        for (m in meteors) {
            val k = (1f - m.timer / 0.85f).coerceIn(0f, 1f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * u
            paint.color = Color.argb(190, 255, 78, 94)
            canvas.drawCircle(m.x, m.y, 92f * u * (0.35f + 0.65f * k), paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(52, 255, 78, 94)
            canvas.drawCircle(m.x, m.y, 92f * u, paint)
            paint.color = 0xFFFFD23E.toInt()
            canvas.drawCircle(m.x + 70f * u * (1f - k), m.y - 130f * u * (1f - k), 11f * u, paint)
        }
        for (e in enemies) drawEnemy(canvas, e)
        // Projectiles
        for (b in bullets) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = b.r * 1.15f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = if (b.friendly) {
                if (b.crit) Color.argb(190, 255, 210, 62) else Color.argb(170, 84, 216, 255)
            } else Color.argb(190, 255, 78, 94)
            canvas.drawLine(b.x - b.vx * 0.028f, b.y - b.vy * 0.028f, b.x, b.y, paint)
            paint.style = Paint.Style.FILL
            paint.color = if (b.friendly) Color.WHITE else 0xFFFF8A96.toInt()
            canvas.drawCircle(b.x, b.y, b.r * 0.62f, paint)
        }
        paint.strokeCap = Paint.Cap.BUTT
        // Orbes du clone
        if (cloneT > 0f) {
            for (k in 0..2) {
                val a = anim * 3.4f + k * (2f * PI.toFloat() / 3f)
                val ox = px + cos(a) * 62f * u
                val oy = py + sin(a) * 62f * u
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(80, 200, 255, 78)
                canvas.drawCircle(ox, oy, 22f * u, paint)
                paint.color = 0xFFC8FF4E.toInt()
                canvas.drawCircle(ox, oy, 12f * u, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(ox - 3f * u, oy - 3f * u, 4f * u, paint)
            }
        }
        val blink = invulnT > 0f && dashT <= 0f && shieldT <= 0f && (anim * 14f).toInt() % 2 == 0
        if (!blink) drawSpirit(canvas, px, py, 23f * u, faceX, faceY)
        if (shieldT > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f * u
            paint.color = Color.argb(190, 78, 154, 255)
            canvas.drawCircle(px, py, 42f * u + sin(anim * 6f) * 3f * u, paint)
            paint.style = Paint.Style.FILL
        }
        if (fever()) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * u
            paint.color = rainbowColor()
            canvas.drawCircle(px, py, 36f * u + sin(anim * 9f) * 4f * u, paint)
            paint.style = Paint.Style.FILL
        }
        drawFx(canvas)
        canvas.restore()

        drawHud(canvas)
        drawCards(canvas)
        // Joystick
        if (joyId >= 0 && screen == Screen.PLAY) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(46, 255, 255, 255)
            canvas.drawCircle(joyOx, joyOy, 54f * u, paint)
            paint.color = Color.argb(150, 255, 255, 255)
            val l = max(1f, hypot(joyDx, joyDy))
            val cap = min(l, 54f * u)
            canvas.drawCircle(joyOx + joyDx / l * cap, joyOy + joyDy / l * cap, 24f * u, paint)
        }
        if (hurtFlash > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 26f * u
            paint.color = Color.argb((120 * hurtFlash).toInt(), 255, 40, 70)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.style = Paint.Style.FILL
        }
        if (bannerT > 0f && banner.isNotEmpty()) {
            val alpha = (min(1f, bannerT) * 255).toInt()
            val scale = 1f + max(0f, bannerT - 1.75f) * 0.9f
            text(
                canvas, banner, w / 2f, h * 0.30f, 38f * u * scale,
                Color.argb(alpha, 255, 210, 62), true, Paint.Align.CENTER, 0.05f
            )
        }
    }

    private fun drawFx(canvas: Canvas) {
        for (s in waves) {
            val alpha = (170f * (s.life / s.maxLife)).toInt().coerceIn(0, 255)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f * u * (s.life / s.maxLife) + 1f * u
            paint.color = Color.argb(
                alpha, Color.red(s.color), Color.green(s.color), Color.blue(s.color)
            )
            canvas.drawCircle(s.x, s.y, s.r, paint)
        }
        paint.style = Paint.Style.FILL
        for (p in particles) {
            val alpha = (255f * (p.life / p.maxLife)).toInt().coerceIn(0, 255)
            paint.color = Color.argb(alpha, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            canvas.drawCircle(p.x, p.y, p.size * (p.life / p.maxLife), paint)
        }
        for (t in texts) {
            val alpha = (255f * min(1f, t.life * 2.4f)).toInt().coerceIn(0, 255)
            text(
                canvas, t.text, t.x, t.y, t.size,
                Color.argb(alpha, Color.red(t.color), Color.green(t.color), Color.blue(t.color))
            )
        }
    }

    private fun drawSpirit(canvas: Canvas, x: Float, y: Float, r: Float, fx: Float, fy: Float) {
        val bob = sin(anim * 5f) * r * 0.07f
        val cy = y + bob
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 0, 0, 0)
        tmpRect.set(x - r * 0.9f, y + r * 0.78f, x + r * 0.9f, y + r * 1.12f)
        canvas.drawOval(tmpRect, paint)
        // Oreilles
        paint.color = 0xFF17BFA8.toInt()
        val earL = tmpPath
        earL.reset()
        earL.moveTo(x - r * 0.78f, cy - r * 0.52f)
        earL.lineTo(x - r * 1.02f, cy - r * 1.28f)
        earL.lineTo(x - r * 0.28f, cy - r * 0.86f)
        earL.close()
        canvas.drawPath(earL, paint)
        val earR = tmpPath
        earR.reset()
        earR.moveTo(x + r * 0.78f, cy - r * 0.52f)
        earR.lineTo(x + r * 1.02f, cy - r * 1.28f)
        earR.lineTo(x + r * 0.28f, cy - r * 0.86f)
        earR.close()
        canvas.drawPath(earR, paint)
        paint.color = 0xFFFF9AC4.toInt()
        canvas.drawCircle(x - r * 0.72f, cy - r * 0.92f, r * 0.16f, paint)
        canvas.drawCircle(x + r * 0.72f, cy - r * 0.92f, r * 0.16f, paint)
        // Corps (aplats : un degrade recree a chaque image coutait cher)
        paint.color = 0xFF22E6C8.toInt()
        canvas.drawCircle(x, cy, r, paint)
        paint.color = Color.argb(90, 143, 247, 228)
        canvas.drawCircle(x - r * 0.28f, cy - r * 0.34f, r * 0.62f, paint)
        paint.color = Color.argb(225, 255, 255, 255)
        tmpRect.set(x - r * 0.52f, cy + r * 0.12f, x + r * 0.52f, cy + r * 0.92f)
        canvas.drawOval(tmpRect, paint)
        // Écharpe
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.30f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFFFF3E9A.toInt()
        val scarfWave = sin(anim * 7f) * r * 0.22f
        canvas.drawLine(x - r * 0.55f, cy + r * 0.42f, x - r * 1.35f, cy + r * 0.72f + scarfWave, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
        // Yeux
        val ex = fx * r * 0.16f
        val ey = fy * r * 0.10f
        paint.color = 0xFF14213D.toInt()
        canvas.drawCircle(x - r * 0.34f + ex, cy - r * 0.18f + ey, r * 0.14f, paint)
        canvas.drawCircle(x + r * 0.34f + ex, cy - r * 0.18f + ey, r * 0.14f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x - r * 0.38f + ex, cy - r * 0.24f + ey, r * 0.05f, paint)
        canvas.drawCircle(x + r * 0.30f + ex, cy - r * 0.24f + ey, r * 0.05f, paint)
        // Joues et bouche
        paint.color = Color.argb(165, 255, 120, 170)
        canvas.drawCircle(x - r * 0.62f, cy + r * 0.14f, r * 0.16f, paint)
        canvas.drawCircle(x + r * 0.62f, cy + r * 0.14f, r * 0.16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.09f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFF14213D.toInt()
        tmpRect.set(x - r * 0.20f + ex, cy - r * 0.02f + ey, x + r * 0.20f + ex, cy + r * 0.30f + ey)
        canvas.drawArc(tmpRect, 15f, 150f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
        // Gemme du front
        paint.color = 0xFFFFD23E.toInt()
        val gem = tmpPath
        gem.reset()
        gem.moveTo(x, cy - r * 0.98f)
        gem.lineTo(x + r * 0.17f, cy - r * 0.72f)
        gem.lineTo(x, cy - r * 0.50f)
        gem.lineTo(x - r * 0.17f, cy - r * 0.72f)
        gem.close()
        canvas.drawPath(gem, paint)
    }

    private fun drawEnemy(canvas: Canvas, e: Enemy) {
        val squash = 1f + sin(e.wob) * 0.07f
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(85, 0, 0, 0)
        tmpRect.set(e.x - e.r * 0.9f, e.y + e.r * 0.72f, e.x + e.r * 0.9f, e.y + e.r * 1.05f)
        canvas.drawOval(tmpRect, paint)
        val base = when {
            e.flash > 0f -> Color.WHITE
            e.slowT > 0f -> 0xFF9FE8FF.toInt()
            else -> enemyColor(e.type)
        }
        paint.color = base
        canvas.save()
        canvas.translate(e.x, e.y)
        canvas.scale(2f - squash, squash)
        when (e.type) {
            1 -> { // Flèche rapide
                val a = atan2(py - e.y, px - e.x)
                canvas.rotate(Math.toDegrees(a.toDouble()).toFloat())
                val p = tmpPath
                p.reset()
                p.moveTo(e.r * 1.25f, 0f)
                p.lineTo(-e.r * 0.95f, -e.r * 0.85f)
                p.lineTo(-e.r * 0.45f, 0f)
                p.lineTo(-e.r * 0.95f, e.r * 0.85f)
                p.close()
                canvas.drawPath(p, paint)
            }
            2, 5 -> { // Hexagone massif / boss couronné
                val p = tmpPath
                p.reset()
                for (k in 0..5) {
                    val a = anim * 0.5f + k * 1.047f
                    val vx = cos(a) * e.r
                    val vy = sin(a) * e.r
                    if (k == 0) p.moveTo(vx, vy) else p.lineTo(vx, vy)
                }
                p.close()
                canvas.drawPath(p, paint)
                if (e.boss) {
                    paint.color = 0xFFFFD23E.toInt()
                    val crown = tmpPath
                    crown.reset()
                    crown.moveTo(-e.r * 0.55f, -e.r * 0.82f)
                    crown.lineTo(-e.r * 0.55f, -e.r * 1.28f)
                    crown.lineTo(-e.r * 0.18f, -e.r * 0.98f)
                    crown.lineTo(0f, -e.r * 1.42f)
                    crown.lineTo(e.r * 0.18f, -e.r * 0.98f)
                    crown.lineTo(e.r * 0.55f, -e.r * 1.28f)
                    crown.lineTo(e.r * 0.55f, -e.r * 0.82f)
                    crown.close()
                    canvas.drawPath(crown, paint)
                }
            }
            3 -> { // Cracheur à trompe
                canvas.drawCircle(0f, 0f, e.r, paint)
                val a = atan2(py - e.y, px - e.x)
                paint.strokeCap = Paint.Cap.ROUND
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = e.r * 0.42f
                paint.color = base
                canvas.drawLine(0f, 0f, cos(a) * e.r * 1.45f, sin(a) * e.r * 1.45f, paint)
                paint.style = Paint.Style.FILL
                paint.strokeCap = Paint.Cap.BUTT
            }
            4 -> { // Diviseur : deux lobes
                canvas.drawCircle(-e.r * 0.42f, 0f, e.r * 0.72f, paint)
                canvas.drawCircle(e.r * 0.42f, 0f, e.r * 0.72f, paint)
            }
            else -> canvas.drawCircle(0f, 0f, e.r, paint)
        }
        canvas.restore()
        // Yeux méchants
        val lookD = max(1f, hypot(px - e.x, py - e.y))
        val lookX = (px - e.x) / lookD * e.r * 0.14f
        val lookY = (py - e.y) / lookD * e.r * 0.10f
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(e.x - e.r * 0.34f, e.y - e.r * 0.16f, e.r * 0.24f, paint)
        canvas.drawCircle(e.x + e.r * 0.34f, e.y - e.r * 0.16f, e.r * 0.24f, paint)
        paint.color = 0xFF1B0B2E.toInt()
        canvas.drawCircle(e.x - e.r * 0.34f + lookX, e.y - e.r * 0.16f + lookY, e.r * 0.12f, paint)
        canvas.drawCircle(e.x + e.r * 0.34f + lookX, e.y - e.r * 0.16f + lookY, e.r * 0.12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(2f * u, e.r * 0.11f)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(e.x - e.r * 0.55f, e.y - e.r * 0.52f, e.x - e.r * 0.16f, e.y - e.r * 0.34f, paint)
        canvas.drawLine(e.x + e.r * 0.55f, e.y - e.r * 0.52f, e.x + e.r * 0.16f, e.y - e.r * 0.34f, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
        if (e.elite) {
            text(canvas, "★", e.x, e.y - e.r - 10f * u, 20f * u, 0xFFFFD23E.toInt())
        }
        if ((e.hp < e.maxHp && !e.boss) || e.elite) {
            val bw = e.r * 1.7f
            val bx = e.x - bw / 2f
            val by = e.y - e.r - 13f * u
            paint.color = Color.argb(150, 0, 0, 0)
            tmpRect.set(bx, by, bx + bw, by + 6f * u)
            canvas.drawRoundRect(tmpRect, 3f * u, 3f * u, paint)
            paint.color = 0xFF4EE88A.toInt()
            tmpRect.set(bx, by, bx + bw * (e.hp / e.maxHp).coerceIn(0f, 1f), by + 6f * u)
            canvas.drawRoundRect(tmpRect, 3f * u, 3f * u, paint)
        }
    }

    private fun drawHud(canvas: Canvas) {
        // Barre d'XP tout en haut
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(110, 255, 255, 255)
        canvas.drawRect(0f, 0f, w, 7f * u, paint)
        paint.color = 0xFF54D8FF.toInt()
        canvas.drawRect(0f, 0f, w * (xp.toFloat() / xpNext).coerceIn(0f, 1f), 7f * u, paint)
        // Badge niveau
        paint.color = 0xFF2A1B5E.toInt()
        canvas.drawCircle(36f * u, 40f * u, 25f * u, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * u
        paint.color = 0xFF54D8FF.toInt()
        canvas.drawCircle(36f * u, 40f * u, 25f * u, paint)
        paint.style = Paint.Style.FILL
        text(canvas, level.toString(), 36f * u, 48f * u, 22f * u, Color.WHITE)
        // Vie
        val hpRect = RectF(70f * u, 22f * u, w - 150f * u, 42f * u)
        paint.color = Color.argb(150, 0, 0, 0)
        canvas.drawRoundRect(hpRect, 10f * u, 10f * u, paint)
        val hpK = (hp / maxHp).coerceIn(0f, 1f)
        paint.color = when {
            hpK > 0.5f -> 0xFF4EE88A.toInt()
            hpK > 0.25f -> 0xFFFFD23E.toInt()
            else -> 0xFFFF4E5E.toInt()
        }
        if (hpK > 0f) {
            canvas.drawRoundRect(
                RectF(hpRect.left, hpRect.top, hpRect.left + hpRect.width() * hpK, hpRect.bottom),
                10f * u, 10f * u, paint
            )
        }
        text(
            canvas, "${max(0, hp.toInt())} / ${maxHp.toInt()}",
            hpRect.centerX(), hpRect.centerY() + 6f * u, 15f * u, Color.WHITE
        )
        // Score et temps
        val mins = (runTime / 60f).toInt()
        val secs = (runTime % 60f).toInt()
        text(canvas, score.toInt().toString(), w - 108f * u, 38f * u, 23f * u, Color.WHITE)
        text(
            canvas, "${mins}:${secs.toString().padStart(2, '0')}  ☠ $kills",
            70f * u, 66f * u, 15f * u, 0xFFCFC4FF.toInt(), true, Paint.Align.LEFT
        )
        // Bouton pause
        val pr = pauseRect()
        paint.color = Color.argb(170, 42, 27, 94)
        canvas.drawRoundRect(pr, 14f * u, 14f * u, paint)
        text(canvas, "❚❚", pr.centerX(), pr.centerY() + 7f * u, 18f * u, Color.WHITE)
        // Combo
        if (combo >= 4) {
            val col = if (fever()) rainbowColor() else 0xFFFFD23E.toInt()
            val size = (24f + min(16, combo / 3)) * u
            text(canvas, "x$combo", w / 2f, 104f * u, size, col)
            text(
                canvas, if (fever()) "🔥 FIÈVRE ! 🔥" else "COMBO  •  score x${(multiplier() * 10f).toInt() / 10}.${(multiplier() * 10f).toInt() % 10}",
                w / 2f, 128f * u, 14f * u, col
            )
            paint.color = Color.argb(120, 255, 255, 255)
            canvas.drawRoundRect(RectF(w / 2f - 62f * u, 136f * u, w / 2f + 62f * u, 142f * u), 3f * u, 3f * u, paint)
            paint.color = col
            canvas.drawRoundRect(
                RectF(w / 2f - 62f * u, 136f * u, w / 2f - 62f * u + 124f * u * (comboT / 3.2f).coerceIn(0f, 1f), 142f * u),
                3f * u, 3f * u, paint
            )
        }
        // Barre du boss
        val boss = enemies.firstOrNull { it.boss && it.hp > 0f }
        if (boss != null) {
            val bw = w * 0.72f
            val bx = (w - bw) / 2f
            val by = arenaBottom() - 30f * u
            text(canvas, "👑 ROI PRISME", w / 2f, by - 8f * u, 15f * u, 0xFFFF8AB5.toInt())
            paint.color = Color.argb(160, 0, 0, 0)
            canvas.drawRoundRect(RectF(bx, by, bx + bw, by + 13f * u), 6f * u, 6f * u, paint)
            paint.color = 0xFFFF2F6B.toInt()
            canvas.drawRoundRect(
                RectF(bx, by, bx + bw * (boss.hp / boss.maxHp).coerceIn(0f, 1f), by + 13f * u),
                6f * u, 6f * u, paint
            )
        }
        if (hintT > 0f && screen == Screen.PLAY) {
            val alpha = (min(1f, hintT) * 230).toInt()
            text(
                canvas, "Glisse pour bouger  •  Touche une carte  •  Dash à droite",
                w / 2f, arenaBottom() - 52f * u, 15.5f * u, Color.argb(alpha, 255, 255, 255)
            )
        }
        // Bouton dash
        val dr = dashRect()
        paint.style = Paint.Style.FILL
        paint.color = if (dashCd <= 0f) Color.argb(215, 34, 230, 200) else Color.argb(120, 70, 60, 120)
        canvas.drawCircle(dr.centerX(), dr.centerY(), dr.width() / 2f, paint)
        if (dashCd > 0f) {
            paint.color = Color.argb(150, 255, 255, 255)
            canvas.drawArc(dr, -90f, 360f * (1f - dashCd / 1.5f), true, paint)
        }
        text(canvas, "➤", dr.centerX(), dr.centerY() + 10f * u, 30f * u, Color.WHITE)
        text(canvas, "DASH", dr.centerX(), dr.bottom + 17f * u, 12f * u, 0xFFCFC4FF.toInt())
    }

    private fun drawCards(canvas: Canvas) {
        // Énergie
        val ey = arenaBottom() + 22f * u
        text(canvas, "⚡", 26f * u, ey + 6f * u, 19f * u, 0xFF54D8FF.toInt())
        val pips = energyMax.toInt()
        val pipW = min(24f * u, (w - 90f * u) / max(1, pips))
        for (i in 0 until pips) {
            val x = 48f * u + i * pipW
            val filled = energy >= i + 1
            val partial = !filled && energy > i
            paint.style = Paint.Style.FILL
            paint.color = when {
                filled -> 0xFF54D8FF.toInt()
                partial -> Color.argb(140, 84, 216, 255)
                else -> Color.argb(60, 255, 255, 255)
            }
            canvas.drawRoundRect(RectF(x, ey - 7f * u, x + pipW - 5f * u, ey + 7f * u), 6f * u, 6f * u, paint)
        }
        text(
            canvas, "Deck ${deck.size}  •  Défausse ${discard.size}",
            w - 16f * u, ey + 6f * u, 13f * u, 0xFF9B8FD6.toInt(), false, Paint.Align.RIGHT
        )
        for (slot in 0..2) {
            val r = cardRect(slot)
            val id = hand[slot]
            if (id < 0) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(90, 30, 20, 70)
                canvas.drawRoundRect(r, 16f * u, 16f * u, paint)
                text(canvas, "…", r.centerX(), r.centerY() + 10f * u, 30f * u, 0xFF9B8FD6.toInt())
                continue
            }
            val d = CARDS[id]
            val affordable = energy >= d.cost
            val pop = if (slotPop[slot] > 0f) 1f + slotPop[slot] * 0.35f else 1f
            val lift = if (affordable) sin(anim * 3f + slot * 1.4f) * 3f * u else 0f
            canvas.save()
            canvas.translate(r.centerX(), r.centerY() + lift)
            canvas.scale(pop, pop)
            canvas.translate(-r.centerX(), -r.centerY())
            paint.style = Paint.Style.FILL
            paint.color = if (affordable) Color.argb(248, 30, 20, 72) else Color.argb(215, 24, 18, 48)
            canvas.drawRoundRect(r, 16f * u, 16f * u, paint)
            // Bandeau couleur de la carte
            paint.color = if (affordable) d.color else Color.argb(110, Color.red(d.color), Color.green(d.color), Color.blue(d.color))
            canvas.drawRoundRect(RectF(r.left, r.top, r.right, r.top + 34f * u), 16f * u, 16f * u, paint)
            canvas.drawRect(r.left, r.top + 20f * u, r.right, r.top + 34f * u, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (d.rarity == 2) 3.4f else 2.2f) * u
            paint.color = if (affordable) d.color else Color.argb(100, 160, 150, 200)
            canvas.drawRoundRect(r, 16f * u, 16f * u, paint)
            paint.style = Paint.Style.FILL
            text(canvas, d.icon, r.centerX(), r.top + 26f * u, 24f * u, Color.WHITE)
            // Coût
            paint.color = if (affordable) 0xFF54D8FF.toInt() else 0xFF5A4E8A.toInt()
            canvas.drawCircle(r.left + 17f * u, r.top + 17f * u, 14f * u, paint)
            text(canvas, d.cost.toString(), r.left + 17f * u, r.top + 23f * u, 17f * u, Color.WHITE)
            if (d.rarity == 2) {
                text(canvas, "★", r.right - 17f * u, r.top + 24f * u, 19f * u, 0xFFFFD23E.toInt())
            }
            val nameSize = if (d.name.length > 7) 15f else 17.5f
            text(
                canvas, d.name, r.centerX(), r.top + 60f * u, nameSize * u,
                if (affordable) Color.WHITE else 0xFF9B8FD6.toInt()
            )
            if (cardDescWidth != r.width()) {
                cardDescWidth = r.width()
                for (i in cardDescCache.indices) cardDescCache[i] = null
            }
            var lines = cardDescCache[id]
            if (lines == null) {
                val built = mutableListOf<String>()
                var line = ""
                paint.textSize = 12.5f * u
                paint.typeface = Typeface.DEFAULT
                for (word in d.desc.split(" ")) {
                    val testLine = if (line.isEmpty()) word else "$line $word"
                    if (paint.measureText(testLine) > r.width() - 16f * u && line.isNotEmpty()) {
                        built.add(line)
                        line = word
                    } else {
                        line = testLine
                    }
                }
                if (line.isNotEmpty()) built.add(line)
                lines = built
                cardDescCache[id] = built
            }
            var ly = r.top + 82f * u
            for (line in lines) {
                if (ly >= r.bottom - 4f * u) break
                text(canvas, line, r.centerX(), ly, 12.5f * u, 0xFFCFC4FF.toInt(), false)
                ly += 16f * u
            }
            canvas.restore()
        }
    }
}
