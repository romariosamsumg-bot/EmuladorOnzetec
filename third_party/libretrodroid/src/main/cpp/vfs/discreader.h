// Onzetec Games. Leitura posicional de discos virtuais somente para leitura. GPL-3.0.
#pragma once
#include <algorithm>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <memory>
#include <new>
#include <unistd.h>

namespace libretrodroid {
class DiscReader {
    static constexpr size_t WINDOW = 64 * 1024;
    static constexpr size_t SMALL = 8 * 1024;
    std::unique_ptr<uint8_t[]> buffer;
    int64_t start = 0, next = -1;
    size_t valid = 0;
    bool disabled = false;

    static ssize_t at(int fd, void* data, size_t length, int64_t offset) {
        ssize_t n;
        do {
            n = pread64(fd, data, length, static_cast<off64_t>(offset));
        } while (n < 0 && errno == EINTR);
        return n;
    }

public:
    int64_t read(int fd, int64_t size, int64_t& pos, void* data, uint64_t len) {
        if (!len || pos >= size) return 0;
        if (pos < 0 || !data) return -1;
        auto* out = static_cast<uint8_t*>(data);
        int64_t done = 0;
        const int64_t wanted = static_cast<int64_t>(std::min<uint64_t>(len, size - pos));
        while (done < wanted) {
            size_t part = static_cast<size_t>(std::min<int64_t>(wanted - done, 0x7ffff000));
            const bool hit = pos >= start && pos - start < static_cast<int64_t>(valid);
            if (hit) {
                const auto index = static_cast<size_t>(pos - start);
                part = std::min(part, valid - index);
                std::memcpy(out + done, buffer.get() + index, part);
            } else {
                // Só antecipa após leituras contíguas pequenas. Saltos e blocos
                // grandes continuam indo direto para a memória do núcleo.
                if (!disabled && pos == next && wanted <= static_cast<int64_t>(SMALL)) {
                    if (!buffer) buffer.reset(new (std::nothrow) uint8_t[WINDOW]);
                    valid = 0;
                    if (buffer) {
                        const auto n = at(fd, buffer.get(), std::min<int64_t>(WINDOW, size - pos), pos);
                        if (n > 0) {
                            start = pos;
                            valid = static_cast<size_t>(n);
                            continue;
                        }
                    }
                    // Provedor que não permite a janela ou pouca memória.
                    disabled = true;
                }
                const auto n = at(fd, out + done, part, pos);
                if (n <= 0) return done ? done : n;
                part = static_cast<size_t>(n);
            }
            pos += part;
            done += part;
            next = pos;
        }
        return done;
    }
};
}
