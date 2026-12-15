// SPDX-License-Identifier: MPL-2.0

#include <cmath>
#include <boost/container/small_vector.hpp>
#include <vfs/filesystem.h>
#include <gpu.h>
#include "post_process.h"

namespace skyline::gpu {
    namespace post_process {
        vk::Extent2D GetOutputExtent(const Config &config, vk::Extent2D input, vk::Extent2D maxExtent) {
            constexpr double MaxPixels{5760.0 * 3240.0}; //!< Keeps the memory that the targets and the swapchain images use reasonable

            double scale{std::clamp<double>(config.outputScalePercent, 50.0, 400.0) / 100.0};
            double width{input.width * scale};
            double height{input.height * scale};

            double limit{1.0};
            if (maxExtent.width && width > maxExtent.width)
                limit = std::min(limit, maxExtent.width / width);
            if (maxExtent.height && height > maxExtent.height)
                limit = std::min(limit, maxExtent.height / height);
            if (width * height > MaxPixels)
                limit = std::min(limit, std::sqrt(MaxPixels / (width * height)));

            return {std::max<u32>(1, static_cast<u32>(std::lround(width * limit))), std::max<u32>(1, static_cast<u32>(std::lround(height * limit)))};
        }
    }

    namespace {
        vk::raii::ShaderModule CreateShaderModule(GPU &gpu, const std::shared_ptr<vfs::FileSystem> &fileSystem, const char *path) {
            auto file{fileSystem->OpenFile(path)};
            std::vector<u32> code(file->size / sizeof(u32));
            file->Read(span<u8>(reinterpret_cast<u8 *>(code.data()), code.size() * sizeof(u32)), 0);

            return gpu.vkDevice.createShaderModule(vk::ShaderModuleCreateInfo{
                .codeSize = code.size() * sizeof(u32),
                .pCode = code.data(),
            });
        }

        vk::raii::DescriptorSetLayout CreateDescriptorSetLayout(GPU &gpu) {
            vk::DescriptorSetLayoutBinding binding{
                .binding = 0,
                .descriptorType = vk::DescriptorType::eCombinedImageSampler,
                .descriptorCount = 1,
                .stageFlags = vk::ShaderStageFlagBits::eFragment,
            };
            return gpu.vkDevice.createDescriptorSetLayout(vk::DescriptorSetLayoutCreateInfo{
                .bindingCount = 1,
                .pBindings = &binding,
            });
        }

        vk::raii::PipelineLayout CreatePipelineLayout(GPU &gpu, vk::DescriptorSetLayout descriptorSetLayout) {
            vk::PushConstantRange pushConstants{
                .stageFlags = vk::ShaderStageFlagBits::eFragment,
                .offset = 0,
                .size = 64,
            };
            return gpu.vkDevice.createPipelineLayout(vk::PipelineLayoutCreateInfo{
                .setLayoutCount = 1,
                .pSetLayouts = &descriptorSetLayout,
                .pushConstantRangeCount = 1,
                .pPushConstantRanges = &pushConstants,
            });
        }

        vk::raii::RenderPass CreateRenderPass(GPU &gpu, vk::Format format, vk::ImageLayout finalLayout) {
            vk::AttachmentDescription attachment{
                .format = format,
                .samples = vk::SampleCountFlagBits::e1,
                .loadOp = vk::AttachmentLoadOp::eDontCare,
                .storeOp = vk::AttachmentStoreOp::eStore,
                .stencilLoadOp = vk::AttachmentLoadOp::eDontCare,
                .stencilStoreOp = vk::AttachmentStoreOp::eDontCare,
                .initialLayout = vk::ImageLayout::eUndefined, // Every pass writes the whole target so the old contents are not needed
                .finalLayout = finalLayout,
            };
            vk::AttachmentReference reference{
                .attachment = 0,
                .layout = vk::ImageLayout::eColorAttachmentOptimal,
            };
            vk::SubpassDescription subpass{
                .pipelineBindPoint = vk::PipelineBindPoint::eGraphics,
                .colorAttachmentCount = 1,
                .pColorAttachments = &reference,
            };
            std::array<vk::SubpassDependency, 2> dependencies{{
                {
                    .srcSubpass = VK_SUBPASS_EXTERNAL,
                    .dstSubpass = 0,
                    .srcStageMask = vk::PipelineStageFlagBits::eAllCommands,
                    .dstStageMask = vk::PipelineStageFlagBits::eColorAttachmentOutput,
                    .srcAccessMask = {},
                    .dstAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                },
                {
                    .srcSubpass = 0,
                    .dstSubpass = VK_SUBPASS_EXTERNAL,
                    .srcStageMask = vk::PipelineStageFlagBits::eColorAttachmentOutput,
                    .dstStageMask = vk::PipelineStageFlagBits::eAllCommands,
                    .srcAccessMask = vk::AccessFlagBits::eColorAttachmentWrite,
                    .dstAccessMask = vk::AccessFlagBits::eShaderRead | vk::AccessFlagBits::eMemoryRead,
                },
            }};
            return gpu.vkDevice.createRenderPass(vk::RenderPassCreateInfo{
                .attachmentCount = 1,
                .pAttachments = &attachment,
                .subpassCount = 1,
                .pSubpasses = &subpass,
                .dependencyCount = static_cast<u32>(dependencies.size()),
                .pDependencies = dependencies.data(),
            });
        }

        constexpr vk::ImageSubresourceRange ColorRange{
            .aspectMask = vk::ImageAspectFlagBits::eColor,
            .baseMipLevel = 0,
            .levelCount = 1,
            .baseArrayLayer = 0,
            .layerCount = 1,
        };

        /**
         * @return The sharpness of RCAS in stops, every stop halves the strength
         */
        float RcasStops(post_process::Preset preset) {
            switch (preset) {
                case post_process::Preset::Performance:
                    return 1.0f;
                case post_process::Preset::Quality:
                    return 0.5f;
                case post_process::Preset::MaxSharpness:
                    return 0.0f;
            }
            return 0.5f;
        }
    }

    PostProcessor::PostProcessor(GPU &gpu, const std::shared_ptr<vfs::FileSystem> &shaderFileSystem)
        : gpu{gpu},
          vertexShader{CreateShaderModule(gpu, shaderFileSystem, "shaders/post_fullscreen.vert.spv")},
          bilinearShader{CreateShaderModule(gpu, shaderFileSystem, "shaders/post_bilinear.frag.spv")},
          fxaaShader{CreateShaderModule(gpu, shaderFileSystem, "shaders/post_fxaa.frag.spv")},
          easuShader{CreateShaderModule(gpu, shaderFileSystem, "shaders/post_easu.frag.spv")},
          rcasShader{CreateShaderModule(gpu, shaderFileSystem, "shaders/post_rcas.frag.spv")},
          sampler{gpu.vkDevice.createSampler(vk::SamplerCreateInfo{
              .magFilter = vk::Filter::eLinear,
              .minFilter = vk::Filter::eLinear,
              .mipmapMode = vk::SamplerMipmapMode::eNearest,
              .addressModeU = vk::SamplerAddressMode::eClampToEdge,
              .addressModeV = vk::SamplerAddressMode::eClampToEdge,
              .addressModeW = vk::SamplerAddressMode::eClampToEdge,
              .maxLod = 0.0f,
          })},
          descriptorSetLayout{CreateDescriptorSetLayout(gpu)},
          pipelineLayout{CreatePipelineLayout(gpu, *descriptorSetLayout)} {}

    void PostProcessor::PrepareFormat(vk::Format newFormat) {
        if (format == newFormat)
            return;

        {
            std::scoped_lock lock{gpu.queueMutex};
            gpu.vkDevice.waitIdle();
        }

        swapchainTargets.clear();
        antiAliasedTarget.reset();
        upscaledTarget.reset();
        for (auto &pipeline : pipelines)
            pipeline.reset();

        sampledRenderPass.emplace(CreateRenderPass(gpu, newFormat, vk::ImageLayout::eShaderReadOnlyOptimal));
        presentRenderPass.emplace(CreateRenderPass(gpu, newFormat, vk::ImageLayout::ePresentSrcKHR));
        format = newFormat;
    }

    vk::raii::Pipeline PostProcessor::CreatePipeline(vk::ShaderModule fragmentShader) {
        std::array<vk::PipelineShaderStageCreateInfo, 2> stages{{
            {
                .stage = vk::ShaderStageFlagBits::eVertex,
                .module = *vertexShader,
                .pName = "main",
            },
            {
                .stage = vk::ShaderStageFlagBits::eFragment,
                .module = fragmentShader,
                .pName = "main",
            },
        }};

        vk::PipelineVertexInputStateCreateInfo vertexInput{};
        vk::PipelineInputAssemblyStateCreateInfo inputAssembly{
            .topology = vk::PrimitiveTopology::eTriangleList,
        };
        vk::PipelineViewportStateCreateInfo viewport{
            .viewportCount = 1,
            .scissorCount = 1,
        };
        vk::PipelineRasterizationStateCreateInfo rasterization{
            .polygonMode = vk::PolygonMode::eFill,
            .cullMode = vk::CullModeFlagBits::eNone,
            .frontFace = vk::FrontFace::eCounterClockwise,
            .lineWidth = 1.0f,
        };
        vk::PipelineMultisampleStateCreateInfo multisample{
            .rasterizationSamples = vk::SampleCountFlagBits::e1,
        };
        vk::PipelineColorBlendAttachmentState attachment{
            .blendEnable = false,
            .colorWriteMask = vk::ColorComponentFlagBits::eR | vk::ColorComponentFlagBits::eG | vk::ColorComponentFlagBits::eB | vk::ColorComponentFlagBits::eA,
        };
        vk::PipelineColorBlendStateCreateInfo colorBlend{
            .attachmentCount = 1,
            .pAttachments = &attachment,
        };
        std::array<vk::DynamicState, 2> dynamicStates{vk::DynamicState::eViewport, vk::DynamicState::eScissor};
        vk::PipelineDynamicStateCreateInfo dynamicState{
            .dynamicStateCount = static_cast<u32>(dynamicStates.size()),
            .pDynamicStates = dynamicStates.data(),
        };

        return gpu.vkDevice.createGraphicsPipeline(nullptr, vk::GraphicsPipelineCreateInfo{
            .stageCount = static_cast<u32>(stages.size()),
            .pStages = stages.data(),
            .pVertexInputState = &vertexInput,
            .pInputAssemblyState = &inputAssembly,
            .pViewportState = &viewport,
            .pRasterizationState = &rasterization,
            .pMultisampleState = &multisample,
            .pColorBlendState = &colorBlend,
            .pDynamicState = &dynamicState,
            .layout = *pipelineLayout,
            .renderPass = **sampledRenderPass, // The render pass for the swapchain images is compatible with this one, only the layouts are different
            .subpass = 0,
        });
    }

    vk::Pipeline PostProcessor::GetPipeline(Pass pass) {
        auto &pipeline{pipelines[static_cast<size_t>(pass)]};
        if (!pipeline) {
            vk::ShaderModule fragmentShader;
            switch (pass) {
                case Pass::Bilinear:
                    fragmentShader = *bilinearShader;
                    break;
                case Pass::Fxaa:
                    fragmentShader = *fxaaShader;
                    break;
                case Pass::Easu:
                    fragmentShader = *easuShader;
                    break;
                case Pass::Rcas:
                    fragmentShader = *rcasShader;
                    break;
            }
            pipeline.emplace(CreatePipeline(fragmentShader));
        }
        return **pipeline;
    }

    PostProcessor::IntermediateTarget &PostProcessor::GetIntermediateTarget(std::optional<IntermediateTarget> &target, vk::Extent2D extent) {
        if (target && target->extent == extent)
            return *target;

        if (target) {
            // The old target can still be used by frames that are in flight
            std::scoped_lock lock{gpu.queueMutex};
            gpu.vkDevice.waitIdle();
            target.reset();
        }

        auto image{gpu.memory.AllocateImage(vk::ImageCreateInfo{
            .imageType = vk::ImageType::e2D,
            .format = format,
            .extent = vk::Extent3D{extent.width, extent.height, 1},
            .mipLevels = 1,
            .arrayLayers = 1,
            .samples = vk::SampleCountFlagBits::e1,
            .tiling = vk::ImageTiling::eOptimal,
            .usage = vk::ImageUsageFlagBits::eColorAttachment | vk::ImageUsageFlagBits::eSampled,
            .sharingMode = vk::SharingMode::eExclusive,
            .initialLayout = vk::ImageLayout::eUndefined,
        })};

        auto view{gpu.vkDevice.createImageView(vk::ImageViewCreateInfo{
            .image = image.vkImage,
            .viewType = vk::ImageViewType::e2D,
            .format = format,
            .subresourceRange = ColorRange,
        })};

        vk::ImageView viewHandle{*view};
        auto framebuffer{gpu.vkDevice.createFramebuffer(vk::FramebufferCreateInfo{
            .renderPass = **sampledRenderPass,
            .attachmentCount = 1,
            .pAttachments = &viewHandle,
            .width = extent.width,
            .height = extent.height,
            .layers = 1,
        })};

        return target.emplace(IntermediateTarget{extent, std::move(image), std::move(view), std::move(framebuffer)});
    }

    PostProcessor::SwapchainTarget &PostProcessor::GetSwapchainTarget(vk::Image image, vk::Extent2D extent) {
        auto key{static_cast<VkImage>(image)};
        auto it{swapchainTargets.find(key)};
        if (it != swapchainTargets.end())
            return it->second;

        auto view{gpu.vkDevice.createImageView(vk::ImageViewCreateInfo{
            .image = image,
            .viewType = vk::ImageViewType::e2D,
            .format = format,
            .subresourceRange = ColorRange,
        })};

        vk::ImageView viewHandle{*view};
        auto framebuffer{gpu.vkDevice.createFramebuffer(vk::FramebufferCreateInfo{
            .renderPass = **presentRenderPass,
            .attachmentCount = 1,
            .pAttachments = &viewHandle,
            .width = extent.width,
            .height = extent.height,
            .layers = 1,
        })};

        return swapchainTargets.emplace(key, SwapchainTarget{std::move(view), std::move(framebuffer)}).first->second;
    }

    void PostProcessor::ResetSwapchain() {
        if (swapchainTargets.empty())
            return;

        {
            std::scoped_lock lock{gpu.queueMutex};
            gpu.vkDevice.waitIdle();
        }
        swapchainTargets.clear();
    }

    void PostProcessor::Process(const std::shared_ptr<TextureView> &sourceTextureView, const std::shared_ptr<Texture> &destination, vk::Semaphore waitSemaphore, vk::Semaphore signalSemaphore, const post_process::Config &config) {
        using namespace post_process;

        auto source{sourceTextureView->texture};
        vk::ImageView sourceView{sourceTextureView->GetView()};

        if (destination->cycle)
            destination->cycle->WaitSubmit();
        if (source->cycle)
            source->cycle->WaitSubmit();

        destination->WaitOnBacking();
        source->WaitOnBacking();
        destination->WaitOnFence();

        if (source->layout == vk::ImageLayout::eUndefined)
            throw exception("Cannot post process an image with an undefined layout");

        PrepareFormat(*destination->format);

        vk::Extent2D inputExtent{source->dimensions.width, source->dimensions.height};
        vk::Extent2D outputExtent{destination->dimensions.width, destination->dimensions.height};

        /**
         * @brief One full screen pass that reads `input` and writes into `framebuffer`
         */
        struct PassInfo {
            Pass pass;
            vk::ImageView input;
            vk::Extent2D inputExtent;
            vk::Framebuffer framebuffer;
            vk::RenderPass renderPass;
            vk::Extent2D extent;
        };
        boost::container::small_vector<PassInfo, 4> passes;

        bool antiAlias{config.antiAliasing == AntiAliasing::Fxaa};
        bool upscale{config.upscaler != Upscaler::None || outputExtent.width != inputExtent.width || outputExtent.height != inputExtent.height};
        bool sharpen{config.upscaler == Upscaler::Fsr1};
        size_t passCount{(antiAlias ? 1U : 0U) + (upscale ? 1U : 0U) + (sharpen ? 1U : 0U)};
        if (!passCount)
            throw exception("Post processing was requested without any pass");

        auto &swapchainTarget{GetSwapchainTarget(destination->GetBacking(), outputExtent)};
        vk::ImageView currentView{sourceView};
        vk::Extent2D currentExtent{inputExtent};
        size_t passIndex{};

        auto addPass{[&](Pass pass, vk::Extent2D extent, std::optional<IntermediateTarget> *slot) {
            if (++passIndex == passCount) {
                // The last pass renders into the swapchain image
                passes.push_back({pass, currentView, currentExtent, *swapchainTarget.framebuffer, **presentRenderPass, outputExtent});
            } else {
                auto &target{GetIntermediateTarget(*slot, extent)};
                passes.push_back({pass, currentView, currentExtent, *target.framebuffer, **sampledRenderPass, extent});
                currentView = *target.view;
                currentExtent = extent;
            }
        }};

        if (antiAlias)
            addPass(Pass::Fxaa, inputExtent, &antiAliasedTarget);
        if (upscale)
            addPass(config.upscaler == Upscaler::Fsr1 ? Pass::Easu : Pass::Bilinear, outputExtent, &upscaledTarget);
        if (sharpen)
            addPass(Pass::Rcas, outputExtent, nullptr);

        // Descriptor sets that point to the input of every pass
        auto resources{std::make_shared<FrameResources>()};
        resources->descriptorSets.reserve(passes.size());
        for (const auto &pass : passes) {
            auto &descriptorSet{resources->descriptorSets.emplace_back(gpu.descriptor.AllocateSet(*descriptorSetLayout))};
            vk::DescriptorImageInfo imageInfo{
                .sampler = *sampler,
                .imageView = pass.input,
                .imageLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
            };
            vk::WriteDescriptorSet write{
                .dstSet = *descriptorSet,
                .dstBinding = 0,
                .descriptorCount = 1,
                .descriptorType = vk::DescriptorType::eCombinedImageSampler,
                .pImageInfo = &imageInfo,
            };
            gpu.vkDevice.updateDescriptorSets(write, nullptr);
        }

        TRACE_EVENT("gpu", "PostProcessor::Process");

        auto submitFunc{[&](vk::Semaphore extraWaitSemaphore) {
            boost::container::small_vector<vk::Semaphore, 2> waitSemaphores;
            if (waitSemaphore)
                waitSemaphores.push_back(waitSemaphore);
            if (extraWaitSemaphore)
                waitSemaphores.push_back(extraWaitSemaphore);

            return gpu.scheduler.Submit([&](vk::raii::CommandBuffer &commandBuffer) {
                auto sourceImage{source->GetBacking()};
                auto sourceLayout{source->layout};

                // The frame of the game has to be readable from a shader
                commandBuffer.pipelineBarrier(vk::PipelineStageFlagBits::eAllCommands, vk::PipelineStageFlagBits::eFragmentShader, {}, {}, {}, vk::ImageMemoryBarrier{
                    .srcAccessMask = vk::AccessFlagBits::eMemoryWrite,
                    .dstAccessMask = vk::AccessFlagBits::eShaderRead,
                    .oldLayout = sourceLayout,
                    .newLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = sourceImage,
                    .subresourceRange = ColorRange,
                });

                for (size_t i{}; i < passes.size(); i++) {
                    const auto &pass{passes[i]};

                    std::array<float, 16> constants{};
                    u32 constantCount{};
                    float inW{static_cast<float>(pass.inputExtent.width)};
                    float inH{static_cast<float>(pass.inputExtent.height)};
                    float outW{static_cast<float>(pass.extent.width)};
                    float outH{static_cast<float>(pass.extent.height)};
                    switch (pass.pass) {
                        case Pass::Easu:
                            constants = {
                                inW / outW, inH / outH, 0.5f * inW / outW - 0.5f, 0.5f * inH / outH - 0.5f,
                                1.0f / inW, 1.0f / inH, 1.0f / inW, -1.0f / inH,
                                -1.0f / inW, 2.0f / inH, 1.0f / inW, 2.0f / inH,
                                0.0f, 4.0f / inH, 0.0f, 0.0f,
                            };
                            constantCount = 16;
                            break;
                        case Pass::Rcas:
                            constants[0] = std::exp2(-RcasStops(config.preset));
                            constantCount = 1;
                            break;
                        case Pass::Fxaa:
                            constants[0] = 1.0f / inW;
                            constants[1] = 1.0f / inH;
                            constantCount = 2;
                            break;
                        case Pass::Bilinear:
                            break;
                    }

                    commandBuffer.beginRenderPass(vk::RenderPassBeginInfo{
                        .renderPass = pass.renderPass,
                        .framebuffer = pass.framebuffer,
                        .renderArea = vk::Rect2D{.offset = {0, 0}, .extent = pass.extent},
                    }, vk::SubpassContents::eInline);

                    commandBuffer.setViewport(0, vk::Viewport{
                        .x = 0.0f,
                        .y = 0.0f,
                        .width = outW,
                        .height = outH,
                        .minDepth = 0.0f,
                        .maxDepth = 1.0f,
                    });
                    commandBuffer.setScissor(0, vk::Rect2D{.offset = {0, 0}, .extent = pass.extent});
                    commandBuffer.bindPipeline(vk::PipelineBindPoint::eGraphics, GetPipeline(pass.pass));
                    commandBuffer.bindDescriptorSets(vk::PipelineBindPoint::eGraphics, *pipelineLayout, 0, *resources->descriptorSets[i], nullptr);
                    if (constantCount)
                        commandBuffer.pushConstants(*pipelineLayout, vk::ShaderStageFlagBits::eFragment, 0, vk::ArrayProxy<const float>{constantCount, constants.data()});
                    commandBuffer.draw(3, 1, 0, 0);
                    commandBuffer.endRenderPass();
                }

                // Give the frame of the game back in the layout that it was in
                commandBuffer.pipelineBarrier(vk::PipelineStageFlagBits::eFragmentShader, vk::PipelineStageFlagBits::eAllCommands, {}, {}, {}, vk::ImageMemoryBarrier{
                    .srcAccessMask = vk::AccessFlagBits::eShaderRead,
                    .dstAccessMask = vk::AccessFlagBits::eMemoryRead | vk::AccessFlagBits::eMemoryWrite,
                    .oldLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
                    .newLayout = sourceLayout,
                    .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                    .image = sourceImage,
                    .subresourceRange = ColorRange,
                });
            }, waitSemaphores, span<vk::Semaphore>{signalSemaphore});
        }};

        auto newCycle{[&] {
            if (source->cycle)
                return source->cycle->RecordSemaphoreWaitUsage(std::move(submitFunc));
            else
                return submitFunc({});
        }()};
        newCycle->AttachObjects(sourceTextureView, source, destination, resources);
        destination->cycle = newCycle;
    }
}
