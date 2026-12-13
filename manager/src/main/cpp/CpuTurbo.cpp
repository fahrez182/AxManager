#include <jni.h>
#include <unistd.h>
#include <cstdio>
#include <cerrno>
#include <climits>
#include <cctype>
#include <cstdlib>
#include <cstring>

static jint readCpuFreq(FILE* file) {
    char value[64];
    if (!std::fgets(value, sizeof(value), file)) return -1;
    const char* start = value;
    while (std::isspace(static_cast<unsigned char>(*start))) ++start;
    if (!std::isdigit(static_cast<unsigned char>(*start))) return -1;
    errno = 0;
    char* end = nullptr;
    unsigned long long khz = std::strtoull(start, &end, 10);
    if (errno == ERANGE || end == start || khz == 0 || khz / 1000 > INT_MAX) return -1;
    while (std::isspace(static_cast<unsigned char>(*end))) ++end;
    if (*end != '\0' || (std::strlen(value) == sizeof(value) - 1 && value[sizeof(value) - 2] != '\n')) return -1;
    return static_cast<jint>(khz / 1000);
}

extern "C" JNIEXPORT jint JNICALL
Java_frb_axeron_manager_util_CpuTurbo_cores(JNIEnv*, jclass) {
    return (jint)sysconf(_SC_NPROCESSORS_ONLN);
}

extern "C" JNIEXPORT jint JNICALL
Java_frb_axeron_manager_util_CpuTurbo_freq(JNIEnv*, jclass, jint cpu) {
    if (cpu < 0) return -1;
    char path[128];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_cur_freq", cpu);
    FILE* f = fopen(path, "r");
    if (!f) return -1;
    const jint freq = readCpuFreq(f);
    fclose(f);
    return freq;
}
