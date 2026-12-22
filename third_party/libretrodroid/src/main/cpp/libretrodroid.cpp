/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include <jni.h>

#include <EGL/egl.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <string>
#include <utility>
#include <vector>
#include <unordered_set>

#include "libretrodroid.h"
#include "utils/libretrodroidexception.h"
#include "log.h"
#include "core.h"
#include "audio.h"
#include "audiotap.h"
#include "video.h"
#include "renderers/renderer.h"
#include "fpssync.h"
#include "input.h"
#include "rumble.h"
#include "cheevos.h"
#include "shadermanager.h"
#include "utils/javautils.h"
#include "environment.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es2/imagerendereres2.h"
#include "renderers/es3/imagerendereres3.h"
#include "utils/utils.h"
#include "utils/rect.h"
#include "errorcodes.h"
#include "vfs/vfs.h"
#include "vulkanbridge.h"

namespace libretrodroid {

uintptr_t LibretroDroid::callback_get_current_framebuffer() {
    return LibretroDroid::getInstance().handleGetCurrentFrameBuffer();
}

void LibretroDroid::callback_hw_video_refresh(
    const void *data,
    unsigned width,
    unsigned height,
    size_t pitch
) {
    LOGD("hw video refresh callback called %i %i", width, height);
    LibretroDroid::getInstance().handleVideoRefresh(data, width, height, pitch);
}

void LibretroDroid::callback_audio_sample(int16_t left, int16_t right) {
    LOGE("callback audio sample (left, right) has been called");
}

size_t LibretroDroid::callback_set_audio_sample_batch(const int16_t *data, size_t frames) {
    return LibretroDroid::getInstance().handleAudioCallback(data, frames);
}

void LibretroDroid::callback_retro_set_input_poll() {
    // Do nothing in here...
}

int16_t LibretroDroid::callback_set_input_state(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    return LibretroDroid::getInstance().handleSetInputState(port, device, index, id);
}

void LibretroDroid::updateAudioSampleRateMultiplier() {
    if (audio) {
        audio->setPlaybackSpeed(frameSpeed);
    }
}

// TODO... Do we really need this?
void LibretroDroid::resetGlobalVariables() {
    core = nullptr;
    audio = nullptr;
    video = nullptr;
    fpsSync = nullptr;
    input = nullptr;
    rumble = nullptr;
}

int LibretroDroid::availableDisks() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_num_images()
           : 0;
}

int LibretroDroid::currentDisk() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_image_index()
           : 0;
}

void LibretroDroid::changeDisk(unsigned int index) {
    if (Environment::getInstance().getRetroDiskControlCallback() == nullptr) {
        LOGE("Cannot swap disk. This platform does not support it.");
        return;
    }

    if (index < 0 || index >= Environment::getInstance().getRetroDiskControlCallback()->get_num_images()) {
        LOGE("Requested image index is not valid.");
        return;
    }

    if (Environment::getInstance().getRetroDiskControlCallback()->get_image_index() != index) {
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(true);
        Environment::getInstance().getRetroDiskControlCallback()->set_image_index((unsigned) index);
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(false);
    }
}

void LibretroDroid::updateVariable(const Variable& variable) {
    Environment::getInstance().updateVariable(variable.key, variable.value);
}

std::vector<Variable> LibretroDroid::getVariables() {
    return Environment::getInstance().getVariables();
}

std::vector<std::vector<struct Controller>> LibretroDroid::getControllers() {
    return Environment::getInstance().getControllers();
}

void LibretroDroid::setControllerType(unsigned int port, unsigned int type) {
    core->retro_set_controller_port_device(port, type);
}

bool LibretroDroid::unserializeState(int8_t *data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    const bool loaded = core->retro_unserialize(data, size);
    // Conquistas: o progresso parcial (contagens, "segure por N quadros") recomeça do estado.
    if (loaded) Cheevos::get().stateLoaded();
    return loaded;
}

JNIEXPORT jboolean JNICALL LibretroDroid::unserializeSRAM(int8_t* data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t sramSize = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void *sramState = core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);

    if (sramState == nullptr) {
        LOGE("Cannot load SRAM: nullptr in retro_get_memory_data");
        return false;
    }

    if (size > sramSize) {
        LOGE("Cannot load SRAM: size mismatch");
        return false;
    }

    memcpy(sramState, data, size);

    return true;
}

std::pair<int8_t*, size_t> LibretroDroid::serializeSRAM() {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t size = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    auto* data = new int8_t[size];
    memcpy(data, (int8_t*) core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM), size);

    return std::pair(data, size);
}

void LibretroDroid::onSurfaceChanged(unsigned int width, unsigned int height) {
    LOGD("Performing libretrodroid onSurfaceChanged");
    video->updateScreenSize(width, height);
}

void LibretroDroid::onSurfaceCreated() {
    LOGD("Performing libretrodroid onSurfaceCreated");

    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    video = nullptr;

    Video::RenderingOptions renderingOptions {
        Environment::getInstance().isUseHwAcceleration(),
        system_av_info.geometry.base_width,
        system_av_info.geometry.base_height,
        Environment::getInstance().isUseDepth(),
        Environment::getInstance().isUseStencil(),
        openglESVersion,
        Environment::getInstance().getPixelFormat(),
        VulkanBridge::get().isRequested()
    };

    auto newVideo = new Video(
        renderingOptions,
        fragmentShaderConfig,
        Environment::getInstance().isBottomLeftOrigin(),
        Environment::getInstance().getScreenRotation(),
        skipDuplicateFrames,
        immersiveModeEnabled,
        viewportRect,
        immersiveModeConfig,
        viewportAlignment
    );

    video = std::unique_ptr<Video>(newVideo);

    // Onzetec Games: núcleo em Vulkan. A ponte cria a instância e o aparelho antes do
    // context_reset (o núcleo pede a interface dentro dele). Falhou: o app vê o estado
    // "falhou" e abre o jogo de novo em OpenGL.
    if (VulkanBridge::get().isRequested() && VulkanBridge::get().isReady()) {
        VulkanBridge::get().forgetGlTarget();
    }
    if (VulkanBridge::get().isRequested() && !VulkanBridge::get().init()) {
        throw LibretroDroidError("Cannot create the Vulkan context", ERROR_VULKAN);
    }

    if (Environment::getInstance().getHwContextReset() != nullptr) {
        Environment::getInstance().getHwContextReset()();
    }
}

void LibretroDroid::onMotionEvent(
    unsigned int port,
    unsigned int source,
    float xAxis,
    float yAxis
) {
    LOGD("Received motion event: %d %.2f, %.2f", source, xAxis, yAxis);
    if (input) {
        input->onMotionEvent(port, source, xAxis, yAxis);
    }
}

void LibretroDroid::onTouchEvent(float xAxis, float yAxis) {
    LOGD("Received touch event: %.2f, %.2f", xAxis, yAxis);
    if (input && video) {
        auto [x, y] = video->getLayout().getRelativePosition(xAxis, yAxis);
        input->onMotionEvent(0, Input::MOTION_SOURCE_POINTER, x, y);
    }
}

void LibretroDroid::onKeyEvent(unsigned int port, int action, int keyCode) {
    LOGD("Received key event with action (%d) and keycode (%d)", action, keyCode);
    if (input) {
        input->onKeyEvent(port, action, keyCode);
    }
}

void LibretroDroid::create(
    unsigned int GLESVersion,
    const std::string& soFilePath,
    const std::string& systemDir,
    const std::string& savesDir,
    std::vector<Variable> variables,
    const ShaderManager::Config& shaderConfig,
    float refreshRate,
    bool lowLatencyAudio,
    bool enableVirtualFileSystem,
    bool enableMicrophone,
    bool duplicateFrames,
    std::optional<ImmersiveMode::Config> immersiveModeConfig,
    const std::string& language
) {
    LOGD("Performing libretrodroid create");

    resetGlobalVariables();

    Environment::getInstance().initialize(systemDir, savesDir, &callback_get_current_framebuffer);
    Environment::getInstance().setLanguage(language);
    Environment::getInstance().setEnableVirtualFileSystem(enableVirtualFileSystem);
    Environment::getInstance().setEnableMicrophone(enableMicrophone);

    openglESVersion = GLESVersion;
    screenRefreshRate = refreshRate;
    pendingScreenRefreshRate.store(0.0F, std::memory_order_relaxed);
    contentSampleRate = 0.0;
    resetRunAhead();
    skipDuplicateFrames = duplicateFrames;
    immersiveModeEnabled = GLESVersion >= 3 && immersiveModeConfig.has_value();
    this->immersiveModeConfig = immersiveModeConfig.value_or(ImmersiveMode::Config{});
    audioEnabled = true;
    frameSpeed = 1;

    core = std::make_unique<Core>(soFilePath);

    core->retro_set_video_refresh(&callback_hw_video_refresh);
    core->retro_set_environment(&Environment::callback_environment);
    core->retro_set_audio_sample(&callback_audio_sample);
    core->retro_set_audio_sample_batch(&callback_set_audio_sample_batch);
    core->retro_set_input_poll(&callback_retro_set_input_poll);
    core->retro_set_input_state(&callback_set_input_state);

    std::for_each(variables.begin(), variables.end(), [&](const Variable& v) {
        updateVariable(v);
    });

    core->retro_init();

    preferLowLatencyAudio = lowLatencyAudio;

    // HW accelerated cores are only supported on opengles 3.
    if (Environment::getInstance().isUseHwAcceleration() && openglESVersion < 3) {
        throw LibretroDroidError("OpenGL ES 3 is required for this Core", ERROR_GL_NOT_COMPATIBLE);
    }

    fragmentShaderConfig = shaderConfig;

    rumble = std::make_unique<Rumble>();
}

void LibretroDroid::loadGameFromPath(const std::string& gamePath) {
    LOGD("Performing libretrodroid loadGameFromPath");
    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    game_info.path = Utils::cloneToCString(gamePath);
    game_info.meta = nullptr;

    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        struct Utils::ReadResult file = Utils::readFileAsBytes(gamePath);
        game_info.data = file.data;
        game_info.size = file.size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::loadGameFromBytes(const int8_t *data, size_t size) {
    LOGD("Performing libretrodroid loadGameFromBytes");

    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    game_info.path = nullptr;
    game_info.meta = nullptr;

    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        game_info.data = data;
        game_info.size = size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::loadGameFromVirtualFiles(std::vector<VFSFile> virtualFiles) {
    LOGD("Performing libretrodroid loadGameFromVirtualFiles");
    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    if (virtualFiles.empty()) {
        LOGE("Calling loadGameFromVirtualFiles without any file.");
        throw std::runtime_error("Calling loadGameFromVirtualFiles without any file.");
    }

    std::string firstFilePath = virtualFiles[0].getFileName();
    int firstFileFD = virtualFiles[0].getFD();

    bool loadUsingVFS = system_info.need_fullpath || virtualFiles.size() > 1;

    struct retro_game_info game_info {};
    game_info.path = Utils::cloneToCString(firstFilePath);
    game_info.meta = nullptr;

    if (loadUsingVFS) {
        VFS::getInstance().initialize(std::move(virtualFiles));
    }

    if (loadUsingVFS) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        struct Utils::ReadResult file = Utils::readFileAsBytes(firstFileFD);
        game_info.data = file.data;
        game_info.size = file.size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::destroy() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Performing libretrodroid destroy");

    bool vulkan = VulkanBridge::get().isRequested();
    if (Environment::getInstance().getHwContextDestroy() != nullptr && (!vulkan || VulkanBridge::get().isReady())) {
        Environment::getInstance().getHwContextDestroy()();
    }

    // Conquistas: param de ler a memória antes do núcleo largá-la.
    Cheevos::get().detachMemory();

    core->retro_unload_game();
    core->retro_deinit();

    // Depois do núcleo largar tudo: aparelho e instância Vulkan.
    VulkanBridge::get().destroy();

    video = nullptr;
    core = nullptr;
    rumble = nullptr;
    fpsSync = nullptr;
    audio = nullptr;
    resetRunAhead();

    Environment::getInstance().deinitialize();
    VFS::getInstance().deinitialize();
}

void LibretroDroid::resume() {
    LOGD("Performing libretrodroid resume");

    input = std::make_unique<Input>();

    fpsSync->reset();
    audio->start();
    refreshAspectRatio();
}

void LibretroDroid::pause() {
    LOGD("Performing libretrodroid pause");
    audio->stop();

    input = nullptr;
}

std::pair<int8_t*, size_t> LibretroDroid::serializeStateInsideStep() {
    size_t size = core->retro_serialize_size();
    auto data = new int8_t[size];
    if (!core->retro_serialize(data, size)) {
        delete[] data;
        return std::pair<int8_t*, size_t>(nullptr, 0);
    }
    return std::pair(data, size);
}

bool LibretroDroid::unserializeStateInsideStep(int8_t *data, size_t size) {
    return core->retro_unserialize(data, size);
}

uint64_t LibretroDroid::netplayChecksumInsideStep() {
    auto fnv = [](const uint8_t* data, size_t size) {
        uint64_t h = 1469598103934665603ULL;
        for (size_t i = 0; i < size; i++) { h ^= data[i]; h *= 1099511628211ULL; }
        return h;
    };
    size_t ramSize = core->retro_get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
    void* ram = core->retro_get_memory_data(RETRO_MEMORY_SYSTEM_RAM);
    if (ram != nullptr && ramSize > 0) {
        return fnv((const uint8_t*) ram, ramSize);
    }
    auto [data, size] = serializeStateInsideStep();
    if (data == nullptr) return 0;
    uint64_t h = fnv((const uint8_t*) data, size);
    delete[] data;
    return h;
}

void LibretroDroid::sampleLocalInput(int32_t* out) {
    out[0] = 0; out[1] = 0; out[2] = 0;
    if (!input) return;
    int32_t buttons = 0;
    for (unsigned id = 0; id < 16; id++) {
        if (input->getInputState(0, RETRO_DEVICE_JOYPAD, 0, id)) buttons |= (1 << id);
    }
    auto axis = [&](unsigned index, unsigned id) {
        return (int32_t) (uint16_t) input->getInputState(0, RETRO_DEVICE_ANALOG, index, id);
    };
    out[0] = buttons;
    out[1] = (axis(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_X) << 16) | axis(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_Y);
    out[2] = (axis(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_X) << 16) | axis(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_Y);
}

int16_t LibretroDroid::netplayInputState(unsigned port, unsigned device, unsigned index, unsigned id) const {
    if (port >= NETPLAY_PORTS) return 0;
    const int32_t* p = &netplayInputs[port * NETPLAY_INTS];
    switch (device) {
        case RETRO_DEVICE_JOYPAD:
            if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return (int16_t) (p[0] & 0xffff);
            if (id >= 16) return 0;
            return (int16_t) ((p[0] >> id) & 1);
        case RETRO_DEVICE_ANALOG: {
            int32_t packed;
            if (index == RETRO_DEVICE_INDEX_ANALOG_LEFT) packed = p[1];
            else if (index == RETRO_DEVICE_INDEX_ANALOG_RIGHT) packed = p[2];
            else if (index == RETRO_DEVICE_INDEX_ANALOG_BUTTON) return (id < 16 && ((p[0] >> id) & 1)) ? 0x7fff : 0;
            else return 0;
            return id == RETRO_DEVICE_ID_ANALOG_X ? (int16_t) ((packed >> 16) & 0xffff) : (int16_t) (packed & 0xffff);
        }
        default:
            return 0;
    }
}

long long LibretroDroid::step(const NetplayHook& netplayHook, bool pacePs2) {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Stepping into retro_run()");

    // A tela mudou de frequência: o ritmo passa a seguir a tela (vsync) ou o relógio. O som só é
    // refeito quando o modo vsync entra ou sai (no relógio a frequência da tela não importa).
    const float newScreenRate = pendingScreenRefreshRate.exchange(0.0F, std::memory_order_relaxed);
    if (newScreenRate > 0.0F && std::abs(newScreenRate - screenRefreshRate) > 0.01F) {
        const double fps = getContentFps();
        const bool rebuild = fpsSync && fps > 0.0 && contentSampleRate > 0.0 &&
            (FPSSync::usesVSync(fps, screenRefreshRate) || FPSSync::usesVSync(fps, newScreenRate));
        screenRefreshRate = newScreenRate;
        if (rebuild) applyTiming(fps, contentSampleRate, true);
    }

    unsigned frames = 1;
    if (fpsSync) {
        unsigned requestedFrames = fpsSync->advanceFrames(pacePs2 && !netplayHook && frameSpeed == 1);

        // If the application runs too slow it's better to just skip those frames.
        frames = std::min(requestedFrames, 2u);
    }

    if (netplayHook) {
        // Netplay: sem acelerar; cada quadro só roda com as entradas de todos os jogadores.
        int32_t local[NETPLAY_INTS];
        for (size_t i = 0; i < frames; i++) {
            sampleLocalInput(local);
            if (!netplayHook(local, netplayInputs)) break;
            netplayActive = true;
            core->retro_run();
            Cheevos::get().doFrame();
        }
    } else {
        netplayActive = false;
        const size_t total = frames * frameSpeed;
        // Resposta instantânea: só na velocidade normal e só no último quadro deste desenho.
        const unsigned ahead = frameSpeed == 1 && !pacePs2 ? runAheadFrames.load(std::memory_order_relaxed) : 0u;
        if (ahead != runAheadLast) {
            runAheadLast = ahead;
            runAheadSampled = 0;
            runAheadSlow = 0;
        }
        for (size_t i = 0; i < total; i++) {
            // Report FIFO pressure on the emulation thread, never on the audio callback.
            if (auto status = Environment::getInstance().audioBufferStatus) {
                const int fill = audio && audioEnabled && frameSpeed == 1 ? audio->bufferPercent() : -1;
                status(fill >= 0, fill >= 0 ? static_cast<unsigned>(fill) : 0u, fill >= 0 && fill < 20);
            }
            if (ahead > 0 && i + 1 == total) {
                runFrameAhead(ahead);
            } else {
                core->retro_run();
            }
            // Conquistas: um quadro de verdade por vez (nunca os adiantados da resposta instantânea).
            Cheevos::get().doFrame();
        }
    }

    // O núcleo mudou a temporização (PS2 PAL a 50 Hz): ritmo e som acompanham.
    double newFps = 0.0, newSampleRate = 0.0;
    if (Environment::getInstance().takeTimingUpdate(newFps, newSampleRate)) {
        applyTiming(newFps, newSampleRate, true);
    }

    if (video && !video->rendersInVideoCallback()) {
        video->renderFrame();
    }

    const auto sleepNanos = fpsSync ? fpsSync->wait(pacePs2) : 0LL;

    if (rumble && rumbleEnabled) {
        rumble->fetchFromEnvironment();
    }

    // Some games override the core geometry at runtime. These fields get updated in retro_run().
    // (Em Vulkan o tamanho vem de cada quadro: ver handleVideoRefresh.)
    if (video && Environment::getInstance().isGameGeometryUpdated() && !VulkanBridge::get().isRequested()) {
        Environment::getInstance().clearGameGeometryUpdated();

        video->updateRendererSize(
            Environment::getInstance().getGameGeometryWidth(),
            Environment::getInstance().getGameGeometryHeight()
        );

        dirtyVideo = true;
    }

    if (video && Environment::getInstance().isScreenRotationUpdated()) {
        Environment::getInstance().clearScreenRotationUpdated();

        video->updateRotation(Environment::getInstance().getScreenRotation());
    }
    return sleepNanos;
}

float LibretroDroid::getAspectRatio() {
    switch (aspectMode) {
        case 1:
            if (aspectValue > 0) return aspectValue;
            break;
        case 2:
            return -1.0f; // preencher: o VideoLayout usa a proporção da tela
        case 3: {
            unsigned w = Environment::getInstance().getGameGeometryWidth();
            unsigned h = Environment::getInstance().getGameGeometryHeight();
            if (w == 0 || h == 0) { w = baseWidth; h = baseHeight; }
            if (w > 0 && h > 0) return (float) w / (float) h;
            break;
        }
        default:
            break;
    }
    float gameAspectRatio = Environment::getInstance().retrieveGameSpecificAspectRatio();
    return gameAspectRatio > 0 ? gameAspectRatio : defaultAspectRatio;
}

void LibretroDroid::refreshAspectRatio() {
    if (video) video->updateAspectRatio(getAspectRatio());
}

void LibretroDroid::setAspectOverride(int mode, float value) {
    aspectMode = mode;
    aspectValue = value;
    refreshAspectRatio();
}

void LibretroDroid::setRumbleEnabled(bool enabled) {
    rumbleEnabled = enabled;
}

bool LibretroDroid::isRumbleEnabled() const {
    return rumbleEnabled;
}

void LibretroDroid::setFrameSpeed(unsigned int speed) {
    frameSpeed = speed;
    updateAudioSampleRateMultiplier();
}

void LibretroDroid::setAudioEnabled(bool enabled) {
    audioEnabled = enabled;
}

void LibretroDroid::setShaderConfig(ShaderManager::Config shaderConfig) {
    fragmentShaderConfig = std::move(shaderConfig);
    if (video) {
        video->updateShaderType(fragmentShaderConfig);
    }
}

void LibretroDroid::setRunAhead(unsigned frames) {
    const unsigned n = std::min(frames, RUN_AHEAD_MAX_FRAMES);
    runAheadFrames.store(n, std::memory_order_relaxed);
    runAheadStatus.store(n > 0 ? 1 : 0, std::memory_order_relaxed);
}

void LibretroDroid::resetRunAhead() {
    runAheadFrames.store(0, std::memory_order_relaxed);
    runAheadStatus.store(0, std::memory_order_relaxed);
    runAheadPhase = RUN_AHEAD_NONE;
    std::vector<uint8_t>().swap(runAheadState);
    runAheadLast = 0;
    runAheadSampled = 0;
    runAheadSlow = 0;
}

void LibretroDroid::giveUpRunAhead(int status) {
    LOGI("Run-ahead disabled (%d)", status);
    runAheadFrames.store(0, std::memory_order_relaxed);
    runAheadStatus.store(status, std::memory_order_relaxed);
    runAheadPhase = RUN_AHEAD_NONE;
    std::vector<uint8_t>().swap(runAheadState);
}

void LibretroDroid::runFrameAhead(unsigned ahead) {
    const auto start = std::chrono::steady_clock::now();

    // 1) O quadro de verdade, com o botão de agora (sem imagem nem som).
    runAheadPhase = RUN_AHEAD_REAL;
    core->retro_run();

    // 2) Guarda o momento real na memória.
    const size_t size = core->retro_serialize_size();
    if (size == 0 || size > RUN_AHEAD_MAX_STATE) {
        giveUpRunAhead(-2);
        return;
    }
    if (runAheadState.size() < size) runAheadState.resize(size);
    if (!core->retro_serialize(runAheadState.data(), size)) {
        giveUpRunAhead(-2);
        return;
    }

    // 3) Adianta: só o último quadro vai para a tela e para o som.
    for (unsigned k = 1; k <= ahead; k++) {
        runAheadPhase = k == ahead ? RUN_AHEAD_SHOWN : RUN_AHEAD_HIDDEN;
        core->retro_run();
    }
    runAheadPhase = RUN_AHEAD_NONE;

    // 4) Volta ao momento real.
    if (!core->retro_unserialize(runAheadState.data(), size)) {
        giveUpRunAhead(-2);
        return;
    }

    // Sem folga (o jogo passaria a engasgar): desliga sozinha e o jogo segue como antes.
    const double fps = getContentFps();
    if (fps <= 0.0) return;
    const auto took = std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
    if (++runAheadSampled <= RUN_AHEAD_WARMUP) return;
    if ((double) took > 0.75 * 1e9 / fps) runAheadSlow++;
    if ((runAheadSampled - RUN_AHEAD_WARMUP) % RUN_AHEAD_WINDOW == 0) {
        if (runAheadSlow > RUN_AHEAD_WINDOW / 4) {
            giveUpRunAhead(-1);
            return;
        }
        runAheadSlow = 0;
    }
}

void LibretroDroid::handleVideoRefresh(
    const void *data,
    unsigned int width,
    unsigned int height,
    size_t pitch
) {
    // Só quadros novos contam: núcleos com thread própria (PS2) repetem o último com data nula
    // quando a emulação atrasa, e o ajuste que aprende precisa ver esse atraso.
    // Resposta instantânea: conta o quadro real, não os adiantados.
    if (data != nullptr && runAheadPhase != RUN_AHEAD_HIDDEN && runAheadPhase != RUN_AHEAD_SHOWN) {
        framesRun.fetch_add(1, std::memory_order_relaxed);
    }
    // Quadro real e adiantados do meio: não vão para a tela (só o último adiantado aparece).
    if (runAheadPhase == RUN_AHEAD_REAL || runAheadPhase == RUN_AHEAD_HIDDEN) return;

    if (video && VulkanBridge::get().isRequested()) {
        auto& bridge = VulkanBridge::get();
        if (data == RETRO_HW_FRAME_BUFFER_VALID && width && height && bridge.present(width, height)) {
            video->updateRendererSize(width, height);
            video->onNewFrame(data, width, height, pitch);
        }
        // Mesmo nos quadros repetidos, a última textura válida é a fonte para o GL.
        if (GLuint texture = bridge.texture()) {
            video->renderFrame(texture);
            bridge.finishRead();
        }
        return;
    }

    if (video) {
        video->onNewFrame(data, width, height, pitch);

        if (video->rendersInVideoCallback()) {
            video->renderFrame();
        }
    }
}

size_t LibretroDroid::handleAudioCallback(const int16_t *data, size_t frames) {
    // Resposta instantânea: o som também vem do quadro que aparece (a linha do tempo só se adianta).
    if (runAheadPhase == RUN_AHEAD_REAL || runAheadPhase == RUN_AHEAD_HIDDEN) return frames;
    // Onzetec Games: cópia do som para os highlights (antes do "som ligado": grava mesmo mudo).
    AudioTap::getInstance().push(data, frames);
    if (audio && audioEnabled) {
        audio->write(data, frames);
    }
    return frames;
}

int16_t LibretroDroid::handleSetInputState(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    if (netplayActive) {
        return netplayInputState(port, device, index, id);
    }
    if (input) {
        return input->getInputState(port, device, index, id);
    }
    return 0;
}

uintptr_t LibretroDroid::handleGetCurrentFrameBuffer() {
    if (video) {
        return video->getCurrentFramebuffer();
    }
    return 0;
}

void LibretroDroid::reset() {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_reset();
    Cheevos::get().reset();
}

std::pair<int8_t*, size_t> LibretroDroid::serializeState() {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t size = core->retro_serialize_size();
    if (size == 0) return std::pair<int8_t*, size_t>(nullptr, 0);
    auto data = new int8_t[size];

    if (!core->retro_serialize(data, size)) {
        delete[] data;
        return std::pair<int8_t*, size_t>(nullptr, 0);
    }

    return std::pair(data, trimmedStateSize(data, size));
}

// O PS2 reserva 68 MB por estado, mas grava "tamanho (u64) + zip" e o resto fica vazio.
// Corta o que sobra; o núcleo aceita de volta qualquer tamanho que contenha o zip.
size_t LibretroDroid::trimmedStateSize(const int8_t* data, size_t size) {
    if (size < 16u * 1024u * 1024u) return size;
    uint64_t length = 0;
    for (int i = 7; i >= 0; i--) length = (length << 8) | (uint8_t) data[i];
    if (length < 4 || length > size - 8) return size;
    const auto* zip = (const uint8_t*) data + 8;
    if (zip[0] != 'P' || zip[1] != 'K' || zip[2] != 3 || zip[3] != 4) return size;
    return (size_t) length + 8;
}

void LibretroDroid::resetCheat() {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_cheat_reset();
}

void LibretroDroid::setCheat(unsigned index, bool enabled, const std::string& code) {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_cheat_set(index, enabled, Utils::cloneToCString(code));
}

bool LibretroDroid::requiresVideoRefresh() const {
    return dirtyVideo;
}

void LibretroDroid::clearRequiresVideoRefresh() {
    dirtyVideo = false;
}

void LibretroDroid::afterGameLoad() {
    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    applyTiming(system_av_info.timing.fps, system_av_info.timing.sample_rate, false);

    defaultAspectRatio = findDefaultAspectRatio(system_av_info);
    baseWidth = system_av_info.geometry.base_width;
    baseHeight = system_av_info.geometry.base_height;

    // Conquistas: liga a memória do console (só faz algo se o app preparou o console antes).
    Cheevos::get().attachMemory(Environment::getInstance().getMemoryMap(), core->retro_get_memory_data, core->retro_get_memory_size);
}

void LibretroDroid::applyTiming(double fps, double sampleRate, bool running) {
    contentSampleRate = sampleRate;
    fpsSync = std::make_unique<FPSSync>(fps, screenRefreshRate);
    contentFps.store(fps, std::memory_order_relaxed);

    double inputSampleRate = sampleRate * fpsSync->getTimeStretchFactor();

    AudioTap::getInstance().setSampleRate((int32_t) std::lround(inputSampleRate));

    if (audio && running) audio->stop();
    audio = std::make_unique<Audio>(
        (int32_t) std::lround(inputSampleRate),
        fps,
        preferLowLatencyAudio
    );

    updateAudioSampleRateMultiplier();
    if (running) {
        fpsSync->reset();
        audio->start();
    }
}

float LibretroDroid::findDefaultAspectRatio(const retro_system_av_info& system_av_info) {
    float result = system_av_info.geometry.aspect_ratio;
    if (result < 0) {
        result =
            (float) system_av_info.geometry.base_width / (float) system_av_info.geometry.base_height;
    }
    return result;
}

void LibretroDroid::handleRumbleUpdates(const std::function<void(int, float, float)> &handler) {
    if (rumble && rumbleEnabled) {
        rumble->handleRumbleUpdates(handler);
    }
}

void LibretroDroid::setViewport(Rect viewportRect) {
    this->viewportRect = viewportRect;

    if (video != nullptr) {
        video->updateViewportSize(viewportRect);
    }
}

void LibretroDroid::setViewportAlignment(unsigned int viewportAlignment) {
    this-> viewportAlignment = viewportAlignment;

    if (video) {
        this->video->updateViewportAlignment(viewportAlignment);
    }
}

} //namespace libretrodroid
