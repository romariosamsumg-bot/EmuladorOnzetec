package com.retroplay.fakes

/**
 * Robolectric (gráficos nativos): a primeira operação nativa com buffers do java.nio carrega as
 * classes java/nio/... dentro do código nativo. Se ela acontece numa thread de fundo (ex.: a Coil
 * decodificando uma capa) e essa carga é cancelada, o processo de teste aborta com
 * "Class not found: java/nio/FloatBuffer". Fazendo uma vez na thread principal, antes da tela,
 * as classes ficam carregadas para todas as threads.
 */
object NativeGraphicsWarmup {
    @Volatile private var done = false

    fun ensure() {
        if (done) return
        done = true
        runCatching {
            val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsToBuffer(java.nio.ByteBuffer.allocate(4))
            bitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.allocate(4))
            bitmap.recycle()
        }
    }
}
