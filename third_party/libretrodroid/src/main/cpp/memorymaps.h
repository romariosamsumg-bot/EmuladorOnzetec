/*
 * Onzetec Games: cópia do mapa de memória que o núcleo informa (RETRO_ENVIRONMENT_SET_MEMORY_MAPS).
 * O núcleo pode liberar o mapa dele depois da chamada; a cópia fica até o núcleo fechar.
 */

#ifndef LIBRETRODROID_MEMORYMAPS_H
#define LIBRETRODROID_MEMORYMAPS_H

#include <vector>

#include "libretro.h"

namespace libretrodroid {

class MemoryMaps {
public:
    void set(const retro_memory_map* received) {
        descriptors.clear();
        if (received != nullptr && received->descriptors != nullptr) {
            descriptors.assign(received->descriptors, received->descriptors + received->num_descriptors);
        }
        // Os nomes de espaço de endereço não são usados pelas conquistas; não guarda ponteiro solto.
        for (auto& descriptor : descriptors) descriptor.addrspace = nullptr;
        map.descriptors = descriptors.empty() ? nullptr : descriptors.data();
        map.num_descriptors = (unsigned) descriptors.size();
    }

    void clear() { set(nullptr); }

    /** O mapa copiado, ou nulo se o núcleo não informou nenhum. */
    const retro_memory_map* get() const { return descriptors.empty() ? nullptr : &map; }

private:
    std::vector<retro_memory_descriptor> descriptors;
    retro_memory_map map {};
};

} // namespace libretrodroid

#endif // LIBRETRODROID_MEMORYMAPS_H
