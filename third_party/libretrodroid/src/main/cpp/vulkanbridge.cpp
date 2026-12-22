/*
 *     Onzetec Games: ponte Vulkan para núcleos libretro (GPL v3, como o LibretroDroid).
 */

#include "vulkanbridge.h"

#include <cstring>
#include <algorithm>
#include <string>

#include <GLES2/gl2ext.h>

#include "log.h"
#include "vulkanshaders/copyshaders.h"

namespace libretrodroid {

static const char* const OUR_DEVICE_EXTENSIONS[] = {
    VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
    VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME,
};

static PFNGLEGLIMAGETARGETTEXTURE2DOESPROC glImageTargetTexture = nullptr;
static PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC getNativeClientBuffer = nullptr;
static PFNEGLCREATEIMAGEKHRPROC createEglImage = nullptr;
static PFNEGLDESTROYIMAGEKHRPROC destroyEglImage = nullptr;

static uint32_t instanceVersion() {
    auto enumerate = (PFN_vkEnumerateInstanceVersion) vkGetInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceVersion");
    uint32_t version = VK_API_VERSION_1_0;
    if (enumerate == nullptr || enumerate(&version) != VK_SUCCESS) return VK_API_VERSION_1_0;
    return version;
}

static bool hasGraphicsComputeQueue(VkPhysicalDevice gpu, uint32_t* family) {
    uint32_t count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, nullptr);
    std::vector<VkQueueFamilyProperties> families(count);
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, families.data());
    for (uint32_t i = 0; i < count; i++) {
        VkQueueFlags need = VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT;
        if ((families[i].queueFlags & need) == need && families[i].queueCount > 0) {
            if (family) *family = i;
            return true;
        }
    }
    return false;
}

bool VulkanBridge::hasExtension(VkPhysicalDevice gpu, const char* name) {
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(gpu, nullptr, &count, nullptr) != VK_SUCCESS) return false;
    std::vector<VkExtensionProperties> props(count);
    vkEnumerateDeviceExtensionProperties(gpu, nullptr, &count, props.data());
    return std::any_of(props.begin(), props.end(), [&](const VkExtensionProperties& p) { return strcmp(p.extensionName, name) == 0; });
}

std::vector<const char*> VulkanBridge::withOurExtensions(const char* const* names, uint32_t count) {
    std::vector<const char*> out(names, names + count);
    for (auto ext : OUR_DEVICE_EXTENSIONS) {
        bool present = std::any_of(out.begin(), out.end(), [&](const char* n) { return strcmp(n, ext) == 0; });
        if (!present) out.push_back(ext);
    }
    return out;
}

bool VulkanBridge::probe() {
    static int cached = -1;
    if (cached >= 0) return cached == 1;
    cached = 0;

    if (instanceVersion() < VK_API_VERSION_1_1) {
        LOGI("Vulkan: versão menor que 1.1");
        return false;
    }
    if (eglGetProcAddress("eglGetNativeClientBufferANDROID") == nullptr ||
        eglGetProcAddress("glEGLImageTargetTexture2DOES") == nullptr) {
        LOGI("Vulkan: sem EGLImage de AHardwareBuffer");
        return false;
    }

    VkApplicationInfo app { VK_STRUCTURE_TYPE_APPLICATION_INFO };
    app.pApplicationName = "Onzetec";
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo info { VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO };
    info.pApplicationInfo = &app;
    VkInstance test = VK_NULL_HANDLE;
    if (vkCreateInstance(&info, nullptr, &test) != VK_SUCCESS) return false;

    uint32_t count = 0;
    vkEnumeratePhysicalDevices(test, &count, nullptr);
    std::vector<VkPhysicalDevice> gpus(count);
    vkEnumeratePhysicalDevices(test, &count, gpus.data());
    bool ok = false;
    for (auto candidate : gpus) {
        VkPhysicalDeviceProperties props;
        vkGetPhysicalDeviceProperties(candidate, &props);
        if (props.apiVersion < VK_API_VERSION_1_1) continue;
        if (!hasGraphicsComputeQueue(candidate, nullptr)) continue;
        if (!hasExtension(candidate, OUR_DEVICE_EXTENSIONS[0]) || !hasExtension(candidate, OUR_DEVICE_EXTENSIONS[1])) continue;
        LOGI("Vulkan disponível: %s", props.deviceName);
        ok = true;
        break;
    }
    vkDestroyInstance(test, nullptr);
    cached = ok ? 1 : 0;
    return ok;
}

void VulkanBridge::fail(const char* why) {
    LOGE("Vulkan: %s", why);
    state = FAILED;
}

// ----------------------------------------------------------------- criação

VkInstance VulkanBridge::cbCreateInstance(void* opaque, const VkInstanceCreateInfo* info) {
    VkInstanceCreateInfo copy = *info;
    VkApplicationInfo app {};
    if (info->pApplicationInfo) app = *info->pApplicationInfo;
    else app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    if (app.apiVersion < VK_API_VERSION_1_1) app.apiVersion = VK_API_VERSION_1_1;
    copy.pApplicationInfo = &app;
    VkInstance created = VK_NULL_HANDLE;
    if (vkCreateInstance(&copy, nullptr, &created) != VK_SUCCESS) return VK_NULL_HANDLE;
    return created;
}

bool VulkanBridge::createInstance() {
    const VkApplicationInfo* app = nullptr;
    if (negotiation && negotiation->get_application_info) app = negotiation->get_application_info();
    if (app == nullptr) {
        defaultApp = { VK_STRUCTURE_TYPE_APPLICATION_INFO };
        defaultApp.pApplicationName = "Onzetec";
        defaultApp.pEngineName = "LibretroDroid";
        defaultApp.apiVersion = VK_API_VERSION_1_1;
        app = &defaultApp;
    }

    if (negotiation && negotiation->interface_version >= 2 && negotiation->create_instance) {
        instance = negotiation->create_instance(vkGetInstanceProcAddr, app, &VulkanBridge::cbCreateInstance, this);
        if (instance != VK_NULL_HANDLE) return true;
        LOGI("Vulkan: create_instance do núcleo falhou; criando a nossa");
    }

    VkInstanceCreateInfo info { VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO };
    info.pApplicationInfo = app;
    instance = cbCreateInstance(this, &info);
    return instance != VK_NULL_HANDLE;
}

VkPhysicalDevice VulkanBridge::pickGpu() {
    uint32_t count = 0;
    vkEnumeratePhysicalDevices(instance, &count, nullptr);
    std::vector<VkPhysicalDevice> gpus(count);
    vkEnumeratePhysicalDevices(instance, &count, gpus.data());
    for (auto candidate : gpus) {
        if (hasGraphicsComputeQueue(candidate, nullptr) &&
            hasExtension(candidate, OUR_DEVICE_EXTENSIONS[0]) &&
            hasExtension(candidate, OUR_DEVICE_EXTENSIONS[1])) {
            return candidate;
        }
    }
    return VK_NULL_HANDLE;
}

VkDevice VulkanBridge::cbCreateDevice(VkPhysicalDevice gpu, void* opaque, const VkDeviceCreateInfo* info) {
    VkDeviceCreateInfo copy = *info;
    auto extensions = withOurExtensions(info->ppEnabledExtensionNames, info->enabledExtensionCount);
    copy.enabledExtensionCount = (uint32_t) extensions.size();
    copy.ppEnabledExtensionNames = extensions.data();
    VkDevice created = VK_NULL_HANDLE;
    if (vkCreateDevice(gpu, &copy, nullptr, &created) != VK_SUCCESS) return VK_NULL_HANDLE;
    return created;
}

bool VulkanBridge::createOwnDevice() {
    if (!hasGraphicsComputeQueue(gpu, &queueFamily)) return false;
    float priority = 1.0f;
    VkDeviceQueueCreateInfo queueInfo { VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO };
    queueInfo.queueFamilyIndex = queueFamily;
    queueInfo.queueCount = 1;
    queueInfo.pQueuePriorities = &priority;

    // Sem negociação o núcleo não diz o que precisa: liga os recursos que a placa tem
    // (menos robustBufferAccess, que muda o comportamento e custa desempenho).
    VkPhysicalDeviceFeatures features {};
    vkGetPhysicalDeviceFeatures(gpu, &features);
    features.robustBufferAccess = VK_FALSE;

    VkDeviceCreateInfo info { VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO };
    info.queueCreateInfoCount = 1;
    info.pQueueCreateInfos = &queueInfo;
    info.pEnabledFeatures = &features;
    device = cbCreateDevice(gpu, this, &info);
    if (device == VK_NULL_HANDLE) return false;
    vkGetDeviceQueue(device, queueFamily, 0, &queue);
    return true;
}

bool VulkanBridge::createDevice() {
    gpu = pickGpu();
    if (gpu == VK_NULL_HANDLE) return false;

    if (negotiation) {
        retro_vulkan_context context {};
        bool created = false;
        if (negotiation->interface_version >= 2 && negotiation->create_device2) {
            created = negotiation->create_device2(&context, instance, gpu, VK_NULL_HANDLE, vkGetInstanceProcAddr, &VulkanBridge::cbCreateDevice, this);
            if (!created) {
                LOGI("Vulkan: o núcleo recusou a placa escolhida; deixando ele escolher");
                created = negotiation->create_device2(&context, instance, VK_NULL_HANDLE, VK_NULL_HANDLE, vkGetInstanceProcAddr, &VulkanBridge::cbCreateDevice, this);
            }
        } else if (negotiation->create_device) {
            VkPhysicalDeviceFeatures none {};
            const char* extensions[] = { OUR_DEVICE_EXTENSIONS[0], OUR_DEVICE_EXTENSIONS[1] };
            created = negotiation->create_device(&context, instance, gpu, VK_NULL_HANDLE, vkGetInstanceProcAddr, extensions, 2, nullptr, 0, &none);
        }
        if (created && context.device != VK_NULL_HANDLE) {
            gpu = context.gpu;
            device = context.device;
            queue = context.queue;
            queueFamily = context.queue_family_index;
            deviceFromCore = true;
            return true;
        }
    }
    return createOwnDevice();
}

bool VulkanBridge::createFrameResources() {
    VkCommandPoolCreateInfo poolInfo { VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO };
    poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolInfo.queueFamilyIndex = queueFamily;
    if (vkCreateCommandPool(device, &poolInfo, nullptr, &commandPool) != VK_SUCCESS) return false;

    VkCommandBufferAllocateInfo alloc { VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO };
    alloc.commandPool = commandPool;
    alloc.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    alloc.commandBufferCount = SYNC_FRAMES;
    if (vkAllocateCommandBuffers(device, &alloc, commands) != VK_SUCCESS) return false;

    VkFenceCreateInfo fenceInfo { VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
    for (auto& fence : fences) {
        if (vkCreateFence(device, &fenceInfo, nullptr, &fence) != VK_SUCCESS) return false;
    }

    getAhbProperties = (PFN_vkGetAndroidHardwareBufferPropertiesANDROID)
        vkGetDeviceProcAddr(device, "vkGetAndroidHardwareBufferPropertiesANDROID");
    glImageTargetTexture = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC) eglGetProcAddress("glEGLImageTargetTexture2DOES");
    getNativeClientBuffer = (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC) eglGetProcAddress("eglGetNativeClientBufferANDROID");
    createEglImage = (PFNEGLCREATEIMAGEKHRPROC) eglGetProcAddress("eglCreateImageKHR");
    destroyEglImage = (PFNEGLDESTROYIMAGEKHRPROC) eglGetProcAddress("eglDestroyImageKHR");
    if (!(getAhbProperties && glImageTargetTexture && getNativeClientBuffer && createEglImage && destroyEglImage)) return false;
    return createCopyPipeline();
}

bool VulkanBridge::createCopyPipeline() {
    VkAttachmentDescription attachment {};
    attachment.format = VK_FORMAT_R8G8B8A8_UNORM;
    attachment.samples = VK_SAMPLE_COUNT_1_BIT;
    attachment.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachment.initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
    attachment.finalLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
    VkAttachmentReference colorRef { 0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL };
    VkSubpassDescription subpass {};
    subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    subpass.colorAttachmentCount = 1;
    subpass.pColorAttachments = &colorRef;
    VkRenderPassCreateInfo passInfo { VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO };
    passInfo.attachmentCount = 1;
    passInfo.pAttachments = &attachment;
    passInfo.subpassCount = 1;
    passInfo.pSubpasses = &subpass;
    if (vkCreateRenderPass(device, &passInfo, nullptr, &renderPass) != VK_SUCCESS) return false;

    VkDescriptorSetLayoutBinding binding {};
    binding.binding = 0;
    binding.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    binding.descriptorCount = 1;
    binding.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
    VkDescriptorSetLayoutCreateInfo setInfo { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO };
    setInfo.bindingCount = 1;
    setInfo.pBindings = &binding;
    if (vkCreateDescriptorSetLayout(device, &setInfo, nullptr, &setLayout) != VK_SUCCESS) return false;

    VkPipelineLayoutCreateInfo layoutInfo { VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO };
    layoutInfo.setLayoutCount = 1;
    layoutInfo.pSetLayouts = &setLayout;
    if (vkCreatePipelineLayout(device, &layoutInfo, nullptr, &pipelineLayout) != VK_SUCCESS) return false;

    VkDescriptorPoolSize poolSize { VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, SYNC_FRAMES };
    VkDescriptorPoolCreateInfo poolInfo { VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO };
    poolInfo.maxSets = SYNC_FRAMES;
    poolInfo.poolSizeCount = 1;
    poolInfo.pPoolSizes = &poolSize;
    if (vkCreateDescriptorPool(device, &poolInfo, nullptr, &descriptorPool) != VK_SUCCESS) return false;
    VkDescriptorSetLayout layouts[SYNC_FRAMES];
    for (auto& l : layouts) l = setLayout;
    VkDescriptorSetAllocateInfo allocInfo { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO };
    allocInfo.descriptorPool = descriptorPool;
    allocInfo.descriptorSetCount = SYNC_FRAMES;
    allocInfo.pSetLayouts = layouts;
    if (vkAllocateDescriptorSets(device, &allocInfo, descriptorSets) != VK_SUCCESS) return false;

    // Mesma resolução de origem e destino: ponto a ponto, sem suavizar.
    VkSamplerCreateInfo samplerInfo { VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO };
    samplerInfo.magFilter = VK_FILTER_NEAREST;
    samplerInfo.minFilter = VK_FILTER_NEAREST;
    samplerInfo.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    samplerInfo.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.maxLod = 0.0f;
    if (vkCreateSampler(device, &samplerInfo, nullptr, &sampler) != VK_SUCCESS) return false;

    VkShaderModule vert = VK_NULL_HANDLE, frag = VK_NULL_HANDLE;
    VkShaderModuleCreateInfo vertInfo { VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO };
    vertInfo.codeSize = sizeof(COPY_VERT_SPV);
    vertInfo.pCode = COPY_VERT_SPV;
    VkShaderModuleCreateInfo fragInfo { VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO };
    fragInfo.codeSize = sizeof(COPY_FRAG_SPV);
    fragInfo.pCode = COPY_FRAG_SPV;
    if (vkCreateShaderModule(device, &vertInfo, nullptr, &vert) != VK_SUCCESS) return false;
    if (vkCreateShaderModule(device, &fragInfo, nullptr, &frag) != VK_SUCCESS) {
        vkDestroyShaderModule(device, vert, nullptr);
        return false;
    }

    VkPipelineShaderStageCreateInfo stages[2] {};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vert;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = frag;
    stages[1].pName = "main";
    VkPipelineVertexInputStateCreateInfo vertexInput { VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO };
    VkPipelineInputAssemblyStateCreateInfo assembly { VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO };
    assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    VkPipelineViewportStateCreateInfo viewportState { VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO };
    viewportState.viewportCount = 1;
    viewportState.scissorCount = 1;
    VkPipelineRasterizationStateCreateInfo raster { VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO };
    raster.polygonMode = VK_POLYGON_MODE_FILL;
    raster.cullMode = VK_CULL_MODE_NONE;
    raster.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    raster.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo multisample { VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO };
    multisample.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
    VkPipelineColorBlendAttachmentState blendAttachment {};
    blendAttachment.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    VkPipelineColorBlendStateCreateInfo blend { VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO };
    blend.attachmentCount = 1;
    blend.pAttachments = &blendAttachment;
    VkDynamicState dynamics[] = { VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR };
    VkPipelineDynamicStateCreateInfo dynamic { VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO };
    dynamic.dynamicStateCount = 2;
    dynamic.pDynamicStates = dynamics;

    VkGraphicsPipelineCreateInfo pipelineInfo { VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO };
    pipelineInfo.stageCount = 2;
    pipelineInfo.pStages = stages;
    pipelineInfo.pVertexInputState = &vertexInput;
    pipelineInfo.pInputAssemblyState = &assembly;
    pipelineInfo.pViewportState = &viewportState;
    pipelineInfo.pRasterizationState = &raster;
    pipelineInfo.pMultisampleState = &multisample;
    pipelineInfo.pColorBlendState = &blend;
    pipelineInfo.pDynamicState = &dynamic;
    pipelineInfo.layout = pipelineLayout;
    pipelineInfo.renderPass = renderPass;
    pipelineInfo.subpass = 0;
    VkResult created = vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline);
    vkDestroyShaderModule(device, vert, nullptr);
    vkDestroyShaderModule(device, frag, nullptr);
    return created == VK_SUCCESS;
}

void VulkanBridge::destroyCopyPipeline() {
    if (pipeline) vkDestroyPipeline(device, pipeline, nullptr);
    if (sampler) vkDestroySampler(device, sampler, nullptr);
    if (descriptorPool) vkDestroyDescriptorPool(device, descriptorPool, nullptr);
    if (pipelineLayout) vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
    if (setLayout) vkDestroyDescriptorSetLayout(device, setLayout, nullptr);
    if (renderPass) vkDestroyRenderPass(device, renderPass, nullptr);
    pipeline = VK_NULL_HANDLE;
    sampler = VK_NULL_HANDLE;
    descriptorPool = VK_NULL_HANDLE;
    pipelineLayout = VK_NULL_HANDLE;
    setLayout = VK_NULL_HANDLE;
    renderPass = VK_NULL_HANDLE;
    for (auto& set : descriptorSets) set = VK_NULL_HANDLE;
}

bool VulkanBridge::init() {
    if (isReady()) return true;
    state = STARTING;

    if (!createInstance()) { fail("instância não criada"); return false; }
    if (!createDevice()) { fail("aparelho Vulkan não criado"); return false; }
    VkPhysicalDeviceProperties actual {};
    vkGetPhysicalDeviceProperties(gpu, &actual);
    if (actual.apiVersion < VK_API_VERSION_1_1) { fail("Vulkan 1.1 indisponível"); return false; }
    if (!createFrameResources()) { fail("recursos do quadro não criados"); return false; }

    iface = {};
    iface.interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN;
    iface.interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
    iface.handle = this;
    iface.instance = instance;
    iface.gpu = gpu;
    iface.device = device;
    iface.get_device_proc_addr = vkGetDeviceProcAddr;
    iface.get_instance_proc_addr = vkGetInstanceProcAddr;
    iface.queue = queue;
    iface.queue_index = queueFamily;
    iface.set_image = &VulkanBridge::cbSetImage;
    iface.get_sync_index = &VulkanBridge::cbGetSyncIndex;
    iface.get_sync_index_mask = &VulkanBridge::cbGetSyncIndexMask;
    iface.set_command_buffers = &VulkanBridge::cbSetCommandBuffers;
    iface.wait_sync_index = &VulkanBridge::cbWaitSyncIndex;
    iface.lock_queue = &VulkanBridge::cbLockQueue;
    iface.unlock_queue = &VulkanBridge::cbUnlockQueue;
    iface.set_signal_semaphore = &VulkanBridge::cbSetSignalSemaphore;

    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(gpu, &props);
    LOGI("Vulkan pronto: %s (fila %u, aparelho do núcleo: %d)", props.deviceName, queueFamily, deviceFromCore);
    return true;
}

// ----------------------------------------------------------------- interface do núcleo

void VulkanBridge::cbSetImage(void* handle, const retro_vulkan_image* image, uint32_t numSemaphores, const VkSemaphore* semaphores, uint32_t srcQueueFamily) {
    auto* self = static_cast<VulkanBridge*>(handle);
    std::lock_guard<std::mutex> lock(self->frameMutex);
    self->hasImage = image != nullptr;
    if (image) self->image = *image;
    self->imageQueueFamily = srcQueueFamily;
    if (numSemaphores) self->waitSemaphores.assign(semaphores, semaphores + numSemaphores);
    else self->waitSemaphores.clear();
    self->waitStages.assign(numSemaphores, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
}

uint32_t VulkanBridge::cbGetSyncIndex(void* handle) {
    return static_cast<VulkanBridge*>(handle)->syncIndex;
}

uint32_t VulkanBridge::cbGetSyncIndexMask(void*) {
    return (1u << SYNC_FRAMES) - 1;
}

void VulkanBridge::cbSetCommandBuffers(void* handle, uint32_t num, const VkCommandBuffer* cmd) {
    auto* self = static_cast<VulkanBridge*>(handle);
    std::lock_guard<std::mutex> lock(self->frameMutex);
    if (num) self->coreCommands.assign(cmd, cmd + num);
    else self->coreCommands.clear();
}

void VulkanBridge::cbWaitSyncIndex(void* handle) {
    auto* self = static_cast<VulkanBridge*>(handle);
    uint32_t index = self->syncIndex;
    if (self->fencePending[index]) {
        vkWaitForFences(self->device, 1, &self->fences[index], VK_TRUE, UINT64_MAX);
        vkResetFences(self->device, 1, &self->fences[index]);
        self->fencePending[index] = false;
    }
}

void VulkanBridge::cbLockQueue(void* handle) {
    static_cast<VulkanBridge*>(handle)->queueMutex.lock();
}

void VulkanBridge::cbUnlockQueue(void* handle) {
    static_cast<VulkanBridge*>(handle)->queueMutex.unlock();
}

void VulkanBridge::cbSetSignalSemaphore(void* handle, VkSemaphore semaphore) {
    auto* self = static_cast<VulkanBridge*>(handle);
    std::lock_guard<std::mutex> lock(self->frameMutex);
    self->signalSemaphore = semaphore;
}

// ----------------------------------------------------------------- destino compartilhado

void VulkanBridge::forgetGlTarget() {
    for (auto& t : targets) {
        t.glTexture = 0;
        t.readDone = nullptr;
        if (t.eglImage != EGL_NO_IMAGE_KHR && destroyEglImage)
            destroyEglImage(eglGetCurrentDisplay(), t.eglImage);
        t.eglImage = EGL_NO_IMAGE_KHR;
        t.targetWidth = t.targetHeight = 0;
    }
}

// Chamado na mesma fila GL do desenho. Uma nova cerca cobre inclusive releituras
// do quadro anterior (data nulo no libretro).
void VulkanBridge::finishRead() {
    auto& t = targets[front];
    if (t.readDone) glDeleteSync(t.readDone);
    t.readDone = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    if (!t.readDone) glFinish();
}

bool VulkanBridge::waitForRead(SharedTarget& t) {
    if (!t.readDone) return true;
    auto result = glClientWaitSync(t.readDone, GL_SYNC_FLUSH_COMMANDS_BIT, 2'000'000'000ULL);
    if (result != GL_ALREADY_SIGNALED && result != GL_CONDITION_SATISFIED) {
        fail("OpenGL não liberou a imagem");
        return false;
    }
    glDeleteSync(t.readDone);
    t.readDone = nullptr;
    return true;
}

void VulkanBridge::destroyTarget(SharedTarget& t) {
    if (t.readDone) { glDeleteSync(t.readDone); t.readDone = nullptr; }
    if (t.glTexture) { glDeleteTextures(1, &t.glTexture); t.glTexture = 0; }
    if (t.eglImage != EGL_NO_IMAGE_KHR && destroyEglImage) {
        destroyEglImage(eglGetCurrentDisplay(), t.eglImage);
        t.eglImage = EGL_NO_IMAGE_KHR;
    }
    if (device != VK_NULL_HANDLE) {
        if (t.targetFramebuffer) { vkDestroyFramebuffer(device, t.targetFramebuffer, nullptr); t.targetFramebuffer = VK_NULL_HANDLE; }
        if (t.targetView) { vkDestroyImageView(device, t.targetView, nullptr); t.targetView = VK_NULL_HANDLE; }
        if (t.targetImage) { vkDestroyImage(device, t.targetImage, nullptr); t.targetImage = VK_NULL_HANDLE; }
        if (t.targetMemory) { vkFreeMemory(device, t.targetMemory, nullptr); t.targetMemory = VK_NULL_HANDLE; }
    }
    if (t.hardwareBuffer) { AHardwareBuffer_release(t.hardwareBuffer); t.hardwareBuffer = nullptr; }
    t.targetWidth = t.targetHeight = 0;
}

bool VulkanBridge::ensureTarget(SharedTarget& t, unsigned width, unsigned height) {
    if (width == t.targetWidth && height == t.targetHeight && t.targetImage != VK_NULL_HANDLE) return true;

    // Os quadros anteriores podem ainda estar usando o destino antigo.
    for (uint32_t i = 0; i < SYNC_FRAMES; i++) {
        if (fencePending[i]) {
            vkWaitForFences(device, 1, &fences[i], VK_TRUE, UINT64_MAX);
            vkResetFences(device, 1, &fences[i]);
            fencePending[i] = false;
        }
    }
    destroyTarget(t);

    AHardwareBuffer_Desc desc {};
    desc.width = width;
    desc.height = height;
    desc.layers = 1;
    desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
    if (AHardwareBuffer_allocate(&desc, &t.hardwareBuffer) != 0) { t.hardwareBuffer = nullptr; return false; }

    VkAndroidHardwareBufferFormatPropertiesANDROID formatProps { VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID };
    VkAndroidHardwareBufferPropertiesANDROID props { VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID };
    props.pNext = &formatProps;
    if (getAhbProperties(device, t.hardwareBuffer, &props) != VK_SUCCESS || props.memoryTypeBits == 0) return false;

    VkExternalMemoryImageCreateInfo external { VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO };
    external.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    VkImageCreateInfo imageInfo { VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO };
    imageInfo.pNext = &external;
    imageInfo.imageType = VK_IMAGE_TYPE_2D;
    imageInfo.format = VK_FORMAT_R8G8B8A8_UNORM;
    imageInfo.extent = { width, height, 1 };
    imageInfo.mipLevels = 1;
    imageInfo.arrayLayers = 1;
    imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageInfo.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(device, &imageInfo, nullptr, &t.targetImage) != VK_SUCCESS) { t.targetImage = VK_NULL_HANDLE; return false; }

    VkImportAndroidHardwareBufferInfoANDROID importInfo { VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID };
    importInfo.buffer = t.hardwareBuffer;
    VkMemoryDedicatedAllocateInfo dedicated { VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO };
    dedicated.pNext = &importInfo;
    dedicated.image = t.targetImage;
    VkMemoryAllocateInfo alloc { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO };
    alloc.pNext = &dedicated;
    alloc.allocationSize = props.allocationSize;
    uint32_t typeIndex = 0;
    while (typeIndex < 32 && !(props.memoryTypeBits & (1u << typeIndex))) typeIndex++;
    alloc.memoryTypeIndex = typeIndex;
    if (vkAllocateMemory(device, &alloc, nullptr, &t.targetMemory) != VK_SUCCESS) { t.targetMemory = VK_NULL_HANDLE; return false; }
    if (vkBindImageMemory(device, t.targetImage, t.targetMemory, 0) != VK_SUCCESS) return false;

    VkImageViewCreateInfo viewInfo { VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO };
    viewInfo.image = t.targetImage;
    viewInfo.viewType = VK_IMAGE_VIEW_TYPE_2D;
    viewInfo.format = VK_FORMAT_R8G8B8A8_UNORM;
    viewInfo.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    if (vkCreateImageView(device, &viewInfo, nullptr, &t.targetView) != VK_SUCCESS) { t.targetView = VK_NULL_HANDLE; return false; }
    VkFramebufferCreateInfo fbInfo { VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO };
    fbInfo.renderPass = renderPass;
    fbInfo.attachmentCount = 1;
    fbInfo.pAttachments = &t.targetView;
    fbInfo.width = width;
    fbInfo.height = height;
    fbInfo.layers = 1;
    if (vkCreateFramebuffer(device, &fbInfo, nullptr, &t.targetFramebuffer) != VK_SUCCESS) { t.targetFramebuffer = VK_NULL_HANDLE; return false; }

    EGLClientBuffer client = getNativeClientBuffer(t.hardwareBuffer);
    const EGLint attrs[] = { EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE };
    t.eglImage = createEglImage(eglGetCurrentDisplay(), EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client, attrs);
    if (t.eglImage == EGL_NO_IMAGE_KHR) return false;

    glGenTextures(1, &t.glTexture);
    glBindTexture(GL_TEXTURE_2D, t.glTexture);
    glImageTargetTexture(GL_TEXTURE_2D, (GLeglImageOES) t.eglImage);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glBindTexture(GL_TEXTURE_2D, 0);

    // Valida a importação uma vez. Nenhum framebuffer GL extra fica alocado.
    GLuint check = 0;
    glGenFramebuffers(1, &check);
    if (!check || !t.glTexture) {
        if (check) glDeleteFramebuffers(1, &check);
        return false;
    }
    glBindFramebuffer(GL_READ_FRAMEBUFFER, check);
    glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, t.glTexture, 0);
    bool complete = glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
    glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
    glDeleteFramebuffers(1, &check);
    if (!complete) return false;

    t.targetWidth = width;
    t.targetHeight = height;
    t.targetFresh = true;
    return true;
}

// ----------------------------------------------------------------- quadro

bool VulkanBridge::present(unsigned width, unsigned height) {
    if (!isReady() || state == FAILED || width == 0 || height == 0) return false;

    retro_vulkan_image frame {};
    uint32_t frameQueueFamily;
    auto& semaphores = submitWait;
    auto& stages = submitStages;
    auto& extra = submitCommands;
    semaphores.clear();
    stages.clear();
    extra.clear();
    VkSemaphore signal;
    {
        std::lock_guard<std::mutex> lock(frameMutex);
        if (!hasImage) return false;
        frame = image;
        frameQueueFamily = imageQueueFamily;
        semaphores.swap(waitSemaphores);
        stages.swap(waitStages);
        extra.swap(coreCommands);
        signal = signalSemaphore;
        signalSemaphore = VK_NULL_HANDLE;
    }

    // Nunca sobrescrever a textura que o GL ainda lê. Alternar os destinos
    // dá um quadro inteiro de folga sem acrescentar atraso na apresentação.
    unsigned next = singleTarget || !targets[front].glTexture ? front : (front ^ 1u);
    if (!waitForRead(targets[next])) return false;
    if (!ensureTarget(targets[next], width, height)) {
        destroyTarget(targets[next]);
        if (next == front) { fail("imagem compartilhada indisponível"); return false; }
        // Memória apertada: reutiliza um único destino com a mesma proteção.
        next = front;
        singleTarget = true;
        if (!waitForRead(targets[next])) return false;
        if (!ensureTarget(targets[next], width, height)) {
            destroyTarget(targets[next]);
            fail("destino compartilhado com o OpenGL não criado");
            return false;
        }
    }
    auto& target = targets[next];

    uint32_t index = syncIndex;
    if (fencePending[index]) {
        vkWaitForFences(device, 1, &fences[index], VK_TRUE, UINT64_MAX);
        vkResetFences(device, 1, &fences[index]);
        fencePending[index] = false;
    }

    VkCommandBuffer cmd = commands[index];
    vkResetCommandBuffer(cmd, 0);
    VkCommandBufferBeginInfo begin { VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO };
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(cmd, &begin);

    // A imagem do núcleo é lida como textura (o que o libretro garante); precisa estar num
    // layout de leitura. Se não estiver, muda e devolve no fim.
    VkImage source = frame.create_info.image;
    VkImageSubresourceRange range = frame.create_info.subresourceRange;
    VkImageLayout readLayout = frame.image_layout == VK_IMAGE_LAYOUT_GENERAL ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    bool otherFamily = frameQueueFamily != VK_QUEUE_FAMILY_IGNORED && frameQueueFamily != queueFamily;

    VkImageMemoryBarrier before[2] {};
    before[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    before[0].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
    before[0].dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    before[0].oldLayout = frame.image_layout;
    before[0].newLayout = readLayout;
    before[0].srcQueueFamilyIndex = otherFamily ? frameQueueFamily : VK_QUEUE_FAMILY_IGNORED;
    before[0].dstQueueFamilyIndex = otherFamily ? queueFamily : VK_QUEUE_FAMILY_IGNORED;
    before[0].image = source;
    before[0].subresourceRange = range;

    before[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    before[1].srcAccessMask = 0;
    before[1].dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    before[1].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    before[1].newLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
    // Vindo do OpenGL (fora do Vulkan): pega a imagem de volta da fila "estrangeira".
    before[1].srcQueueFamilyIndex = target.targetFresh ? VK_QUEUE_FAMILY_IGNORED : VK_QUEUE_FAMILY_FOREIGN_EXT;
    before[1].dstQueueFamilyIndex = target.targetFresh ? VK_QUEUE_FAMILY_IGNORED : queueFamily;
    before[1].image = target.targetImage;
    before[1].subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
        VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
        0, 0, nullptr, 0, nullptr, 2, before);

    VkDescriptorImageInfo imageInfo { sampler, frame.image_view, readLayout };
    VkWriteDescriptorSet write { VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET };
    write.dstSet = descriptorSets[index];
    write.dstBinding = 0;
    write.descriptorCount = 1;
    write.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    write.pImageInfo = &imageInfo;
    vkUpdateDescriptorSets(device, 1, &write, 0, nullptr);

    VkRenderPassBeginInfo passBegin { VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO };
    passBegin.renderPass = renderPass;
    passBegin.framebuffer = target.targetFramebuffer;
    passBegin.renderArea = { { 0, 0 }, { width, height } };
    vkCmdBeginRenderPass(cmd, &passBegin, VK_SUBPASS_CONTENTS_INLINE);
    vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
    vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipelineLayout, 0, 1, &descriptorSets[index], 0, nullptr);
    // Vulkan 1.1: inverte Y neste passe. O GL já recebe a origem embaixo.
    VkViewport viewport { 0.0f, (float) height, (float) width, -(float) height, 0.0f, 1.0f };
    VkRect2D scissor { { 0, 0 }, { width, height } };
    vkCmdSetViewport(cmd, 0, 1, &viewport);
    vkCmdSetScissor(cmd, 0, 1, &scissor);
    vkCmdDraw(cmd, 3, 1, 0, 0);
    vkCmdEndRenderPass(cmd);

    VkImageMemoryBarrier after[2] {};
    after[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    after[0].srcAccessMask = VK_ACCESS_SHADER_READ_BIT;
    after[0].dstAccessMask = 0;
    after[0].oldLayout = readLayout;
    after[0].newLayout = frame.image_layout == VK_IMAGE_LAYOUT_UNDEFINED ? readLayout : frame.image_layout;
    after[0].srcQueueFamilyIndex = otherFamily ? queueFamily : VK_QUEUE_FAMILY_IGNORED;
    after[0].dstQueueFamilyIndex = otherFamily ? frameQueueFamily : VK_QUEUE_FAMILY_IGNORED;
    after[0].image = source;
    after[0].subresourceRange = range;

    after[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    after[1].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    after[1].dstAccessMask = 0;
    after[1].oldLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
    after[1].newLayout = VK_IMAGE_LAYOUT_GENERAL;
    // Entrega para o OpenGL.
    after[1].srcQueueFamilyIndex = queueFamily;
    after[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
    after[1].image = target.targetImage;
    after[1].subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
        VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 2, after);
    vkEndCommandBuffer(cmd);
    target.targetFresh = false;

    extra.push_back(cmd);
    VkSubmitInfo submit { VK_STRUCTURE_TYPE_SUBMIT_INFO };
    submit.waitSemaphoreCount = (uint32_t) semaphores.size();
    submit.pWaitSemaphores = semaphores.data();
    submit.pWaitDstStageMask = stages.data();
    submit.commandBufferCount = (uint32_t) extra.size();
    submit.pCommandBuffers = extra.data();
    if (signal != VK_NULL_HANDLE) {
        submit.signalSemaphoreCount = 1;
        submit.pSignalSemaphores = &signal;
    }
    VkResult result;
    {
        std::lock_guard<std::mutex> lock(queueMutex);
        result = vkQueueSubmit(queue, 1, &submit, fences[index]);
    }
    if (result != VK_SUCCESS) {
        fail(result == VK_ERROR_DEVICE_LOST ? "placa de vídeo perdida" : "envio do quadro falhou");
        return false;
    }

    // O OpenGL só lê depois que a cópia terminar.
    VkResult waited = vkWaitForFences(device, 1, &fences[index], VK_TRUE, 2'000'000'000ULL);
    if (waited == VK_SUCCESS) {
        vkResetFences(device, 1, &fences[index]);
    } else {
        fencePending[index] = true;
        if (waited == VK_ERROR_DEVICE_LOST) { fail("placa de vídeo perdida"); return false; }
        // O buffer ainda pertence ao Vulkan. Não deixe o GL ler uma gravação incompleta.
        fail("tempo de cópia do quadro excedido");
        return false;
    }
    syncIndex = (syncIndex + 1) % SYNC_FRAMES;

    front = next;
    if (state != FAILED) state = RUNNING;
    return true;
}

void VulkanBridge::destroy() {
    if (device != VK_NULL_HANDLE) {
        {
            std::lock_guard<std::mutex> lock(queueMutex);
            vkDeviceWaitIdle(device);
        }
        if (eglGetCurrentContext() == EGL_NO_CONTEXT) forgetGlTarget();
        for (auto& t : targets) destroyTarget(t);
        front = 0;
        singleTarget = false;
        for (auto& fence : fences) {
            if (fence) vkDestroyFence(device, fence, nullptr);
            fence = VK_NULL_HANDLE;
        }
        if (commandPool) vkDestroyCommandPool(device, commandPool, nullptr);
        commandPool = VK_NULL_HANDLE;
        destroyCopyPipeline();
    }
    if (negotiation && negotiation->destroy_device && (device != VK_NULL_HANDLE || instance != VK_NULL_HANDLE)) {
        negotiation->destroy_device();
    }
    if (device != VK_NULL_HANDLE) vkDestroyDevice(device, nullptr);
    if (instance != VK_NULL_HANDLE) vkDestroyInstance(instance, nullptr);

    device = VK_NULL_HANDLE;
    instance = VK_NULL_HANDLE;
    gpu = VK_NULL_HANDLE;
    queue = VK_NULL_HANDLE;
    deviceFromCore = false;
    negotiation = nullptr;
    requested = false;
    hasImage = false;
    waitSemaphores.clear();
    waitStages.clear();
    coreCommands.clear();
    signalSemaphore = VK_NULL_HANDLE;
    syncIndex = 0;
    for (bool& pending : fencePending) pending = false;
    iface = {};
    state = NONE;
}

}
