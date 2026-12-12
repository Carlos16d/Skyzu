// SPDX-License-Identifier: MPL-2.0

#include <filesystem>
#include <fstream>
#include <algorithm>
#include <cctype>
#include <unordered_map>
#include <fcntl.h>
#include <unistd.h>
#include <fmt/format.h>
#include <loader/loader.h>
#include "directory.h"
#include "nca.h"
#include "os_backing.h"
#include "nacp.h"
#include "partition_filesystem.h"
#include "rom_filesystem.h"
#include "ticket.h"
#include "installed_content.h"

namespace skyline::vfs {
    namespace fs = std::filesystem;

    std::string InstalledTitle::GetContentPath(ContentRecordType recordType) const {
        for (const auto &[type, name] : contents)
            if (type == recordType)
                return directory + name;
        return {};
    }

    std::shared_ptr<Backing> EmbeddedTitle::OpenContent(ContentRecordType type) const {
        for (const auto &[recordType, name] : info.contents)
            if (recordType == type)
                return container->OpenFileUnchecked(name);
        return nullptr;
    }

    namespace installed_content {
        namespace {
            constexpr u64 UpdateTitleFlag{0x800};
            constexpr u64 AddOnContentBaseOffset{0x1000};

            struct CnmtHeader {
                u64 titleId;
                u32 version;
                u8 type;
                u8 _pad0_;
                u16 extendedHeaderSize;
                u16 contentCount;
                u16 contentMetaCount;
                u8 attributes;
                u8 _pad1_[3];
                u32 requiredDownloadSystemVersion;
                u8 _pad2_[4];
            };
            static_assert(sizeof(CnmtHeader) == 0x20);

            struct CnmtContentRecord {
                std::array<u8, 0x20> hash;
                std::array<u8, 0x10> id;
                u8 size[6];
                u8 type;
                u8 idOffset;
            };
            static_assert(sizeof(CnmtContentRecord) == 0x38);

            std::string WithSlash(const std::string &path) {
                return (path.empty() || path.back() == '/') ? path : path + '/';
            }

            std::string InstalledPath(const std::string &publicPath) {
                return WithSlash(publicPath) + "switch/nand/user/Contents/installed/";
            }

            std::string TicketsPath(const std::string &publicPath) {
                return WithSlash(publicPath) + "switch/nand/user/Contents/tickets/";
            }

            std::string ToHex(const u8 *data, size_t size) {
                std::string out;
                out.reserve(size * 2);
                for (size_t i{}; i < size; i++)
                    out += fmt::format("{:02x}", data[i]);
                return out;
            }

            bool EndsWith(const std::string &string, const std::string &suffix) {
                return string.size() >= suffix.size() && string.compare(string.size() - suffix.size(), suffix.size(), suffix) == 0;
            }

            std::string ToLower(std::string string) {
                std::transform(string.begin(), string.end(), string.begin(), [](unsigned char character) { return static_cast<char>(std::tolower(character)); });
                return string;
            }

            /**
             * @brief Copies the full contents of a backing into a new file
             */
            bool CopyToFile(Backing &source, const std::string &path) {
                std::ofstream out(path, std::ios::binary | std::ios::trunc);
                if (!out)
                    return false;

                constexpr size_t ChunkSize{1024 * 1024};
                std::vector<u8> buffer(ChunkSize);
                for (size_t offset{}; offset < source.size; offset += ChunkSize) {
                    size_t chunk{std::min(ChunkSize, source.size - offset)};
                    if (source.ReadUnchecked(span<u8>(buffer.data(), chunk), offset) != chunk)
                        return false;
                    out.write(reinterpret_cast<const char *>(buffer.data()), static_cast<std::streamsize>(chunk));
                    if (!out)
                        return false;
                }

                out.flush();
                return out.good();
            }

            void WriteMeta(const InstalledTitle &title) {
                std::ofstream out(title.directory + "title.meta", std::ios::trunc);
                out << "titleId=" << fmt::format("{:016x}", title.titleId) << '\n';
                out << "baseTitleId=" << fmt::format("{:016x}", title.baseTitleId) << '\n';
                out << "type=" << static_cast<u32>(title.type) << '\n';
                out << "version=" << title.version << '\n';
                out << "enabled=" << (title.enabled ? 1 : 0) << '\n';
                for (const auto &[type, name] : title.contents)
                    out << "content=" << static_cast<u32>(type) << ':' << name << '\n';
            }

            std::optional<InstalledTitle> ReadMeta(const std::string &directory) {
                std::ifstream in(directory + "title.meta");
                if (!in)
                    return std::nullopt;

                InstalledTitle title;
                title.directory = directory;

                std::string line;
                while (std::getline(in, line)) {
                    auto separator{line.find('=')};
                    if (separator == std::string::npos)
                        continue;
                    auto key{line.substr(0, separator)};
                    auto value{line.substr(separator + 1)};

                    try {
                        if (key == "titleId")
                            title.titleId = std::stoull(value, nullptr, 16);
                        else if (key == "baseTitleId")
                            title.baseTitleId = std::stoull(value, nullptr, 16);
                        else if (key == "type")
                            title.type = static_cast<u8>(std::stoul(value));
                        else if (key == "version")
                            title.version = static_cast<u32>(std::stoul(value));
                        else if (key == "enabled")
                            title.enabled = value != "0";
                        else if (key == "content") {
                            auto colon{value.find(':')};
                            if (colon != std::string::npos)
                                title.contents.emplace_back(static_cast<ContentRecordType>(std::stoul(value.substr(0, colon))), value.substr(colon + 1));
                        }
                    } catch (const std::exception &) {
                        return std::nullopt;
                    }
                }

                if (title.titleId == 0 || title.contents.empty())
                    return std::nullopt;
                return title;
            }

            /**
             * @brief Reads the CNMT inside of a meta NCA and creates the matching title, the contents are not copied yet
             */
            std::optional<InstalledTitle> ParseMetaNca(const std::shared_ptr<Backing> &metaNca, const std::shared_ptr<crypto::KeyStore> &keyStore) {
                NCA nca(metaNca, keyStore);
                if (!nca.cnmt)
                    return std::nullopt;

                std::string cnmtName;
                for (const auto &entry : nca.cnmt->OpenDirectory("", {false, true})->Read())
                    if (EndsWith(entry.name, ".cnmt")) {
                        cnmtName = entry.name;
                        break;
                    }
                if (cnmtName.empty())
                    return std::nullopt;

                auto cnmtFile{nca.cnmt->OpenFile(cnmtName)};
                std::vector<u8> cnmt(cnmtFile->size);
                if (cnmt.size() < sizeof(CnmtHeader) || cnmtFile->ReadUnchecked(cnmt, 0) != cnmt.size())
                    return std::nullopt;

                CnmtHeader header;
                std::memcpy(&header, cnmt.data(), sizeof(header));

                InstalledTitle title;
                title.titleId = header.titleId;
                title.version = header.version;
                title.type = header.type;

                // The extended header of updates and DLC starts with the ID of the application that they are for
                size_t extendedOffset{sizeof(CnmtHeader)};
                if (header.extendedHeaderSize >= sizeof(u64) && cnmt.size() >= extendedOffset + sizeof(u64))
                    std::memcpy(&title.baseTitleId, cnmt.data() + extendedOffset, sizeof(u64));
                else if (title.IsUpdate())
                    title.baseTitleId = header.titleId & ~0xFFFULL;
                else if (title.IsAddOnContent())
                    title.baseTitleId = (header.titleId & ~0xFFFULL) - AddOnContentBaseOffset;

                size_t recordsOffset{extendedOffset + header.extendedHeaderSize};
                for (size_t i{}; i < header.contentCount; i++) {
                    size_t offset{recordsOffset + i * sizeof(CnmtContentRecord)};
                    if (offset + sizeof(CnmtContentRecord) > cnmt.size())
                        return std::nullopt;

                    CnmtContentRecord record;
                    std::memcpy(&record, cnmt.data() + offset, sizeof(record));
                    title.contents.emplace_back(static_cast<ContentRecordType>(record.type), ToHex(record.id.data(), record.id.size()) + ".nca");
                }

                return title;
            }

            /**
             * @brief Saves all the tickets of an NSP and adds their keys to the key store
             */
            void InstallTickets(const std::string &publicPath, const std::shared_ptr<PartitionFileSystem> &nsp, const std::vector<Directory::Entry> &entries, const std::shared_ptr<crypto::KeyStore> &keyStore) {
                fs::create_directories(TicketsPath(publicPath));

                for (const auto &entry : entries) {
                    if (!EndsWith(entry.name, ".tik"))
                        continue;

                    try {
                        auto backing{nsp->OpenFile(entry.name)};
                        Ticket ticket(backing);
                        if (ticket.titleKeyType != Ticket::TitleKeyType::Common) {
                            LOGW("Skipping personalized ticket: {}", entry.name);
                            continue;
                        }

                        keyStore->PopulateTitleKey(ticket.rightsId, span(ticket.titleKeyBlock).subspan(0, 16).as<crypto::KeyStore::Key128>());

                        std::string path{TicketsPath(publicPath) + ToHex(ticket.rightsId.data(), ticket.rightsId.size()) + ".tik"};
                        if (!CopyToFile(*backing, path))
                            LOGW("Failed to save ticket: {}", path);
                    } catch (const std::exception &e) {
                        LOGW("Failed to read ticket {}: {}", entry.name, e.what());
                    }
                }
            }
        }

        void LoadContainerTickets(const std::shared_ptr<PartitionFileSystem> &container, const std::shared_ptr<crypto::KeyStore> &keyStore) {
            try {
                for (const auto &entry : container->OpenDirectory("", {false, true})->Read()) {
                    if (!EndsWith(ToLower(entry.name), ".tik"))
                        continue;

                    try {
                        Ticket ticket(container->OpenFile(entry.name));
                        if (ticket.titleKeyType != Ticket::TitleKeyType::Common) {
                            LOGW("Skipping personalized ticket: {}", entry.name);
                            continue;
                        }

                        keyStore->PopulateTitleKey(ticket.rightsId, span(ticket.titleKeyBlock).subspan(0, 16).as<crypto::KeyStore::Key128>());
                    } catch (const std::exception &e) {
                        LOGW("Failed to read ticket {}: {}", entry.name, e.what());
                    }
                }
            } catch (const std::exception &e) {
                LOGW("Failed to look for tickets in the ROM: {}", e.what());
            }
        }

        std::vector<EmbeddedTitle> ScanContainer(const std::shared_ptr<PartitionFileSystem> &container, const std::shared_ptr<crypto::KeyStore> &keyStore) {
            std::vector<EmbeddedTitle> titles;

            try {
                auto entries{container->OpenDirectory("", {false, true})->Read()};

                // The names of the files are compared without caring about upper or lower case, but the real name is what is stored since that is what the container needs to open a file
                std::unordered_map<std::string, std::string> files;
                for (const auto &entry : entries)
                    files.emplace(ToLower(entry.name), entry.name);

                for (const auto &entry : entries) {
                    if (!EndsWith(ToLower(entry.name), ".cnmt.nca"))
                        continue;

                    try {
                        auto title{ParseMetaNca(container->OpenFile(entry.name), keyStore)};
                        if (!title) {
                            LOGW("Failed to read the metadata in {}", entry.name);
                            continue;
                        }

                        // The application itself is what the loader of the ROM already takes care of
                        if (!title->IsUpdate() && !title->IsAddOnContent())
                            continue;

                        std::vector<std::pair<ContentRecordType, std::string>> present;
                        bool complete{true};
                        for (const auto &[type, name] : title->contents) {
                            auto file{files.find(ToLower(name))};
                            if (file != files.end())
                                present.emplace_back(type, file->second);
                            else if (type == ContentRecordType::Program || type == ContentRecordType::Control || type == ContentRecordType::Data)
                                complete = false; // The title can't work without these, the other ones (legal information, HTML documents...) aren't needed to run
                        }

                        if (!complete) {
                            LOGW("Skipping the {} {:016X} that is in the ROM, some of its NCAs are missing", title->IsUpdate() ? "update" : "DLC", title->titleId);
                            continue;
                        }

                        title->contents = std::move(present);
                        titles.push_back(EmbeddedTitle{std::move(*title), container, keyStore});
                    } catch (const std::exception &e) {
                        LOGW("Failed to read {}: {}", entry.name, e.what());
                    }
                }
            } catch (const std::exception &e) {
                LOGW("Failed to look for updates and DLC in the ROM: {}", e.what());
            }

            return titles;
        }

        std::string InstallNsp(const std::string &publicPath, const std::string &privatePath, const std::shared_ptr<Backing> &nspBacking, std::vector<InstalledTitle> &titles) {
            try {
                auto keyStore{std::make_shared<crypto::KeyStore>(WithSlash(privatePath) + "keys/")};
                auto nsp{std::make_shared<PartitionFileSystem>(nspBacking)};
                auto entries{nsp->OpenDirectory("", {false, true})->Read()};

                InstallTickets(publicPath, nsp, entries, keyStore);

                auto hasFile{[&entries](const std::string &name) {
                    return std::any_of(entries.begin(), entries.end(), [&name](const Directory::Entry &entry) { return entry.name == name; });
                }};

                std::string installedPath{InstalledPath(publicPath)};
                fs::create_directories(installedPath);

                for (const auto &entry : entries) {
                    if (!EndsWith(entry.name, ".cnmt.nca"))
                        continue;

                    auto title{ParseMetaNca(nsp->OpenFile(entry.name), keyStore)};
                    if (!title) {
                        LOGW("Failed to read the metadata in {}", entry.name);
                        return fmt::format("Couldn't read the metadata of {}, are your keys (prod.keys) complete?", entry.name);
                    }

                    if (!title->IsUpdate() && !title->IsAddOnContent()) {
                        LOGW("Skipping {:016X} since it isn't an update or DLC (type: 0x{:X})", title->titleId, title->type);
                        continue;
                    }

                    std::string finalDirectory{installedPath + fmt::format("{:016x}/", title->titleId)};
                    std::string temporaryDirectory{installedPath + fmt::format("{:016x}.tmp/", title->titleId)};
                    fs::remove_all(temporaryDirectory);
                    fs::create_directories(temporaryDirectory);

                    std::vector<std::pair<ContentRecordType, std::string>> copied;
                    for (const auto &[type, name] : title->contents) {
                        if (!hasFile(name)) {
                            // Only the contents that are needed to use the update or DLC have to be there, things like delta fragments are normally not included
                            if (type == ContentRecordType::Program || type == ContentRecordType::Control || type == ContentRecordType::Data) {
                                fs::remove_all(temporaryDirectory);
                                return fmt::format("The NSP is missing {}, it's incomplete", name);
                            }
                            LOGW("Skipping {} since it isn't in the NSP", name);
                            continue;
                        }

                        auto content{nsp->OpenFile(name)};
                        if (!CopyToFile(*content, temporaryDirectory + name)) {
                            fs::remove_all(temporaryDirectory);
                            return fmt::format("Failed to write {}, is there enough free space?", name);
                        }
                        copied.emplace_back(type, name);
                    }
                    title->contents = std::move(copied);

                    title->directory = temporaryDirectory;
                    WriteMeta(*title);

                    fs::remove_all(finalDirectory);
                    fs::rename(temporaryDirectory, finalDirectory);
                    title->directory = finalDirectory;

                    LOGI("Installed {} {:016X} v{} for {:016X}", title->IsUpdate() ? "update" : "DLC", title->titleId, title->version, title->baseTitleId);
                    titles.push_back(std::move(*title));
                }

                if (titles.empty())
                    return "This file doesn't have any update or DLC";
                return {};
            } catch (const std::exception &e) {
                LOGE("Failed to install NSP: {}", e.what());
                return e.what();
            }
        }

        std::vector<InstalledTitle> ListTitles(const std::string &publicPath) {
            std::vector<InstalledTitle> titles;

            std::error_code error;
            for (const auto &entry : fs::directory_iterator(InstalledPath(publicPath), error)) {
                if (!entry.is_directory() || EndsWith(entry.path().string(), ".tmp"))
                    continue;

                if (auto title{ReadMeta(entry.path().string() + "/")})
                    titles.push_back(std::move(*title));
            }

            return titles;
        }

        std::vector<InstalledTitle> ListAllForApplication(const std::string &publicPath, u64 baseTitleId) {
            std::vector<InstalledTitle> result;
            for (auto &title : ListTitles(publicPath))
                if ((title.IsUpdate() || title.IsAddOnContent()) && title.baseTitleId == baseTitleId)
                    result.push_back(std::move(title));

            std::sort(result.begin(), result.end(), [](const InstalledTitle &a, const InstalledTitle &b) { return a.titleId < b.titleId; });
            return result;
        }

        std::optional<InstalledTitle> FindUpdate(const std::string &publicPath, u64 baseTitleId) {
            std::optional<InstalledTitle> latest;
            for (auto &title : ListTitles(publicPath))
                if (title.IsUpdate() && title.enabled && title.baseTitleId == baseTitleId && (!latest || title.version > latest->version))
                    latest = std::move(title);
            return latest;
        }

        std::vector<InstalledTitle> ListAddOnContent(const std::string &publicPath, u64 baseTitleId) {
            std::vector<InstalledTitle> result;
            for (auto &title : ListTitles(publicPath))
                if (title.IsAddOnContent() && title.enabled && title.baseTitleId == baseTitleId)
                    result.push_back(std::move(title));

            std::sort(result.begin(), result.end(), [](const InstalledTitle &a, const InstalledTitle &b) { return a.titleId < b.titleId; });
            return result;
        }

        std::optional<InstalledTitle> FindTitle(const std::string &publicPath, u64 titleId) {
            return ReadMeta(InstalledPath(publicPath) + fmt::format("{:016x}/", titleId));
        }

        void LoadTickets(const std::string &publicPath, const std::shared_ptr<crypto::KeyStore> &keyStore) {
            std::error_code error;
            for (const auto &entry : fs::directory_iterator(TicketsPath(publicPath), error)) {
                if (!EndsWith(entry.path().string(), ".tik"))
                    continue;

                try {
                    int fd{open(entry.path().c_str(), O_RDONLY)};
                    if (fd < 0)
                        continue;
                    Ticket ticket(std::make_shared<OsBacking>(fd, true));
                    keyStore->PopulateTitleKey(ticket.rightsId, span(ticket.titleKeyBlock).subspan(0, 16).as<crypto::KeyStore::Key128>());
                } catch (const std::exception &e) {
                    LOGW("Failed to load ticket {}: {}", entry.path().string(), e.what());
                }
            }
        }

        std::shared_ptr<Backing> OpenContent(const InstalledTitle &title, ContentRecordType type) {
            auto path{title.GetContentPath(type)};
            if (path.empty())
                return nullptr;

            int fd{open(path.c_str(), O_RDONLY)};
            if (fd < 0) {
                LOGE("Failed to open {}", path);
                return nullptr;
            }
            return std::make_shared<OsBacking>(fd, true);
        }

        std::string GetVersionName(const std::string &publicPath, const std::string &privatePath, const InstalledTitle &title) {
            try {
                auto keyStore{std::make_shared<crypto::KeyStore>(WithSlash(privatePath) + "keys/")};
                LoadTickets(publicPath, keyStore);

                if (auto controlBacking{OpenContent(title, ContentRecordType::Control)}) {
                    NCA controlNca(controlBacking, keyStore);
                    if (controlNca.romFs) {
                        RomFileSystem controlRomFs(controlNca.romFs);
                        if (auto nacpBacking{controlRomFs.OpenFile("control.nacp")}) {
                            auto version{NACP(nacpBacking).GetApplicationVersion()};
                            if (!version.empty())
                                return version;
                        }
                    }
                }
            } catch (const std::exception &e) {
                LOGW("Couldn't read the version name of {:016X}: {}", title.titleId, e.what());
            }

            return fmt::format("v{}", title.version);
        }

        std::string GetUpdateVersionName(const std::string &publicPath, const std::string &privatePath, u64 baseTitleId) {
            auto update{FindUpdate(publicPath, baseTitleId)};
            if (!update)
                return {};
            return GetVersionName(publicPath, privatePath, *update);
        }

        bool SetEnabled(const std::string &publicPath, u64 titleId, bool enabled) {
            auto title{FindTitle(publicPath, titleId)};
            if (!title)
                return false;

            title->enabled = enabled;
            WriteMeta(*title);
            LOGI("{} {:016X}", enabled ? "Enabled" : "Disabled", titleId);
            return true;
        }

        bool RemoveTitle(const std::string &publicPath, u64 titleId) {
            auto title{FindTitle(publicPath, titleId)};
            if (!title)
                return false;

            std::error_code error;
            fs::remove_all(title->directory, error);
            LOGI("Removed {:016X}", titleId);
            return !error;
        }

        size_t Remove(const std::string &publicPath, u64 baseTitleId, bool updates, bool addOnContent) {
            size_t removed{};
            for (const auto &title : ListTitles(publicPath)) {
                if (title.baseTitleId != baseTitleId)
                    continue;
                if ((title.IsUpdate() && updates) || (title.IsAddOnContent() && addOnContent)) {
                    std::error_code error;
                    fs::remove_all(title.directory, error);
                    removed++;
                }
            }
            return removed;
        }
    }
}
