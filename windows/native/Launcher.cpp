// StarReader's Windows GUI entry point. Embed the bundled VM with the public JNI Invocation API.
// Neither the invoking directory nor user-supplied document names are part of the class path.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <shellapi.h>
#include <jni.h>
#include <string>
#include <vector>
#include <memory>
#include <stdexcept>
#include "ReaderClasspath.h"

namespace {
using CreateVm = jint (JNICALL *)(JavaVM**, void**, void*);
constexpr size_t kMaxPath = 32768;
static_assert(sizeof(wchar_t) == sizeof(jchar));

std::wstring absolutePath(const wchar_t* input) {
    std::wstring result(kMaxPath, L'\0');
    const DWORD len = GetFullPathNameW(input, static_cast<DWORD>(result.size()), result.data(), nullptr);
    if (!len || len >= result.size()) throw std::runtime_error("document path");
    result.resize(len);
    return result;
}

std::wstring installationDirectory() {
    std::wstring exe(kMaxPath, L'\0');
    const DWORD len = GetModuleFileNameW(nullptr, exe.data(), static_cast<DWORD>(exe.size()));
    if (!len || len >= exe.size()) throw std::runtime_error("installation path");
    exe.resize(len);
    return exe.substr(0, exe.find_last_of(L'\\'));
}

bool runReader(JNIEnv* env, const std::vector<std::wstring>& files) {
    const auto strings = env->FindClass("java/lang/String");
    if (!strings) return false;
    const auto mainClass = env->FindClass("com/starreader/mobile/WindowsMainKt");
    if (!mainClass) return false;
    const auto mainMethod = env->GetStaticMethodID(mainClass, "main", "([Ljava/lang/String;)V");
    if (!mainMethod) return false;
    const auto args = env->NewObjectArray(static_cast<jsize>(files.size()), strings, nullptr);
    if (!args) return false;
    for (size_t i = 0; i < files.size(); ++i) {
        const auto& path = files[i];
        auto item = env->NewString(reinterpret_cast<const jchar*>(path.data()), static_cast<jsize>(path.size()));
        if (!item) return false;
        env->SetObjectArrayElement(args, static_cast<jsize>(i), item);
        env->DeleteLocalRef(item);
        if (env->ExceptionCheck()) return false;
    }
    env->CallStaticVoidMethod(mainClass, mainMethod, args);
    return !env->ExceptionCheck();
}

int launch() {
    int count = 0;
    std::unique_ptr<LPWSTR, decltype(&LocalFree)> args(CommandLineToArgvW(GetCommandLineW(), &count), LocalFree);
    if (!args || count < 1) throw std::runtime_error("arguments");
    std::vector<std::wstring> paths;
    for (int i = 1; i < count; ++i) paths.push_back(absolutePath(args.get()[i]));

    // Keep the VM classpath ASCII even for a user profile with non-ASCII names.
    const auto root = installationDirectory();
    const auto bin = root + L"\\runtime\\bin";
    if (!SetDefaultDllDirectories(LOAD_LIBRARY_SEARCH_DEFAULT_DIRS) ||
        !SetCurrentDirectoryW(root.c_str()) || !AddDllDirectory(bin.c_str()))
        throw std::runtime_error("runtime directory");
    const auto vmModule = LoadLibraryExW((bin + L"\\server\\jvm.dll").c_str(), nullptr,
        LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_DEFAULT_DIRS);
    if (!vmModule) throw std::runtime_error("runtime library");
    const auto createVm = reinterpret_cast<CreateVm>(GetProcAddress(vmModule, "JNI_CreateJavaVM"));
    if (!createVm) throw std::runtime_error("runtime interface");

    std::string settings[] = {
        READER_CLASS_PATH, "-Dstarreader.media=app/media", "-Dfile.encoding=UTF-8",
        "-Djava.net.useSystemProxies=true", "-Dsun.java2d.uiScale.enabled=true", "-Xmx1536m"
    };
    JavaVMOption options[std::size(settings)]{};
    for (size_t i = 0; i < std::size(settings); ++i) options[i].optionString = settings[i].data();
    JavaVMInitArgs boot{};
    boot.version = JNI_VERSION_1_8;
    boot.nOptions = static_cast<jint>(std::size(options));
    boot.options = options;
    boot.ignoreUnrecognized = JNI_FALSE;
    JavaVM* vm = nullptr;
    JNIEnv* env = nullptr;
    if (createVm(&vm, reinterpret_cast<void**>(&env), &boot) != JNI_OK)
        throw std::runtime_error("VM creation");
    const bool ok = runReader(env, paths);
    if (env->ExceptionCheck()) env->ExceptionDescribe();
    vm->DestroyJavaVM();
    if (!ok) throw std::runtime_error("application entry point");
    return 0;
}
} // namespace

int WINAPI wWinMain(HINSTANCE, HINSTANCE, PWSTR, int) {
    try {
        return launch();
    } catch (const std::exception& e) {
        OutputDebugStringA(e.what());
        std::wstring step;
        for (const char* p = e.what(); *p; ++p) step.push_back(static_cast<unsigned char>(*p));
        const auto text = L"星阅启动失败，请使用完整安装包修复。\n\n" + step;
        MessageBoxW(nullptr, text.c_str(), L"星阅 StarReader", MB_ICONERROR | MB_OK);
        return 1;
    }
}
