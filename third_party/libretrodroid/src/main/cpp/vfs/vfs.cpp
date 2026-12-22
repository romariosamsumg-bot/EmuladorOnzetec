/*
 *     Copyright (C) 2021  Filippo Scognamiglio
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

#include "vfs.h"

#include <unistd.h>
#include <optional>
#include <cerrno>
#include <climits>
#include <cstdint>
#include <sys/stat.h>

#include "vfs/vfs_implementation.h"
#include "../log.h"
#include "../utils/utils.h"

namespace libretrodroid {

VFS::VirtualHandle* VFS::asVirtual(struct retro_vfs_file_handle* stream) {
    if (stream == nullptr) return nullptr;
    auto& vfs = VFS::getInstance();
    std::lock_guard<std::mutex> lock(vfs.handlesLock);
    return vfs.virtualHandles.count(stream) > 0 ? reinterpret_cast<VirtualHandle*>(stream) : nullptr;
}

const char *VFS::path(struct retro_vfs_file_handle* stream) {
    LOGV("VFS Calling path");
    if (auto* v = asVirtual(stream)) return v->path.c_str();
    return retro_vfs_file_get_path_impl(stream);
}

struct retro_vfs_file_handle* VFS::open(const char* path, unsigned int mode, unsigned int hints) {
    LOGV("VFS Calling open: %s %i", path, mode);
    auto result = VFS::getInstance().virtualOpen(path, mode, hints);
    if (result != nullptr) {
        return result;
    }

    return retro_vfs_file_open_impl(path, mode, hints);
}

int VFS::close(struct retro_vfs_file_handle *stream) {
    LOGV("VFS Calling close");
    if (auto* v = asVirtual(stream)) {
        auto& vfs = VFS::getInstance();
        {
            std::lock_guard<std::mutex> lock(vfs.handlesLock);
            vfs.virtualHandles.erase(stream);
        }
        ::close(v->fd);
        delete v;
        return 0;
    }
    return retro_vfs_file_close_impl(stream);
}

int64_t VFS::size(struct retro_vfs_file_handle *stream) {
    LOGV("VFS Calling size");
    if (auto* v = asVirtual(stream)) return v->size;
    return retro_vfs_file_size_impl(stream);
}

int64_t VFS::tell(struct retro_vfs_file_handle *stream) {
    LOGV("VFS Calling tell");
    if (auto* v = asVirtual(stream)) return v->position;
    return retro_vfs_file_tell_impl(stream);
}

int64_t VFS::seek(struct retro_vfs_file_handle *stream, int64_t offset, int seek_position) {
    LOGV("VFS Calling seek");
    if (auto* v = asVirtual(stream)) {
        int64_t base = 0;
        switch (seek_position) {
            case RETRO_VFS_SEEK_POSITION_START: base = 0; break;
            case RETRO_VFS_SEEK_POSITION_CURRENT: base = v->position; break;
            case RETRO_VFS_SEEK_POSITION_END: base = v->size; break;
            default: return -1;
        }
        if (offset > INT64_MAX - base) return -1;
        int64_t target = base + offset;
        if (target < 0) return -1;
        v->position = target;
        return target;
    }
    return retro_vfs_file_seek_impl(stream, offset, seek_position);
}

int64_t VFS::read(struct retro_vfs_file_handle *stream, void *s, uint64_t len) {
    LOGV("VFS Calling read");
    if (auto* v = asVirtual(stream)) {
        if (v->disc) return v->disc->read(v->fd, v->size, v->position, s, len);
        auto* out = static_cast<uint8_t*>(s);
        uint64_t done = 0;
        while (done < len && v->position < v->size) {
            ssize_t got = pread64(v->fd, out + done, (size_t) (len - done), (off64_t) v->position);
            if (got < 0) {
                if (errno == EINTR) continue;
                return done > 0 ? (int64_t) done : -1;
            }
            if (got == 0) break;
            done += (uint64_t) got;
            v->position += got;
        }
        return (int64_t) done;
    }
    return retro_vfs_file_read_impl(stream, s, len);
}

int64_t VFS::write(struct retro_vfs_file_handle *stream, const void *s, uint64_t len) {
    LOGV("VFS Calling write");
    if (asVirtual(stream)) return -1; // jogo aberto só para leitura
    return retro_vfs_file_write_impl(stream, s, len);
}

int VFS::flush(struct retro_vfs_file_handle *stream) {
    LOGV("VFS Calling flush");
    if (asVirtual(stream)) return 0;
    return retro_vfs_file_flush_impl(stream);
}

int VFS::remove(const char *path) {
    LOGV("VFS Calling remove");
    if (VFS::getInstance().findVirtualFile(path) != nullptr) return -1;
    return retro_vfs_file_remove_impl(path);
}

int VFS::rename(const char *old_path, const char *new_path) {
    LOGV("VFS Calling rename");
    return retro_vfs_file_rename_impl(old_path, new_path);
}

int64_t VFS::truncate(struct retro_vfs_file_handle* stream, int64_t length) {
    LOGV("VFS Calling truncate");
    if (asVirtual(stream)) return -1;
    return retro_vfs_file_truncate_impl(stream, length);
}

int VFS::stat(const char *path, int32_t *size) {
    VFSFile* virtualFile = VFS::getInstance().findVirtualFile(path);
    if (virtualFile != nullptr) {
        struct stat64 info {};
        if (fstat64(virtualFile->getFD(), &info) != 0) return 0;
        if (size != nullptr) {
            *size = info.st_size > INT32_MAX ? INT32_MAX : (int32_t) info.st_size;
        }
        return RETRO_VFS_STAT_IS_VALID;
    }
    return retro_vfs_stat_impl(path, size);
}

int VFS::mkdir(const char *dir) {
    return retro_vfs_mkdir_impl(dir);
}

struct retro_vfs_dir_handle* VFS::opendir(const char *dir, bool include_hidden) {
    return retro_vfs_opendir_impl(dir, include_hidden);
}

bool VFS::readdir(struct retro_vfs_dir_handle *dirstream) {
    return retro_vfs_readdir_impl(dirstream);
}

const char* VFS::direntGetName(struct retro_vfs_dir_handle *dirstream) {
    return retro_vfs_dirent_get_name_impl(dirstream);
}

bool VFS::direntIsDir(struct retro_vfs_dir_handle *dirstream) {
    return retro_vfs_dirent_is_dir_impl(dirstream);
}

int VFS::closedir(struct retro_vfs_dir_handle *dirstream) {
    return retro_vfs_closedir_impl(dirstream);
}

retro_vfs_interface * VFS::getInterface() {
    return new retro_vfs_interface {
        /* Introduced in VFS API v1 */
        &VFS::path,
        &VFS::open,
        &VFS::close,
        &VFS::size,
        &VFS::tell,
        &VFS::seek,
        &VFS::read,
        &VFS::write,
        &VFS::flush,
        &VFS::remove,
        &VFS::rename,

        /* Introduced in VFS API v2 */
        &VFS::truncate,

        /* Introduced in VFS API v3 */
        &VFS::stat,
        &VFS::mkdir,
        &VFS::opendir,
        &VFS::readdir,
        &VFS::direntGetName,
        &VFS::direntIsDir,
        &VFS::closedir
    };
}

void VFS::initialize(std::vector<VFSFile> files) {
    this->virtualFiles = std::move(files);
}

void VFS::deinitialize() {
    virtualFiles.clear();
}

struct retro_vfs_file_handle* VFS::virtualOpen(const char *path, unsigned int mode, unsigned int hints) {
    LOGV("VFS Calling open: %s %i", path, mode);

    VFSFile* virtualFile = findVirtualFile(path);

    if (virtualFile == nullptr) {
        return nullptr;
    }

    if ((mode & RETRO_VFS_FILE_ACCESS_WRITE) != 0) {
        LOGE("VFS Virtual file is read only: %s", path);
        return nullptr;
    }

    LOGD("VFS Performing virtual file open: %s", virtualFile->getFileName().data());

    int duplicateFD = dup(virtualFile->getFD());
    if (duplicateFD < 0) return nullptr;

    struct stat64 info {};
    if (fstat64(duplicateFD, &info) != 0) {
        ::close(duplicateFD);
        return nullptr;
    }

    auto* handle = new VirtualHandle { duplicateFD, 0, (int64_t) info.st_size, virtualFile->getFileName(), nullptr };
    // Ps2Launch.openDirect usa uma pasta exclusiva para os discos do seletor.
    if (handle->path.find("/rom-vfs/") != std::string::npos)
        handle->disc.reset(new (std::nothrow) DiscReader);
    {
        std::lock_guard<std::mutex> lock(handlesLock);
        virtualHandles.insert(handle);
    }
    return reinterpret_cast<struct retro_vfs_file_handle*>(handle);
}

VFSFile* VFS::findVirtualFile(const char *path) {
    for (auto& virtualFile : virtualFiles) {
        if (strcmp(path, virtualFile.getFileName().data()) == 0) {
            return &virtualFile;
        }
    }
    return nullptr;
}

} // namespace libretrodroid