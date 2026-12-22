/*
 * Onzetec Games: conquistas do RetroAchievements. Ver cheevos.h.
 */

#include "cheevos.h"

#include <cstring>
#include <vector>

#include "libretro.h"
#include "rc_client.h"
#include "rc_consoles.h"
#include "rc_hash.h"
#include "rc_libretro.h"

namespace libretrodroid {

namespace {
Cheevos::MemoryData memoryData = nullptr;
Cheevos::MemorySize memorySize = nullptr;

void RC_CCONV coreMemoryInfo(uint32_t id, rc_libretro_core_memory_info_t* info) {
    info->data = memoryData ? static_cast<uint8_t*>(memoryData(id)) : nullptr;
    info->size = memorySize ? memorySize(id) : 0;
}

/** Os separadores do formato de texto não podem aparecer dentro dos campos. */
std::string clean(const char* text) {
    std::string out = text ? text : "";
    for (char& c : out) if (c == '\x1e' || c == '\x1f') c = ' ';
    return out;
}
}

struct CheevosCallbacks {
    static uint32_t RC_CCONV readMemory(uint32_t address, uint8_t* buffer, uint32_t size, rc_client_t*) {
        auto& self = Cheevos::get();
        if (!self.memoryReady.load(std::memory_order_relaxed) || self.regions == nullptr) return 0;
        return rc_libretro_memory_read(static_cast<rc_libretro_memory_regions_t*>(self.regions), address, buffer, size);
    }

    // Sempre chamado com a trava (o rc_client só pede ao servidor de dentro das funções dele).
    static void RC_CCONV serverCall(const rc_api_request_t* request, rc_client_server_callback_t callback, void* data, rc_client_t*) {
        auto& self = Cheevos::get();
        const uint64_t id = self.nextRequest++;
        if (!self.host.serverCall) {
            rc_api_server_response_t response {};
            const char* message = "offline";
            response.body = message;
            response.body_length = std::strlen(message);
            response.http_status_code = RC_API_SERVER_RESPONSE_CLIENT_ERROR;
            callback(&response, data);
            return;
        }
        self.pending[id] = Cheevos::Pending { callback, data };
        self.host.serverCall(id, request->url ? request->url : "", request->post_data ? request->post_data : "",
            request->content_type ? request->content_type : "");
    }

    static void RC_CCONV onEvent(const rc_client_event_t* event, rc_client_t* client) {
        auto& self = Cheevos::get();
        if (!self.host.event) return;
        Cheevos::Event out;
        out.type = (int) event->type;
        if (const auto* a = event->achievement) {
            out.id = a->id;
            out.title = clean(a->title);
            out.description = clean(a->description);
            out.points = a->points;
            out.imageUrl = clean(a->badge_url);
            out.extra = clean(a->measured_progress);
        } else if (const auto* l = event->leaderboard) {
            out.id = l->id;
            out.title = clean(l->title);
            out.description = clean(l->description);
            out.extra = clean(l->tracker_value);
        } else if (const auto* t = event->leaderboard_tracker) {
            out.id = t->id;
            out.extra = clean(t->display);
        } else if (const auto* e = event->server_error) {
            out.title = clean(e->api);
            out.extra = clean(e->error_message);
        }
        if (event->type == RC_CLIENT_EVENT_GAME_COMPLETED) {
            if (const auto* game = rc_client_get_game_info(client)) {
                out.id = game->id;
                out.title = clean(game->title);
                out.imageUrl = clean(game->badge_url);
            }
        }
        self.host.event(out);
    }

    static void RC_CCONV onLogin(int result, const char* error, rc_client_t*, void*) {
        auto& self = Cheevos::get();
        if (self.host.loginDone) self.host.loginDone(result, clean(error));
    }

    static void RC_CCONV onGameLoaded(int result, const char* error, rc_client_t* client, void* data) {
        auto& self = Cheevos::get();
        const auto generation = (uint32_t) (uintptr_t) data;
        // O jogo já fechou (ou outro abriu): não deixa um jogo "fantasma" valendo sem memória.
        if (generation != self.generation || !self.memoryReady.load(std::memory_order_relaxed)) {
            if (result == RC_OK) rc_client_unload_game(client);
            return;
        }
        self.active.store(result == RC_OK, std::memory_order_relaxed);
        if (self.host.gameLoaded) self.host.gameLoaded(result, clean(error));
    }

    static void RC_CCONV onLog(const char* message, const rc_client_t*) {
        auto& self = Cheevos::get();
        if (self.host.log && message) self.host.log(message);
    }
};

Cheevos& Cheevos::get() {
    static Cheevos instance;
    return instance;
}

rc_client_t* Cheevos::client() {
    if (rc == nullptr) {
        rc = rc_client_create(&CheevosCallbacks::readMemory, &CheevosCallbacks::serverCall);
        rc_client_set_event_handler(rc, &CheevosCallbacks::onEvent);
        rc_client_enable_logging(rc, RC_CLIENT_LOG_LEVEL_WARN, &CheevosCallbacks::onLog);
        rc_client_set_hardcore_enabled(rc, 0);
    }
    return rc;
}

void Cheevos::setHost(Host value) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    host = std::move(value);
}

void Cheevos::setHardcore(bool enabled) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    rc_client_set_hardcore_enabled(client(), enabled ? 1 : 0);
}

bool Cheevos::isHardcore() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    return rc_client_get_hardcore_enabled(client()) != 0;
}

std::string Cheevos::userAgentClause() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    char buffer[64] = {0};
    rc_client_get_user_agent_clause(client(), buffer, sizeof(buffer));
    return buffer;
}

void Cheevos::loginWithPassword(const std::string& user, const std::string& password) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    rc_client_begin_login_with_password(client(), user.c_str(), password.c_str(), &CheevosCallbacks::onLogin, nullptr);
}

void Cheevos::loginWithToken(const std::string& user, const std::string& token) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    rc_client_begin_login_with_token(client(), user.c_str(), token.c_str(), &CheevosCallbacks::onLogin, nullptr);
}

void Cheevos::logout() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    active.store(false, std::memory_order_relaxed);
    rc_client_logout(client());
}

std::string Cheevos::userInfo() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    const auto* user = rc_client_get_user_info(client());
    if (user == nullptr) return "";
    return clean(user->username) + '\x1f' + clean(user->token) + '\x1f' + std::to_string(user->score_softcore + user->score) +
        '\x1f' + clean(user->display_name);
}

std::string Cheevos::hashFile(uint32_t consoleId, const std::string& path) {
    rc_hash_iterator_t iterator;
    rc_hash_initialize_iterator(&iterator, path.c_str(), nullptr, 0);
    char hash[33] = {0};
    const int ok = rc_hash_generate(hash, consoleId, &iterator);
    rc_hash_destroy_iterator(&iterator);
    return ok ? std::string(hash) : std::string();
}

void Cheevos::prepareConsole(uint32_t id) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    consoleId = id;
}

void Cheevos::loadGame(const std::string& hash) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (consoleId == 0 || hash.empty()) return;
    rc_client_begin_load_game(client(), hash.c_str(), &CheevosCallbacks::onGameLoaded, (void*) (uintptr_t) generation);
}

void Cheevos::unloadGame() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    generation++;
    active.store(false, std::memory_order_relaxed);
    if (rc != nullptr) rc_client_unload_game(rc);
}

std::string Cheevos::gameSummary() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    const auto* game = rc_client_get_game_info(client());
    if (game == nullptr || game->id == 0) return "";
    rc_client_user_game_summary_t summary {};
    rc_client_get_user_game_summary(client(), &summary);
    return clean(game->title) + '\x1f' + clean(game->badge_url) + '\x1f' + std::to_string(summary.num_unlocked_achievements) +
        '\x1f' + std::to_string(summary.num_core_achievements) + '\x1f' + std::to_string(summary.points_unlocked) +
        '\x1f' + std::to_string(summary.points_core) + '\x1f' + std::to_string(game->id);
}

std::string Cheevos::achievementList() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (rc_client_get_game_info(client()) == nullptr) return "";
    auto* list = rc_client_create_achievement_list(client(), RC_CLIENT_ACHIEVEMENT_CATEGORY_CORE, RC_CLIENT_ACHIEVEMENT_LIST_GROUPING_LOCK_STATE);
    if (list == nullptr) return "";
    std::string out;
    for (uint32_t b = 0; b < list->num_buckets; b++) {
        const auto& bucket = list->buckets[b];
        for (uint32_t i = 0; i < bucket.num_achievements; i++) {
            const auto* a = bucket.achievements[i];
            const bool unlocked = a->unlocked != 0;
            if (!out.empty()) out += '\x1e';
            out += std::to_string(a->id) + '\x1f' + clean(a->title) + '\x1f' + clean(a->description) + '\x1f' +
                std::to_string(a->points) + '\x1f' + (unlocked ? "1" : "0") + '\x1f' +
                clean(unlocked ? a->badge_url : a->badge_locked_url) + '\x1f' + clean(a->measured_progress);
        }
    }
    rc_client_destroy_achievement_list(list);
    return out;
}

void Cheevos::serverResponse(uint64_t id, int httpStatus, const std::string& body) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    auto it = pending.find(id);
    if (it == pending.end()) return;
    const Pending call = it->second;
    pending.erase(it);
    rc_api_server_response_t response {};
    response.body = body.c_str();
    response.body_length = body.size();
    response.http_status_code = httpStatus;
    call.callback(&response, call.data);
}

void Cheevos::attachMemory(const retro_memory_map* map, MemoryData data, MemorySize size) {
    std::lock_guard<std::recursive_mutex> guard(lock);
    memoryReady.store(false, std::memory_order_relaxed);
    memoryData = data;
    memorySize = size;
    if (consoleId == 0) return;
    auto* memory = static_cast<rc_libretro_memory_regions_t*>(regions);
    if (memory == nullptr) {
        memory = new rc_libretro_memory_regions_t {};
        regions = memory;
    } else {
        rc_libretro_memory_destroy(memory);
    }
    if (rc_libretro_memory_init(memory, map, &coreMemoryInfo, consoleId) && memory->total_size > 0) {
        memoryReady.store(true, std::memory_order_relaxed);
    }
}

void Cheevos::detachMemory() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    generation++;
    active.store(false, std::memory_order_relaxed);
    memoryReady.store(false, std::memory_order_relaxed);
    if (rc != nullptr) rc_client_unload_game(rc);
    if (auto* memory = static_cast<rc_libretro_memory_regions_t*>(regions)) {
        rc_libretro_memory_destroy(memory);
        delete memory;
        regions = nullptr;
    }
    memoryData = nullptr;
    memorySize = nullptr;
    consoleId = 0;
}

void Cheevos::doFrame() {
    if (!active.load(std::memory_order_relaxed)) return;
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (rc != nullptr && memoryReady.load(std::memory_order_relaxed)) rc_client_do_frame(rc);
}

void Cheevos::idle() {
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (rc != nullptr) rc_client_idle(rc);
}

void Cheevos::reset() {
    if (!active.load(std::memory_order_relaxed)) return;
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (rc != nullptr) rc_client_reset(rc);
}

void Cheevos::stateLoaded() {
    if (!active.load(std::memory_order_relaxed)) return;
    std::lock_guard<std::recursive_mutex> guard(lock);
    if (rc != nullptr) rc_client_deserialize_progress(rc, nullptr);
}

bool Cheevos::canPause() {
    if (!active.load(std::memory_order_relaxed)) return true;
    std::lock_guard<std::recursive_mutex> guard(lock);
    return rc == nullptr || rc_client_can_pause(rc, nullptr) != 0;
}

} // namespace libretrodroid
