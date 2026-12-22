/*
 * Onzetec Games: conquistas do RetroAchievements (rcheevos). Ponte fina para o código nativo.
 *
 * O ouvinte é chamado de outras linhas (a do jogo, a do HTTP) e com o motor travado: ele nunca pode
 * esperar por nada nem chamar o Cheevos de volta na mesma linha; só repassa (Handler, fila, enqueue).
 */

package com.swordfish.libretrodroid;

import java.nio.charset.StandardCharsets;

public final class Cheevos {

    static {
        System.loadLibrary("libretrodroid");
    }

    private Cheevos() {}

    public interface Listener {
        /** Faça o pedido HTTP sem bloquear e devolva com {@link #serverResponse}. */
        void onServerCall(long id, String url, String postData, String contentType);
        void onEvent(int type, int id, String title, String description, int points, String imageUrl, String extra);
        void onLogin(int result, String error);
        void onGameLoaded(int result, String error);
    }

    // Tipos de aviso (rc_client_event_t).
    public static final int EVENT_ACHIEVEMENT_TRIGGERED = 1;
    public static final int EVENT_LEADERBOARD_STARTED = 2;
    public static final int EVENT_LEADERBOARD_FAILED = 3;
    public static final int EVENT_LEADERBOARD_SUBMITTED = 4;
    public static final int EVENT_PROGRESS_SHOW = 7;
    public static final int EVENT_RESET = 14;
    public static final int EVENT_GAME_COMPLETED = 15;
    public static final int EVENT_SERVER_ERROR = 16;
    public static final int EVENT_DISCONNECTED = 17;
    public static final int EVENT_RECONNECTED = 18;

    /** Resposta que não chegou (sem internet, tempo esgotado): o rcheevos tenta de novo depois. */
    public static final int RESPONSE_RETRYABLE = -2;
    public static final int RESPONSE_CLIENT_ERROR = -1;

    private static volatile Listener listener;

    public static void setListener(Listener value) {
        listener = value;
        nativeInit();
    }

    private static String str(byte[] bytes) {
        return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] utf8(String text) {
        return (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
    }

    // ---- Chamado pelo nativo
    static void onServerCall(long id, byte[] url, byte[] postData, byte[] contentType) {
        Listener l = listener;
        if (l == null) {
            serverResponseBytes(id, RESPONSE_CLIENT_ERROR, utf8("offline"));
            return;
        }
        l.onServerCall(id, str(url), str(postData), str(contentType));
    }

    static void onEvent(int type, int id, byte[] title, byte[] description, int points, byte[] imageUrl, byte[] extra) {
        Listener l = listener;
        if (l != null) l.onEvent(type, id, str(title), str(description), points, str(imageUrl), str(extra));
    }

    static void onLogin(int result, byte[] error) {
        Listener l = listener;
        if (l != null) l.onLogin(result, str(error));
    }

    static void onGameLoaded(int result, byte[] error) {
        Listener l = listener;
        if (l != null) l.onGameLoaded(result, str(error));
    }

    // ---- Chamadas
    public static String userAgentClause() { return str(userAgentClauseBytes()); }
    public static void loginWithPassword(String user, String password) { loginWithPasswordBytes(utf8(user), utf8(password)); }
    public static void loginWithToken(String user, String token) { loginWithTokenBytes(utf8(user), utf8(token)); }
    /** "usuário\u001F token\u001F pontos\u001F nome" ou vazio. */
    public static String userInfo() { return str(userInfoBytes()); }
    /** Impressão digital do jogo (vazia se não deu). Lê o arquivo: chame fora da linha principal. */
    public static String hashFile(int consoleId, String path) { return str(hashFileBytes(consoleId, utf8(path))); }
    public static void loadGame(String hash) { loadGameBytes(utf8(hash)); }
    public static String gameSummary() { return str(gameSummaryBytes()); }
    public static String achievementList() { return str(achievementListBytes()); }
    public static void serverResponse(long id, int httpStatus, String body) { serverResponseBytes(id, httpStatus, utf8(body)); }

    private static native void nativeInit();
    public static native void setHardcore(boolean enabled);
    public static native boolean isHardcore();
    private static native byte[] userAgentClauseBytes();
    private static native void loginWithPasswordBytes(byte[] user, byte[] password);
    private static native void loginWithTokenBytes(byte[] user, byte[] token);
    public static native void logout();
    private static native byte[] userInfoBytes();
    private static native byte[] hashFileBytes(int consoleId, byte[] path);
    /** Console do próximo jogo, antes de abrir o núcleo (0 = sem conquistas). */
    public static native void prepareConsole(int consoleId);
    private static native void loadGameBytes(byte[] hash);
    public static native void unloadGame();
    private static native byte[] gameSummaryBytes();
    private static native byte[] achievementListBytes();
    private static native void serverResponseBytes(long id, int httpStatus, byte[] body);
    public static native void idle();
    public static native boolean canPause();
    public static native boolean isActive();
}
