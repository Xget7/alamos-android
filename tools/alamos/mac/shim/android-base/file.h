// The two libbase calls the alamos_wake tests use, for the Mac build only.
#pragma once

#include <mach-o/dyld.h>

#include <cstdint>
#include <fstream>
#include <iterator>
#include <string>

namespace android::base {

inline std::string GetExecutableDirectory() {
    char path[4096];
    uint32_t size = sizeof(path);
    if (_NSGetExecutablePath(path, &size) != 0) return ".";
    const std::string full(path);
    return full.substr(0, full.rfind('/'));
}

inline bool ReadFileToString(const std::string& path, std::string* content) {
    std::ifstream file(path, std::ios::binary);
    if (!file) return false;
    content->assign(std::istreambuf_iterator<char>(file), {});
    return true;
}

} // namespace android::base
