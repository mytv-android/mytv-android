// RIFE custom warp layer, derived from the rife-ncnn-vulkan implementation.

#include "rife_ops.h"

#include <algorithm>
#include <cmath>
#include <vector>

#include "warp.comp.hex.h"
#include "warp_pack4.comp.hex.h"
#include "warp_pack8.comp.hex.h"

using namespace ncnn;

DEFINE_LAYER_CREATOR(Warp)

Warp::Warp()
{
    support_vulkan = true;
    pipeline_warp = nullptr;
    pipeline_warp_pack4 = nullptr;
    pipeline_warp_pack8 = nullptr;
}

int Warp::create_pipeline(const Option& opt)
{
    if (!vkdev)
        return 0;

    std::vector<vk_specialization_type> specializations;

    {
        static std::vector<uint32_t> spirv;
        static ncnn::Mutex lock;
        ncnn::MutexLockGuard guard(lock);
        if (spirv.empty())
            compile_spirv_module(warp_comp_data, sizeof(warp_comp_data), opt, spirv);

        pipeline_warp = new Pipeline(vkdev);
        pipeline_warp->set_optimal_local_size_xyz();
        pipeline_warp->create(spirv.data(), spirv.size() * sizeof(uint32_t), specializations);
    }

    {
        static std::vector<uint32_t> spirv;
        static ncnn::Mutex lock;
        ncnn::MutexLockGuard guard(lock);
        if (spirv.empty())
            compile_spirv_module(warp_pack4_comp_data, sizeof(warp_pack4_comp_data), opt, spirv);

        pipeline_warp_pack4 = new Pipeline(vkdev);
        pipeline_warp_pack4->set_optimal_local_size_xyz();
        pipeline_warp_pack4->create(spirv.data(), spirv.size() * sizeof(uint32_t), specializations);
    }

    {
        static std::vector<uint32_t> spirv;
        static ncnn::Mutex lock;
        ncnn::MutexLockGuard guard(lock);
        if (spirv.empty())
            compile_spirv_module(warp_pack8_comp_data, sizeof(warp_pack8_comp_data), opt, spirv);

        pipeline_warp_pack8 = new Pipeline(vkdev);
        pipeline_warp_pack8->set_optimal_local_size_xyz();
        pipeline_warp_pack8->create(spirv.data(), spirv.size() * sizeof(uint32_t), specializations);
    }

    return 0;
}

int Warp::destroy_pipeline(const Option& /* opt */)
{
    delete pipeline_warp;
    pipeline_warp = nullptr;
    delete pipeline_warp_pack4;
    pipeline_warp_pack4 = nullptr;
    delete pipeline_warp_pack8;
    pipeline_warp_pack8 = nullptr;
    return 0;
}

int Warp::forward(
    const std::vector<Mat>& bottom_blobs,
    std::vector<Mat>& top_blobs,
    const Option& opt) const
{
    const Mat& image_blob = bottom_blobs[0];
    const Mat& flow_blob = bottom_blobs[1];
    const int w = image_blob.w;
    const int h = image_blob.h;
    const int channels = image_blob.c;

    Mat& top_blob = top_blobs[0];
    top_blob.create(w, h, channels);
    if (top_blob.empty())
        return -100;

    #pragma omp parallel for num_threads(opt.num_threads)
    for (int q = 0; q < channels; q++)
    {
        float* outptr = top_blob.channel(q);
        const Mat image = image_blob.channel(q);
        const float* fxptr = flow_blob.channel(0);
        const float* fyptr = flow_blob.channel(1);

        for (int y = 0; y < h; y++)
        {
            for (int x = 0; x < w; x++)
            {
                const float sample_x = x + fxptr[0];
                const float sample_y = y + fyptr[0];
                const int x0_unclamped = static_cast<int>(std::floor(sample_x));
                const int y0_unclamped = static_cast<int>(std::floor(sample_y));
                const int x1_unclamped = x0_unclamped + 1;
                const int y1_unclamped = y0_unclamped + 1;
                const int x0 = std::min(std::max(x0_unclamped, 0), w - 1);
                const int y0 = std::min(std::max(y0_unclamped, 0), h - 1);
                const int x1 = std::min(std::max(x1_unclamped, 0), w - 1);
                const int y1 = std::min(std::max(y1_unclamped, 0), h - 1);
                const float alpha = sample_x - x0;
                const float beta = sample_y - y0;
                const float v0 = image.row(y0)[x0];
                const float v1 = image.row(y0)[x1];
                const float v2 = image.row(y1)[x0];
                const float v3 = image.row(y1)[x1];
                const float v4 = v0 * (1.f - alpha) + v1 * alpha;
                const float v5 = v2 * (1.f - alpha) + v3 * alpha;
                outptr[0] = v4 * (1.f - beta) + v5 * beta;
                ++outptr;
                ++fxptr;
                ++fyptr;
            }
        }
    }

    return 0;
}

int Warp::forward(
    const std::vector<VkMat>& bottom_blobs,
    std::vector<VkMat>& top_blobs,
    VkCompute& cmd,
    const Option& opt) const
{
    const VkMat& image_blob = bottom_blobs[0];
    const VkMat& flow_blob = bottom_blobs[1];
    const int elempack = image_blob.elempack;

    VkMat& top_blob = top_blobs[0];
    top_blob.create(
        image_blob.w,
        image_blob.h,
        image_blob.c,
        image_blob.elemsize,
        elempack,
        opt.blob_vkallocator
    );
    if (top_blob.empty())
        return -100;

    std::vector<VkMat> bindings(3);
    bindings[0] = image_blob;
    bindings[1] = flow_blob;
    bindings[2] = top_blob;

    std::vector<vk_constant_type> constants(4);
    constants[0].i = top_blob.w;
    constants[1].i = top_blob.h;
    constants[2].i = top_blob.c;
    constants[3].i = top_blob.cstep;

    if (elempack == 8)
        cmd.record_pipeline(pipeline_warp_pack8, bindings, constants, top_blob);
    else if (elempack == 4)
        cmd.record_pipeline(pipeline_warp_pack4, bindings, constants, top_blob);
    else
        cmd.record_pipeline(pipeline_warp, bindings, constants, top_blob);

    return 0;
}
