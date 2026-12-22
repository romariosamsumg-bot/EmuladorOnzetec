/*
 *     Onzetec Games: "grampo" de áudio para os highlights.
 *     Copyright (C) 2026  Romário Marcelino
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 */

#include "audiotap.h"
#include <ctime>
#include <algorithm>
#include <cstring>

namespace libretrodroid {

static int64_t monotonicNs() {
    struct timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t) ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

AudioTap& AudioTap::getInstance() {
    static AudioTap instance;
    return instance;
}

void AudioTap::setEnabled(bool on) {
    std::lock_guard<std::mutex> lock(mutex);
    enabled = on;
    readPos = writePos = count = 0;
    if (!on) {
        ring.clear();
        ring.shrink_to_fit();
    }
}

void AudioTap::setSampleRate(int32_t r) {
    std::lock_guard<std::mutex> lock(mutex);
    if (r != rate) ring.clear();
    rate = r;
    readPos = writePos = count = 0;
}

void AudioTap::push(const int16_t* data, size_t frames) {
    if (!enabled.load(std::memory_order_relaxed) || !frames || !data) return;
    std::lock_guard<std::mutex> lock(mutex);
    if (!enabled.load(std::memory_order_relaxed) || rate <= 0) return;
    if (ring.empty()) ring.resize(static_cast<size_t>(rate) * 4);
    const size_t cap = ring.size();
    const size_t size = frames * 2;
    const size_t n = std::min(cap, size);
    data += size - n;
    // No máximo duas cópias, inclusive ao dar a volta no anel estéreo.
    const size_t first = std::min(n, cap - writePos);
    std::memcpy(ring.data() + writePos, data, first * sizeof(*data));
    if (n > first) std::memcpy(ring.data(), data + first, (n - first) * sizeof(*data));
    writePos += n;
    if (writePos >= cap) writePos -= cap;
    count += n;
    if (count >= cap) {
        count = cap;
        readPos = writePos;
    }
    lastNs = monotonicNs();
}

size_t AudioTap::read(int16_t* out, size_t maxSamples) {
    std::lock_guard<std::mutex> lock(mutex);
    const size_t n = std::min(maxSamples, count) & ~((size_t) 1); // sempre pares (L,R)
    if (!n) return 0;
    const size_t cap = ring.size();
    const size_t first = std::min(n, cap - readPos);
    std::memcpy(out, ring.data() + readPos, first * sizeof(*out));
    if (n > first) std::memcpy(out + first, ring.data(), (n - first) * sizeof(*out));
    readPos += n;
    if (readPos >= cap) readPos -= cap;
    count -= n;
    return n;
}

int64_t AudioTap::lastWriteNs() {
    std::lock_guard<std::mutex> lock(mutex);
    return lastNs;
}

int32_t AudioTap::sampleRate() {
    std::lock_guard<std::mutex> lock(mutex);
    return rate;
}

} // namespace libretrodroid
