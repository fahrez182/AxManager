#include <jni.h>
#include <dlfcn.h>

// libandroid's thermal API is present only on Android 11 and later. Looking up
// the functions at runtime keeps the app loadable on its Android 8 minimum.
#if defined(__ANDROID__)
#include <android/thermal.h>
using Acquire = AThermalManager* (*)();
using Status = AThermalStatus (*)(AThermalManager*);
using Release = void (*)(AThermalManager*);
#else
// Host tests provide a fake libandroid with the same C ABI.
struct AThermalManager;
using Acquire = AThermalManager* (*)();
using Status = int (*)(AThermalManager*);
using Release = void (*)(AThermalManager*);
#endif

extern "C" JNIEXPORT jint JNICALL
Java_frb_axeron_manager_codm_CodmThermal_nativeStatus(JNIEnv*, jobject) {
    void* library = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) return -1;
    auto acquire = reinterpret_cast<Acquire>(dlsym(library, "AThermal_acquireManager"));
    auto status = reinterpret_cast<Status>(dlsym(library, "AThermal_getCurrentThermalStatus"));
    auto release = reinterpret_cast<Release>(dlsym(library, "AThermal_releaseManager"));
    jint result = -1;
    if (acquire && status && release) {
        AThermalManager* manager = acquire();
        if (manager) {
            int value = status(manager);
            if (value >= 0 && value <= 6) result = value;
            release(manager);
        }
    }
    dlclose(library);
    return result;
}
