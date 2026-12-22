/*
 * Onzetec Games: conquistas do RetroAchievements (rcheevos, licença MIT).
 *
 * Tudo que mexe no rc_client passa por uma única trava: a linha do jogo (um quadro por vez), as
 * respostas do servidor (linhas do Java) e os pedidos da tela. A memória do console só é lida com a
 * trava e só enquanto o núcleo está carregado ([attachMemory] / [detachMemory]).
 */

#ifndef LIBRETRODROID_CHEEVOS_H
#define LIBRETRODROID_CHEEVOS_H

#include <atomic>
#include <cstdint>
#include <functional>
#include <mutex>
#include <string>
#include <unordered_map>

struct retro_memory_map;
struct rc_client_t;
struct rc_client_event_t;
struct rc_api_request_t;
struct rc_api_server_response_t;

namespace libretrodroid {

class Cheevos {
public:
    /** Um aviso para a tela (conquista, placar, jogo completo, erro do servidor...). */
    struct Event {
        int type = 0;
        uint32_t id = 0;
        std::string title;
        std::string description;
        uint32_t points = 0;
        std::string imageUrl;
        std::string extra;
    };

    /** Quem está do outro lado (o JNI no app; o teste no computador). */
    struct Host {
        // Pedido HTTP: o host faz a chamada e devolve com serverResponse(id, ...). Nunca bloqueia.
        std::function<void(uint64_t id, const std::string& url, const std::string& postData, const std::string& contentType)> serverCall;
        std::function<void(const Event& event)> event;
        std::function<void(int result, const std::string& error)> loginDone;
        std::function<void(int result, const std::string& error)> gameLoaded;
        std::function<void(const std::string& message)> log;
    };

    static Cheevos& get();

    void setHost(Host host);
    void setHardcore(bool enabled);
    bool isHardcore();
    std::string userAgentClause();

    void loginWithPassword(const std::string& user, const std::string& password);
    void loginWithToken(const std::string& user, const std::string& token);
    void logout();
    /** "usuário\x1f token\x1f pontos\x1f nome" ou vazio. */
    std::string userInfo();

    /** Impressão digital do jogo para o RetroAchievements (vazio se não deu). Não usa a trava. */
    static std::string hashFile(uint32_t consoleId, const std::string& path);

    /** Console do próximo jogo (antes de abrir o núcleo); 0 = sem conquistas neste jogo. */
    void prepareConsole(uint32_t consoleId);
    void loadGame(const std::string& hash);
    void unloadGame();
    /** "título\x1f imagem\x1f desbloqueadas\x1f total\x1f pontos ganhos\x1f pontos total\x1f id" ou vazio. */
    std::string gameSummary();
    /** Uma conquista por linha (\x1e): id\x1f título\x1f descrição\x1f pontos\x1f ganha\x1f imagem\x1f progresso. */
    std::string achievementList();

    void serverResponse(uint64_t id, int httpStatus, const std::string& body);

    // ---- Linha do jogo
    using MemoryData = void* (*)(unsigned id);
    using MemorySize = size_t (*)(unsigned id);
    void attachMemory(const retro_memory_map* map, MemoryData data, MemorySize size);
    void detachMemory();
    void doFrame();
    void idle();
    void reset();
    /** Um estado salvo foi carregado (ou voltou no tempo): o progresso parcial recomeça. */
    void stateLoaded();
    bool canPause();
    bool isActive() const { return active.load(std::memory_order_relaxed); }

private:
    friend struct CheevosCallbacks;
    Cheevos() = default;
    rc_client_t* client();

    struct Pending {
        void (*callback)(const rc_api_server_response_t*, void*);
        void* data;
    };

    std::recursive_mutex lock;
    rc_client_t* rc = nullptr;
    Host host;
    std::unordered_map<uint64_t, Pending> pending;
    uint64_t nextRequest = 1;
    uint32_t consoleId = 0;
    void* regions = nullptr;
    std::atomic<bool> active { false };
    std::atomic<bool> memoryReady { false };
    // Cada jogo aberto tem um número: uma resposta atrasada de um jogo que já fechou é descartada.
    uint32_t generation = 0;
};

} // namespace libretrodroid

#endif // LIBRETRODROID_CHEEVOS_H
