#include <jni.h>
#include <cerrno>
#include <climits>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <cstring>

// meminfo values are reported in kB; return MiB or -1 if unavailable.
static jint readMemStream(FILE* file, const char* key) {
    char line[256];
    const size_t keyLen = std::strlen(key);
    while (std::fgets(line, sizeof(line), file)) {
        if (std::strncmp(line, key, keyLen) != 0 || line[keyLen] != ':') continue;
        const char* start = line + keyLen + 1;
        while (std::isspace(static_cast<unsigned char>(*start))) ++start;
        if (!std::isdigit(static_cast<unsigned char>(*start))) return -1;
        errno = 0;
        char* end = nullptr;
        const unsigned long long kb = std::strtoull(start, &end, 10);
        if (errno == ERANGE || end == start) return -1;
        while (std::isspace(static_cast<unsigned char>(*end))) ++end;
        if (std::strncmp(end, "kB", 2) != 0) return -1;
        end += 2;
        while (std::isspace(static_cast<unsigned char>(*end))) ++end;
        if (*end != '\0' || kb / 1024 > INT_MAX) return -1;
        return static_cast<jint>(kb / 1024);
    }
    return -1;
}

static jint readMem(const char* key) {
    FILE* file = std::fopen("/proc/meminfo", "r");
    if (!file) return -1;
    const jint value = readMemStream(file, key);
    std::fclose(file);
    return value;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_axeron_tools_RamTurbo_avail(JNIEnv*, jclass) {
    return readMem("MemAvailable");
}

extern "C" JNIEXPORT jint JNICALL
Java_com_axeron_tools_RamTurbo_total(JNIEnv*, jclass) {
    return readMem("MemTotal");
}
