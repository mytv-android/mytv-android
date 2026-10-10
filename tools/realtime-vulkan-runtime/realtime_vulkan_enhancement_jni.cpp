#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "ncnn/gpu.h"
#include "ncnn/net.h"
#include "rife_ops.h"

namespace {

constexpr char TAG[] = "MyTVRealtimeVulkan";
constexpr int kRifePadding = 32;
constexpr int kRealEsrganTile = 256;
constexpr int kRealEsrganPadding = 10;
constexpr int kRealEsrganMaxInputWidth = 960;
constexpr int kRealEsrganMaxInputHeight = 540;

#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

std::mutex g_mutex;
std::unique_ptr<ncnn::Net> g_rife;
std::unique_ptr<ncnn::Net> g_real_esrgan;
ncnn::VulkanDevice* g_vkdev = nullptr;
bool g_gpu_instance_created = false;

std::string jstring_to_string(JNIEnv* env, jstring value)
{
    if (value == nullptr)
        return {};

    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr)
        return {};

    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool ensure_gpu()
{
    if (!g_gpu_instance_created)
    {
        const int result = ncnn::create_gpu_instance();
        g_gpu_instance_created = true;
        if (result != 0)
        {
            LOGE("Unable to create the Vulkan instance: %d", result);
            return false;
        }
        if (ncnn::get_gpu_count() > 0)
        {
            g_vkdev = ncnn::get_gpu_device(0);
            LOGD("Vulkan device is available for realtime enhancement");
        }
        else
        {
            LOGD("No Vulkan device is available for realtime enhancement");
        }
    }
    return g_vkdev != nullptr;
}

void configure_net(ncnn::Net& net)
{
    const bool use_gpu = ensure_gpu();
    net.opt.use_vulkan_compute = use_gpu;
    net.opt.use_fp16_packed = use_gpu;
    net.opt.use_fp16_storage = use_gpu;
    net.opt.use_fp16_arithmetic = false;
    net.opt.use_int8_storage = true;
    net.opt.use_int8_arithmetic = false;
    net.opt.num_threads = 2;
    if (use_gpu)
        net.set_vulkan_device(g_vkdev);
}

int load_net(ncnn::Net& net, const std::string& directory, const char* name, bool rife)
{
    if (rife)
    {
        net.register_custom_layer("rife.Warp", Warp_layer_creator);
    }

    const std::string param_path = directory + "/" + name + ".param";
    const std::string bin_path = directory + "/" + name + ".bin";
    const int param_result = net.load_param(param_path.c_str());
    const int model_result = net.load_model(bin_path.c_str());
    if (param_result != 0 || model_result != 0)
    {
        LOGE(
            "Failed to load %s: param=%d model=%d path=%s",
            name,
            param_result,
            model_result,
            directory.c_str()
        );
        return -1;
    }
    return 0;
}

bool get_rgba_buffer(
    JNIEnv* env,
    jobject buffer,
    size_t required,
    unsigned char** address)
{
    if (buffer == nullptr || address == nullptr)
        return false;

    *address = static_cast<unsigned char*>(env->GetDirectBufferAddress(buffer));
    if (*address == nullptr)
        return false;

    const jlong capacity = env->GetDirectBufferCapacity(buffer);
    return capacity >= 0 && static_cast<size_t>(capacity) >= required;
}

uint8_t to_byte(float value)
{
    // Real-ESRGAN and RIFE models use normalized output. The extra branch also
    // keeps the bridge tolerant of a model converted with 0..255 output.
    if (value > 1.5f)
        value /= 255.f;
    return static_cast<uint8_t>(std::round(std::clamp(value, 0.f, 1.f) * 255.f));
}

void write_rgb_mat_to_rgba(
    const ncnn::Mat& output,
    unsigned char* destination,
    int width,
    int height,
    int source_x,
    int source_y,
    int destination_width,
    int destination_x,
    int destination_y)
{
    const float* red = output.channel(0);
    const float* green = output.channel(1);
    const float* blue = output.channel(2);
    for (int y = 0; y < height; ++y)
    {
        for (int x = 0; x < width; ++x)
        {
            const int source_index = (source_y + y) * output.w + source_x + x;
            const int target_x = destination_x + x;
            const int target_y = destination_y + y;
            const size_t target_index =
                (static_cast<size_t>(target_y) * destination_width + target_x) * 4;
            destination[target_index] = to_byte(red[source_index]);
            destination[target_index + 1] = to_byte(green[source_index]);
            destination[target_index + 2] = to_byte(blue[source_index]);
            destination[target_index + 3] = 255;
        }
    }
}

bool is_supported_runtime(const std::string& runtime_id)
{
    return runtime_id == "rife-vulkan" || runtime_id == "real-esrgan-vulkan";
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeIsAvailable(
    JNIEnv* env,
    jobject /* receiver */,
    jstring runtime_id)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    return is_supported_runtime(jstring_to_string(env, runtime_id)) && ensure_gpu();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeInitRife(
    JNIEnv* env,
    jobject /* receiver */,
    jstring model_directory)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!ensure_gpu())
        return -10;

    const std::string directory = jstring_to_string(env, model_directory);
    if (directory.empty())
        return -1;

    auto net = std::make_unique<ncnn::Net>();
    configure_net(*net);
    if (load_net(*net, directory, "flownet", true) != 0)
        return -2;
    g_rife = std::move(net);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeInitRealEsrgan(
    JNIEnv* env,
    jobject /* receiver */,
    jstring model_directory)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!ensure_gpu())
        return -10;

    const std::string directory = jstring_to_string(env, model_directory);
    if (directory.empty())
        return -1;

    auto net = std::make_unique<ncnn::Net>();
    configure_net(*net);
    if (load_net(*net, directory, "x4", false) != 0)
        return -2;
    g_real_esrgan = std::move(net);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeProcessRife(
    JNIEnv* env,
    jobject /* receiver */,
    jobject first_buffer,
    jobject second_buffer,
    jint width,
    jint height,
    jobject output_buffer)
{
    if (width <= 0 || height <= 0)
        return -1;

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_rife)
        return -2;

    unsigned char* first = nullptr;
    unsigned char* second = nullptr;
    unsigned char* output = nullptr;
    const size_t input_size = static_cast<size_t>(width) * height * 4;
    if (!get_rgba_buffer(env, first_buffer, input_size, &first) ||
        !get_rgba_buffer(env, second_buffer, input_size, &second) ||
        !get_rgba_buffer(env, output_buffer, input_size, &output))
        return -3;

    const int padded_width = (width + kRifePadding - 1) / kRifePadding * kRifePadding;
    const int padded_height = (height + kRifePadding - 1) / kRifePadding * kRifePadding;
    ncnn::Mat first_mat = ncnn::Mat::from_pixels_resize(
        first,
        ncnn::Mat::PIXEL_RGBA2RGB,
        width,
        height,
        padded_width,
        padded_height
    );
    ncnn::Mat second_mat = ncnn::Mat::from_pixels_resize(
        second,
        ncnn::Mat::PIXEL_RGBA2RGB,
        width,
        height,
        padded_width,
        padded_height
    );
    const float normalize[] = {1.f / 255.f, 1.f / 255.f, 1.f / 255.f};
    first_mat.substract_mean_normalize(nullptr, normalize);
    second_mat.substract_mean_normalize(nullptr, normalize);

    ncnn::Mat timestep(1);
    timestep[0] = 0.5f;
    ncnn::Extractor extractor = g_rife->create_extractor();
    extractor.set_light_mode(true);
    if (extractor.input("in0", first_mat) != 0 ||
        extractor.input("in1", second_mat) != 0 ||
        extractor.input("in2", timestep) != 0)
        return -4;

    ncnn::Mat result;
    if (extractor.extract("out0", result) != 0 || result.c < 3)
        return -5;
    if (result.w < width || result.h < height)
        return -6;

    write_rgb_mat_to_rgba(result, output, width, height, 0, 0, width, 0, 0);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeProcessRealEsrgan(
    JNIEnv* env,
    jobject /* receiver */,
    jobject input_buffer,
    jint width,
    jint height,
    jobject output_buffer)
{
    if (width <= 0 || height <= 0)
        return -1;
    if (width > kRealEsrganMaxInputWidth || height > kRealEsrganMaxInputHeight)
        return -7;

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_real_esrgan)
        return -2;

    unsigned char* input = nullptr;
    unsigned char* output = nullptr;
    const size_t input_size = static_cast<size_t>(width) * height * 4;
    const size_t output_size = static_cast<size_t>(width) * height * 16;
    if (!get_rgba_buffer(env, input_buffer, input_size, &input) ||
        !get_rgba_buffer(env, output_buffer, output_size, &output))
        return -3;

    const int scale = 4;
    const int output_width = width * scale;
    std::fill(output, output + output_size, 0);

    for (int tile_y = 0; tile_y < height; tile_y += kRealEsrganTile)
    {
        for (int tile_x = 0; tile_x < width; tile_x += kRealEsrganTile)
        {
            const int tile_width = std::min(kRealEsrganTile, width - tile_x);
            const int tile_height = std::min(kRealEsrganTile, height - tile_y);
            const int padded_width = tile_width + kRealEsrganPadding * 2;
            const int padded_height = tile_height + kRealEsrganPadding * 2;
            std::vector<unsigned char> tile_pixels(
                static_cast<size_t>(padded_width) * padded_height * 4
            );

            for (int y = 0; y < padded_height; ++y)
            {
                for (int x = 0; x < padded_width; ++x)
                {
                    const int source_x = std::clamp(
                        tile_x + x - kRealEsrganPadding,
                        0,
                        width - 1
                    );
                    const int source_y = std::clamp(
                        tile_y + y - kRealEsrganPadding,
                        0,
                        height - 1
                    );
                    const size_t source_index =
                        (static_cast<size_t>(source_y) * width + source_x) * 4;
                    const size_t tile_index =
                        (static_cast<size_t>(y) * padded_width + x) * 4;
                    tile_pixels[tile_index] = input[source_index];
                    tile_pixels[tile_index + 1] = input[source_index + 1];
                    tile_pixels[tile_index + 2] = input[source_index + 2];
                    tile_pixels[tile_index + 3] = 255;
                }
            }

            ncnn::Mat input_mat = ncnn::Mat::from_pixels(
                tile_pixels.data(),
                ncnn::Mat::PIXEL_RGBA2RGB,
                padded_width,
                padded_height
            );
            const float normalize[] = {1.f / 255.f, 1.f / 255.f, 1.f / 255.f};
            input_mat.substract_mean_normalize(nullptr, normalize);

            ncnn::Extractor extractor = g_real_esrgan->create_extractor();
            extractor.set_light_mode(true);
            if (extractor.input("data", input_mat) != 0)
                return -4;

            ncnn::Mat result;
            if (extractor.extract("output", result) != 0 || result.c < 3)
                return -5;

            const int crop_x = kRealEsrganPadding * scale;
            const int crop_y = kRealEsrganPadding * scale;
            const int copy_width = tile_width * scale;
            const int copy_height = tile_height * scale;
            if (result.w < crop_x + copy_width || result.h < crop_y + copy_height)
                return -6;

            write_rgb_mat_to_rgba(
                result,
                output,
                copy_width,
                copy_height,
                crop_x,
                crop_y,
                output_width,
                tile_x * scale,
                tile_y * scale
            );
        }
    }

    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_github_mytv_android_ui_screensold_videoplayer_player_RealtimeVulkanEnhancementBridge_nativeRelease(
    JNIEnv* /* env */,
    jobject /* receiver */)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    g_rife.reset();
    g_real_esrgan.reset();
    if (g_gpu_instance_created)
    {
        ncnn::destroy_gpu_instance();
        g_gpu_instance_created = false;
        g_vkdev = nullptr;
    }
}
