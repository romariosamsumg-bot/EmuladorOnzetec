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

#ifndef LIBRETRODROID_LIBRETRODROID_H
#define LIBRETRODROID_LIBRETRODROID_H

#include <jni.h>

#include <EGL/egl.h>

#include <string>
#include <vector>
#include <unordered_set>
#include <mutex>
#include <memory>
#include <optional>
#include <atomic>

#include "log.h"
#include "core.h"
#include "audio.h"
#include "video.h"
#include "renderers/renderer.h"
#include "fpssync.h"
#include "input.h"
#include "rumble.h"
#include "shadermanager.h"
#include "utils/javautils.h"
#include "environment.h"
#include "vfs/vfsfile.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es2/imagerendereres2.h"
#include "renderers/es3/imagerendereres3.h"
#include "utils/rect.h"

namespace libretrodroid {

class LibretroDroid {
public:
    static LibretroDroid& getInstance()
    {
        static LibretroDroid instance;
        return instance;
    }
    LibretroDroid(LibretroDroid const&) = delete;
    void operator=(LibretroDroid const&) = delete;

    void setViewport(Rect viewportRect);

private:
    LibretroDroid() {}

public:
    void setCheat(unsigned index, bool enabled, const std::string& code);
    void resetCheat();

    std::pair<int8_t*, size_t> serializeState();
    bool unserializeState(int8_t *data, size_t size);

    std::pair<int8_t *, size_t> serializeSRAM();
    jboolean unserializeSRAM(int8_t *data, size_t size);

    void onSurfaceCreated();
    void onSurfaceChanged(unsigned int width, unsigned int height);

    void create(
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
    );
    void resume();
    /**
     * Onzetec Games (netplay): com [netplayHook], antes de cada retro_run o controle local (porta 0)
     * é amostrado em [local] (3 ints) e o gancho devolve em [all] as entradas das 4 portas (12 ints).
     * Se o gancho devolver false, o quadro não roda agora (esperando os outros jogadores).
     */
    using NetplayHook = std::function<bool(int32_t* local, int32_t* all)>;
    static constexpr int NETPLAY_PORTS = 4;
    static constexpr int NETPLAY_INTS = 3;
    long long step(const NetplayHook& netplayHook = nullptr, bool pacePs2 = false);
    // Só para uso dentro do gancho (o coreLock já está com a thread do jogo).
    std::pair<int8_t*, size_t> serializeStateInsideStep();
    bool unserializeStateInsideStep(int8_t *data, size_t size);
    /** Resumo (FNV-1a) da RAM do console; sem RAM exposta, do estado inteiro. */
    uint64_t netplayChecksumInsideStep();
    void pause();
    void destroy();

    void reset();

    void loadGameFromPath(const std::string &gamePath);
    void loadGameFromBytes(const int8_t *data, size_t size);
    void loadGameFromVirtualFiles(std::vector<VFSFile> virtualFiles);

    void onKeyEvent(unsigned int port, int action, int keyCode);
    void onMotionEvent(unsigned int port, unsigned int source, float xAxis, float yAxis);
    void onTouchEvent(float xAxis, float yAxis);

    void refreshAspectRatio();
    void setAspectOverride(int mode, float value);
    float getAspectRatio();

    // Onzetec Games: quadros que o núcleo rodou (retro_run) e quadros por segundo do jogo,
    // para medir se o jogo está na velocidade certa.
    uint64_t getFramesRun() const { return framesRun.load(std::memory_order_relaxed); }
    double getContentFps() const { return contentFps.load(std::memory_order_relaxed); }

    // Onzetec Games: a tela mudou de frequência (ex.: celular de 120 Hz que passou para 60 Hz
    // durante o jogo). Vale no próximo quadro, na linha do jogo.
    void setScreenRefreshRate(float rate) { pendingScreenRefreshRate.store(rate, std::memory_order_relaxed); }

    // Onzetec Games: Resposta instantânea (run-ahead). A cada quadro o jogo roda alguns quadros
    // "adiantados" com o botão de agora, mostra o último e volta ao quadro real (estado salvo na
    // memória). O jogo responde 1 ou 2 quadros mais cedo. 0 = desligada.
    void setRunAhead(unsigned frames);
    // 0 desligada, 1 ligada, -1 desligou sozinha (aparelho sem folga), -2 o núcleo não salva estado.
    int getRunAheadStatus() const { return runAheadStatus.load(std::memory_order_relaxed); }

    bool requiresVideoRefresh() const;
    void clearRequiresVideoRefresh();

    std::vector<Variable> getVariables();
    void updateVariable(const Variable& variable);

    std::vector<std::vector<struct Controller>> getControllers();
    void setControllerType(unsigned int port, unsigned int type);

    int availableDisks();
    int currentDisk();
    void changeDisk(unsigned int index);

    void setRumbleEnabled(bool enabled);
    bool isRumbleEnabled() const;
    void handleRumbleUpdates(const std::function<void(int, float, float)> &handler);

    void setFrameSpeed(unsigned int speed);

    void setAudioEnabled(bool enabled);

    void setShaderConfig(ShaderManager::Config shaderConfig);

    void setViewportAlignment(unsigned int viewportAlignment);

    void resetGlobalVariables();

    // Handle callbacks
    void handleVideoRefresh(const void *data, unsigned width, unsigned height, size_t pitch);
    void applyTiming(double fps, double sampleRate, bool running);
    static size_t trimmedStateSize(const int8_t* data, size_t size);
    size_t handleAudioCallback(const int16_t* data, size_t frames);
    int16_t handleSetInputState(unsigned port, unsigned device, unsigned index, unsigned id);
    uintptr_t handleGetCurrentFrameBuffer();

private:
    void updateAudioSampleRateMultiplier();
    float findDefaultAspectRatio(const retro_system_av_info &system_av_info);
    void afterGameLoad();

protected:
    static void callback_hw_video_refresh(const void *data, unsigned width, unsigned height, size_t pitch);
    static size_t callback_set_audio_sample_batch(const int16_t* data, size_t frames);
    static void callback_audio_sample(int16_t left, int16_t right);
    static int16_t callback_set_input_state(unsigned port, unsigned device, unsigned index, unsigned id);
    static uintptr_t callback_get_current_framebuffer();
    static void callback_retro_set_input_poll();

private:
    unsigned int frameSpeed = 1;
    std::atomic<uint64_t> framesRun { 0 };
    std::atomic<double> contentFps { 0.0 };
    std::atomic<float> pendingScreenRefreshRate { 0.0F };

    // Resposta instantânea (só na linha do jogo, exceto os atômicos).
    enum RunAheadPhase { RUN_AHEAD_NONE, RUN_AHEAD_REAL, RUN_AHEAD_HIDDEN, RUN_AHEAD_SHOWN };
    static constexpr unsigned RUN_AHEAD_MAX_FRAMES = 2;
    static constexpr size_t RUN_AHEAD_MAX_STATE = 16u * 1024u * 1024u;
    static constexpr unsigned RUN_AHEAD_WARMUP = 120;
    static constexpr unsigned RUN_AHEAD_WINDOW = 120;
    std::atomic<unsigned> runAheadFrames { 0 };
    std::atomic<int> runAheadStatus { 0 };
    RunAheadPhase runAheadPhase = RUN_AHEAD_NONE;
    std::vector<uint8_t> runAheadState;
    unsigned runAheadLast = 0;
    unsigned runAheadSampled = 0;
    unsigned runAheadSlow = 0;
    void runFrameAhead(unsigned ahead);
    void giveUpRunAhead(int status);
    void resetRunAhead();
    double contentSampleRate = 0.0;
    bool audioEnabled = true;
    bool preferLowLatencyAudio = false;
    bool rumbleEnabled = false;

    ShaderManager::Config fragmentShaderConfig = ShaderManager::Config {
        ShaderManager::Type::SHADER_DEFAULT, { }
    };

    Rect viewportRect = Rect(0.0F, 0.0F, 1.0F, 1.0F);
    unsigned int viewportAlignment = V_ALIGN_CENTER;
    float screenRefreshRate = 60.0;
    int openglESVersion = 2;
    bool skipDuplicateFrames = false;
    bool immersiveModeEnabled = false;
    ImmersiveMode::Config immersiveModeConfig {};

    float defaultAspectRatio = 1.0;
    // Proporção escolhida pelo app (ver LibretroDroid.setAspectOverride).
    int aspectMode = 0;
    float aspectValue = 0.0f;
    unsigned baseWidth = 0;
    unsigned baseHeight = 0;
    bool dirtyVideo = false;

    // Netplay: entradas confirmadas do quadro atual (substituem o controle local enquanto ativo).
    bool netplayActive = false;
    int32_t netplayInputs[NETPLAY_PORTS * NETPLAY_INTS] = {0};
    void sampleLocalInput(int32_t* out);
    int16_t netplayInputState(unsigned port, unsigned device, unsigned index, unsigned id) const;

    std::mutex coreLock;

    std::unique_ptr<Core> core;
    std::unique_ptr<Audio> audio;
    std::unique_ptr<Video> video;
    std::unique_ptr<FPSSync> fpsSync;
    std::unique_ptr<Input> input;
    std::unique_ptr<Rumble> rumble;
};

} //namespace libretrodroid

#endif //LIBRETRODROID_LIBRETRODROID_H
