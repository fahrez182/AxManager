#include <cassert>
#include <fstream>
#include <iterator>
#include <string>
#include <unistd.h>

#include "../manager/src/main/cpp/IoTurbo.cpp"

static void writeFile(const std::string& path, const std::string& content) {
    std::ofstream file(path, std::ios::binary);
    assert(file && (file << content));
}

static std::string readFile(const std::string& path) {
    std::ifstream file(path, std::ios::binary);
    assert(file);
    return {std::istreambuf_iterator<char>(file), std::istreambuf_iterator<char>()};
}

int main() {
    char directory[] = "/tmp/axmanager-io-XXXXXX";
    assert(mkdtemp(directory));
    const std::string dir(directory), source = dir + "/source", dest = dir + "/dest";
    const std::string content = std::string(100000, 'A') + "end";
    writeFile(source, content);
    writeFile(dest, "previous content");

    assert(copyFile((dir + "/missing").c_str(), dest.c_str()) == -1);
    assert(readFile(dest) == "previous content");
    assert(copyFile(dir.c_str(), dest.c_str()) == -1);
    assert(readFile(dest) == "previous content");
    assert(copyFile(source.c_str(), source.c_str()) == -1);
    assert(readFile(source) == content);
    assert(link(source.c_str(), (dir + "/hardlink").c_str()) == 0);
    assert(copyFile(source.c_str(), (dir + "/hardlink").c_str()) == -1);
    assert(readFile(source) == content);
    assert(symlink(source.c_str(), (dir + "/symlink").c_str()) == 0);
    assert(copyFile(source.c_str(), (dir + "/symlink").c_str()) == -1);
    assert(readFile(source) == content);
    assert(copyFile(source.c_str(), dest.c_str()) == 0);
    assert(readFile(dest) == content);
    if (access("/dev/full", W_OK) == 0) assert(copyFile(source.c_str(), "/dev/full") == -2);
    assert(Java_com_axeron_tools_IoTurbo_copy(nullptr, nullptr, nullptr, nullptr) == -1);
    assert(Java_com_axeron_tools_IoTurbo_free(nullptr, nullptr, nullptr) == 0);

    assert(unlink((dir + "/symlink").c_str()) == 0);
    assert(unlink((dir + "/hardlink").c_str()) == 0);
    assert(unlink(source.c_str()) == 0);
    assert(unlink(dest.c_str()) == 0);
    assert(rmdir(dir.c_str()) == 0);
}
