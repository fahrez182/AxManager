#include <cassert>
#include <cstdlib>
#include <dlfcn.h>
#include <jni.h>

extern "C" jint Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(JNIEnv*, jobject);

int main() {
    if (std::getenv("TEST_NO_LIB")) {
        assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == -1);
        return 0;
    }
    void* fake = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    assert(fake);
    auto releases = reinterpret_cast<int (*)()>(dlsym(fake, "test_release_count"));
    assert(releases);
    if (std::getenv("TEST_MISSING_RELEASE")) {
        assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == -1);
        assert(releases() == 0);
    } else {
        for (int i = 0; i <= 6; ++i) {
            char value[] = {static_cast<char>('0' + i), '\0'};
            assert(setenv("TEST_THERMAL_STATUS", value, 1) == 0);
            assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == i);
        }
        assert(setenv("TEST_THERMAL_STATUS", "7", 1) == 0);
        assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == -1);
        assert(setenv("TEST_THERMAL_STATUS", "-1", 1) == 0);
        assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == -1);
        assert(releases() == 9);
        assert(setenv("TEST_ACQUIRE_FAIL", "1", 1) == 0);
        assert(Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(nullptr, nullptr) == -1);
        assert(releases() == 9);
    }
    dlclose(fake);
}
