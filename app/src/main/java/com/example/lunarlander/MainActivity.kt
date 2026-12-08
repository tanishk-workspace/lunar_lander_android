package com.example.lunarlander

import android.content.Context
import android.graphics.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private lateinit var gameView: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gameView = GameView(this)
        setContentView(gameView)
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gameView.resume()
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        gameView.pause()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ACCELEROMETER) {
            val tiltX = event.values[0]
            gameView.targetAngle = (-tiltX * 9f).coerceIn(-75f, 75f)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

class GameView(context: Context) : SurfaceView(context), Runnable {
    private var thread: Thread? = null
    @Volatile private var running = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var landerX = 0f
    private var landerY = 0f
    private var vx = 0f
    private var vy = 0f
    private var angle = 0f
    @Volatile var targetAngle = 0f
    private var fuel = 100f
    private var thrusting = false

    private var state = 0
    private var statusMessage = ""
    private var initialized = false

    private var terrain = FloatArray(0)
    private var padStartX = 0f
    private var padEndX = 0f
    private var padY = 0f
    private val btnRect = RectF()

    private fun resetGame(w: Int, h: Int) {
        landerX = w * 0.5f
        landerY = h * 0.12f
        vx = 0f
        vy = 0f
        angle = 0f
        fuel = 100f
        thrusting = false
        state = 0
        statusMessage = ""

        val segments = 20
        terrain = FloatArray(segments + 1)
        val segWidth = w.toFloat() / segments
        val padIndex = (4..segments - 6).random()
        padY = h * 0.78f
        padStartX = padIndex * segWidth
        padEndX = (padIndex + 3) * segWidth

        for (i in 0..segments) {
            terrain[i] = if (i in padIndex..(padIndex + 3)) {
                padY
            } else {
                h * (0.65f + (Math.random().toFloat() * 0.2f))
            }
        }

        btnRect.set(w - 320f, h - 240f, w - 50f, h - 60f)
        initialized = true
    }

    override fun run() {
        var lastTime = System.nanoTime()
        while (running) {
            if (!holder.surface.isValid) continue
            val now = System.nanoTime()
            val dt = ((now - lastTime) / 1_000_000_000f).coerceAtMost(0.05f)
            lastTime = now

            if (!initialized && width > 0 && height > 0) {
                resetGame(width, height)
            }
            if (initialized) {
                update(dt)
                drawGame()
            }
        }
    }

    private fun update(dt: Float) {
        if (state != 0) return

        angle += (targetAngle - angle) * 8f * dt
        val gravity = 110f
        vy += gravity * dt

        if (thrusting && fuel > 0f) {
            val thrustPower = 260f
            val rad = Math.toRadians(angle.toDouble())
            vx += (sin(rad) * thrustPower * dt).toFloat()
            vy -= (cos(rad) * thrustPower * dt).toFloat()
            fuel = (fuel - 16f * dt).coerceAtLeast(0f)
        }

        landerX += vx * dt
        landerY += vy * dt

        if (landerX < 0) landerX = width.toFloat()
        if (landerX > width) landerX = 0f

        val groundY = getTerrainHeightAt(landerX)
        if (landerY + 28f >= groundY) {
            landerY = groundY - 28f
            val onPad = landerX in (padStartX + 15f)..(padEndX - 15f)
            val safeSpeed = vy < 115f && abs(vx) < 60f
            val upright = abs(angle) < 15f

            if (onPad && safeSpeed && upright) {
                state = 1
                statusMessage = "EAGLE HAS LANDED! Tap to play again"
            } else {
                state = 2
                statusMessage = when {
                    !onPad -> "CRASHED: Missed the pad!"
                    !upright -> "CRASHED: Too tilted!"
                    else -> "CRASHED: Too fast!"
                } + " Tap to retry"
            }
        }
    }

    private fun getTerrainHeightAt(x: Float): Float {
        if (terrain.isEmpty()) return height.toFloat()
        val segWidth = width.toFloat() / (terrain.size - 1)
        val idx = (x / segWidth).toInt().coerceIn(0, terrain.size - 2)
        val t = (x - idx * segWidth) / segWidth
        return terrain[idx] * (1 - t) + terrain[idx + 1] * t
    }

    private fun drawGame() {
        val canvas: Canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawColor(Color.rgb(10, 12, 22))

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = Color.LTGRAY
            val segWidth = width.toFloat() / (terrain.size - 1)
            for (i in 0 until terrain.size - 1) {
                canvas.drawLine(i * segWidth, terrain[i], (i + 1) * segWidth, terrain[i + 1], paint)
            }

            paint.color = Color.GREEN
            paint.strokeWidth = 10f
            canvas.drawLine(padStartX, padY, padEndX, padY, paint)

            canvas.save()
            canvas.translate(landerX, landerY)
            canvas.rotate(angle)

            paint.color = Color.WHITE
            paint.strokeWidth = 4f
            canvas.drawRect(-18f, -20f, 18f, 12f, paint)
            canvas.drawLine(-18f, 12f, -26f, 28f, paint)
            canvas.drawLine(18f, 12f, 26f, 28f, paint)

            if (thrusting && fuel > 0f && state == 0) {
                paint.color = Color.rgb(255, 140, 0)
                paint.style = Paint.Style.FILL
                val flameLen = 28f + (Math.random() * 18f).toFloat()
                val path = Path().apply {
                    moveTo(-10f, 14f)
                    lineTo(10f, 14f)
                    lineTo(0f, 14f + flameLen)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            canvas.restore()

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = 40f
            canvas.drawText("FUEL: ${fuel.toInt()}%", 40f, 80f, paint)
            canvas.drawText("V-SPD: ${vy.toInt()}", 40f, 135f, paint)
            canvas.drawText("TILT: ${angle.toInt()}°", 40f, 190f, paint)

            paint.color = if (thrusting) Color.rgb(255, 87, 34) else Color.argb(180, 70, 90, 120)
            canvas.drawRoundRect(btnRect, 25f, 25f, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText("THRUST", btnRect.centerX(), btnRect.centerY() + 14f, paint)

            if (state != 0) {
                paint.color = if (state == 1) Color.GREEN else Color.RED
                paint.textSize = 46f
                canvas.drawText(statusMessage, width / 2f, height * 0.4f, paint)
            }
            paint.textAlign = Paint.Align.LEFT
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (state != 0 && event.action == MotionEvent.ACTION_DOWN) {
            resetGame(width, height)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> {
                var pressingBtn = false
                for (i in 0 until event.pointerCount) {
                    if (btnRect.contains(event.getX(i), event.getY(i))) {
                        pressingBtn = true
                    }
                }
                thrusting = pressingBtn
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                thrusting = false
            }
        }
        return true
    }

    fun resume() {
        running = true
        thread = Thread(this).apply { start() }
    }

    fun pause() {
        running = false
        thread?.join()
    }
}
