package com.example.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.util.Log
import android.view.TextureView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.model.ButlerCoreState
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ImperialGold
import com.example.ui.theme.WarmAmberGold
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val TAG = "JarvisParticleOrb"
private const val FLOATS_PER_VERTEX = 5 // x, y, z, seed, layer (0=core, 1=shell, 2=halo)

@Composable
fun JarvisParticleOrb(
    coreState: ButlerCoreState,
    audioLevel: Float,
    orbSize: Dp = 264.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val isPreviewOrRobolectric = LocalInspectionMode.current || isRobolectricEnvironment()

    val smoothAudio by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 360f),
        label = "jarvisAudio"
    )

    val ambientGlowAlpha by animateFloatAsState(
        targetValue = when (coreState) {
            ButlerCoreState.SPEAKING -> 0.42f + smoothAudio * 0.25f
            ButlerCoreState.EXECUTING -> 0.40f
            ButlerCoreState.THINKING -> 0.34f
            ButlerCoreState.LISTENING -> 0.30f + smoothAudio * 0.20f
            ButlerCoreState.ALARM_ACTIVE -> 0.44f
            ButlerCoreState.WAKE_WORD_ARMED, ButlerCoreState.IDLE -> 0.20f
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "jarvisHalo"
    )

    Box(
        modifier = modifier
            .size(orbSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .testTag("aurel_core_orb"),
        contentAlignment = Alignment.Center
    ) {
        // Volumetric Champagne-Gold Atmospheric Radial Halo
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ChampagneBright.copy(alpha = ambientGlowAlpha * 0.48f),
                        WarmAmberGold.copy(alpha = ambientGlowAlpha * 0.30f),
                        ImperialGold.copy(alpha = ambientGlowAlpha * 0.12f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = c
            )
        }

        if (isPreviewOrRobolectric) {
            JarvisOrbCanvasFallback(
                coreState = coreState,
                audioLevel = smoothAudio,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val stateHolder = remember { OrbShaderUniformTarget() }
            SideEffect {
                stateHolder.updateTarget(coreState, smoothAudio, density)
            }

            val viewRef = remember { arrayOfNulls<JarvisGlTextureView>(1) }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                viewRef[0]?.setRenderPaused(false)
            }
            LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
                viewRef[0]?.setRenderPaused(true)
            }

            AndroidView(
                factory = { ctx ->
                    JarvisGlTextureView(ctx, stateHolder).also { view ->
                        viewRef[0] = view
                    }
                },
                update = { view ->
                    viewRef[0] = view
                },
                modifier = Modifier.fillMaxSize()
            )

            DisposableEffect(Unit) {
                onDispose {
                    viewRef[0]?.shutdown()
                    viewRef[0] = null
                }
            }
        }
    }
}

private fun isRobolectricEnvironment(): Boolean =
    Build.FINGERPRINT.contains("robolectric", ignoreCase = true) ||
        Build.PRODUCT.contains("robolectric", ignoreCase = true)

private class OrbShaderUniformTarget {
    @Volatile var audioTarget = 0f
    @Volatile var listenTarget = 0f
    @Volatile var thinkTarget = 0f
    @Volatile var speakTarget = 0f
    @Volatile var executeTarget = 0f
    @Volatile var density = 2.5f
    @Volatile var isActiveState = false

    fun updateTarget(state: ButlerCoreState, audio: Float, pixelDensity: Float) {
        audioTarget = audio
        density = pixelDensity.coerceIn(1.5f, 4.5f)
        listenTarget = if (state == ButlerCoreState.LISTENING || state == ButlerCoreState.WAKE_WORD_ARMED) 1f else 0f
        thinkTarget = if (state == ButlerCoreState.THINKING) 1f else 0f
        speakTarget = if (state == ButlerCoreState.SPEAKING || state == ButlerCoreState.ALARM_ACTIVE) 1f else 0f
        executeTarget = if (state == ButlerCoreState.EXECUTING) 1f else 0f
        isActiveState = state != ButlerCoreState.IDLE
    }
}

private class JarvisGlTextureView(
    context: Context,
    private val uniformTarget: OrbShaderUniformTarget
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderThread: JarvisGlThread? = null
    private val paused = AtomicBoolean(false)

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun setRenderPaused(pause: Boolean) {
        paused.set(pause)
        renderThread?.setPaused(pause)
    }

    fun shutdown() {
        renderThread?.requestStop()
        renderThread = null
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.requestStop()
        val thread = JarvisGlThread(surface, width, height, uniformTarget).apply {
            setPaused(paused.get())
            start()
        }
        renderThread = thread
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.updateViewport(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        renderThread?.requestStop()
        renderThread = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}

private class JarvisGlThread(
    private val surfaceTexture: SurfaceTexture,
    initialWidth: Int,
    initialHeight: Int,
    private val targets: OrbShaderUniformTarget
) : Thread("JarvisOrbGL") {

    private val running = AtomicBoolean(true)
    private val paused = AtomicBoolean(false)
    private val pauseLock = ReentrantLock()
    private val resumeCondition = pauseLock.newCondition()

    @Volatile private var viewportWidth = initialWidth
    @Volatile private var viewportHeight = initialHeight
    @Volatile private var viewportDirty = true

    fun updateViewport(w: Int, h: Int) {
        viewportWidth = w.coerceAtLeast(1)
        viewportHeight = h.coerceAtLeast(1)
        viewportDirty = true
    }

    fun setPaused(shouldPause: Boolean) {
        paused.set(shouldPause)
        if (!shouldPause) {
            pauseLock.lock()
            try {
                resumeCondition.signalAll()
            } finally {
                pauseLock.unlock()
            }
        }
    }

    fun requestStop() {
        running.set(false)
        pauseLock.lock()
        try {
            resumeCondition.signalAll()
        } finally {
            pauseLock.unlock()
        }
    }

    override fun run() {
        val egl = EGL10::class.java.cast(javax.microedition.khronos.egl.EGLContext.getEGL()) ?: return
        var display: EGLDisplay = EGL10.EGL_NO_DISPLAY
        var context: EGLContext = EGL10.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL10.EGL_NO_SURFACE

        try {
            display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
            if (display == EGL10.EGL_NO_DISPLAY) return
            val version = IntArray(2)
            if (!egl.eglInitialize(display, version)) return

            val attribList = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 0,
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            if (!egl.eglChooseConfig(display, attribList, configs, 1, numConfig) || numConfig[0] <= 0) return
            val config = configs[0] ?: return

            val contextAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE) // EGL_CONTEXT_CLIENT_VERSION = 2
            context = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, contextAttribs)
            if (context == EGL10.EGL_NO_CONTEXT) return

            surface = egl.eglCreateWindowSurface(display, config, surfaceTexture, null)
            if (surface == EGL10.EGL_NO_SURFACE) return

            if (!egl.eglMakeCurrent(display, surface, surface, context)) return

            val renderer = JarvisParticleRenderer()
            if (!renderer.init()) return

            var lastNs = System.nanoTime()
            while (running.get()) {
                if (paused.get()) {
                    pauseLock.lock()
                    try {
                        while (paused.get() && running.get()) {
                            resumeCondition.await(250L, TimeUnit.MILLISECONDS)
                        }
                    } finally {
                        pauseLock.unlock()
                    }
                    lastNs = System.nanoTime()
                    continue
                }

                if (viewportDirty) {
                    viewportDirty = false
                    renderer.onViewportChanged(viewportWidth, viewportHeight)
                }

                val nowNs = System.nanoTime()
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs

                renderer.drawFrame(dt, targets)
                egl.eglSwapBuffers(display, surface)

                // Battery-friendly pacing: ~60fps when active, ~33fps when idle
                val targetSleepMs = if (targets.isActiveState) 14L else 26L
                val elapsedMs = (System.nanoTime() - nowNs) / 1_000_000L
                val sleepMs = targetSleepMs - elapsedMs
                if (sleepMs > 1L) {
                    sleep(sleepMs)
                }
            }
            renderer.release()
        } catch (t: Throwable) {
            Log.w(TAG, "GL particle thread ended gracefully", t)
        } finally {
            if (display != EGL10.EGL_NO_DISPLAY) {
                egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                if (surface != EGL10.EGL_NO_SURFACE) egl.eglDestroySurface(display, surface)
                if (context != EGL10.EGL_NO_CONTEXT) egl.eglDestroyContext(display, context)
                egl.eglTerminate(display)
            }
        }
    }
}

private class JarvisParticleRenderer {

    private var program = 0
    private var vboId = 0
    private var particleCount = 0

    private var aPositionLoc = -1
    private var aMetaLoc = -1
    private var uMvpMatrixLoc = -1
    private var uTimeLoc = -1
    private var uAudioLoc = -1
    private var uListenLoc = -1
    private var uThinkLoc = -1
    private var uSpeakLoc = -1
    private var uExecuteLoc = -1
    private var uDensityLoc = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var elapsedTime = 0f
    private var curAudio = 0f
    private var curListen = 0f
    private var curThink = 0f
    private var curSpeak = 0f
    private var curExecute = 0f

    fun init(): Boolean {
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        if (program == 0) return false

        aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        aMetaLoc = GLES20.glGetAttribLocation(program, "aMeta")
        uMvpMatrixLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix")
        uTimeLoc = GLES20.glGetUniformLocation(program, "uTime")
        uAudioLoc = GLES20.glGetUniformLocation(program, "uAudio")
        uListenLoc = GLES20.glGetUniformLocation(program, "uListen")
        uThinkLoc = GLES20.glGetUniformLocation(program, "uThink")
        uSpeakLoc = GLES20.glGetUniformLocation(program, "uSpeak")
        uExecuteLoc = GLES20.glGetUniformLocation(program, "uExecute")
        uDensityLoc = GLES20.glGetUniformLocation(program, "uDensity")

        val buffer = buildFibonacciParticleCloud()
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        vboId = buffers[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            buffer.capacity() * 4,
            buffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glClearColor(0f, 0f, 0f, 0f)

        Matrix.setLookAtM(viewMatrix, 0, 0f, 0f, 2.75f, 0f, 0f, 0f, 0f, 1f, 0f)
        return true
    }

    fun onViewportChanged(width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 40f, aspect, 0.5f, 12f)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
    }

    fun drawFrame(dt: Float, targets: OrbShaderUniformTarget) {
        val lerpRate = (dt * 6.5f).coerceIn(0.02f, 0.5f)
        curAudio += (targets.audioTarget - curAudio) * (dt * 12f).coerceIn(0.05f, 0.7f)
        curListen += (targets.listenTarget - curListen) * lerpRate
        curThink += (targets.thinkTarget - curThink) * lerpRate
        curSpeak += (targets.speakTarget - curSpeak) * lerpRate
        curExecute += (targets.executeTarget - curExecute) * lerpRate

        val speedScale = 1f + curThink * 1.45f + curSpeak * 0.75f + curExecute * 1.65f + curListen * 0.4f
        elapsedTime += dt * speedScale

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(uTimeLoc, elapsedTime)
        GLES20.glUniform1f(uAudioLoc, curAudio)
        GLES20.glUniform1f(uListenLoc, curListen)
        GLES20.glUniform1f(uThinkLoc, curThink)
        GLES20.glUniform1f(uSpeakLoc, curSpeak)
        GLES20.glUniform1f(uExecuteLoc, curExecute)
        GLES20.glUniform1f(uDensityLoc, targets.density)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        val strideBytes = FLOATS_PER_VERTEX * 4
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 3, GLES20.GL_FLOAT, false, strideBytes, 0)
        GLES20.glEnableVertexAttribArray(aMetaLoc)
        GLES20.glVertexAttribPointer(aMetaLoc, 2, GLES20.GL_FLOAT, false, strideBytes, 3 * 4)

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, particleCount)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aMetaLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (vboId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }

    private fun buildFibonacciParticleCloud(): FloatBuffer {
        val shellCount = 2900
        val coreCount = 520
        val haloCount = 380
        particleCount = shellCount + coreCount + haloCount

        val data = FloatArray(particleCount * FLOATS_PER_VERTEX)
        val rng = Random(2026L)
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        var idx = 0

        // 1. Primary 3D Golden Shell (Fibonacci spiral + subtle radial strata)
        for (i in 0 until shellCount) {
            val yNorm = 1.0 - (i.toDouble() / (shellCount - 1)) * 2.0
            val ringRadius = sqrt((1.0 - yNorm * yNorm).coerceAtLeast(0.0))
            val theta = goldenAngle * i + (rng.nextDouble() - 0.5) * 0.08
            val r = 0.65f + rng.nextFloat() * 0.08f
            data[idx++] = (cos(theta) * ringRadius * r).toFloat()
            data[idx++] = (yNorm * r).toFloat()
            data[idx++] = (sin(theta) * ringRadius * r).toFloat()
            data[idx++] = rng.nextFloat()
            data[idx++] = 1.0f
        }

        // 2. Inner Volumetric Champagne Core
        for (i in 0 until coreCount) {
            val u = rng.nextDouble() * 2.0 - 1.0
            val phi = rng.nextDouble() * 2.0 * PI
            val sinTheta = sqrt((1.0 - u * u).coerceAtLeast(0.0))
            val r = (0.16 + 0.44 * Math.cbrt(rng.nextDouble())).toFloat()
            data[idx++] = (sinTheta * cos(phi) * r).toFloat()
            data[idx++] = (u * r).toFloat()
            data[idx++] = (sinTheta * sin(phi) * r).toFloat()
            data[idx++] = rng.nextFloat()
            data[idx++] = 0.0f
        }

        // 3. Ambient Floating Gold Dust Motes
        for (i in 0 until haloCount) {
            val u = rng.nextDouble() * 2.0 - 1.0
            val phi = rng.nextDouble() * 2.0 * PI
            val theta = acos(u)
            val r = (0.78f + rng.nextFloat() * 0.36f)
            data[idx++] = (sin(theta) * cos(phi) * r).toFloat()
            data[idx++] = (cos(theta) * r).toFloat()
            data[idx++] = (sin(theta) * sin(phi) * r).toFloat()
            data[idx++] = rng.nextFloat()
            data[idx++] = 2.0f
        }

        return ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    private fun buildProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform float uTime;
            uniform float uAudio;
            uniform float uListen;
            uniform float uThink;
            uniform float uSpeak;
            uniform float uExecute;
            uniform float uDensity;

            attribute vec3 aPosition;
            attribute vec2 aMeta;

            varying float vGlowMix;
            varying float vAlpha;

            void main() {
                float seed = aMeta.x;
                float layer = aMeta.y;
                vec3 p = aPosition;

                // Continuous organic 3D rotation
                float rotY = uTime * (0.24 + uThink * 0.35 + uExecute * 0.42);
                float rotX = sin(uTime * 0.35) * 0.22 + uExecute * 0.18;

                float cy = cos(rotY);
                float sy = sin(rotY);
                p = vec3(p.x * cy + p.z * sy, p.y, -p.x * sy + p.z * cy);

                float cx = cos(rotX);
                float sx = sin(rotX);
                p = vec3(p.x, p.y * cx - p.z * sx, p.y * sx + p.z * cx);

                vec3 dir = normalize(p + vec3(0.0001));

                // Multi-layered harmonic cloud turbulence matching JARVIS particle sphere
                float n1 = sin(p.x * 4.2 + uTime * 1.15) * cos(p.y * 4.0 - uTime * 0.95);
                float n2 = sin(p.z * 5.3 + uTime * 1.45 + seed * 3.1415);
                float harmonic = n1 * 0.65 + n2 * 0.35;

                // Idle breathing + Thinking contract/expand + Speaking voice peaks + Executing burst
                float idleBreath = sin(uTime * 1.4 + seed * 2.0) * 0.025;
                float listenRipple = uListen * (0.045 + uAudio * 0.11) * sin(p.y * 8.0 - uTime * 4.2);
                float thinkPulse = uThink * (sin(uTime * 3.2) * 0.075 + harmonic * 0.065);
                float speakWave = uSpeak * (0.04 + uAudio * 0.16) * (0.5 + 0.5 * harmonic);
                float execBurst = uExecute * sin(uTime * 4.0 + seed * 6.283) * 0.12;

                float baseAmp = (layer > 1.5) ? 0.10 : 0.055;
                float disp = harmonic * baseAmp + idleBreath + listenRipple + thinkPulse + speakWave + execBurst;

                // Halo motes drift gently; shell morphs smoothly
                if (layer > 1.5) {
                    p += dir * (disp * 1.4 + uExecute * 0.10);
                } else {
                    p += dir * disp;
                }

                // Overall scale modulation during active states
                float stateScale = 1.0 + uSpeak * (0.04 + uAudio * 0.06) + uThink * sin(uTime * 3.0) * 0.04 + uExecute * 0.07;
                p *= stateScale;

                vec4 clipPos = uMvpMatrix * vec4(p, 1.0);
                gl_Position = clipPos;

                float depthFactor = clamp(2.4 / max(clipPos.w, 0.8), 0.55, 1.55);
                float basePoint = (layer < 0.5) ? 3.2 : ((layer < 1.5) ? 2.55 : 2.1);
                float stateSizeBoost = 1.0 + uSpeak * (0.28 + uAudio * 0.45) + uListen * (0.15 + uAudio * 0.25) + uExecute * 0.32;
                gl_PointSize = basePoint * uDensity * depthFactor * stateSizeBoost * (0.85 + seed * 0.35);

                float frontFade = clamp((p.z + 1.1) * 0.55, 0.25, 1.0);
                vGlowMix = clamp(0.28 + harmonic * 0.35 + uSpeak * 0.32 + uExecute * 0.28 + (1.0 - layer * 0.35) * 0.25, 0.0, 1.0);
                float layerAlpha = (layer > 1.5) ? (0.36 + uExecute * 0.28) : ((layer < 0.5) ? 0.65 : 0.82);
                vAlpha = layerAlpha * frontFade * (0.78 + uSpeak * 0.25 + uListen * uAudio * 0.25);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying float vGlowMix;
            varying float vAlpha;

            void main() {
                vec2 uv = gl_PointCoord - vec2(0.5);
                float dist = length(uv);
                if (dist > 0.5) discard;

                float softGlow = exp(-dist * dist * 13.0);
                float coreSpot = exp(-dist * dist * 34.0);

                vec3 amberGold = vec3(0.79, 0.54, 0.18);
                vec3 champagne = vec3(0.96, 0.84, 0.54);
                vec3 ivoryCore = vec3(1.0, 0.96, 0.84);

                vec3 col = mix(amberGold, champagne, vGlowMix);
                col = mix(col, ivoryCore, coreSpot * 0.72);

                float alpha = clamp((softGlow * 0.85 + coreSpot * 0.45) * vAlpha, 0.0, 1.0);
                gl_FragColor = vec4(col, alpha);
            }
        """
    }
}

@Composable
private fun JarvisOrbCanvasFallback(
    coreState: ButlerCoreState,
    audioLevel: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "jarvisFallback")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (coreState) {
                    ButlerCoreState.THINKING, ButlerCoreState.EXECUTING -> 3500
                    ButlerCoreState.SPEAKING -> 5000
                    else -> 11000
                },
                easing = LinearEasing
            )
        ),
        label = "fallbackPhase"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fallbackPulse"
    )

    val points = remember {
        val rng = Random(2026L)
        List(420) { i ->
            val u = 1.0 - (i.toDouble() / 419.0) * 2.0
            val rRing = sqrt((1.0 - u * u).coerceAtLeast(0.0))
            val phi = i * 2.3999632 + rng.nextDouble() * 0.1
            val r = if (i % 7 == 0) 0.72f + rng.nextFloat() * 0.25f else 0.54f + rng.nextFloat() * 0.12f
            Triple(
                (rRing * cos(phi) * r).toFloat(),
                (u * r).toFloat(),
                (rRing * sin(phi) * r).toFloat()
            )
        }
    }

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radiusScale = size.minDimension * 0.45f * (pulse + audioLevel * 0.12f)
        val cPhase = cos(phase)
        val sPhase = sin(phase)

        points.forEachIndexed { idx, (px, py, pz) ->
            val rx = px * cPhase + pz * sPhase
            val rz = -px * sPhase + pz * cPhase
            val x = cx + rx * radiusScale
            val y = cy + py * radiusScale
            val depthAlpha = ((rz + 1f) * 0.45f + 0.15f).coerceIn(0.15f, 0.95f)
            val color = if (idx % 4 == 0) ChampagneBright else if (idx % 2 == 0) ChampagneGold else WarmAmberGold
            drawCircle(
                color = color.copy(alpha = depthAlpha),
                radius = (1.6f + depthAlpha * 1.8f).dp.toPx() * 0.45f,
                center = Offset(x, y)
            )
        }
    }
}
