// Koi 的 FFmpeg 视频解码：把压缩数据送进 FFmpeg，取出解好的画面，
// 转成 8 位 YUV 平面写进 Java 层的缓冲区，再由 GL 线程上传显示。
//
// 解码相关的调用都来自 FfmpegVideoDecoder 的解码线程，同一个解码器不会被两个线程同时使用。

#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>

#if defined(__ARM_NEON)
#include <arm_neon.h>
#endif

#include <algorithm>
#include <cstdint>
#include <cstdlib>
#include <cstring>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/error.h>
#include <libavutil/frame.h>
#include <libavutil/pixdesc.h>
}

#define LOG_TAG "KoiFfmpegVideo"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// 返回值，和 FfmpegVideoDecoder 里的常量对应
const jint kResultOk = 0;
const jint kResultAgain = 1;
const jint kResultEnd = 2;
const jint kResultInvalidData = 3;
const jint kResultError = -1;
const jint kResultUnsupportedFormat = -2;

// nativeReceiveFrame 写进 info 数组的位置，和 FfmpegVideoDecoder 对应
const int kInfoTimeUs = 0;
const int kInfoWidth = 1;
const int kInfoHeight = 2;
const int kInfoColorspace = 3;
const int kInfoColorRange = 4;
const int kInfoSarNum = 5;
const int kInfoSarDen = 6;
const int kInfoReorderDelay = 7;
const int kInfoSize = 8;

struct VideoDecoder {
    AVCodecContext* context = nullptr;
    AVPacket* packet = nullptr;
    // 最近取出、还没复制的一帧
    AVFrame* frame = nullptr;
    const AVPixFmtDescriptor* frameDescriptor = nullptr;
};

void logError(const char* what, int error) {
    char message[AV_ERROR_MAX_STRING_SIZE] = {};
    av_strerror(error, message, sizeof(message));
    LOGE("%s: %s", what, message);
}

void destroy(VideoDecoder* decoder) {
    av_frame_free(&decoder->frame);
    av_packet_free(&decoder->packet);
    avcodec_free_context(&decoder->context);
    delete decoder;
}

VideoDecoder* toDecoder(jlong handle) { return reinterpret_cast<VideoDecoder*>(handle); }

// 只处理 4:2:0 三平面、8–14 位的格式，H.264、HEVC 等解出来的就是这些
bool isSupported(const AVPixFmtDescriptor* desc) {
    if (desc == nullptr || desc->nb_components != 3) return false;
    const uint64_t excluded =
            AV_PIX_FMT_FLAG_HWACCEL | AV_PIX_FMT_FLAG_RGB | AV_PIX_FMT_FLAG_PAL | AV_PIX_FMT_FLAG_BE;
    if ((desc->flags & excluded) != 0 || (desc->flags & AV_PIX_FMT_FLAG_PLANAR) == 0) return false;
    if (desc->log2_chroma_w != 1 || desc->log2_chroma_h != 1) return false;
    const int depth = desc->comp[0].depth;
    if (depth < 8 || depth > 14) return false;
    for (int i = 0; i < 3; i++) {
        const AVComponentDescriptor& comp = desc->comp[i];
        if (comp.plane != i || comp.depth != depth || comp.shift != 0 || comp.offset != 0) return false;
        if (comp.step != (depth > 8 ? 2 : 1)) return false;
    }
    return true;
}

// 4x4 有序抖动（Bayer）矩阵，值 0–15
const uint8_t kBayer4[4][4] = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

// 高位深的一行转成 8 位：加上有序抖动再右移，避免直接截断在渐变上出现色带。
// 位深不超过 14，16 位加法不会溢出。
// 用 NEON 一次处理 16 个：armeabi-v7a 上 clang 不会自动向量化这个循环，而低端电视盒子多数跑的是 32 位系统。
void convertRow(const uint16_t* src, uint8_t* dst, int width, int shift, const uint16_t* dither) {
    int x = 0;
#if defined(__ARM_NEON)
    const int16x8_t rightShift = vdupq_n_s16(static_cast<int16_t>(-shift));
    const uint16x8_t ditherLow = vld1q_u16(dither);
    const uint16x8_t ditherHigh = vld1q_u16(dither + 8);
    for (; x + 16 <= width; x += 16) {
        const uint16x8_t low = vshlq_u16(vaddq_u16(vld1q_u16(src + x), ditherLow), rightShift);
        const uint16x8_t high = vshlq_u16(vaddq_u16(vld1q_u16(src + x + 8), ditherHigh), rightShift);
        // 饱和收窄：超过 255 的截到 255
        vst1q_u8(dst + x, vcombine_u8(vqmovn_u16(low), vqmovn_u16(high)));
    }
#endif
    for (; x < width; x++) {
        const uint16_t value = static_cast<uint16_t>(src[x] + dither[x & 15]) >> shift;
        dst[x] = static_cast<uint8_t>(value > 255 ? 255 : value);
    }
}

// phase 让三个平面用错开的抖动图案，彼此不叠在一起
void copyPlane(const uint8_t* src, int srcStride, uint8_t* dst, int dstStride, int width, int height,
               int depth, int phase) {
    if (depth == 8) {
        for (int y = 0; y < height; y++) {
            memcpy(dst + static_cast<ptrdiff_t>(y) * dstStride, src + static_cast<ptrdiff_t>(y) * srcStride,
                   width);
        }
        return;
    }
    const int shift = depth - 8;
    uint16_t dither[16];
    for (int y = 0; y < height; y++) {
        const uint8_t* row = kBayer4[(y + phase) & 3];
        for (int k = 0; k < 16; k++) {
            const int value = row[(k + phase) & 3];
            // 把 0–15 缩放到 0 到 2^shift - 1
            dither[k] = static_cast<uint16_t>(shift <= 4 ? value >> (4 - shift) : value << (shift - 4));
        }
        convertRow(reinterpret_cast<const uint16_t*>(src + static_cast<ptrdiff_t>(y) * srcStride),
                   dst + static_cast<ptrdiff_t>(y) * dstStride, width, shift, dither);
    }
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeCreate(
        JNIEnv* env, jobject, jstring codecName, jbyteArray extraData, jint threadCount, jlong maxPixels) {
    const char* name = env->GetStringUTFChars(codecName, nullptr);
    const AVCodec* codec = avcodec_find_decoder_by_name(name);
    if (codec == nullptr) LOGE("Decoder %s not found", name);
    env->ReleaseStringUTFChars(codecName, name);
    if (codec == nullptr) return 0;

    VideoDecoder* decoder = new VideoDecoder();
    decoder->context = avcodec_alloc_context3(codec);
    decoder->packet = av_packet_alloc();
    decoder->frame = av_frame_alloc();
    if (decoder->context == nullptr || decoder->packet == nullptr || decoder->frame == nullptr) {
        LOGE("Out of memory creating the decoder");
        destroy(decoder);
        return 0;
    }
    AVCodecContext* context = decoder->context;
    if (extraData != nullptr) {
        const jsize size = env->GetArrayLength(extraData);
        context->extradata = static_cast<uint8_t*>(av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE));
        if (context->extradata == nullptr) {
            destroy(decoder);
            return 0;
        }
        context->extradata_size = size;
        env->GetByteArrayRegion(extraData, 0, size, reinterpret_cast<jbyte*>(context->extradata));
    }
    // 时间戳直接用微秒
    context->pkt_timebase = AVRational{1, 1000000};
    // 画面比这还大时 FFmpeg 在分配内存之前就报错
    context->max_pixels = maxPixels;
    // 按帧并行，弱设备上软解 1080p 靠它
    context->thread_count = threadCount;
    context->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    const int result = avcodec_open2(context, codec, nullptr);
    if (result < 0) {
        logError("avcodec_open2", result);
        destroy(decoder);
        return 0;
    }
    return reinterpret_cast<jlong>(decoder);
}

JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeSendPacket(
        JNIEnv* env, jobject, jlong handle, jobject data, jint size, jlong timeUs, jboolean keyFrame,
        jboolean decodeOrder) {
    VideoDecoder* decoder = toDecoder(handle);
    AVPacket* packet = decoder->packet;
    packet->data = static_cast<uint8_t*>(env->GetDirectBufferAddress(data));
    packet->size = size;
    // 解码顺序的时间（MKV 的 VfW 模式、AVI）当成 DTS 送，见 FrameTimestamps.kt
    packet->pts = decodeOrder ? AV_NOPTS_VALUE : timeUs;
    packet->dts = decodeOrder ? timeUs : AV_NOPTS_VALUE;
    packet->flags = keyFrame ? AV_PKT_FLAG_KEY : 0;
    // 这个 packet 不是引用计数的，FFmpeg 会自己复制一份数据，送完缓冲区就能还给播放器
    const int result = avcodec_send_packet(decoder->context, packet);
    packet->data = nullptr;
    packet->size = 0;
    if (result == 0) return kResultOk;
    if (result == AVERROR(EAGAIN)) return kResultAgain;
    logError("avcodec_send_packet", result);
    return result == AVERROR_INVALIDDATA ? kResultInvalidData : kResultError;
}

JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeSendEndOfStream(
        JNIEnv*, jobject, jlong handle) {
    const int result = avcodec_send_packet(toDecoder(handle)->context, nullptr);
    if (result == 0 || result == AVERROR_EOF) return kResultOk;
    if (result == AVERROR(EAGAIN)) return kResultAgain;
    logError("avcodec_send_packet(EOS)", result);
    return kResultError;
}

JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeReceiveFrame(
        JNIEnv* env, jobject, jlong handle, jlongArray info) {
    VideoDecoder* decoder = toDecoder(handle);
    AVFrame* frame = decoder->frame;
    av_frame_unref(frame);
    decoder->frameDescriptor = nullptr;
    const int result = avcodec_receive_frame(decoder->context, frame);
    if (result == AVERROR(EAGAIN)) return kResultAgain;
    if (result == AVERROR_EOF) return kResultEnd;
    if (result < 0) {
        logError("avcodec_receive_frame", result);
        return result == AVERROR_INVALIDDATA ? kResultInvalidData : kResultError;
    }
    const AVPixFmtDescriptor* desc = av_pix_fmt_desc_get(static_cast<AVPixelFormat>(frame->format));
    if (!isSupported(desc)) {
        LOGE("Unsupported pixel format %s", desc != nullptr ? desc->name : "unknown");
        av_frame_unref(frame);
        return kResultUnsupportedFormat;
    }
    decoder->frameDescriptor = desc;
    jlong values[kInfoSize];
    values[kInfoTimeUs] = frame->pts != AV_NOPTS_VALUE ? frame->pts : frame->best_effort_timestamp;
    values[kInfoWidth] = frame->width;
    values[kInfoHeight] = frame->height;
    values[kInfoColorspace] = frame->colorspace;
    // yuvj 系列格式本身就是全范围
    const bool jpegFormat = strncmp(desc->name, "yuvj", 4) == 0;
    values[kInfoColorRange] = jpegFormat ? AVCOL_RANGE_JPEG : frame->color_range;
    values[kInfoSarNum] = frame->sample_aspect_ratio.num;
    values[kInfoSarDen] = frame->sample_aspect_ratio.den;
    values[kInfoReorderDelay] = decoder->context->has_b_frames;
    env->SetLongArrayRegion(info, 0, kInfoSize, values);
    return kResultOk;
}

// 把上一次取出的帧按 VideoDecoderOutputBuffer.initForYuvFrame 的布局写进 output：Y、U、V 依次排列。
JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeCopyFrame(
        JNIEnv* env, jobject, jlong handle, jobject output, jint yStride, jint uvStride) {
    VideoDecoder* decoder = toDecoder(handle);
    AVFrame* frame = decoder->frame;
    const AVPixFmtDescriptor* desc = decoder->frameDescriptor;
    if (desc == nullptr) return kResultError;
    const int width = frame->width;
    const int height = frame->height;
    const int uvWidth = (width + 1) / 2;
    const int uvHeight = (height + 1) / 2;
    const int64_t yLength = static_cast<int64_t>(yStride) * height;
    const int64_t uvLength = static_cast<int64_t>(uvStride) * uvHeight;
    uint8_t* dst = static_cast<uint8_t*>(env->GetDirectBufferAddress(output));
    if (dst == nullptr || yStride < width || uvStride < uvWidth ||
        env->GetDirectBufferCapacity(output) < yLength + 2 * uvLength) {
        LOGE("Output buffer too small for %dx%d", width, height);
        av_frame_unref(frame);
        return kResultError;
    }
    const int depth = desc->comp[0].depth;
    copyPlane(frame->data[0], frame->linesize[0], dst, yStride, width, height, depth, 0);
    copyPlane(frame->data[1], frame->linesize[1], dst + yLength, uvStride, uvWidth, uvHeight, depth, 1);
    copyPlane(frame->data[2], frame->linesize[2], dst + yLength + uvLength, uvStride, uvWidth, uvHeight,
              depth, 2);
    av_frame_unref(frame);
    decoder->frameDescriptor = nullptr;
    return kResultOk;
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeFlush(
        JNIEnv*, jobject, jlong handle) {
    VideoDecoder* decoder = toDecoder(handle);
    av_frame_unref(decoder->frame);
    decoder->frameDescriptor = nullptr;
    avcodec_flush_buffers(decoder->context);
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeRelease(
        JNIEnv*, jobject, jlong handle) {
    destroy(toDecoder(handle));
}

JNIEXPORT jboolean JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoDecoder_nativeHasDecoder(
        JNIEnv* env, jclass, jstring codecName) {
    const char* name = env->GetStringUTFChars(codecName, nullptr);
    const bool found = avcodec_find_decoder_by_name(name) != nullptr;
    env->ReleaseStringUTFChars(codecName, name);
    return found ? JNI_TRUE : JNI_FALSE;
}

// 一帧画面用的内存，由 Java 那边决定什么时候释放
JNIEXPORT jobject JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoOutputBuffer_nativeAllocate(
        JNIEnv* env, jobject, jint size) {
    void* memory = malloc(static_cast<size_t>(size));
    if (memory == nullptr) return nullptr;
    jobject buffer = env->NewDirectByteBuffer(memory, size);
    if (buffer == nullptr) free(memory);
    return buffer;
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_FfmpegVideoOutputBuffer_nativeFree(
        JNIEnv* env, jobject, jobject buffer) {
    free(env->GetDirectBufferAddress(buffer));
}

// 让 Surface 的缓冲区和视频帧一样大，GL 按 1:1 画，缩放交给系统合成器。传 0 恢复默认大小。
JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_VideoGlPresenter_nativeSetBufferSize(
        JNIEnv* env, jobject, jobject surface, jint width, jint height) {
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == nullptr) return kResultError;
    const int result = ANativeWindow_setBuffersGeometry(window, width, height, 0);
    ANativeWindow_release(window);
    return result == 0 ? kResultOk : kResultError;
}

}  // extern "C"
