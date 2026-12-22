/*
 *     Onzetec Games: ponte Vulkan para núcleos libretro (GPL v3, como o LibretroDroid).
 *
 *     A textura do núcleo é amostrada pelo Vulkan em um AHardwareBuffer.
 *     O OpenGL lê esse mesmo armazenamento ao aplicar os filtros de saída.
 */

#ifndef LIBRETRODROID_VULKANBRIDGE_H
#define LIBRETRODROID_VULKANBRIDGE_H

#include <mutex>
#include <vector>
#include <atomic>

#include <vulkan/vulkan.h>
#include <android/hardware_buffer.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>

#include "libretro/libretro-common/include/libretro.h"
#include "libretro/libretro-common/include/libretro_vulkan.h"

namespace libretrodroid {

class VulkanBridge {
public:
    /** Situação, lida pelo app: 0 sem Vulkan, 1 preparando, 2 quadros saindo, -1 falhou. */
    enum Status { NONE = 0, STARTING = 1, RUNNING = 2, FAILED = -1 };

    static VulkanBridge& get() {
        static VulkanBridge instance;
        return instance;
    }
    VulkanBridge(VulkanBridge const&) = delete;
    void operator=(VulkanBridge const&) = delete;

    /** O aparelho aguenta (Vulkan 1.1 + AHardwareBuffer)? Testa uma vez e guarda. */
    static bool probe();

    /** Liberado pelo app antes de abrir o jogo (só para núcleos que pedem Vulkan). */
    void setEnabled(bool value) { enabled = value; }
    bool isEnabled() const { return enabled; }

    /** O núcleo aceitou desenhar em Vulkan (SET_HW_RENDER). */
    void setRequested(bool value) { requested = value; }
    bool isRequested() const { return requested; }

    void setNegotiation(const retro_hw_render_context_negotiation_interface_vulkan* iface) { negotiation = iface; }

    /** Cria instância, aparelho e fila. Chamado na linha do OpenGL, antes do context_reset. */
    bool init();
    bool isReady() const { return device != VK_NULL_HANDLE; }

    const retro_hw_render_interface_vulkan* renderInterface() const { return &iface; }

    bool present(unsigned width, unsigned height);
    GLuint texture() const { return state == RUNNING ? targets[front].glTexture : 0; }
    void finishRead();

    // O Android recriou o contexto OpenGL: os objetos GL antigos morreram com ele.
    // Esquece-os (sem apagar) para o próximo quadro montar o destino de novo.
    void forgetGlTarget();

    /** Depois do context_destroy e do retro_deinit do núcleo. */
    void destroy();

    int status() const { return state.load(); }

private:
    VulkanBridge() = default;

    // Funções da interface (o núcleo chama, às vezes de outra linha).
    static void cbSetImage(void* handle, const retro_vulkan_image* image, uint32_t numSemaphores, const VkSemaphore* semaphores, uint32_t srcQueueFamily);
    static uint32_t cbGetSyncIndex(void* handle);
    static uint32_t cbGetSyncIndexMask(void* handle);
    static void cbSetCommandBuffers(void* handle, uint32_t num, const VkCommandBuffer* cmd);
    static void cbWaitSyncIndex(void* handle);
    static void cbLockQueue(void* handle);
    static void cbUnlockQueue(void* handle);
    static void cbSetSignalSemaphore(void* handle, VkSemaphore semaphore);
    static VkInstance cbCreateInstance(void* opaque, const VkInstanceCreateInfo* info);
    static VkDevice cbCreateDevice(VkPhysicalDevice gpu, void* opaque, const VkDeviceCreateInfo* info);

    bool createInstance();
    VkPhysicalDevice pickGpu();
    bool createDevice();
    bool createOwnDevice();
    bool createFrameResources();
    bool createCopyPipeline();
    void destroyCopyPipeline();
    struct SharedTarget;
    bool ensureTarget(SharedTarget& t, unsigned width, unsigned height);
    void destroyTarget(SharedTarget& t);
    bool waitForRead(SharedTarget& t);
    void fail(const char* why);

    static bool hasExtension(VkPhysicalDevice gpu, const char* name);
    static std::vector<const char*> withOurExtensions(const char* const* names, uint32_t count);

private:
    static constexpr uint32_t SYNC_FRAMES = 2;

    bool enabled = false;
    bool requested = false;
    std::atomic<int> state { NONE };
    const retro_hw_render_context_negotiation_interface_vulkan* negotiation = nullptr;

    VkApplicationInfo defaultApp {};
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice gpu = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t queueFamily = 0;
    bool deviceFromCore = false;

    retro_hw_render_interface_vulkan iface {};

    std::mutex queueMutex;
    std::mutex frameMutex;

    // Quadro pedido pelo núcleo.
    bool hasImage = false;
    retro_vulkan_image image {};
    uint32_t imageQueueFamily = VK_QUEUE_FAMILY_IGNORED;
    std::vector<VkSemaphore> waitSemaphores;
    std::vector<VkPipelineStageFlags> waitStages;
    std::vector<VkCommandBuffer> coreCommands;
    VkSemaphore signalSemaphore = VK_NULL_HANDLE;

    std::atomic<uint32_t> syncIndex {0};
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer commands[SYNC_FRAMES] {};
    VkFence fences[SYNC_FRAMES] {};
    bool fencePending[SYNC_FRAMES] {};

    // Desenho da imagem do núcleo no destino.
    VkRenderPass renderPass = VK_NULL_HANDLE;
    VkDescriptorSetLayout setLayout = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
    VkSampler sampler = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool = VK_NULL_HANDLE;
    VkDescriptorSet descriptorSets[SYNC_FRAMES] {};

    // No máximo duas imagens, substituindo a imagem compartilhada + a cópia GL.
    struct SharedTarget {
        unsigned targetWidth = 0, targetHeight = 0;
        AHardwareBuffer* hardwareBuffer = nullptr;
        VkImage targetImage = VK_NULL_HANDLE;
        VkDeviceMemory targetMemory = VK_NULL_HANDLE;
        VkImageView targetView = VK_NULL_HANDLE;
        VkFramebuffer targetFramebuffer = VK_NULL_HANDLE;
        bool targetFresh = true;
        EGLImageKHR eglImage = EGL_NO_IMAGE_KHR;
        GLuint glTexture = 0;
        GLsync readDone = nullptr;
    };
    SharedTarget targets[2] {};
    unsigned front = 0;
    bool singleTarget = false;

    // O produtor pode entregar outro quadro enquanto a fila usa o lote anterior.
    std::vector<VkSemaphore> submitWait;
    std::vector<VkPipelineStageFlags> submitStages;
    std::vector<VkCommandBuffer> submitCommands;

    PFN_vkGetAndroidHardwareBufferPropertiesANDROID getAhbProperties = nullptr;
};

}

#endif //LIBRETRODROID_VULKANBRIDGE_H
