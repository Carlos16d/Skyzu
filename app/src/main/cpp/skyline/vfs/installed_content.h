// SPDX-License-Identifier: MPL-2.0

#pragma once

#include <optional>
#include <crypto/key_store.h>
#include "backing.h"
#include "partition_filesystem.h"

namespace skyline::vfs {
    /**
     * @brief The type of a content record in a CNMT, this says what the NCA it points to is used for
     * @url https://switchbrew.org/wiki/NCM_services#ContentType
     */
    enum class ContentRecordType : u8 {
        Meta = 0,
        Program = 1,
        Data = 2,
        Control = 3,
        HtmlDocument = 4,
        LegalInformation = 5,
        DeltaFragment = 6,
    };

    /**
     * @brief The type of a title in a CNMT
     * @url https://switchbrew.org/wiki/NCM_services#ContentMetaType
     */
    enum class ContentMetaType : u8 {
        Application = 0x80,
        Patch = 0x81, //!< An update
        AddOnContent = 0x82, //!< A DLC
        Delta = 0x83,
    };

    /**
     * @brief An update or DLC that was installed with installed_content::InstallNsp
     */
    struct InstalledTitle {
        u64 titleId{}; //!< The ID of this title, for an update it is the ID of the application with 0x800 added, for a DLC it is the ID of the DLC
        u64 baseTitleId{}; //!< The ID of the application that this title is for
        u8 type{}; //!< A ContentMetaType
        u32 version{}; //!< The version of this title, as stored in the CNMT
        bool enabled{true}; //!< If this title is used when the application starts, the user can turn it off without uninstalling it
        std::string directory; //!< The directory that has the NCAs of this title, ends with '/'
        std::vector<std::pair<ContentRecordType, std::string>> contents; //!< The NCAs of this title: their type and file name

        bool IsUpdate() const {
            return type == static_cast<u8>(ContentMetaType::Patch);
        }

        bool IsAddOnContent() const {
            return type == static_cast<u8>(ContentMetaType::AddOnContent);
        }

        /**
         * @return The full path of the first NCA of the given type, an empty string if there is none
         */
        std::string GetContentPath(ContentRecordType recordType) const;
    };

    /**
     * @brief An update or DLC that is inside of the ROM file itself, for example an NSP or XCI that has the game together with its update and DLC
     * @note Nothing is installed or copied: the NCAs are read straight from the container of the ROM (the PFS0 of an NSP or the secure partition of an XCI)
     */
    struct EmbeddedTitle {
        InstalledTitle info; //!< The title ID, base title ID, type, version and NCAs of the title, `directory` is empty since the NCAs are in `container`
        std::shared_ptr<PartitionFileSystem> container; //!< The partition that has the NCAs of this title
        std::shared_ptr<crypto::KeyStore> keyStore; //!< The key store that has the title keys of the tickets that were in the container

        /**
         * @return A backing for the first NCA of the given type of this title, nullptr if there is none
         */
        std::shared_ptr<Backing> OpenContent(ContentRecordType type) const;
    };

    /**
     * @brief Handles the updates and DLC that were installed by the user
     * @note Every title is stored in its own directory: <public>/switch/nand/user/Contents/installed/<title id>/ with its NCAs and a title.meta file
     * @note Tickets are stored in <public>/switch/nand/user/Contents/tickets/<rights id>.tik so that their title keys can be used to decrypt the NCAs
     */
    namespace installed_content {
        /**
         * @brief Adds the title keys of the tickets that are inside of a container (an NSP or the secure partition of an XCI) to the key store
         * @note Nothing is saved, the keys are only valid for as long as the key store is
         */
        void LoadContainerTickets(const std::shared_ptr<PartitionFileSystem> &container, const std::shared_ptr<crypto::KeyStore> &keyStore);

        /**
         * @brief Finds the updates and DLC that are inside of a container (an NSP or the secure partition of an XCI)
         * @return Only the titles that have all of their NCAs in the container, a title that was cut short is skipped. A title that can't be read never stops the others from being found
         * @note The tickets of the container have to be in the key store before the NCAs of the titles can be opened, see LoadContainerTickets
         */
        std::vector<EmbeddedTitle> ScanContainer(const std::shared_ptr<PartitionFileSystem> &container, const std::shared_ptr<crypto::KeyStore> &keyStore);

        /**
         * @brief Installs all of the updates and DLC that are in an NSP
         * @param titles The titles that were installed are added to this
         * @return An empty string on success, otherwise a message with the reason why the installation failed
         */
        std::string InstallNsp(const std::string &publicPath, const std::string &privatePath, const std::shared_ptr<Backing> &nsp, std::vector<InstalledTitle> &titles);

        /**
         * @return Every title that is installed
         */
        std::vector<InstalledTitle> ListTitles(const std::string &publicPath);

        /**
         * @return Every installed update and DLC of the application with the given ID, including the ones that are turned off
         */
        std::vector<InstalledTitle> ListAllForApplication(const std::string &publicPath, u64 baseTitleId);

        /**
         * @return The installed update for the application with the given ID, nothing if it is turned off
         */
        std::optional<InstalledTitle> FindUpdate(const std::string &publicPath, u64 baseTitleId);

        /**
         * @return All of the installed DLC that are turned on for the application with the given ID, sorted by their title ID
         */
        std::vector<InstalledTitle> ListAddOnContent(const std::string &publicPath, u64 baseTitleId);

        /**
         * @return The installed title with the given title ID
         */
        std::optional<InstalledTitle> FindTitle(const std::string &publicPath, u64 titleId);

        /**
         * @brief Adds the title keys of all the installed tickets to the key store
         */
        void LoadTickets(const std::string &publicPath, const std::shared_ptr<crypto::KeyStore> &keyStore);

        /**
         * @return A backing for the first NCA of the given type of a title, nullptr if there is none
         */
        std::shared_ptr<Backing> OpenContent(const InstalledTitle &title, ContentRecordType type);

        /**
         * @return The version of an installed title as shown to the user (e.g. "1.0.2" for the update of a game), read from its control data
         */
        std::string GetVersionName(const std::string &publicPath, const std::string &privatePath, const InstalledTitle &title);

        /**
         * @brief Turns an installed title on or off without removing it
         * @return If the title was found
         */
        bool SetEnabled(const std::string &publicPath, u64 titleId, bool enabled);

        /**
         * @brief Removes a single installed title
         * @return If the title was found
         */
        bool RemoveTitle(const std::string &publicPath, u64 titleId);

        /**
         * @return The version of the installed update of an application as shown to the user (e.g. "1.0.2"), an empty string if there isn't one
         */
        std::string GetUpdateVersionName(const std::string &publicPath, const std::string &privatePath, u64 baseTitleId);

        /**
         * @brief Removes the installed updates and/or DLC of an application
         * @return The amount of titles that were removed
         */
        size_t Remove(const std::string &publicPath, u64 baseTitleId, bool updates, bool addOnContent);
    }
}
