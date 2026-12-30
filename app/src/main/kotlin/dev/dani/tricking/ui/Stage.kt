package dev.dani.tricking.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.Color
import dev.dani.tricking.Body
import dev.dani.tricking.Figure
import dev.dani.tricking.Outfit
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Where a figure is looked at from: how far [around] it and how far [up], in radians, and how many times closer than the whole of it. */
data class Look(val around: Float = .6f, val up: Float = .14f, val close: Float = 1f)

/** A figure at one moment, from one side, in the page's colours. */
class Scene(val figure: Figure, val outfit: Outfit, val time: Float, val look: Look, val dyes: List<Color>, val lines: Color, val behind: Color, /** Whether the camera goes up and down with it, and so stands closer. */ val along: Boolean = false)

/** Draws figures on a thread of its own, which all views share, so that the body is there at once for the next one. */
internal object Stage {
    private val handler by lazy { Handler(HandlerThread("3D", Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }
    private var gl: Drawing? = null

    /** Whether this worked, once more from the start if need be: Android may have taken the graphics away meanwhile. If it didn't, nothing is left of it. */
    private fun tried(work: (Drawing) -> Unit): Boolean {
        repeat(2) {
            try {
                work(gl ?: Drawing().also { gl = it })
                return true
            } catch (e: RuntimeException) {
                Log.w("Stage", e)
                gl?.end()
                gl = null
            }
        }
        return false
    }

    /** Does beforehand, without a view, what the first picture takes longest for: the shaders and, once it is read, the [body]. */
    suspend fun prepare(body: Body?) { withContext(handler.asCoroutineDispatcher()) { tried { it.prepare(body) } } }

    /** A place to draw on. [came] is told of the first picture of each figure, or that there will be none. */
    class Screen(private val texture: SurfaceTexture, private var width: Int, private var height: Int, private val came: (Figure, Boolean) -> Unit) {
        @Volatile private var scene: Scene? = null
        private var surface: EGLSurface? = null
        private var by: Drawing? = null // who made it
        private var drawn: Figure? = null
        private var given = false // up, because this phone can't
        private val draw = Runnable {
            val scene = scene ?: return@Runnable
            if (width == 0 || height == 0) return@Runnable // until it has a size
            if (!given && !shown(scene)) {
                given = true
                drawn = null // the page is told, also if there were pictures before
            }
            if (drawn !== scene.figure) came(scene.figure, !given)
            drawn = scene.figure
        }

        private fun shown(scene: Scene) = tried { gl ->
            if (by !== gl) leave()
            by = gl
            texture.setDefaultBufferSize(width * gl.finer, height * gl.finer)
            gl.draw(surface ?: gl.surface(texture).also { surface = it }, width * gl.finer, height * gl.finer, scene)
        }

        /** The next picture gets a new surface. */
        private fun leave() {
            surface?.let(::forget)
            surface = null
        }

        /** Only the last of those that wait is drawn. */
        fun show(scene: Scene) {
            this.scene = scene
            handler.removeCallbacks(draw)
            handler.post(draw)
        }

        fun size(width: Int, height: Int) {
            handler.post {
                this.width = width
                this.height = height
                leave() // or on some phones one more picture would be as large as before
            }
            scene?.let(::show)
        }

        fun end() {
            handler.removeCallbacks(draw)
            handler.post {
                leave()
                texture.release()
            }
        }
    }
}

private const val BONES = 128

private const val POINT = """#version 300 es
layout(std140) uniform Bones { vec4 row[${BONES * 3}]; };
uniform mat4 camera;
uniform float shadow;
uniform float line;
uniform float scale;
layout(location = 0) in vec3 at;
layout(location = 1) in vec3 normal;
layout(location = 2) in uvec4 holder;
layout(location = 3) in vec4 hold;
out vec3 place;
out vec3 facing;
out vec3 still;
void main() {
    vec4 a = vec4(0), b = vec4(0), c = vec4(0);
    for (int i = 0; i < 4; i++) {
        int k = int(holder[i]) * 3;
        a += row[k] * hold[i]; b += row[k + 1] * hold[i]; c += row[k + 2] * hold[i];
    }
    still = at * scale;
    vec4 p = vec4(still, 1);
    place = vec3(dot(a, p), dot(b, p), dot(c, p));
    facing = normalize(vec3(dot(a.xyz, normal), dot(b.xyz, normal), dot(c.xyz, normal)));
    place += facing * line;
    gl_Position = camera * vec4(place.x, shadow > 0. ? .002 : place.y, place.z, 1);
}"""

private const val SKIN = """#version 300 es
precision highp float;
uniform vec3 color;
uniform vec3 light;
uniform float shadow;
uniform float line;
uniform sampler2D print; // how much there is of each ink, in red and in green
uniform vec3 one;
uniform vec3 other;
uniform vec4 chest; // where the print is, and how large
in vec3 place;
in vec3 facing;
in vec3 still; // the place on the body as it was made
out vec4 shown;
void main() {
    if (shadow > 0.) { shown = vec4(0, 0, 0, shadow * clamp(1.15 - place.y * .42, .25, 1.)); return; }
    if (line > 0.) { shown = vec4(color, 1); return; }
    float lit = dot(normalize(facing), light);
    float soft = fwidth(lit) + .004;
    vec2 at = (still.xy - chest.xy) / chest.zw + .5;
    vec2 ink = texture(print, vec2(at.x, 1. - at.y)).rg * float(still.z > 0. && at == clamp(at, 0., 1.));
    vec3 dyed = color * (1. - ink.r - ink.g) + one * ink.r + other * ink.g;
    shown = vec4(dyed * (.66 + .34 * smoothstep(.16 - soft, .16 + soft, lit)), 1);
}"""

private const val FLOOR = """#version 300 es
uniform mat4 camera;
uniform vec3 middle;
layout(location = 0) in vec3 at;
out vec2 place;
void main() {
    place = middle.xz + at.xz * 7.;
    gl_Position = camera * vec4(place.x, 0, place.y, 1);
}"""

private const val LINES = """#version 300 es
precision highp float;
uniform vec3 middle;
uniform vec3 color;
in vec2 place;
out vec4 shown;
void main() {
    vec2 off = abs(fract(place - .5) - .5) / fwidth(place);
    float line = 1. - min(min(off.x, off.y), 1.);
    shown = vec4(color, line * (1. - smoothstep(1.2, 5.5, distance(place, middle.xz))));
}"""

private val display: EGLDisplay by lazy { EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY).also { check(EGL14.eglInitialize(it, IntArray(1), 0, IntArray(1), 0)) } }

private fun forget(surface: EGLSurface) {
    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    EGL14.eglDestroySurface(display, surface)
}

private class Drawing {
    private val smooth = config(4) // with smooth edges, if the phone has them
    private val config: EGLConfig = smooth ?: checkNotNull(config(0))
    val finer = if (smooth != null) 1 else 2 // or else drawn twice as large, which comes to the same
    private val context: EGLContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        .also { check(it != EGL14.EGL_NO_CONTEXT) }

    private lateinit var skin: Program
    private lateinit var floor: Program
    private var bones = 0
    private var ground = 0
    private var body: Body? = null
    private var mesh = 0
    private var print = 0
    private val rows = FloatArray(BONES * 12)
    private val rowsOut = floats(rows.size)

    private fun config(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_STENCIL_SIZE, 8, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
        return found[0].takeIf { count[0] > 0 } // where there is none, Android may leave anything
    }

    fun surface(texture: SurfaceTexture): EGLSurface =
        EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != EGL14.EGL_NO_SURFACE) }

    fun end() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroyContext(display, context)
    }

    /** Gets ready what is still missing, on a surface of one point that nobody sees. A phone that has none waits for the first picture. */
    fun prepare(body: Body?) {
        if (::skin.isInitialized && (body == null || body === this.body)) return
        val unseen = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (unseen != EGL14.EGL_NO_SURFACE) try { begin(unseen, body) } finally { forget(unseen) }
    }

    private fun begin(surface: EGLSurface, new: Body?) {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "no graphics: ${EGL14.eglGetError()}" }
        if (!::skin.isInitialized) start()
        if (new != null && new !== body) load(new)
    }

    fun draw(surface: EGLSurface, width: Int, height: Int, scene: Scene) {
        begin(surface, scene.figure.body)
        EGL14.eglSwapInterval(display, 0) // a view that is out of sight must not hold up the others
        val middle = scene.figure.middle(scene.time)
        val (camera, light) = camera(scene.look, scene.figure, middle, width.toFloat() / height, scene.along)

        GL.glViewport(0, 0, width, height)
        scene.behind.run { GL.glClearColor(red, green, blue, 1f) }
        GL.glDepthMask(true)
        GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT or GL.GL_STENCIL_BUFFER_BIT)

        GL.glEnable(GL.GL_BLEND)
        GL.glDepthMask(false)
        GL.glUseProgram(floor.id)
        GL.glUniformMatrix4fv(floor["camera"], 1, false, camera, 0)
        GL.glUniform3f(floor["middle"], middle[0], 0f, middle[2])
        color(floor, scene.lines)
        GL.glBindVertexArray(ground)
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)

        scene.figure.pose(scene.time, rows)
        rowsOut.position(0)
        rowsOut.put(rows).position(0)
        GL.glBindBuffer(GL.GL_UNIFORM_BUFFER, bones)
        GL.glBufferSubData(GL.GL_UNIFORM_BUFFER, 0, rows.size * 4, rowsOut)
        GL.glUseProgram(skin.id)
        GL.glUniformMatrix4fv(skin["camera"], 1, false, camera, 0)
        GL.glUniform3fv(skin["light"], 1, light, 0)
        val body = scene.figure.body
        val inks = INKS.getOrNull(scene.outfit.cloth - 1)
        if (body.print == null || inks == null) GL.glUniform4f(skin["chest"], 9f, 9f, 1f, 1f) // nowhere on it
        else {
            GL.glUniform4f(skin["chest"], 0f, CHEST, PRINT * body.print.width / body.print.height, PRINT)
            color(skin, inks.first, "one")
            color(skin, inks.second, "other")
        }
        GL.glBindTexture(GL.GL_TEXTURE_2D, print)
        GL.glBindVertexArray(mesh)
        fun pieces(dye: (Int) -> Color?) = scene.outfit.pieces.forEachIndexed { k, piece ->
            dye(scene.outfit.colors[k])?.let { color(skin, it) }
            GL.glDrawElements(GL.GL_TRIANGLES, body.counts[piece], if (body.corner == 2) GL.GL_UNSIGNED_SHORT else GL.GL_UNSIGNED_INT, body.starts[piece] * body.corner)
        }

        // Its shadow, straight under it, shows how high it is. The stencil keeps it as dark where two limbs lie over each other.
        GL.glEnable(GL.GL_STENCIL_TEST)
        GL.glStencilFunc(GL.GL_EQUAL, 0, 0xFF)
        GL.glStencilOp(GL.GL_KEEP, GL.GL_KEEP, GL.GL_INCR)
        GL.glUniform1f(skin["shadow"], .3f)
        GL.glUniform1f(skin["line"], 0f)
        pieces { null }
        GL.glDisable(GL.GL_STENCIL_TEST)

        GL.glDisable(GL.GL_BLEND)
        GL.glDepthMask(true)
        GL.glUniform1f(skin["shadow"], 0f)
        pieces { scene.dyes[it] }

        // The line around it: the inside of a body that is a little larger.
        GL.glEnable(GL.GL_CULL_FACE)
        GL.glCullFace(GL.GL_FRONT)
        GL.glUniform1f(skin["line"], LINE)
        pieces { scene.dyes.last() }
        GL.glDisable(GL.GL_CULL_FACE)
        GL.glBindVertexArray(0)
        check(EGL14.eglSwapBuffers(display, surface)) { "nothing shown: ${EGL14.eglGetError()}" }
    }

    private fun start() {
        floor = Program(FLOOR, LINES)
        GL.glEnable(GL.GL_DEPTH_TEST)
        GL.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE_MINUS_SRC_ALPHA)
        bones = buffer(GL.GL_UNIFORM_BUFFER, rowsOut, rows.size * 4, GL.GL_DYNAMIC_DRAW)
        GL.glBindBufferBase(GL.GL_UNIFORM_BUFFER, 0, bones)
        ground = arrays()
        val corners = floatArrayOf(-1f, 0f, -1f, 1f, 0f, -1f, -1f, 0f, 1f, 1f, 0f, 1f)
        buffer(GL.GL_ARRAY_BUFFER, floats(12).put(corners).also { it.position(0) }, 48, GL.GL_STATIC_DRAW)
        GL.glEnableVertexAttribArray(0)
        GL.glVertexAttribPointer(0, 3, GL.GL_FLOAT, false, 0, 0)
        skin = Program(POINT, SKIN).also { GL.glUniformBlockBinding(it.id, GL.glGetUniformBlockIndex(it.id, "Bones"), 0) }
    }

    private fun load(new: Body) {
        check(new.bones <= BONES)
        if (mesh != 0) GL.glDeleteVertexArrays(1, intArrayOf(mesh), 0)
        mesh = arrays()
        buffer(GL.GL_ARRAY_BUFFER, new.places, new.points * 6, GL.GL_STATIC_DRAW)
        GL.glVertexAttribPointer(0, 3, GL.GL_SHORT, false, 0, 0)
        buffer(GL.GL_ARRAY_BUFFER, new.outside, new.points * 4, GL.GL_STATIC_DRAW)
        GL.glVertexAttribPointer(1, 3, GL.GL_BYTE, true, 4, 0)
        buffer(GL.GL_ARRAY_BUFFER, new.holders, new.points * 4, GL.GL_STATIC_DRAW)
        GL.glVertexAttribIPointer(2, 4, GL.GL_UNSIGNED_BYTE, 0, 0)
        buffer(GL.GL_ARRAY_BUFFER, new.holds, new.points * 4, GL.GL_STATIC_DRAW)
        GL.glVertexAttribPointer(3, 4, GL.GL_UNSIGNED_BYTE, true, 0, 0)
        for (k in 0..3) GL.glEnableVertexAttribArray(k)
        buffer(GL.GL_ELEMENT_ARRAY_BUFFER, new.faces, new.faces.capacity() * new.corner, GL.GL_STATIC_DRAW)
        GL.glUseProgram(skin.id)
        GL.glUniform1f(skin["scale"], new.scale)
        GL.glDeleteTextures(1, intArrayOf(print), 0)
        print = new.print?.let(::picture) ?: 0
        check(GL.glGetError() != GL.GL_OUT_OF_MEMORY) { "no room for the body" }
        body = new
    }

    /** How many bytes a corner of its faces takes. */
    private val Body.corner get() = if (faces is ShortBuffer) 2 else 4

    private fun arrays() = IntArray(1).also { GL.glGenVertexArrays(1, it, 0) }[0].also(GL::glBindVertexArray)

    private fun buffer(kind: Int, data: Buffer, size: Int, use: Int) = IntArray(1).also { GL.glGenBuffers(1, it, 0) }[0].also {
        GL.glBindBuffer(kind, it)
        GL.glBufferData(kind, size, data, use)
    }

    private fun picture(from: Bitmap) = IntArray(1).also { GL.glGenTextures(1, it, 0) }[0].also {
        GL.glBindTexture(GL.GL_TEXTURE_2D, it)
        GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, from, 0)
        GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR_MIPMAP_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
    }

    private fun color(program: Program, color: Color, name: String = "color") = GL.glUniform3f(program[name], color.red, color.green, color.blue)
}

private class Program(points: String, colors: String) {
    val id = GL.glCreateProgram()
    private val places = HashMap<String, Int>()

    init {
        for ((kind, text) in listOf(GL.GL_VERTEX_SHADER to points, GL.GL_FRAGMENT_SHADER to colors)) {
            val shader = GL.glCreateShader(kind)
            GL.glShaderSource(shader, text)
            GL.glCompileShader(shader)
            val fine = IntArray(1).also { GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, it, 0) }[0] != 0
            check(fine) { GL.glGetShaderInfoLog(shader) }
            GL.glAttachShader(id, shader)
        }
        GL.glLinkProgram(id)
        check(IntArray(1).also { GL.glGetProgramiv(id, GL.GL_LINK_STATUS, it, 0) }[0] != 0) { GL.glGetProgramInfoLog(id) }
    }

    /** Where it keeps what it is told under this [name]. */
    operator fun get(name: String) = places.getOrPut(name) { GL.glGetUniformLocation(id, name) }
}

internal const val OPEN = .56f // radians from the top of the picture to its bottom
private const val TALL = 2.35f // metres that fit into it at least
private const val LINE = .0055f // how thick the line around the body is, in metres
private const val CHEST = 1.275f // how high the middle of the print is on it
private const val PRINT = .235f // and how tall
private val INKS = listOf(Color(0xFF1D1C1A) to Color(0xFF067E86), Color.White to Color(0xFF067E86), Color.White to Color.White) // of the print on light, dark and bright cloth

/** From how far away a [figure] stays in the picture all the time, with a little room to spare, whichever side it is looked at from. The [shape] is the picture's width by its height. A camera that goes [along] up and down with it can be closer. */
internal fun farEnough(figure: Figure, shape: Float, along: Boolean = false) =
    max(TALL / 2 / tan(OPEN / 2), 1.05f * max(figure.wide / shape / tan(OPEN / 2), (if (along) figure.span else figure.reach) / sin(OPEN / 2)))

/** The camera, and the way to a light over its shoulder. */
private fun camera(look: Look, figure: Figure, middle: FloatArray, shape: Float, along: Boolean): Pair<FloatArray, FloatArray> {
    val far = farEnough(figure, shape, along) / look.close
    val follow = if (along) 1f else (look.close - 1).coerceIn(0f, 1f) // from close by it always goes up and down with the hips
    val at = floatArrayOf(middle[0], figure.height * (1 - follow) + middle[1] * follow, middle[2])
    val out = floatArrayOf(cos(look.up) * sin(look.around), sin(look.up), cos(look.up) * cos(look.around))
    val eye = FloatArray(3) { at[it] + out[it] * far }
    // Straight from above, up is still the way the camera came.
    val up = floatArrayOf(-sin(look.up) * sin(look.around), cos(look.up), -sin(look.up) * cos(look.around))
    val right = floatArrayOf(cos(look.around), 0f, -sin(look.around))
    val view = FloatArray(16).also { Matrix.setLookAtM(it, 0, eye[0], eye[1], eye[2], at[0], at[1], at[2], up[0], up[1], up[2]) }
    val lens = FloatArray(16).also { Matrix.perspectiveM(it, 0, Math.toDegrees(OPEN.toDouble()).toFloat(), shape, far * .05f, far + 20) }
    val light = FloatArray(3) { out[it] * .62f + up[it] * .62f - right[it] * .48f }
    val length = sqrt(light.sumOf { (it * it).toDouble() }).toFloat()
    return Pair(FloatArray(16).also { Matrix.multiplyMM(it, 0, lens, 0, view, 0) }, FloatArray(3) { light[it] / length })
}

private fun floats(size: Int): FloatBuffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
