#include <cstdlib>

struct AThermalManager {};
static AThermalManager manager;
static int releaseCount;

extern "C" AThermalManager* AThermal_acquireManager() {
    return std::getenv("TEST_ACQUIRE_FAIL") ? nullptr : &manager;
}
extern "C" int AThermal_getCurrentThermalStatus(AThermalManager*) {
    const char* value = std::getenv("TEST_THERMAL_STATUS");
    return value ? std::atoi(value) : -1;
}
#ifndef TEST_MISSING_RELEASE
extern "C" void AThermal_releaseManager(AThermalManager*) { ++releaseCount; }
#endif
extern "C" int test_release_count() { return releaseCount; }
