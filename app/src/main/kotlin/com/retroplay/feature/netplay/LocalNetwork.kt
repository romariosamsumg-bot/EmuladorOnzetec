package com.retroplay.feature.netplay

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Android 17 (API 37) bloqueia por padrão a conversa com outros aparelhos do Wi-Fi para apps que
 * miram o Android 17: sem esta permissão, conexões TCP ficam esperando e UDP (o anúncio da sala)
 * falha. Ela é pedida na tela Jogar com amigos. Antes do Android 17, não existe e já vale.
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val ANDROID_17 = 37

    val needed: Boolean get() = Build.VERSION.SDK_INT >= ANDROID_17

    fun granted(context: Context): Boolean =
        !needed || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
}
