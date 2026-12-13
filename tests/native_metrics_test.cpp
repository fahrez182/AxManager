#include <cassert>
#include <cstdio>
#include <cstring>

#include "../manager/src/main/cpp/RamTurbo.cpp"
#include "../manager/src/main/cpp/CpuTurbo.cpp"

static FILE* input(const char* contents) {
    FILE* file = std::tmpfile();
    assert(file);
    assert(std::fwrite(contents, 1, std::strlen(contents), file) == std::strlen(contents));
    std::rewind(file);
    return file;
}

static jint mem(const char* text, const char* key) {
    FILE* file = input(text);
    jint result = readMemStream(file, key);
    std::fclose(file);
    return result;
}

static jint frequency(const char* text) {
    FILE* file = input(text);
    jint result = readCpuFreq(file);
    std::fclose(file);
    return result;
}

int main() {
    const char* data = "MemAvailableExtra: 999 kB\nMemTotal: 8388608 kB\nMemAvailable: 3145728 kB\n";
    assert(mem(data, "MemTotal") == 8192);
    assert(mem(data, "MemAvailable") == 3072);
    assert(mem("MemAvailableExtra: 1024 kB\n", "MemAvailable") == -1);
    assert(mem("MemTotal: -5 kB\n", "MemTotal") == -1);
    assert(mem("MemTotal: 123 MB\n", "MemTotal") == -1);
    assert(mem("MemTotal: 18446744073709551616 kB\n", "MemTotal") == -1);
    assert(mem("MemTotal: 2199023255552 kB\n", "MemTotal") == -1);
    assert(mem("MemTotal: invalid\n", "MemTotal") == -1);
    assert(mem("", "MemTotal") == -1);
    assert(frequency("2800000\n") == 2800);
    assert(frequency("bad\n") == -1);
    assert(frequency("-1000\n") == -1);
    assert(frequency("0\n") == -1);
    assert(frequency("1000xyz\n") == -1);
    assert(frequency("18446744073709551616\n") == -1);
    assert(frequency("") == -1);
    assert(Java_frb_axeron_manager_util_CpuTurbo_freq(nullptr, nullptr, -1) == -1);
    assert(Java_frb_axeron_manager_util_CpuTurbo_freq(nullptr, nullptr, INT_MAX) == -1);
    assert(Java_com_axeron_tools_RamTurbo_total(nullptr, nullptr) > 0);
    return 0;
}
