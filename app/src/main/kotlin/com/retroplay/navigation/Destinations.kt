package com.retroplay.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.retroplay.R
import kotlinx.serialization.Serializable
import com.retroplay.core.ui.R as UiR

@Serializable data object HomeRoute
@Serializable data object SearchRoute
/** Biblioteca: todos os jogos (com filtros) e os consoles. */
@Serializable data object LibraryRoute
@Serializable data object FavoritesRoute
@Serializable data object TransferRoute
@Serializable data object SettingsRoute
@Serializable data object MediaRoute

/** Loja "Baixar jogos" (dentro de Transferir jogos). */
@Serializable data object StoreRoute

/** Destinos do menu lateral, na ordem em que aparecem. */
enum class TopLevelDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    /** Tag estável para testes de UI. */
    val testTag: String,
) {
    HOME(HomeRoute, R.string.nav_home, UiR.drawable.ic_nav_home, "nav_home"),
    /** Jogar com amigos (sala no Wi-Fi). No celular fica no botão da Início. */
    NETPLAY(NetplayRoute(), R.string.np_play_with_friends, R.drawable.ic_ui_netplay, "nav_netplay"),
    SEARCH(SearchRoute, R.string.nav_search, UiR.drawable.ic_nav_search, "nav_search"),
    LIBRARY(LibraryRoute, R.string.nav_library, UiR.drawable.ic_nav_library, "nav_library"),
    FAVORITES(FavoritesRoute, R.string.nav_favorites, UiR.drawable.ic_nav_favorites, "nav_favorites"),
    MEDIA(MediaRoute, R.string.nav_media, UiR.drawable.ic_nav_media, "nav_media"),
    TRANSFER(TransferRoute, R.string.nav_transfer, UiR.drawable.ic_nav_transfer, "nav_transfer"),
    SETTINGS(SettingsRoute, R.string.nav_settings, UiR.drawable.ic_nav_settings, "nav_settings"),
}

/** Página de um console (lista de jogos e status do núcleo). */
@Serializable data class ConsoleDetailRoute(val systemId: String)

/** Detalhes de um jogo da biblioteca. */
@Serializable data class GameDetailsRoute(val gameId: Long)

/** Jogar com amigos: sala de um jogo (ou, com -1, procurar salas de qualquer jogo). */
@Serializable data class NetplayRoute(val gameId: Long = -1)

/** Configurações de um jogo (nível "jogo" da hierarquia). */
@Serializable data class GameSettingsRoute(val gameId: Long)
