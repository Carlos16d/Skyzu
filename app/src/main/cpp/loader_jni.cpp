// SPDX-License-Identifier: MPL-2.0
// Copyright © 2020 Skyline Team and Contributors (https://github.com/skyline-emu/)

#include <array>
#include "skyline/crypto/key_store.h"
#include "skyline/vfs/nca.h"
#include "skyline/vfs/os_backing.h"
#include "skyline/vfs/os_filesystem.h"
#include "skyline/loader/nro.h"
#include "skyline/loader/nso.h"
#include "skyline/loader/nca.h"
#include "skyline/loader/xci.h"
#include "skyline/loader/nsp.h"
#include "skyline/jvm.h"

namespace {
    skyline::language::ApplicationLanguage NormalizeAppLanguage(skyline::u32 sysLangIndex) {
        using skyline::language::ApplicationLanguage;
        using skyline::language::SystemLanguage;
        // Garante compatibilidade exata com language.h: BrazilianPortuguese = 17, Portuguese = 9 (ambos -> appIndex 10 = Portuguese)
        if (sysLangIndex == static_cast<skyline::u32>(SystemLanguage::BrazilianPortuguese) ||
            sysLangIndex == static_cast<skyline::u32>(SystemLanguage::Portuguese)) {
            return ApplicationLanguage::Portuguese;
        }
        auto lang = skyline::language::GetApplicationLanguage(static_cast<SystemLanguage>(sysLangIndex));
        if (lang == ApplicationLanguage::BrazilianPortuguese)
            return ApplicationLanguage::Portuguese;
        return lang;
    }

    skyline::language::ApplicationLanguage ResolveBestTitleLanguage(const skyline::vfs::NACP &nacp, skyline::language::ApplicationLanguage requested) {
        using skyline::language::ApplicationLanguage;
        auto hasTitle = [&nacp](ApplicationLanguage lang) -> bool {
            auto idx = static_cast<size_t>(lang);
            if (idx >= nacp.nacpContents.titleEntries.size())
                return false;
            return ((1u << idx) & nacp.supportedTitleLanguages) != 0 &&
                nacp.nacpContents.titleEntries[idx].applicationName.front() != '\0';
        };

        if (hasTitle(requested))
            return requested;

        const std::array<ApplicationLanguage, 8> fallbacks = {
            ApplicationLanguage::Portuguese,
            ApplicationLanguage::AmericanEnglish,
            ApplicationLanguage::BritishEnglish,
            ApplicationLanguage::LatinAmericanSpanish,
            ApplicationLanguage::Spanish,
            ApplicationLanguage::French,
            ApplicationLanguage::German,
            ApplicationLanguage::Italian
        };
        for (auto candidate : fallbacks) {
            if (hasTitle(candidate))
                return candidate;
        }

        if (nacp.supportedTitleLanguages != 0) {
            auto first = nacp.GetFirstSupportedTitleLanguage();
            if (hasTitle(first))
                return first;
        }

        for (size_t i = 0; i < nacp.nacpContents.titleEntries.size(); i++) {
            if (nacp.nacpContents.titleEntries[i].applicationName.front() != '\0')
                return static_cast<ApplicationLanguage>(i);
        }
        return ApplicationLanguage::AmericanEnglish;
    }
}

extern "C" JNIEXPORT jint JNICALL Java_org_stratoemu_strato_loader_RomFile_populate(JNIEnv *env, jobject thiz, jint jformat, jint fd, jstring appFilesPathJstring, jint systemLanguage) {
    skyline::signal::ScopedStackBlocker stackBlocker;

    skyline::loader::RomFormat format{static_cast<skyline::loader::RomFormat>(jformat)};

    auto keyStore{std::make_shared<skyline::crypto::KeyStore>(skyline::JniString(env, appFilesPathJstring))};
    std::unique_ptr<skyline::loader::Loader> loader;
    try {
        auto backing{std::make_shared<skyline::vfs::OsBacking>(fd)};

        switch (format) {
            case skyline::loader::RomFormat::NRO:
                loader = std::make_unique<skyline::loader::NroLoader>(backing);
                break;
            case skyline::loader::RomFormat::NSO:
                loader = std::make_unique<skyline::loader::NsoLoader>(backing);
                break;
            case skyline::loader::RomFormat::NCA:
                loader = std::make_unique<skyline::loader::NcaLoader>(backing, keyStore);
                break;
            case skyline::loader::RomFormat::XCI:
                loader = std::make_unique<skyline::loader::XciLoader>(backing, keyStore);
                break;
            case skyline::loader::RomFormat::NSP:
                loader = std::make_unique<skyline::loader::NspLoader>(backing, keyStore);
                break;
            default:
                return static_cast<jint>(skyline::loader::LoaderResult::ParsingError);
        }
    } catch (const skyline::loader::loader_exception &e) {
        return static_cast<jint>(e.error);
    } catch (const std::exception &e) {
        return static_cast<jint>(skyline::loader::LoaderResult::ParsingError);
    }

    jclass clazz{env->GetObjectClass(thiz)};
    jfieldID applicationNameField{env->GetFieldID(clazz, "applicationName", "Ljava/lang/String;")};
    jfieldID applicationTitleIdField{env->GetFieldID(clazz, "applicationTitleId", "Ljava/lang/String;")};
    jfieldID applicationAuthorField{env->GetFieldID(clazz, "applicationAuthor", "Ljava/lang/String;")};
    jfieldID rawIconField{env->GetFieldID(clazz, "rawIcon", "[B")};
    jfieldID applicationVersionField{env->GetFieldID(clazz, "applicationVersion", "Ljava/lang/String;")};

    if (loader->nacp) {
        auto requestedLang = NormalizeAppLanguage(static_cast<skyline::u32>(systemLanguage >= 0 ? systemLanguage : 1));
        auto language = ResolveBestTitleLanguage(*loader->nacp, requestedLang);

        std::string versionStr{loader->nacp->GetApplicationVersion()};
        bool hasEmbeddedUpdate{};
        skyline::u32 bestUpdateVersion{};
        std::string embeddedUpdateDisplay{};
        int embeddedDlcCount{};

        for (const auto &title : loader->embeddedTitles) {
            if (title.info.IsAddOnContent()) {
                embeddedDlcCount++;
            } else if (title.info.IsUpdate()) {
                hasEmbeddedUpdate = true;
                if (title.info.version >= bestUpdateVersion) {
                    bestUpdateVersion = title.info.version;
                    try {
                        auto ctrlBacking = title.OpenContent(skyline::vfs::ContentRecordType::Control);
                        if (ctrlBacking) {
                            auto ctrlNca = skyline::vfs::NCA(ctrlBacking, title.keyStore ? title.keyStore : keyStore);
                            if (ctrlNca.romFs != nullptr) {
                                auto ctrlRomFs = std::make_shared<skyline::vfs::RomFileSystem>(ctrlNca.romFs);
                                auto nacpFile = ctrlRomFs->OpenFileUnchecked("control.nacp", {true, false, false});
                                if (nacpFile) {
                                    skyline::vfs::NACP updNacp(std::move(nacpFile));
                                    auto updVer = updNacp.GetApplicationVersion();
                                    if (!updVer.empty())
                                        embeddedUpdateDisplay = std::move(updVer);
                                }
                            }
                        }
                    } catch (const std::exception &) {
                        // Mantém fallback mesmo se o NCA de controle do update não abrir
                    }
                }
            }
        }

        if (hasEmbeddedUpdate) {
            if (!embeddedUpdateDisplay.empty())
                versionStr = embeddedUpdateDisplay + " (embutido)";
            else if (!versionStr.empty())
                versionStr += " (embutido)";
            else
                versionStr = "Update embutido";
        }
        if (embeddedDlcCount > 0) {
            versionStr += fmt::format(" (+{} DLC)", embeddedDlcCount);
        }

        env->SetObjectField(thiz, applicationNameField, env->NewStringUTF(loader->nacp->GetApplicationName(language).c_str()));
        env->SetObjectField(thiz, applicationVersionField, env->NewStringUTF(versionStr.c_str()));
        std::string titleIdStr{loader->nacp->GetSaveDataOwnerId()};
        if ((titleIdStr.empty() || titleIdStr == "0000000000000000") && loader->programId != 0) {
            titleIdStr = fmt::format("{:016X}", loader->programId);
        }
        env->SetObjectField(thiz, applicationTitleIdField, env->NewStringUTF(titleIdStr.c_str()));
        env->SetObjectField(thiz, applicationAuthorField, env->NewStringUTF(loader->nacp->GetApplicationPublisher(language).c_str()));

        try {
            auto icon{loader->GetIcon(language)};
            if (!icon.empty()) {
                jbyteArray iconByteArray{env->NewByteArray(static_cast<jsize>(icon.size()))};
                env->SetByteArrayRegion(iconByteArray, 0, static_cast<jsize>(icon.size()), reinterpret_cast<const jbyte *>(icon.data()));
                env->SetObjectField(thiz, rawIconField, iconByteArray);
            }
        } catch (const std::exception &) {
            // Keep metadata even if icon extraction fails
        }
    }

    return static_cast<jint>(skyline::loader::LoaderResult::Success);
}

extern "C" JNIEXPORT jstring Java_org_stratoemu_strato_preference_FirmwareImportPreference_fetchFirmwareVersion(JNIEnv *env, jobject thiz, jstring systemArchivesPathJstring, jstring keysPathJstring) {
    struct SystemVersion {
        skyline::u8 major;
        skyline::u8 minor;
        skyline::u8 micro;
        skyline::u8 _pad0_;
        skyline::u8 revisionMajor;
        skyline::u8 revisionMinor;
        skyline::u8 _pad1_[2];
        skyline::u8 platformString[0x20];
        skyline::u8 versionHash[0x40];
        skyline::u8 displayVersion[0x18];
        skyline::u8 displayTitle[0x80];
    };

    constexpr skyline::u64 systemVersionProgramId{0x0100000000000809};

    try {
        auto systemArchivesFileSystem{std::make_shared<skyline::vfs::OsFileSystem>(skyline::JniString(env, systemArchivesPathJstring))};
        auto systemArchives{systemArchivesFileSystem->OpenDirectory("")};
        auto keyStore{std::make_shared<skyline::crypto::KeyStore>(skyline::JniString(env, keysPathJstring))};

        bool missingKeys{};
        for (const auto &entry : systemArchives->Read()) {
            // A firmware has NCAs that can't be opened when the keys are older than the firmware, one of them failing must not stop the NCA with the version from being found
            try {
                std::shared_ptr<skyline::vfs::Backing> backing{systemArchivesFileSystem->OpenFile(entry.name)};
                auto nca{skyline::vfs::NCA(backing, keyStore)};

                if (nca.header.programId == systemVersionProgramId && nca.romFs != nullptr) {
                    auto controlRomFs{std::make_shared<skyline::vfs::RomFileSystem>(nca.romFs)};
                    auto file{controlRomFs->OpenFile("file")};
                    SystemVersion systemVersion;
                    file->Read<SystemVersion>(systemVersion);
                    return env->NewStringUTF(reinterpret_cast<char *>(systemVersion.displayVersion));
                }
            } catch (const skyline::loader::loader_exception &e) {
                missingKeys = true;
                LOGW("Couldn't open {} in the firmware (error {})", entry.name, static_cast<int>(e.error));
            } catch (const std::exception &e) {
                LOGW("Couldn't open {} in the firmware: {}", entry.name, e.what());
            }
        }

        // The version wasn't found and some NCAs needed keys that aren't there: the keys are older than the firmware
        if (missingKeys)
            return env->NewStringUTF("!keys");
    } catch (const std::exception &e) {
        LOGE("Couldn't look at the firmware: {}", e.what());
    }

    return env->NewStringUTF("");
}

std::vector<skyline::u8> decodeBfttfFont(const std::shared_ptr<skyline::vfs::Backing> bfttfFile){
    constexpr skyline::u32 fontKey{0x06186249};
    constexpr skyline::u32 BFTTFMagic{0x18029a7f};

    auto firstBytes{bfttfFile->Read<skyline::u32>()};
    auto firstBytesXor{firstBytes ^ fontKey};

    if (firstBytesXor == BFTTFMagic) {
        constexpr size_t initialOffset{8};
        std::vector<skyline::u8> font(bfttfFile->size - initialOffset);

        for (size_t offset = initialOffset; offset < bfttfFile->size; offset += 4) {
            skyline::u32 decodedData{bfttfFile->Read<skyline::u32>(offset) ^ fontKey};

            font[offset - 8] = static_cast<skyline::u8>(decodedData >> 0);
            font[offset - 7] = static_cast<skyline::u8>(decodedData >> 8);
            font[offset - 6] = static_cast<skyline::u8>(decodedData >> 16);
            font[offset - 5] = static_cast<skyline::u8>(decodedData >> 24);
        }

        return font;
    }
    return {};
}

extern "C" JNIEXPORT void Java_org_stratoemu_strato_preference_FirmwareImportPreference_extractFonts(JNIEnv *env, jobject thiz, jstring systemArchivesPathJstring, jstring keysPathJstring, jstring fontsPath) {
    // Fonts are stored in the following NCAs
    // 0x0100000000000810 -> "FontNintendoExtended"
    // 0x0100000000000811 -> "FontStandard"
    // 0x0100000000000812 -> "FontKorean"
    // 0x0100000000000813 -> "FontChineseTraditional"
    // 0x0100000000000814 -> "FontChineseSimplified"

    constexpr skyline::u64 firstFontProgramId{0x0100000000000810};
    constexpr skyline::u64 lastFontProgramId{0x0100000000000814};

    const std::map<std::string, std::string> sharedFontFilenameDictionary = {
        {"nintendo_ext_003.bfttf", "FontNintendoExtended"},
        {"nintendo_ext2_003.bfttf", "FontNintendoExtended2"},
        {"nintendo_udsg-r_std_003.bfttf", "FontStandard"},
        {"nintendo_udsg-r_ko_003.bfttf", "FontKorean"},
        {"nintendo_udjxh-db_zh-tw_003.bfttf", "FontChineseTraditional"},
        {"nintendo_udsg-r_org_zh-cn_003.bfttf", "FontChineseSimplified"},
        {"nintendo_udsg-r_ext_zh-cn_003.bfttf", "FontExtendedChineseSimplified"}
    };

    try {
        auto fontsFileSystem{std::make_shared<skyline::vfs::OsFileSystem>(skyline::JniString(env, fontsPath))};
        auto systemArchivesFileSystem{std::make_shared<skyline::vfs::OsFileSystem>(skyline::JniString(env, systemArchivesPathJstring))};
        auto systemArchives{systemArchivesFileSystem->OpenDirectory("")};
        auto keyStore{std::make_shared<skyline::crypto::KeyStore>(skyline::JniString(env, keysPathJstring))};

        for (const auto &entry : systemArchives->Read()) {
            // Only the NCAs with fonts are needed, the other ones can need keys that aren't there and that must not stop the fonts from being extracted
            try {
                std::shared_ptr<skyline::vfs::Backing> backing{systemArchivesFileSystem->OpenFile(entry.name)};
                auto nca{skyline::vfs::NCA(backing, keyStore)};

                if (nca.header.programId >= firstFontProgramId && nca.header.programId <= lastFontProgramId && nca.romFs != nullptr) {
                    auto controlRomFs{std::make_shared<skyline::vfs::RomFileSystem>(nca.romFs)};

                    for (auto fileEntry = controlRomFs->fileMap.begin(); fileEntry != controlRomFs->fileMap.end(); fileEntry++) {
                        auto fileName{fileEntry->first};

                        // A newer firmware can have fonts that aren't in the list
                        auto fontName{sharedFontFilenameDictionary.find(fileName)};
                        if (fontName == sharedFontFilenameDictionary.end()) {
                            LOGW("Skipping the font {} since it isn't known", fileName);
                            continue;
                        }

                        auto bfttfFile{controlRomFs->OpenFile(fileName)};

                        auto decodedFont{decodeBfttfFont(bfttfFile)};
                        if (decodedFont.empty())
                            continue;

                        auto ttfFileName{fontName->second + ".ttf"};
                        if (fontsFileSystem->FileExists(ttfFileName))
                            fontsFileSystem->DeleteFile(ttfFileName);

                        fontsFileSystem->CreateFile(ttfFileName, decodedFont.size());
                        std::shared_ptr<skyline::vfs::Backing> ttfFile{fontsFileSystem->OpenFile(ttfFileName, {true, true, false})};

                        ttfFile->Write(decodedFont);
                    }
                }
            } catch (const std::exception &e) {
                LOGW("Couldn't extract the fonts of {}: {}", entry.name, e.what());
            }
        }
    } catch (const std::exception &e) {
        LOGE("Couldn't extract the fonts: {}", e.what());
    }
}
