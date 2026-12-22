// 把解码出来的多声道 PCM 编成 AC-3（杜比数字），给只支持杜比数字的功放、回音壁用。
//
// 输入是交错排列的 16 位 PCM，5 到 8 个声道，采样率不限；swresample 转成 48 kHz 的 5.0 或 5.1，
// 凑满 1536 个采样编一帧。同一个编码器只在播放线程上用。

#include <android/log.h>
#include <jni.h>

#include <cstdint>
#include <cstring>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/frame.h>
#include <libswresample/swresample.h>
}

#define LOG_TAG "KoiAc3Encoder"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// 和 Ac3Encoder 里的常量对应
const int kSampleRate = 48000;
const int kFrameSamples = 1536;
// AC-3 的最高码率
const int kBitRate = 640000;

struct Encoder {
    AVCodecContext* context = nullptr;
    SwrContext* resampler = nullptr;
    AVFrame* frame = nullptr;
    AVPacket* packet = nullptr;
    int inputChannels = 0;
    // frame 里已经填了多少个采样
    int filled = 0;
};

void logError(const char* what, int error) {
    char message[AV_ERROR_MAX_STRING_SIZE] = {};
    av_strerror(error, message, sizeof(message));
    LOGE("%s: %s", what, message);
}

void destroy(Encoder* encoder) {
    if (encoder == nullptr) return;
    avcodec_free_context(&encoder->context);
    swr_free(&encoder->resampler);
    av_frame_free(&encoder->frame);
    av_packet_free(&encoder->packet);
    delete encoder;
}

// 解码器交出来的声道按 FFmpeg 的顺序排，8 声道以内和 Android 的顺序只差 6.1
bool inputLayout(int channels, AVChannelLayout* layout) {
    switch (channels) {
        case 5: *layout = AV_CHANNEL_LAYOUT_5POINT0_BACK; return true;
        case 6: *layout = AV_CHANNEL_LAYOUT_5POINT1_BACK; return true;
        case 7: *layout = AV_CHANNEL_LAYOUT_6POINT1; return true;
        case 8: *layout = AV_CHANNEL_LAYOUT_7POINT1; return true;
        default: return false;
    }
}

Encoder* create(int sampleRate, int channels) {
    AVChannelLayout input = {};
    if (!inputLayout(channels, &input)) {
        LOGE("Unsupported channel count %d", channels);
        return nullptr;
    }
    AVChannelLayout output = AV_CHANNEL_LAYOUT_5POINT1_BACK;
    if (channels == 5) output = AV_CHANNEL_LAYOUT_5POINT0_BACK;

    const AVCodec* codec = avcodec_find_encoder_by_name("ac3");
    if (codec == nullptr) {
        LOGE("AC-3 encoder not found");
        return nullptr;
    }
    Encoder* encoder = new Encoder();
    encoder->inputChannels = channels;
    encoder->context = avcodec_alloc_context3(codec);
    encoder->frame = av_frame_alloc();
    encoder->packet = av_packet_alloc();
    if (encoder->context == nullptr || encoder->frame == nullptr || encoder->packet == nullptr) {
        destroy(encoder);
        return nullptr;
    }
    AVCodecContext* context = encoder->context;
    context->sample_fmt = AV_SAMPLE_FMT_FLTP;
    context->sample_rate = kSampleRate;
    context->time_base = AVRational{1, kSampleRate};
    context->bit_rate = kBitRate;
    int result = av_channel_layout_copy(&context->ch_layout, &output);
    if (result >= 0) result = avcodec_open2(context, codec, nullptr);
    if (result < 0 || context->frame_size != kFrameSamples) {
        logError("avcodec_open2", result);
        destroy(encoder);
        return nullptr;
    }
    AVFrame* frame = encoder->frame;
    frame->format = context->sample_fmt;
    frame->sample_rate = kSampleRate;
    frame->nb_samples = kFrameSamples;
    result = av_channel_layout_copy(&frame->ch_layout, &output);
    if (result >= 0) result = av_frame_get_buffer(frame, 0);
    if (result >= 0) {
        result = swr_alloc_set_opts2(&encoder->resampler, &output, AV_SAMPLE_FMT_FLTP, kSampleRate, &input,
                                     AV_SAMPLE_FMT_S16, sampleRate, 0, nullptr);
    }
    if (result >= 0) result = swr_init(encoder->resampler);
    if (result < 0) {
        logError("Failed to prepare the resampler", result);
        destroy(encoder);
        return nullptr;
    }
    return encoder;
}

// 把 input 交给 swresample，取出的接在 frame 后面。放不下的留在 swresample 里，下次 sampleCount 传 0 接着取
void fill(Encoder* encoder, const uint8_t* input, int sampleCount) {
    AVFrame* frame = encoder->frame;
    if (encoder->filled == 0) av_frame_make_writable(frame);
    uint8_t* planes[AV_NUM_DATA_POINTERS] = {};
    for (int i = 0; i < frame->ch_layout.nb_channels; i++) {
        planes[i] = frame->data[i] + encoder->filled * sizeof(float);
    }
    // 第三个参数不能是空指针：那样表示后面没有了，swresample 会把留着滤波用的采样也吐出来
    const uint8_t* source[1] = {input};
    const int result =
            swr_convert(encoder->resampler, planes, kFrameSamples - encoder->filled, source, sampleCount);
    if (result < 0) {
        logError("swr_convert", result);
        return;
    }
    encoder->filled += result;
}

void queue(Encoder* encoder, const uint8_t* input, int size) {
    fill(encoder, input, size / (encoder->inputChannels * static_cast<int>(sizeof(int16_t))));
}

// 编一帧写进 output，返回字节数；采样还不够一帧时返回 0
int encode(Encoder* encoder, uint8_t* output, int capacity) {
    static const uint8_t kNothing[16] = {};
    if (encoder->filled < kFrameSamples) fill(encoder, kNothing, 0);
    if (encoder->filled < kFrameSamples) return 0;
    encoder->filled = 0;
    int result = avcodec_send_frame(encoder->context, encoder->frame);
    if (result >= 0) result = avcodec_receive_packet(encoder->context, encoder->packet);
    if (result < 0) {
        logError("Failed to encode", result);
        return -1;
    }
    const int size = encoder->packet->size;
    if (size <= capacity) memcpy(output, encoder->packet->data, size);
    av_packet_unref(encoder->packet);
    return size <= capacity ? size : -1;
}

// 后面没有了：不够一帧的用静音补满
void finish(Encoder* encoder) {
    if (encoder->filled == 0) return;
    AVFrame* frame = encoder->frame;
    for (int i = 0; i < frame->ch_layout.nb_channels; i++) {
        memset(frame->data[i] + encoder->filled * sizeof(float), 0, (kFrameSamples - encoder->filled) * sizeof(float));
    }
    encoder->filled = kFrameSamples;
}

Encoder* toEncoder(jlong handle) {
    return reinterpret_cast<Encoder*>(handle);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_Ac3Encoder_nativeCreate(
        JNIEnv*, jobject, jint sampleRate, jint channelCount) {
    return reinterpret_cast<jlong>(create(sampleRate, channelCount));
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_Ac3Encoder_nativeQueue(
        JNIEnv* env, jobject, jlong handle, jobject pcm, jint offset, jint size) {
    const uint8_t* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(pcm));
    if (data != nullptr) queue(toEncoder(handle), data + offset, size);
}

JNIEXPORT jint JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_Ac3Encoder_nativeEncode(
        JNIEnv* env, jobject, jlong handle, jobject output, jint capacity) {
    uint8_t* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(output));
    return data == nullptr ? -1 : encode(toEncoder(handle), data, capacity);
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_Ac3Encoder_nativeFinish(
        JNIEnv*, jobject, jlong handle) {
    finish(toEncoder(handle));
}

JNIEXPORT void JNICALL Java_io_github_gladtbam_koi_player_ffmpeg_Ac3Encoder_nativeRelease(
        JNIEnv*, jobject, jlong handle) {
    destroy(toEncoder(handle));
}

}  // extern "C"
