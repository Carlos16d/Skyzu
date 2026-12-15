// SPDX-License-Identifier: MPL-2.0

#pragma once

#include <unordered_map>
#include <vulkan/vulkan_raii.hpp>
#include <common.h>
#include "descriptor_allocator.h"
#include "memory_manager.h"

namespace skyline::vfs {
    class FileSystem;
}

namespace skyline::gpu {
    class GPU;
    class Texture;
    class TextureView;

    namespace post_process {
        /**
         * @brief The algorithm that is used to scale the frame of the game to the size of the output
         */
        enum class Upscaler : u32 {
            None = 0,
            Bilinear = 1,
            Fsr1 = 2, //!< AMD FidelityFX Super Resolution 1.0 (edge adaptive upscaling followed by sharpening)
        };

        /**
         * @brief Selects how aggressive the upscaler and the sharpening are
         */
        enum class Preset : u32 {
            Performance = 0, //!< Soft sharpening, the cheapest and the most natural looking
            Quality = 1, //!< A balance between sharpness and artifacts
            MaxSharpness = 2, //!< The sharpest result, which can show halos on high contrast edges
        };

        enum class AntiAliasing : u32 {
            None = 0,
            Fxaa = 1,
        };

        struct Config {
            Upscaler upscaler{Upscaler::None};
            Preset preset{Preset::Quality};
            AntiAliasing antiAliasing{AntiAliasing::None};
            u32 outputScalePercent{100}; //!< The size of the output as a percentage of the size of the frame of the game

            bool IsEnabled() const {
                return upscaler != Upscaler::None || antiAliasing != AntiAliasing::None || outputScalePercent != 100;
            }

            bool operator==(const Config &) const = default;
        };

        /**
         * @return The size that the output has for a frame of the given size, it is limited by the largest size that the surface and the memory budget allow
         */
        vk::Extent2D GetOutputExtent(const Config &config, vk::Extent2D input, vk::Extent2D maxExtent);
    }

    /**
     * @brief Draws the frame of the game into the swapchain image through a chain of full screen passes (anti-aliasing, upscaling and sharpening)
     */
    class PostProcessor {
      private:
        enum class Pass : u8 {
            Bilinear,
            Fxaa,
            Easu,
            Rcas,
        };

        /**
         * @brief An image that a pass renders into so that the next pass can read it
         */
        struct IntermediateTarget {
            vk::Extent2D extent;
            memory::Image image;
            vk::raii::ImageView view;
            vk::raii::Framebuffer framebuffer;
        };

        /**
         * @brief A swapchain image that the last pass renders into
         */
        struct SwapchainTarget {
            vk::raii::ImageView view;
            vk::raii::Framebuffer framebuffer;
        };

        /**
         * @brief Everything that has to stay alive until the GPU is done with a frame
         */
        struct FrameResources {
            std::vector<DescriptorAllocator::ActiveDescriptorSet> descriptorSets;
        };

        GPU &gpu;
        vk::raii::ShaderModule vertexShader;
        vk::raii::ShaderModule bilinearShader;
        vk::raii::ShaderModule fxaaShader;
        vk::raii::ShaderModule easuShader;
        vk::raii::ShaderModule rcasShader;
        vk::raii::Sampler sampler;
        vk::raii::DescriptorSetLayout descriptorSetLayout;
        vk::raii::PipelineLayout pipelineLayout;

        vk::Format format{vk::Format::eUndefined}; //!< The format of every target, it is the format of the swapchain
        std::optional<vk::raii::RenderPass> sampledRenderPass; //!< For the targets that the next pass samples
        std::optional<vk::raii::RenderPass> presentRenderPass; //!< For the swapchain images
        std::array<std::optional<vk::raii::Pipeline>, 4> pipelines; //!< Indexed by Pass

        std::optional<IntermediateTarget> antiAliasedTarget; //!< The output of the anti-aliasing pass, it has the size of the frame of the game
        std::optional<IntermediateTarget> upscaledTarget; //!< The output of the upscaling pass, it has the size of the output
        std::unordered_map<VkImage, SwapchainTarget> swapchainTargets;

        void PrepareFormat(vk::Format newFormat);

        vk::raii::Pipeline CreatePipeline(vk::ShaderModule fragmentShader);

        vk::Pipeline GetPipeline(Pass pass);

        IntermediateTarget &GetIntermediateTarget(std::optional<IntermediateTarget> &target, vk::Extent2D extent);

        SwapchainTarget &GetSwapchainTarget(vk::Image image, vk::Extent2D extent);

      public:
        PostProcessor(GPU &gpu, const std::shared_ptr<vfs::FileSystem> &shaderFileSystem);

        /**
         * @brief Forgets the swapchain images, this must be called when the swapchain is recreated
         */
        void ResetSwapchain();

        /**
         * @brief Renders the frame in `sourceView` into `destination` (a swapchain image) with the effects of the config
         * @param waitSemaphore A semaphore that has to be signalled before the destination can be written to
         * @param signalSemaphore A semaphore that is signalled when the destination is ready to be presented
         */
        void Process(const std::shared_ptr<TextureView> &sourceView, const std::shared_ptr<Texture> &destination, vk::Semaphore waitSemaphore, vk::Semaphore signalSemaphore, const post_process::Config &config);
    };
}
