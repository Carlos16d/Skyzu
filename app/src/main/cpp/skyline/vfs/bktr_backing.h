// SPDX-License-Identifier: MPL-2.0

#pragma once

#include <mutex>
#include <crypto/aes_cipher.h>
#include <crypto/key_store.h>
#include "backing.h"

namespace skyline::vfs {
    /**
     * @brief Presents the patched (updated) FS section of an update NCA that uses BKTR encryption
     * @details The section of an update NCA is stored as a patch on top of the same section of the base game:
     * - The relocation (indirect) table maps ranges of the patched section either to the base game's section (storage 0) or to the patch data of the update (storage 1)
     * - The subsection (AES-CTR-Ex) table gives the AES-CTR generation to use for each range of the patch data, since the counter isn't the same for the whole section
     * Both tables use the "bucket tree" layout, we read all of their entries once at construction and do binary searches on them afterwards
     * @url https://switchbrew.org/wiki/NCA_Format#Patch_RomFs
     */
    class BktrBacking : public Backing {
      public:
        /**
         * @brief The location and size of a bucket tree table inside of the section
         */
        struct TableInfo {
            u64 offset; //!< The offset of the table in the section
            u64 size; //!< The size of the table
            i32 entryCount; //!< The amount of entries in the table, from the BKTR header
        };

      private:
        struct RelocationEntry {
            u64 virtualOffset; //!< The offset in the patched section
            u64 physicalOffset; //!< The offset in the storage that the data comes from
            i32 storageIndex; //!< 0 = base game section, 1 = patch data of the update
        };

        struct SubsectionEntry {
            u64 offset; //!< The offset in the patch data where this range starts
            u32 generation; //!< The generation (upper counter bytes) to use for this range
        };

        std::shared_ptr<Backing> baseSection; //!< The decrypted section of the base game
        std::shared_ptr<Backing> rawSection; //!< The raw (encrypted) section of the update
        bool encrypted; //!< If the update's section is encrypted
        crypto::AesCipher cipher; //!< The AES-CTR cipher used to decrypt the patch data
        std::mutex mutex; //!< Synchronizes access to the cipher
        u32 secureValue; //!< The secure value from the section header
        size_t sectionOffset; //!< The offset of the update's section in its NCA, used for the counter
        std::vector<RelocationEntry> relocations; //!< All relocation entries, sorted by virtual offset
        std::vector<SubsectionEntry> subsections; //!< All subsection entries, sorted by offset
        u64 subsectionsEnd{}; //!< The end offset of the patch data covered by the subsection table

        /**
         * @brief Reads every entry of a bucket tree table
         * @param entries The raw bytes of all the entries are appended here
         * @param endOffset The end offset stored in the table
         */
        static void ReadTable(Backing &storage, const TableInfo &info, size_t entrySize, std::vector<u8> &entries, u64 &endOffset);

        /**
         * @brief Reads and decrypts patch data using the generation of the subsection that contains each range
         */
        size_t ReadPatch(span<u8> output, size_t offset);

        /**
         * @brief Reads a range of the patch data that has a single generation and decrypts it
         */
        bool ReadPatchRange(span<u8> output, size_t offset, u32 generation);

      protected:
        size_t ReadImpl(span<u8> output, size_t offset) override;

      public:
        /**
         * @param baseSection The decrypted FS section of the base game (the same kind of section, including hash levels)
         * @param rawSection The raw FS section of the update NCA (offset 0 is the start of the section)
         * @param tableSection The same section as rawSection but decrypted with plain AES-CTR, the tables are stored like that
         * @param encrypted If the NCA is encrypted at all
         * @param key The AES-CTR key of the section
         * @param secureValue The secure value in the section header
         * @param sectionOffset The offset of the section in the NCA
         */
        BktrBacking(std::shared_ptr<Backing> baseSection, std::shared_ptr<Backing> rawSection, const std::shared_ptr<Backing> &tableSection, bool encrypted, crypto::KeyStore::Key128 key, u32 secureValue, size_t sectionOffset, const TableInfo &relocation, const TableInfo &subsection);
    };
}
