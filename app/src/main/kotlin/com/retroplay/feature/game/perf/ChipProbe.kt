package com.retroplay.feature.game.perf

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import com.retroplay.domain.settings.ChipInfo

/**
 * Lê as peças do aparelho para a configuração automática do PS2: o nome da placa de vídeo
 * (pelo OpenGL ES, num contexto invisível de 1x1), a memória e os núcleos do processador.
 * O nome fica guardado por versão do sistema (só muda com atualização do Android).
 */
object ChipProbe {
    private const val PREFS = "chip_probe"

    fun read(context: Context): ChipInfo {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "gpu:" + Build.FINGERPRINT
        val gpu = prefs.getString(key, null) ?: glRenderer().orEmpty().also { if (it.isNotEmpty()) prefs.edit().putString(key, it).apply() }
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        return ChipInfo(gpu, mem.totalMem / (1024 * 1024), Runtime.getRuntime().availableProcessors())
    }

    /** GL_RENDERER num contexto EGL de 1x1 (fora da tela); null se falhar. */
    private fun glRenderer(): String? = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return@runCatching null
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0) return@runCatching null
            val ctx = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            try {
                EGL14.eglMakeCurrent(display, surface, surface, ctx)
                GLES20.glGetString(GLES20.GL_RENDERER)
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, ctx)
            }
        } finally {
            EGL14.eglTerminate(display)
        }
    }.getOrNull()
}
