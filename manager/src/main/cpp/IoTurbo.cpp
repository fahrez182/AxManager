#include <jni.h>
#include <cerrno>
#include <climits>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <unistd.h>

// 0 = copied, -1 = source/open/read failure, -2 = destination/write failure.
static jint copyFile(const char* source, const char* destination) {
    int in = open(source, O_RDONLY | O_CLOEXEC);
    if (in < 0) return -1;
    struct stat sourceStat;
    if (fstat(in, &sourceStat) != 0 || S_ISDIR(sourceStat.st_mode)) {
        close(in);
        return -1;
    }
    int out = open(destination, O_WRONLY | O_CREAT | O_CLOEXEC, 0644);
    if (out < 0) {
        close(in);
        return -1;
    }
    struct stat destinationStat;
    if (fstat(out, &destinationStat) != 0 ||
        (sourceStat.st_dev == destinationStat.st_dev && sourceStat.st_ino == destinationStat.st_ino)) {
        close(in);
        close(out);
        return -1;
    }
    if (S_ISREG(destinationStat.st_mode) && ftruncate(out, 0) != 0) {
        close(in);
        close(out);
        return -2;
    }

    char buffer[65536];
    jint result = 0;
    for (;;) {
        ssize_t count = read(in, buffer, sizeof(buffer));
        if (count < 0) {
            if (errno == EINTR) continue;
            result = -1;
            break;
        }
        if (count == 0) break;
        ssize_t offset = 0;
        while (offset < count) {
            ssize_t written = write(out, buffer + offset, count - offset);
            if (written < 0 && errno == EINTR) continue;
            if (written <= 0) { result = -2; break; }
            offset += written;
        }
        if (result != 0) break;
    }
    if (close(out) != 0 && result == 0) result = -2;
    close(in);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_axeron_tools_IoTurbo_copy(JNIEnv* env, jclass, jstring s_, jstring d_) {
    if (!s_ || !d_) return -1;
    const char* source = env->GetStringUTFChars(s_, nullptr);
    if (!source) return -1;
    const char* destination = env->GetStringUTFChars(d_, nullptr);
    if (!destination) {
        env->ReleaseStringUTFChars(s_, source);
        return -1;
    }
    const jint result = copyFile(source, destination);
    env->ReleaseStringUTFChars(d_, destination);
    env->ReleaseStringUTFChars(s_, source);
    return result;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_axeron_tools_IoTurbo_free(JNIEnv* env, jclass, jstring p_) {
    if (!p_) return 0;
    const char* path = env->GetStringUTFChars(p_, nullptr);
    if (!path) return 0;
    struct statvfs st;
    jlong freeBytes = 0;
    if (statvfs(path, &st) == 0 && st.f_frsize != 0 &&
        st.f_bavail <= static_cast<unsigned long long>(LLONG_MAX) / st.f_frsize) {
        freeBytes = static_cast<jlong>(static_cast<unsigned long long>(st.f_bavail) * st.f_frsize);
    }
    env->ReleaseStringUTFChars(p_, path);
    return freeBytes;
}
