// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <csignal>
#include <filesystem>
#include <pthread.h>
#include <android/asset_manager_jni.h>
#include <sys/system_properties.h>
#include "skyline/common.h"
#include "skyline/common/language.h"
#include "skyline/common/signal.h"
#include "skyline/common/android_settings.h"
#include "skyline/common/trace.h"
#include "skyline/loader/loader.h"
#include "skyline/vfs/android_asset_filesystem.h"
#include "skyline/vfs/installed_content.h"
#include "skyline/vfs/os_backing.h"
#include "skyline/os.h"
#include "skyline/jvm.h"
#include "skyline/gpu.h"
#include "skyline/audio.h"
#include "skyline/input.h"
#include "skyline/kernel/types/KProcess.h"
#include "skyline/logger/logger.h"

jint Fps; //!< An approximation of the amount of frames being submitted every second
jfloat AverageFrametimeMs; //!< The average time it takes for a frame to be rendered and presented in milliseconds
jfloat AverageFrametimeDeviationMs; //!< The average deviation of the average frametimes in milliseconds

std::weak_ptr<skyline::kernel::OS> OsWeak;
std::weak_ptr<skyline::gpu::GPU> GpuWeak;
std::weak_ptr<skyline::audio::Audio> AudioWeak;
std::weak_ptr<skyline::input::Input> InputWeak;
std::weak_ptr<skyline::Settings> SettingsWeak;

// https://cs.android.com/android/platform/superproject/+/master:bionic/libc/tzcode/bionic.cpp;l=43;drc=master;bpv=1;bpt=1
static std::string GetTimeZoneName() {
    const char *nameEnv = getenv("TZ");
    if (nameEnv)
        return std::string(nameEnv);

    char propBuf[PROP_VALUE_MAX];
    if (__system_property_get("persist.sys.timezone", propBuf)) {
        std::string nameProp(propBuf);

        // Flip -/+, see https://cs.android.com/android/platform/superproject/+/master:bionic/libc/tzcode/bionic.cpp;l=53;drc=master;bpv=1;bpt=1
        if (nameProp.size() > 2) {
            if (nameProp[2] == '-')
                nameProp[2] = '+';
            else if (nameProp[2] == '+')
                nameProp[2] = '-';
        }

        return nameProp;
    }

    // Fallback to GMT
    return "GMT";
}

extern "C" JNIEXPORT void Java_org_stratoemu_strato_EmulationActivity_executeApplication(
    JNIEnv *env,
    jobject instance,
    jstring romUriJstring,
    jint romType,
    jint romFd,
    jobject settingsInstance,
    jstring publicAppFilesPathJstring,
    jstring privateAppFilesPathJstring,
    jstring nativeLibraryPathJstring,
    jstring downloadPathJstring,
    jobject assetManager
) {
    skyline::signal::ScopedStackBlocker stackBlocker; // We do not want anything to unwind past JNI code as there are invalid stack frames which can lead to a segmentation fault
    Fps = 0;
    AverageFrametimeMs = AverageFrametimeDeviationMs = 0.0f;

    pthread_setname_np(pthread_self(), "EmuMain");

    auto jvmManager{std::make_shared<skyline::JvmManager>(env, instance)};

    std::shared_ptr<skyline::Settings> settings{std::make_shared<skyline::AndroidSettings>(env, settingsInstance)};

    skyline::JniString publicAppFilesPath(env, publicAppFilesPathJstring);

    skyline::AsyncLogger::Initialize(*settings->logLevel, publicAppFilesPath + "logs/emulation.log");

    auto start{std::chrono::steady_clock::now()};

    // Initialize tracing
    perfetto::TracingInitArgs args;
    args.backends |= perfetto::kSystemBackend;
    args.shmem_size_hint_kb = 0x200000;
    perfetto::Tracing::Initialize(args);
    perfetto::TrackEvent::Register();

    try {
        skyline::JniString nativeLibraryPath(env, nativeLibraryPathJstring);
        skyline::JniString privateAppFilesPath{env, privateAppFilesPathJstring};
        skyline::JniString downloadPath{env, downloadPathJstring};

        // Host signal handlers need to be set before NCE is initialized, this is the only place where we can do that
        skyline::signal::SetHostSignalHandler({SIGINT, SIGILL, SIGTRAP, SIGBUS, SIGFPE, SIGSEGV}, skyline::signal::ExceptionalSignalHandler);
        auto os{std::make_shared<skyline::kernel::OS>(
            jvmManager,
            settings,
            publicAppFilesPath,
            privateAppFilesPath,
            downloadPath,
            nativeLibraryPath,
            GetTimeZoneName(),
            std::make_shared<skyline::vfs::AndroidAssetFileSystem>(AAssetManager_fromJava(env, assetManager))
        )};
        OsWeak = os;
        GpuWeak = os->state.gpu;
        AudioWeak = os->state.audio;
        InputWeak = os->state.input;
        SettingsWeak = settings;
        jvmManager->InitializeControllers();

        LOGDNF("Launching ROM {}", skyline::JniString(env, romUriJstring));

        os->Execute(romFd, static_cast<skyline::loader::RomFormat>(romType));
    } catch (std::exception &e) {
        LOGENF("An uncaught exception has occurred: {}", e.what());
    } catch (const skyline::signal::SignalException &e) {
        LOGENF("An uncaught signal exception has occurred: {}", e.what());
    } catch (...) {
        LOGENF("An unknown uncaught exception has occurred");
    }

    perfetto::TrackEvent::Flush();

    InputWeak.reset();

    auto end{std::chrono::steady_clock::now()};
    LOGINF("Emulation has ended in {}ms", std::chrono::duration_cast<std::chrono::milliseconds>(end - start).count());

    skyline::AsyncLogger::Finalize(true);
    close(romFd);
}

extern "C" JNIEXPORT jboolean Java_org_stratoemu_strato_EmulationActivity_stopEmulation(JNIEnv *, jobject, jboolean join) {
    auto os{OsWeak.lock()};
    if (!os)
        return false;
    auto process{os->state.process};
    if (!process)
        return false;
    process->Kill(join, false, true);
    return true;
}

extern "C" JNIEXPORT jboolean Java_org_stratoemu_strato_EmulationActivity_setSurface(JNIEnv *, jobject, jobject surface) {
    auto gpu{GpuWeak.lock()};
    if (!gpu)
        return false;
    gpu->presentation.UpdateSurface(surface);
    return true;
}

extern "C" JNIEXPORT void Java_org_stratoemu_strato_EmulationActivity_changeAudioStatus(JNIEnv *, jobject, jboolean play) {
    auto audio{AudioWeak.lock()};
    if (audio)
        if (play)
            audio->Resume();
        else
            audio->Pause();
}

extern "C" JNIEXPORT void Java_org_stratoemu_strato_EmulationActivity_updatePerformanceStatistics(JNIEnv *env, jobject thiz) {
    static jclass clazz{};
    if (!clazz)
        clazz = env->GetObjectClass(thiz);

    static jfieldID fpsField{};
    if (!fpsField)
        fpsField = env->GetFieldID(clazz, "fps", "I");
    env->SetIntField(thiz, fpsField, Fps);

    static jfieldID averageFrametimeField{};
    if (!averageFrametimeField)
        averageFrametimeField = env->GetFieldID(clazz, "averageFrametime", "F");
    env->SetFloatField(thiz, averageFrametimeField, AverageFrametimeMs);

    static jfieldID averageFrametimeDeviationField{};
    if (!averageFrametimeDeviationField)
        averageFrametimeDeviationField = env->GetFieldID(clazz, "averageFrametimeDeviation", "F");
    env->SetFloatField(thiz, averageFrametimeDeviationField, AverageFrametimeDeviationMs);
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setController(JNIEnv *, jobject, jint index, jint type, jint partnerIndex, jboolean available) {
    auto input{InputWeak.lock()};
    if (!input)
        return;
    std::lock_guard guard(input->npad.mutex);
    input->npad.controllers[static_cast<size_t>(index)] = skyline::input::GuestController{
        static_cast<skyline::input::NpadControllerType>(type),
        static_cast<skyline::i8>(partnerIndex),
        nullptr,
        available == JNI_TRUE
    };
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_updateControllers(JNIEnv *, jobject) {
    InputWeak.lock()->npad.Update();
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setButtonState(JNIEnv *, jobject, jint index, jlong mask, jboolean pressed) {
    auto input{InputWeak.lock()};
    if (!input)
        return; // We don't mind if we miss button updates while input hasn't been initialized
    auto device{input->npad.controllers[static_cast<size_t>(index)].device};
    if (device)
        device->SetButtonState(skyline::input::NpadButton{.raw = static_cast<skyline::u64>(mask)}, pressed);
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setAxisValue(JNIEnv *, jobject, jint index, jint axis, jint value) {
    auto input{InputWeak.lock()};
    if (!input)
        return; // We don't mind if we miss axis updates while input hasn't been initialized
    auto device{input->npad.controllers[static_cast<size_t>(index)].device};
    if (device)
        device->SetAxisValue(static_cast<skyline::input::NpadAxisId>(axis), value);
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setMotionState(JNIEnv *env, jobject, jint index, jint motionId, jobject value) {
    auto input{InputWeak.lock()};
    if (!input)
        return; // We don't mind if we miss motion updates while input hasn't been initialized

    const auto motionValue = reinterpret_cast<skyline::input::MotionSensorState*>(env->GetDirectBufferAddress(value));

    auto device{input->npad.controllers[static_cast<size_t>(index)].device};
    if (device)
        device->SetMotionValue(static_cast<skyline::input::MotionId>(motionId), motionValue);
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_input_InputHandler_00024Companion_setTouchState(JNIEnv *env, jobject, jintArray pointsJni) {
    using Point = skyline::input::TouchScreenPoint;

    auto input{InputWeak.lock()};
    if (!input)
        return; // We don't mind if we miss touch updates while input hasn't been initialized
    jboolean isCopy{false};

    skyline::span<Point> points(reinterpret_cast<Point *>(env->GetIntArrayElements(pointsJni, &isCopy)),
                                static_cast<size_t>(env->GetArrayLength(pointsJni)) / (sizeof(Point) / sizeof(jint)));
    input->touch.SetState(points);
    env->ReleaseIntArrayElements(pointsJni, reinterpret_cast<jint *>(points.data()), JNI_ABORT);
}

extern "C" JNIEXPORT void JNICALL Java_org_stratoemu_strato_settings_NativeSettings_updateNative(JNIEnv *env, jobject) {
    auto settings{SettingsWeak.lock()};
    if (!settings)
        return; // We don't mind if we miss settings updates while settings haven't been initialized
    settings->Update();
}

extern "C" JNIEXPORT jstring Java_org_stratoemu_strato_utils_ContentInstaller_nativeInstallNsp(
    JNIEnv *env,
    jobject /* thiz */,
    jint nspFd,
    jstring publicAppFilesPathJstring,
    jstring privateAppFilesPathJstring,
    jlong expectedBaseTitleId
) {
    // The result is "E:<error message>" on failure and "O:<updates installed>:<DLC installed>:<update version name>" on success
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        skyline::JniString privatePath(env, privateAppFilesPathJstring);

        auto backing{std::make_shared<skyline::vfs::OsBacking>(nspFd, true)};
        std::vector<skyline::vfs::InstalledTitle> titles;
        auto error{skyline::vfs::installed_content::InstallNsp(publicPath, privatePath, backing, titles)};
        if (!error.empty())
            return env->NewStringUTF(("E:" + error).c_str());

        // Anything that is for a different application than the one that the user picked is removed again
        if (expectedBaseTitleId != 0) {
            u64 otherBaseId{};
            std::vector<skyline::vfs::InstalledTitle> matching;
            for (auto &title : titles) {
                if (title.baseTitleId == static_cast<u64>(expectedBaseTitleId)) {
                    matching.push_back(std::move(title));
                } else {
                    otherBaseId = title.baseTitleId;
                    std::error_code removeError;
                    std::filesystem::remove_all(title.directory, removeError);
                }
            }
            titles = std::move(matching);
            if (titles.empty())
                return env->NewStringUTF(fmt::format("E:This update/DLC is for another game ({:016X})", otherBaseId).c_str());
        }

        u32 updates{}, addOnContent{};
        u64 updateBaseId{};
        for (const auto &title : titles) {
            if (title.IsUpdate()) {
                updates++;
                updateBaseId = title.baseTitleId;
            } else {
                addOnContent++;
            }
        }

        std::string versionName;
        if (updates)
            versionName = skyline::vfs::installed_content::GetUpdateVersionName(publicPath, privatePath, updateBaseId);

        return env->NewStringUTF(fmt::format("O:{}:{}:{}", updates, addOnContent, versionName).c_str());
    } catch (const std::exception &e) {
        LOGE("nativeInstallNsp failed: {}", e.what());
        return env->NewStringUTF((std::string("E:") + e.what()).c_str());
    }
}

extern "C" JNIEXPORT jint Java_org_stratoemu_strato_utils_ContentInstaller_nativeCountInstalled(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jlong baseTitleId,
    jint kind
) {
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        if (kind == 0)
            return skyline::vfs::installed_content::FindUpdate(publicPath, static_cast<u64>(baseTitleId)) ? 1 : 0;
        return static_cast<jint>(skyline::vfs::installed_content::ListAddOnContent(publicPath, static_cast<u64>(baseTitleId)).size());
    } catch (const std::exception &e) {
        LOGE("nativeCountInstalled failed: {}", e.what());
        return 0;
    }
}

extern "C" JNIEXPORT jint Java_org_stratoemu_strato_utils_ContentInstaller_nativeDeleteInstalled(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jlong baseTitleId
) {
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        return static_cast<jint>(skyline::vfs::installed_content::Remove(publicPath, static_cast<u64>(baseTitleId), true, true));
    } catch (const std::exception &e) {
        LOGE("nativeDeleteInstalled failed: {}", e.what());
        return 0;
    }
}

extern "C" JNIEXPORT jstring Java_org_stratoemu_strato_utils_ContentInstaller_nativeGetInstalledVersion(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jstring privateAppFilesPathJstring,
    jlong baseTitleId
) {
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        skyline::JniString privatePath(env, privateAppFilesPathJstring);

        auto version{skyline::vfs::installed_content::GetUpdateVersionName(publicPath, privatePath, static_cast<u64>(baseTitleId))};
        return env->NewStringUTF(version.c_str());
    } catch (const std::exception &e) {
        LOGE("nativeGetInstalledVersion failed: {}", e.what());
        return env->NewStringUTF("");
    }
}

extern "C" JNIEXPORT jstring Java_org_stratoemu_strato_utils_ContentInstaller_nativeListInstalled(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jstring privateAppFilesPathJstring,
    jlong baseTitleId
) {
    // One line per installed update or DLC (including the ones that are turned off): "<title id in hex>;<0 = update, 1 = DLC>;<version>;<1 = on, 0 = off>;<size in MiB>;<name>"
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        skyline::JniString privatePath(env, privateAppFilesPathJstring);

        std::string result;
        for (const auto &title : skyline::vfs::installed_content::ListAllForApplication(publicPath, static_cast<u64>(baseTitleId))) {
            u64 size{};
            std::error_code error;
            for (const auto &file : std::filesystem::directory_iterator(title.directory, error))
                if (file.is_regular_file(error))
                    size += file.file_size(error);

            std::string name{title.IsUpdate() ? skyline::vfs::installed_content::GetVersionName(publicPath, privatePath, title) : fmt::format("DLC {}", title.titleId & 0x7FF)};
            result += fmt::format("{:016x};{};{};{};{};{}\n", title.titleId, title.IsUpdate() ? 0 : 1, title.version, title.enabled ? 1 : 0, size >> 20, name);
        }
        return env->NewStringUTF(result.c_str());
    } catch (const std::exception &e) {
        LOGE("nativeListInstalled failed: {}", e.what());
        return env->NewStringUTF("");
    }
}

extern "C" JNIEXPORT jboolean Java_org_stratoemu_strato_utils_ContentInstaller_nativeSetInstalledEnabled(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jlong contentTitleId,
    jboolean enabled
) {
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        return skyline::vfs::installed_content::SetEnabled(publicPath, static_cast<u64>(contentTitleId), enabled != JNI_FALSE) ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception &e) {
        LOGE("nativeSetInstalledEnabled failed: {}", e.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean Java_org_stratoemu_strato_utils_ContentInstaller_nativeRemoveInstalled(
    JNIEnv *env,
    jobject /* thiz */,
    jstring publicAppFilesPathJstring,
    jlong contentTitleId
) {
    try {
        skyline::JniString publicPath(env, publicAppFilesPathJstring);
        return skyline::vfs::installed_content::RemoveTitle(publicPath, static_cast<u64>(contentTitleId)) ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception &e) {
        LOGE("nativeRemoveInstalled failed: {}", e.what());
        return JNI_FALSE;
    }
}
